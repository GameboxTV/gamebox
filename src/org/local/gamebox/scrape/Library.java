package org.local.gamebox.scrape;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import org.local.gamebox.DetailActivity;
import org.local.gamebox.EmuActivity;
import org.local.gamebox.FlashRuntime;
import org.local.gamebox.Platform;
import org.local.gamebox.feed.Feed;
import org.local.gamebox.provider.ProviderRegistry;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 本地游戏：读、改名、删、刷封面、启动，全在这里。
 *
 * <p>这个模块是「本地游戏」这件事的唯一入口。以前不是： 改名要「改字段 + GameDb.store」两步，这一步在 6 个地方各写一遍；
 * 刷新封面有两份不同实现，第三份又是另一种；删除和启动各写 4 遍； 详情页为了找一个游戏，把整个平台的目录重扫一遍。
 *
 * <p>凡是「改了就得存盘」的动作，存盘在这个模块内部完成，调用方不用知道 GameDb 的存在。
 */
public class Library {
    /** 启动模拟器 / 打开详情页要带的 extra。只在这里定义，两边都引用。 */
    public static final String EXTRA_PLATFORM = "emu";

    public static final String EXTRA_ROM = "rom";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /**
     * 封面取图只有一个线程。
     *
     * <p>不只是省线程：下载页以前给每一行各起一个线程去要封面，这台盒子的系统 OpenSSL 在并发握手时会 double free（见 Net 的类注释），一屏 8 行就能把进程带走。
     * 一张封面才几十 KB，串行完全够。
     */
    private static final java.util.concurrent.ExecutorService COVERS =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    // ---------------------------------------------------------------- 读

