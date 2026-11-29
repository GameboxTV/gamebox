package org.local.gamebox.provider;

import org.local.gamebox.Net;
import org.local.gamebox.Platform;
import org.local.gamebox.scrape.Files;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.io.PrintWriter;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * archive.org full-set zip provider: catalog = inner file listing of the
 * No-Intro set archive; download = inner-file direct link.
 */
public class ArchiveOrgProvider implements ContentProvider {
    // FBNeo 1G1R non-merged 集：平铺、一个驱动一个 zip、直链。
    // 注意：这个集里没有 BIOS zip —— BIOS 随 APK 打包。
    private static final String ARCADE_ITEM = "fbneo-1g1r-non-merged-rom-set_202605";

    private android.content.Context appCtx;

    public String id() { return "archive.org"; }
    public String label() { return "ROM 下载源 · archive.org"; }

    @Override
    public void attach(android.content.Context ctx) {
        appCtx = ctx;
        ArcadeCatalog.loadOnce(ctx);
    }

    static boolean isArcade(Platform p) { return p.arcade; }

    @Override
    public List<RomEntry> catalog(Platform platform) throws Exception {
        List<RomEntry> out = new ArrayList<>();
        if (platform.arcade) {
            // 街机：驱动表随 APK 打包（drvrom.xml），中文名也有
            for (String d : ArcadeCatalog.drivers()) {
                RomEntry e = new RomEntry();
                e.name = d + ".zip";
                e.platform = platform;
                out.add(e);
            }
            return out;
        }
        // 主机：随包目录文档（docs/catalog-schema.v1.md），条目里直接带下载地址
        if (appCtx == null) throw new Exception("未初始化");
        for (CatalogDoc.Entry ce : CatalogDoc.entries(appCtx, platform)) {
            out.add(toRomEntry(ce));
        }
        return out;
    }

    @Override
    public List<RomEntry> search(Platform platform, String query, int limit) {
        List<RomEntry> out = new ArrayList<>();
        if (appCtx == null || query == null || query.trim().length() == 0) return out;
        if (platform.arcade) {
            String q = Text.fold(query);
            for (String d : ArcadeCatalog.drivers()) {
                String cn = ArcadeCatalog.chineseName(d);
                if (Text.fold(d).contains(q) || (cn != null && Text.fold(cn).contains(q))) {
                    RomEntry e = new RomEntry();
                    e.name = d + ".zip";
                    e.platform = platform;
                    out.add(e);
                    if (out.size() >= limit) break;
                }
            }
            return out;
        }
        // 搜索跑在规范名（No-Intro/TOSEC 那一套）上，跟生态里其它工具是同一个身份。
        for (CatalogDoc.Entry ce : CatalogDoc.search(appCtx, platform, query, limit)) {
            out.add(toRomEntry(ce));
        }
        return out;
    }

    private static RomEntry toRomEntry(CatalogDoc.Entry ce) {
        RomEntry e = new RomEntry();
        e.name = ce.name + ".zip";
        e.platform = ce.platform;
        e.size = ce.size();
        e.urls = ce.urls();
        e.crc32 = ce.crc32();
        e.quality = ce.quality;
        return e;
    }

    @Override
    public void download(RomEntry e, File dest, Progress cb) throws Exception {
        if (!e.urls.isEmpty()) {
            // 目录文档已经给出可 GET 的地址（含镜像）；边下边算 CRC32 校验
            Exception last = null;
            for (String url : e.urls) {
                try {
                    fetch(url, dest, e.crc32, cb);
                    return;
                } catch (Exception ex) {
                    last = ex;
                    new File(dest.getPath() + ".part").delete();
                }
            }
            throw last != null ? last : new Exception("没有可用地址");
        }
        if (!e.platform.arcade) throw new Exception("没有 " + e.platform.id + " 的下载地址");
        fetch("https://archive.org/download/" + ARCADE_ITEM + "/" + enc(e.name), dest, null, cb);
    }

