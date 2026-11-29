package org.local.gamebox.scrape;

import org.local.gamebox.Platform;
import org.local.gamebox.provider.ProviderRegistry;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** 本地库：扫 &lt;sdcard&gt;/Games/&lt;平台&gt;/，挂上持久化的元数据。 */
public class Library {

    public static List<GameEntry> scan(Platform platform) {
        List<GameEntry> out = new ArrayList<>();
        File[] files = Files.gamesDir(platform).listFiles();
        if (files == null) return out;
        Arrays.sort(files, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        for (File f : files) {
            if (!f.isFile()) continue;
            if (!platform.acceptsRom(f.getName())) continue;
            String lower = f.getName().toLowerCase();
            GameEntry g = new GameEntry();
            g.file = f;
            g.platform = platform;
            g.size = f.length();
            // 街机 rom 是 MAME/FBA 驱动的 zip：zip 名就是 rom key（驱动名）；
            // 主机 rom 的 key 是压缩包里的文件名。
            boolean arcade = platform.arcade;
            g.romBase = (!arcade && lower.endsWith(".zip")) ? innerName(f) : GameEntry.stripExt(f.getName());
            if (g.romBase == null) g.romBase = GameEntry.stripExt(f.getName());
            if (platform.isBios(g.romBase)) continue;
            GameDb.hydrate(g);
            if (arcade && (g.customName == null || g.customName.length() == 0)) {
                // 街机 zip 用驱动名命名（mslug），有中文表就用中文名，不动用户自己的重命名
                g.title = org.local.gamebox.provider.ArcadeCatalog.chineseName(g.romBase);
            }
            out.add(g);
        }
        return out;
    }

    /** 扫所有平台（本地搜索 / 设置页统计用）。 */
    public static List<GameEntry> scanAll() {
        List<GameEntry> out = new ArrayList<>();
        for (Platform p : Platform.all()) out.addAll(scan(p));
        return out;
    }

    static String innerName(File zip) {
        ZipFile zf = null;
        try {
            zf = new ZipFile(zip);
            Enumeration<? extends ZipEntry> e = zf.entries();
            while (e.hasMoreElements()) {
                ZipEntry en = e.nextElement();
                if (!en.isDirectory()) return GameEntry.stripExt(new File(en.getName()).getName());
            }
        } catch (Exception ignored) {
        } finally {
            try { if (zf != null) zf.close(); } catch (Exception ignored) {}
        }
        return null;
    }

    /**
     * Background scrape: fetch covers for entries lacking them, persist state.
     * Transient network failures leave coverState as "none" so later launches retry;
     * only a confirmed 404 (cover() returning null) is persisted as "missing".
     */
    public static void scrapeAsync(final List<GameEntry> games, final Runnable onEach) {
        new Thread(new Runnable() {
            @Override public void run() {
                for (GameEntry g : games) {
                    if ("ok".equals(g.coverState) || "missing".equals(g.coverState)) continue;
                    try {
                        File f = ProviderRegistry.cover().cover(g.platform, g.romBase);
                        g.coverState = f != null ? "ok" : "missing";
                        GameDb.store(g);
                        if (onEach != null) onEach.run();
                    } catch (Exception ignored) {
                        // transient network error: keep "none" to retry later
                    }
                }
            }
        }).start();
    }

    public static void scrapeOne(final GameEntry g) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    File f = ProviderRegistry.cover().cover(g.platform, g.romBase);
                    g.coverState = f != null ? "ok" : "missing";
                    GameDb.store(g);
                } catch (Exception ignored) {}
            }
        }).start();
    }

    public static void markPlayed(GameEntry g) {
        g.lastPlayed = System.currentTimeMillis();
        GameDb.store(g);
    }
}