    public static List<GameEntry> scan(Platform platform) {
        List<GameEntry> out = new ArrayList<>();
        File[] files = Files.gamesDir(platform).listFiles();
        if (files == null) return out;
        Arrays.sort(
                files,
                new Comparator<File>() {
                    @Override
                    public int compare(File a, File b) {
                        return a.getName().compareToIgnoreCase(b.getName());
                    }
                });
        for (File f : files) {
            if (!f.isFile()) continue;
            if (!platform.acceptsRom(f.getName())) continue;
            String romBase = romBaseOf(platform, f);
            if (platform.isBios(romBase)) continue;
            GameEntry g = new GameEntry();
            g.file = f;
            g.platform = platform;
            g.size = f.length();
            g.romBase = romBase;
            GameDb.hydrate(g);
            // 目录给的显示名（中文名，没有就是规范名本身）。romBase 仍然是身份，
            // 封面、去重、删除都认它；改名是用户的（customName 优先）。
            g.title = Feed.displayName(platform, romBase);
            // 外部运行时平台：键位/玩家都来自 feed 的 controls，库这边只存玩家改过的 diff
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

    /** 按 rom 路径找一条；找不到返回 null。 */
    public static GameEntry find(Platform platform, String romPath) {
        if (platform == null || romPath == null) return null;
        for (GameEntry e : scan(platform)) {
            if (e.file.getAbsolutePath().equals(romPath)) return e;
        }
        return null;
    }

    /** 一个 ROM 的身份：街机 zip 用文件名（驱动名），主机 zip 用包里的 ROM 名。 扫描、删除、封面缓存都认这一个 key。 */
    static String romBaseOf(Platform platform, File f) {
        String lower = f.getName().toLowerCase();
        if (!platform.arcade && lower.endsWith(".zip")) {
            String inner = innerName(f);
            if (inner != null) return inner;
        }
        return GameEntry.stripExt(f.getName());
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
            try {
                if (zf != null) zf.close();
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- 写

    /** 改显示名。存盘在里面，调用方不用再管。 */
    public static void rename(GameEntry g, String name) {
        g.customName = name == null ? "" : name.trim();
        GameDb.store(g);
    }

    public static boolean delete(GameEntry g) {
        return delete(g.platform, g.file.getName());
    }

    /** 删一个 ROM 文件，顺手把它的元数据和封面缓存也清掉。 */
    public static boolean delete(Platform platform, String fileName) {
        File f = fileFor(platform, fileName);
        String romBase = romBaseOf(platform, f); // 删之前取，主机 zip 要开包
        boolean gone = f.delete();
        if (gone) {
            GameDb.remove(platform, romBase);
            File cover = ProviderRegistry.cover().cached(platform, romBase);
            if (cover.exists()) cover.delete();
        }
        return gone;
    }

    /** 这个平台的 ROM 目录。 */
    public static File romDir(Platform platform) {
        return Files.gamesDir(platform);
    }

    /** 保证某个 romBase 的封面在本地（没有就去上游要一次）。 下载页给还没下载的条目配缩略图时用 —— 它要的是「本地有没有这张图」， 不是「封面源长什么样」。 */
    public static void ensureCover(Platform platform, String romBase) throws Exception {
        ProviderRegistry.cover().get(platform, romBase);
    }

    /** 后台要一张封面，拿到（或失败）后回 UI 线程。界面不用自己起线程。 */
    public static void ensureCoverAsync(
            final Platform platform, final String romBase, final Runnable onDone) {
        COVERS.execute(
                new Runnable() {
                    @Override
                    public void run() {
                        try {
                            ensureCover(platform, romBase);
                        } catch (Exception ignored) {
                            // 瞬时失败：下次再试
                        }
                        if (onDone != null) MAIN.post(onDone);
                    }
                });
    }

    /** 这个平台上某个文件名对应的本地文件（不创建）。 */
    public static File fileFor(Platform platform, String fileName) {
        return new File(Files.gamesDir(platform), fileName);
    }

    public static boolean exists(Platform platform, String fileName) {
        return fileFor(platform, fileName).exists();
    }

    /** 记一笔「玩过」。写盘在后台线程：调用方紧接着就要起模拟器， 不该为了写一个 JSON 卡在 UI 线程上。 */
    public static void markPlayed(final GameEntry g) {
        g.lastPlayed = System.currentTimeMillis();
        new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                GameDb.store(g);
                            }
                        })
                .start();
    }

    // ---------------------------------------------------------------- 封面

    /** 封面缓存在哪个文件（显示用）。缓存布局本身仍然归 CoverSource。 */
    public static File coverFile(Platform platform, String romBase) {
        return ProviderRegistry.cover().cached(platform, romBase);
    }

    public static File coverFile(GameEntry g) {
        return coverFile(g.platform, g.romBase);
    }

    /**
     * 丢掉缓存重新刮一张，然后落盘，最后回 UI 线程。
     *
     * <p>三种结局分得清： ok → 拿到了 missing → 上游明确说没有（以后不再自动重试） 其它 → 这次网络不行，状态不动（下次还会试）
     */
    public static void refreshCover(final GameEntry g, final Runnable onDone) {
        COVERS.execute(
                new Runnable() {
                    @Override
                    public void run() {
                        try {
                            File f = ProviderRegistry.cover().refresh(g.platform, g.romBase);
                            g.coverState = f != null ? "ok" : "missing";
                            GameDb.store(g);
                        } catch (Exception ignored) {
                            // 瞬时失败：状态留着，下次再试
                        }
                        if (onDone != null) MAIN.post(onDone);
                    }
                });
    }

    /** 后台给缺封面的游戏补图，每刮到一张就通知一次。 落盘只在最后做一遍 —— 以前每刮一张就把整个平台的 JSON 重写一次。 */
    public static void scrapeAsync(final List<GameEntry> games, final Runnable onEach) {
        new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                Set<Platform> touched = new HashSet<>();
                                for (GameEntry g : games) {
                                    if ("ok".equals(g.coverState) || "missing".equals(g.coverState))
                                        continue;
                                    try {
                                        File f =
                                                ProviderRegistry.cover().get(g.platform, g.romBase);
                                        g.coverState = f != null ? "ok" : "missing";
                                        GameDb.put(g.platform, g.romBase, g);
                                        touched.add(g.platform);
                                        if (onEach != null) MAIN.post(onEach);
                                    } catch (Exception ignored) {
                                        // 瞬时网络错误：留着 none（重试），别钉成 missing
                                    }
                                }
                                for (Platform p : touched) GameDb.save(p);
                            }
                        })
                .start();
    }

    /** 把这条游戏的内存改动落盘（键位绑定等）。存盘只走这里，见类注释。 */
    public static void save(GameEntry g) {
        GameDb.store(g);
    }

    // ---------------------------------------------------------------- 维护

    /** 清空主机平台的元数据（含重命名）。街机不清：它没有封面可刮，清了纯亏。 */
    public static int resetConsolesMetadata() {
        int n = 0;
        for (Platform p : Platform.consoles()) {
            n += GameDb.count(p);
            GameDb.reset(p);
        }
        return n;
    }

    // ---------------------------------------------------------------- 启动

    /** 进游戏（顺手记 lastPlayed）。 */
    public static void play(Activity from, GameEntry g) {
        markPlayed(g);
        if (FlashRuntime.handles(g.platform)) {
            FlashRuntime.play(from, g); // 组件够了就玩，不够先装（不建内核）
            return;
        }
        from.startActivity(emulatorIntent(from, g));
    }

    /** 打开详情页。 */
    public static void openDetail(Activity from, GameEntry g) {
        from.startActivity(detailIntent(from, g));
    }

    public static Intent emulatorIntent(Context c, GameEntry g) {
        return withGame(new Intent(c, EmuActivity.class), g);
    }

    public static Intent detailIntent(Context c, GameEntry g) {
        return withGame(new Intent(c, DetailActivity.class), g);
    }

    private static Intent withGame(Intent i, GameEntry g) {
        i.putExtra(EXTRA_PLATFORM, g.platform.id);
        i.putExtra(EXTRA_ROM, g.file.getAbsolutePath());
        return i;
    }
}
