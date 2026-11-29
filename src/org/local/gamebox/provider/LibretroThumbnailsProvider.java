package org.local.gamebox.provider;

import org.local.gamebox.Net;
import org.local.gamebox.Platform;
import org.local.gamebox.scrape.Files;

import java.io.File;
import java.net.URLEncoder;

/**
 * 封面源：libretro-thumbnails，走 jsdelivr 镜像（fastly 优先，raw.githubusercontent 兜底）。
 * 兜底链在内部，界面看不到 URL。
 */
public class LibretroThumbnailsProvider implements CoverSource {
    private static final String FASTLY =
            "https://fastly.jsdelivr.net/gh/libretro-thumbnails/%s@master/Named_Boxarts/%s";
    private static final String RAW =
            "https://raw.githubusercontent.com/libretro-thumbnails/%s/master/Named_Boxarts/%s";

    public String id() { return "libretro-thumbnails"; }
    public String label() { return "封面源 · libretro-thumbnails（jsdelivr 镜像）"; }

    /** libretro 里这个平台对应的仓库名。认不出来返回 null。 */
    private static String repoFor(Platform platform) {
        if (platform == Platform.SFC) return "Nintendo_-_Super_Nintendo_Entertainment_System";
        if (platform == Platform.MD)  return "Sega_-_Mega_Drive_-_Genesis";
        if (platform == Platform.FC)  return "Nintendo_-_Nintendo_Entertainment_System";
        return null;
    }

    @Override
    public File cached(Platform platform, String romBase) {
        File dir = new File(Files.dataRoot(), "covers/" + platform.id);
        dir.mkdirs();
        return new File(dir, romBase + ".png");
    }

    @Override
    public File get(Platform platform, String romBase) throws Exception {
        // 街机 rom 用驱动名（"mslug"）做 key，而 libretro 的 FBNeo 封面用完整标题
        // （"Metal Slug - Super Vehicle-001"）。本地没有标题表（drvrom.xml 只有板卡分类）。
        if (platform.arcade) return null;
        File f = cached(platform, romBase);
        if (f.exists() && f.length() > 100) return f;
        return fetch(platform, romBase, f);
    }

    @Override
    public File refresh(Platform platform, String romBase) throws Exception {
        File f = cached(platform, romBase);
        if (f.exists()) f.delete();
        return get(platform, romBase);
    }

    /**
     * 两个镜像都试。
     * 只要中间出现过真正的网络错误就抛（当作「这次不行」，下次还会重试）；
     * 只有两个镜像都明确 404 才算「上游确认没有」。
     */
    private static File fetch(Platform platform, String romBase, File f) throws Exception {
        String repo = repoFor(platform);
        if (repo == null) return null;
        String name = URLEncoder.encode(romBase, "UTF-8").replace("+", "%20") + ".png";
        String[] urls = {
                String.format(FASTLY, repo, name),
                String.format(RAW, repo, name),
        };
        Exception lastErr = null;
        for (String url : urls) {
            try {
                File got = Net.getFile(url, f, 0, 15000, null);
                if (got != null) return got;
            } catch (Exception e) {
                lastErr = e;
                android.util.Log.w("gamebox", "cover " + url + " -> " + e);
            }
        }
        if (lastErr != null) throw lastErr;
        return null;   // 两个镜像都 404
    }

    @Override
    public long probe() throws Exception {
        long t0 = System.currentTimeMillis();
        int code = Net.status("https://fastly.jsdelivr.net/gh/libretro-thumbnails/"
                + "Nintendo_-_Nintendo_Entertainment_System@master/Named_Boxarts/"
                + "Snow%20Bros.%20(Japan).png", 8000);
        if (code != 200) throw new Exception("HTTP " + code);
        return System.currentTimeMillis() - t0;
    }
}
