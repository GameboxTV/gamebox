package org.local.gamebox.provider;

import org.local.gamebox.Net;
import org.local.gamebox.Platform;
import org.local.gamebox.feed.Feed;
import org.local.gamebox.feed.FeedGame;
import org.local.gamebox.scrape.Files;

import java.io.File;

/**
 * 封面源：feed 里给了地址，这里只负责下和缓存。
 *
 * <p>以前这个类叫 LibretroThumbnailsProvider，里面有三样它不该知道的东西： 平台 → libretro 仓库名（4 行硬编码）、两个镜像的 URL 模板、以及「用
 * romBase 拼文件名」 的规则 —— 而街机拼不出来（驱动名 ≠ 封面文件名），于是街机一张封面都没有。
 *
 * <p>现在这些全在生成期算好（docs/feed.md §4 `cover`），运行时不猜： 有 cover → 照地址下 没有 → 这是「上游确认没有」，直接返回 null，不重试、不浪费请求
 */
public class FeedCoverSource implements CoverSource {
    public String id() {
        return "gamebox-feed";
    }

    public String label(android.content.Context c) {
        return c.getString(org.local.gamebox.R.string.cover_source_label);
    }

    @Override
    public File cached(Platform platform, String romBase) {
        return new File(coversDir(platform), romBase + ".png");
    }

    @Override
    public File get(Platform platform, String romBase) throws Exception {
        File f = cached(platform, romBase);
        if (f.exists() && f.length() > 100) return f;
        return fetch(platform, romBase, f);
    }

    @Override
    public File refresh(Platform platform, String romBase) throws Exception {
        File keep = cached(platform, romBase);
        File fresh = new File(keep.getPath() + ".refresh");
        File got;
        try {
            got = fetch(platform, romBase, fresh);
        } catch (Exception e) {
            fresh.delete();
            throw e; // 旧封面留着：刷不出来不该把已有的一张弄没
        }
        if (got == null) { // feed 说没有这张图
            fresh.delete();
            if (keep.exists()) keep.delete();
            return null;
        }
        if (!fresh.renameTo(keep)) {
            fresh.delete();
            throw new java.io.IOException("rename failed");
        }
        return keep;
    }

    @Override
    public int count() {
        int n = 0;
        for (Platform p : Platform.all()) {
            File[] f = coversDir(p).listFiles();
            if (f != null) n += f.length;
        }
        return n;
    }

    @Override
    public void clearAll() {
        for (Platform p : Platform.all()) {
            File[] f = coversDir(p).listFiles();
            if (f != null) for (File x : f) x.delete();
        }
    }

    @Override
    public long probe() throws Exception {
        String origin = Feed.manifest().coverOrigin;
        if (origin == null) throw new Exception("no cover url in catalog");
        long t0 = System.currentTimeMillis();
        int code = Net.status(origin + "/", 8000);
        if (code >= 400) throw new Exception("HTTP " + code);
        return System.currentTimeMillis() - t0;
    }

    /** 下到 f。null = feed 里这条没有封面（不用再试）。 */
    private static File fetch(Platform platform, String romBase, File f) throws Exception {
        FeedGame g = Feed.of(platform).find(romBase);
        if (g == null || g.cover == null) return null;
        File got;
        try {
            got = Net.getFile(g.cover, f, 0, null, 15000, null);
        } catch (Exception e) {
            android.util.Log.w("gamebox", "cover " + romBase + " -> " + e);
            throw e; // 这次不行，下次再试
        }
        if (got == null) { // 404：生成期算的地址已经不在了
            android.util.Log.w("gamebox", "cover 404: " + g.cover);
            return null;
        }
        return got;
    }

    private static File coversDir(Platform platform) {
        File dir = new File(Files.dataRoot(), "covers/" + platform.id);
        dir.mkdirs();
        return dir;
    }
}