    /** 流式下载；crc32 非空时边下边算，结束时比对，不一致抛错。 */
    private void fetch(String url, File dest, String crc32, Progress cb) throws Exception {
        HttpURLConnection conn = Net.open(url);
        conn.setInstanceFollowRedirects(true);
        if (conn.getResponseCode() != 200) throw new Exception("HTTP " + conn.getResponseCode());
        long total = conn.getContentLength();
        InputStream in = conn.getInputStream();
        File tmp = new File(dest.getPath() + ".part");
        FileOutputStream fos = new FileOutputStream(tmp);
        java.util.zip.CRC32 crc = crc32 == null ? null : new java.util.zip.CRC32();
        byte[] buf = new byte[16384];
        long got = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            fos.write(buf, 0, n);
            if (crc != null) crc.update(buf, 0, n);
            got += n;
            if (cb != null) cb.onProgress(got, total);
        }
        fos.close(); in.close(); conn.disconnect();
        if (crc != null) {
            String got32 = String.format("%08x", crc.getValue());
            if (!got32.equalsIgnoreCase(crc32)) {
                tmp.delete();
                throw new Exception("校验不符（" + got32 + " ≠ " + crc32 + "）");
            }
        }
        if (!tmp.renameTo(dest)) throw new Exception("重命名失败");
        android.util.Log.i("gamebox", "download " + dest.getName() + ": " + got + "B"
                + (crc32 == null ? "（无 CRC 可校验）" : " crc " + crc32 + " ok"));
    }

    /**
     * Standard-chain step 4: the file we stored is the file we asked for.
     *
     * The only authoritative reference we have is the byte size published in the
     * source listing (the listing exposes no CRC, and merging CRCs from a
     * third-party dat is unsound — its "Mega Man X (USA)" hash belongs to a
     * different dump). So: compare sizes, which catches truncation, a redirected
     * error page, or a swapped member. Then hash the inner ROM and keep it as
     * this copy's identity, the way RetroArch/Skyscraper treat a scanned file.
     */
    private void verifyDownload(RomEntry e, File dest) throws Exception {
        long got = dest.length();
        if (e.size > 0 && got != e.size) {
            dest.delete();
            throw new Exception("大小不符（" + got + " ≠ " + e.size + " 字节），已删除");
        }
        String innerCrc = "";
        java.util.zip.ZipFile zf = null;
        try {
            zf = new java.util.zip.ZipFile(dest);
            java.util.zip.ZipEntry best = null;
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry ze = en.nextElement();
                if (ze.isDirectory()) continue;
                String n = ze.getName().toLowerCase();
                if (n.endsWith(".nes") || n.endsWith(".unf") || n.endsWith(".sfc")
                        || n.endsWith(".smc") || n.endsWith(".md") || n.endsWith(".gen")
                        || n.endsWith(".bin")) { best = ze; break; }
                if (best == null) best = ze;
            }
            if (best == null) throw new Exception("压缩包是空的");
            java.util.zip.CRC32 crc = new java.util.zip.CRC32();
            InputStream zin = zf.getInputStream(best);
            byte[] b = new byte[16384];
            int n;
            long innerLen = 0;
            while ((n = zin.read(b)) > 0) { crc.update(b, 0, n); innerLen += n; }
            zin.close();
            innerCrc = String.format("%08x", crc.getValue()) + " (" + best.getName() + ", " + innerLen + "B)";
        } finally {
            if (zf != null) try { zf.close(); } catch (Exception ignored) {}
        }
        android.util.Log.i("gamebox", "download " + e.name + ": " + got + "B ok, inner crc " + innerCrc);
    }

    @Override
    public File cover(Platform platform, String romBase) { return null; } // 这里没有封面

    @Override
    public long probe() throws Exception {
        long t0 = System.currentTimeMillis();
        HttpURLConnection conn = Net.open("https://archive.org/metadata/" + ARCADE_ITEM + "?output=json");
        conn.setReadTimeout(8000);
        InputStream in = conn.getInputStream();
        while (in.read(new byte[4096]) > 0) break;
        in.close(); conn.disconnect();
        return System.currentTimeMillis() - t0;
    }

    static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    }
}
