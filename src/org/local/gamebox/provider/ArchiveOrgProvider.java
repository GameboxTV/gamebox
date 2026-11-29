package org.local.gamebox.provider;

import org.local.gamebox.Net;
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
    private static final String ITEM = "ef_no-intro_2024_backup";
    // FBNeo 1G1R non-merged set: flat item, one zip per driver, direct links.
    // Note: BIOS zips are NOT in this set — BIOS ships in app assets instead.
    private static final String ARCADE_ITEM = "fbneo-1g1r-non-merged-rom-set_202605";
    private static final String[][] CATALOGS = {
        {"FC",  "Nintendo - Nintendo Entertainment System (Headered) (No-Intro 20240423-180230).zip"},
        {"SFC", "Nintendo - Super Nintendo Entertainment System.zip"},
        {"MD",  "Sega - Mega Drive – Genesis (No-Intro 20240421-213646).zip"},
    };

    private android.content.Context appCtx;

    public String id() { return "archive.org"; }
    public String label() { return "ROM 下载源 · archive.org"; }

    @Override
    public void attach(android.content.Context ctx) {
        appCtx = ctx;
        ArcadeCatalog.loadOnce(ctx);
    }

    static boolean isArcade(String platform) { return "ARCADE".equals(platform); }

    static String archiveFor(String platform) {
        for (String[] c : CATALOGS) if (c[0].equals(platform)) return c[1];
        return CATALOGS[0][1];
    }

    private static File cacheFile(String platform) {
        return new File(Files.dataRoot(), "catalog-" + platform + ".txt");
    }

    @Override
    public List<RomEntry> catalog(String platform, boolean force) throws Exception {
        List<RomEntry> out = new ArrayList<>();
        if (isArcade(platform)) {
            // arcade: driver list ships in the APK (drvrom.xml), CN names too
            for (String d : ArcadeCatalog.drivers()) {
                RomEntry e = new RomEntry();
                e.name = d + ".zip";
                e.platform = platform;
                out.add(e);
            }
            return out;
        }
        // consoles: shipped index generated from the bundle's member listing, so
        // finding a game never needs a network round trip or an HTML crawl
        if (appCtx == null) throw new Exception("未初始化");
        for (RomIndex.Entry ie : RomIndex.entries(appCtx, platform)) {
            out.add(toRomEntry(ie));
        }
        return out;
    }

    @Override
    public List<RomEntry> search(String platform, String query, int limit) {
        List<RomEntry> out = new ArrayList<>();
        if (appCtx == null || query == null || query.trim().length() == 0) return out;
        if (isArcade(platform)) {
            String q = RomIndex.fold(query);
            for (String d : ArcadeCatalog.drivers()) {
                String cn = ArcadeCatalog.chineseName(d);
                if (RomIndex.fold(d).contains(q) || (cn != null && RomIndex.fold(cn).contains(q))) {
                    RomEntry e = new RomEntry();
                    e.name = d + ".zip";
                    e.platform = platform;
                    out.add(e);
                    if (out.size() >= limit) break;
                }
            }
            return out;
        }
        // Search runs on the canonical names (No-Intro/TOSEC style), the same
        // identity the rest of the ecosystem uses. No translated-title layer.
        for (RomIndex.Entry ie : RomIndex.search(appCtx, platform, query, limit)) {
            out.add(toRomEntry(ie));
        }
        return out;
    }

    private static RomEntry toRomEntry(RomIndex.Entry ie) {
        RomEntry e = new RomEntry();
        e.name = ie.name + ".zip";
        e.platform = ie.platform;
        e.size = ie.size;
        return e;
    }

    @Override
    public void download(RomEntry e, File dest, Progress cb) throws Exception {
        String url = isArcade(e.platform)
                ? "https://archive.org/download/" + ARCADE_ITEM + "/" + enc(e.name)
                : "https://archive.org/download/" + ITEM + "/"
                        + enc(archiveFor(e.platform)) + "/" + enc(e.name);
        HttpURLConnection conn = Net.open(url);
        conn.setInstanceFollowRedirects(true);
        if (conn.getResponseCode() != 200) throw new Exception("HTTP " + conn.getResponseCode());
        long total = conn.getContentLength();
        InputStream in = conn.getInputStream();
        File tmp = new File(dest.getPath() + ".part");
        FileOutputStream fos = new FileOutputStream(tmp);
        byte[] buf = new byte[16384];
        long got = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            fos.write(buf, 0, n);
            got += n;
            if (cb != null) cb.onProgress(got, total);
        }
        fos.close(); in.close(); conn.disconnect();
        if (!tmp.renameTo(dest)) throw new Exception("重命名失败");
        verifyDownload(e, dest);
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
    public File cover(String platform, String romBase) { return null; } // no covers here

    @Override
    public long probe() throws Exception {
        long t0 = System.currentTimeMillis();
        HttpURLConnection conn = Net.open("https://archive.org/metadata/" + ITEM + "?output=json");
        conn.setReadTimeout(8000);
        InputStream in = conn.getInputStream();
        while (in.read(new byte[4096]) > 0) break;
        in.close(); conn.disconnect();
        return System.currentTimeMillis() - t0;
    }

    static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    }

    static String httpGet(String url) throws Exception {
        HttpURLConnection conn = Net.open(url);
        InputStream in = conn.getInputStream();
        StringBuilder sb = new StringBuilder();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) sb.append(new String(buf, 0, n, "UTF-8"));
        in.close(); conn.disconnect();
        return sb.toString();
    }
}
