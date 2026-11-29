package org.local.gamebox.scrape;

import org.local.gamebox.provider.ProviderRegistry;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Local library: scan <sdcard>/Games/<platform>/, attach persisted metadata. */
public class Library {
    private static final String[] ROM_EXTS = {".zip", ".nes", ".fds", ".sfc", ".smc", ".md", ".gen", ".bin"};

    /** BIOS zips: required by drivers but never playable on their own. */
    private static final String[] ARCADE_BIOS = {
            "neogeo", "pgm", "nmk004", "skns", "decocass", "cdimono1", "cdimono2", "cdibios",
    };

    private static boolean isArcadeBios(String romBase) {
        for (String b : ARCADE_BIOS) if (b.equalsIgnoreCase(romBase)) return true;
        return false;
    }

    public static List<GameEntry> scan(String platform) {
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
            String lower = f.getName().toLowerCase();
            boolean ok = false;
            for (String ext : ROM_EXTS) if (lower.endsWith(ext)) { ok = true; break; }
            if (!ok) continue;
            GameEntry g = new GameEntry();
            g.file = f;
            g.platform = platform;
            g.size = f.length();
            // arcade roms are MAME/FBA driver zips: the zip basename IS the rom
            // key (driver name); console roms key on the inner file name.
            boolean arcade = "ARCADE".equals(platform);
            g.romBase = (!arcade && lower.endsWith(".zip")) ? innerName(f) : GameEntry.stripExt(f.getName());
            if (g.romBase == null) g.romBase = GameEntry.stripExt(f.getName());
            if (arcade && isArcadeBios(g.romBase)) continue;
            GameDb.hydrate(g);
            if (arcade && (g.customName == null || g.customName.length() == 0)) {
                // arcade zips are named by driver ("mslug"); show the Chinese title
                // when the bundled table has one, without touching user renames
                g.title = org.local.gamebox.provider.ArcadeCatalog.chineseName(g.romBase);
            }
            out.add(g);
        }
        return out;
    }

    /** Scan every platform (for local search / settings stats). */
    public static List<GameEntry> scanAll() {
        List<GameEntry> out = new ArrayList<>();
        for (String p : new String[]{"FC", "SFC", "MD", "ARCADE"}) out.addAll(scan(p));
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
