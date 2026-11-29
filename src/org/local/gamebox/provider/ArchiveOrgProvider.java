package org.local.gamebox.provider;

import org.local.gamebox.Net;
import org.local.gamebox.Platform;

import java.io.File;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * archive.org 作为 ROM 来源。
 *
 * 目录来自随包的索引（主机）或随包的驱动表（街机），所以「找一个游戏」不需要
 * 联网、也不需要爬 HTML。只有下载那一步真的走网络。
 */
public class ArchiveOrgProvider implements RomSource {
    private static final String ITEM = "ef_no-intro_2024_backup";
    // FBNeo 1G1R non-merged 集：平铺、一个驱动一个 zip、直链。
    // 注意：这个集里没有 BIOS zip —— BIOS 随 APK 打包。
    private static final String ARCADE_ITEM = "fbneo-1g1r-non-merged-rom-set_202605";

    public String id() { return "archive.org"; }
    public String label() { return "ROM 下载源 · archive.org"; }

    /**
     * 每个主机平台在 archive.org 上对应哪个整包集合。
     * 认不出来的平台返回 null，由调用方报错 —— 以前这里默认回退到 FC，
     * 结果「没有这个平台的目录」会静悄地变成「给你 FC 的目录」。
     */
    private static String archiveSet(Platform p) {
        if (p == Platform.FC)  return "Nintendo - Nintendo Entertainment System (Headered) (No-Intro 20240423-180230).zip";
        if (p == Platform.SFC) return "Nintendo - Super Nintendo Entertainment System.zip";
        if (p == Platform.MD)  return "Sega - Mega Drive – Genesis (No-Intro 20240421-213646).zip";
        return null;
    }

    @Override
    public List<RomEntry> catalog(Platform platform) throws Exception {
        List<RomEntry> out = new ArrayList<>();
        if (platform.arcade) {
            // 街机：驱动表随 APK 打包（drvrom.xml），中文名也在里面
            for (String d : ArcadeCatalog.drivers()) {
                RomEntry e = new RomEntry();
                e.name = d + ".zip";
                e.platform = platform;
                out.add(e);
            }
            return out;
        }
        // 主机：打包含生成好的索引，找游戏不用碰网络
        for (RomIndex.Entry ie : RomIndex.entries(platform)) {
            out.add(toRomEntry(ie));
        }
        return out;
    }

    @Override
    public List<RomEntry> search(Platform platform, String query, int limit) {
        List<RomEntry> out = new ArrayList<>();
        if (query == null || query.trim().length() == 0) return out;
        if (platform.arcade) {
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
        // 搜索跑在规范名（No-Intro/TOSEC 那一套）上，跟生态里其它工具是同一个身份。
        for (RomIndex.Entry ie : RomIndex.search(platform, query, limit)) {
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
        String set = e.platform.arcade ? ARCADE_ITEM : archiveSet(e.platform);
        if (set == null) throw new Exception("没有 " + e.platform.id + " 的下载源");
        String url = e.platform.arcade
                ? "https://archive.org/download/" + ARCADE_ITEM + "/" + enc(e.name)
                : "https://archive.org/download/" + ITEM + "/" + enc(set) + "/" + enc(e.name);

        final Progress cb2 = cb;
        File got = Net.getFile(url, dest, e.size, 60000, cb2 == null ? null : new Net.Progress() {
            @Override public void onProgress(long g, long t) { cb2.onProgress(g, t); }
        });
        if (got == null) throw new Exception("上游没有这个文件：" + e.name);
        checkZip(got);
    }

    /**
     * 下来的确实是能打开的 zip，而且里面不是空的。
     * 字节数在上一步已经比过了；这里只花一次打开 zip 目录的代价。
     */
    private void checkZip(File dest) throws Exception {
        ZipFile zf = null;
        try {
            zf = new ZipFile(dest);
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                if (!ze.isDirectory()) {
                    android.util.Log.i("gamebox", "download ok: " + dest.getName()
                            + " (" + dest.length() + "B, 内含 " + ze.getName() + ")");
                    return;
                }
            }
            throw new Exception("压缩包是空的");
        } finally {
            if (zf != null) try { zf.close(); } catch (Exception ignored) {}
        }
    }

    @Override
    public long probe() throws Exception {
        long t0 = System.currentTimeMillis();
        int code = Net.status("https://archive.org/metadata/" + ITEM, 8000);
        if (code >= 400) throw new Exception("HTTP " + code);
        return System.currentTimeMillis() - t0;
    }

    static String enc(String s) throws Exception {
        return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    }
}
