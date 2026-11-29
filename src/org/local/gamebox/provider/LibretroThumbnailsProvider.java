package org.local.gamebox.provider;

import org.local.gamebox.Net;
import org.local.gamebox.Platform;
import org.local.gamebox.scrape.Files;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.util.List;

/**
 * Cover provider: libretro-thumbnails via jsdelivr mirror (fastly first).
 * Fallback chain is internal; pages never see URLs.
 */
public class LibretroThumbnailsProvider implements ContentProvider {
    public void attach(android.content.Context ctx) { /* no bundled assets */ }

    public String id() { return "libretro-thumbnails"; }
    public String label() { return "封面源 · libretro-thumbnails（jsdelivr 镜像）"; }

    static String repoFor(Platform platform) {
        if (platform == Platform.SFC) return "Nintendo_-_Super_Nintendo_Entertainment_System";
        if (platform == Platform.MD)  return "Sega_-_Mega_Drive_-_Genesis";
        if (platform == Platform.FC)  return "Nintendo_-_Nintendo_Entertainment_System";
        return null;
    }

    public static File cacheFile(Platform platform, String romBase) {
        File dir = new File(Files.dataRoot(), "covers/" + platform.id);
        dir.mkdirs();
        return new File(dir, romBase + ".png");
    }

    @Override
    public File cover(Platform platform, String romBase) throws Exception {
        // ARCADE rom 用驱动名（"mslug"）做 key，而 libretro 的 FBNeo 封面用完整标题
        // （"Metal Slug - Super Vehicle-001"）。本地没有标题表（drvrom.xml 只有板卡分类），
        // 等 ADB 元数据到位再说。
        if (platform.arcade) return null;
        File f = cacheFile(platform, romBase);
        if (f.exists() && f.length() > 100) return f;
        String enc = URLEncoder.encode(romBase, "UTF-8").replace("+", "%20") + ".png";
        String repo = repoFor(platform);
        if (repo == null) return null;
        // jsDelivr only: the raw.githubusercontent mirror fails on API 19 with
        // SSLHandshakeException (verified in logcat), so trying it just wasted a
        // round trip on every miss.
        String[] mirrors = {
            "https://fastly.jsdelivr.net/gh/libretro-thumbnails/" + repo + "@master/Named_Boxarts/" + enc,
        };
        Exception lastErr = null;
        boolean saw404 = false;
        for (String url : mirrors) {
            try {
                File got = tryFetch(url, f);
                if (got != null) return got;
                saw404 = true;
            } catch (Exception e) {
                lastErr = e;
                android.util.Log.w("gamebox", "cover fetch " + url + " -> " + e);
            }
        }
        // Only treat as confirmed missing if no mirror had a transient error
        if (lastErr != null && !saw404) throw lastErr;
        if (lastErr != null) throw lastErr;
        return null;
    }

    /** Returns file on 200, null on confirmed 404, throws on network/server errors. */
    private File tryFetch(String url, File f) throws IOException {
        HttpURLConnection conn = Net.open(url);
        try {
            conn.setReadTimeout(15000);
            int code = conn.getResponseCode();
            if (code == 404) return null;
            if (code != 200) throw new IOException("HTTP " + code);
            InputStream in = conn.getInputStream();
            File tmp = new File(f.getPath() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.close();
            in.close();
            if (!tmp.renameTo(f)) throw new IOException("rename failed");
            return f;
        } finally {
            conn.disconnect();
        }
    }

    @Override public List<RomEntry> catalog(Platform p) { return java.util.Collections.emptyList(); }
    @Override public List<RomEntry> search(Platform p, String q, int l) { return java.util.Collections.emptyList(); }
    @Override public void download(RomEntry e, File d, Progress cb) {}

    @Override
    public long probe() throws Exception {
        long t0 = System.currentTimeMillis();
        HttpURLConnection conn = Net.open("https://fastly.jsdelivr.net/gh/libretro-thumbnails/Nintendo_-_Nintendo_Entertainment_System@master/Named_Boxarts/Snow%20Bros.%20(Japan).png");
        conn.setReadTimeout(8000);
        int code = conn.getResponseCode();
        conn.disconnect();
        if (code == 404) throw new Exception("404");
        if (code != 200) throw new Exception("HTTP " + code);
        return System.currentTimeMillis() - t0;
    }
}
