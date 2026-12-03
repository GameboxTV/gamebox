package org.local.gamebox.provider;

import android.util.Log;

import org.local.gamebox.Fail;
import org.local.gamebox.Net;
import org.local.gamebox.Platform;
import org.local.gamebox.feed.Feed;
import org.local.gamebox.feed.FeedGame;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * ROM 来源：当前内容源（feed）。
 *
 * <p>这个类是 feed（「网上有什么，怎么下」）和界面（「列、搜、下」）之间唯一的桥。 它不懂 archive.org 的 item 布局 —— URL 是 feed 里写好的完整地址；
 * 也不懂平台表 —— 平台 id 来自条目，能不能跑由 Platform / Cores 决定。
 *
 * <p>下载按三种校验走（docs/adr/0003）： 容器 crc32 ← Net.getFile 边下边算，不符就换下一个 url 容器字节数 ← 同上 包内 ROM crc ←
 * 下完开包比对，不符只记日志（容器可能只是另一份好 dump）
 */
public class FeedRomSource implements RomSource {
    private static final String TAG = "gamebox";

    public String id() {
        return "gamebox-feed";
    }

    /** 下载页底部那行：说清现在是哪个源（官方默认还是自定义订阅）。 */
    public String label(android.content.Context c) {
        return c.getString(
                org.local.gamebox.R.string.feed_source_label,
                org.local.gamebox.feed.Source.label());
    }

    @Override
    public List<RomEntry> catalog(Platform platform) throws Exception {
        Feed feed = check(platform);
        List<RomEntry> out = new ArrayList<>();
        for (FeedGame g : feed.games()) out.add(toEntry(g));
        return out;
    }

    @Override
    public List<RomEntry> search(Platform platform, String query, int limit) {
        List<RomEntry> out = new ArrayList<>();
        try {
            for (FeedGame g : check(platform).search(query, limit)) out.add(toEntry(g));
        } catch (Exception e) {
            Log.w(TAG, "search failed: " + e);
        }
        return out;
    }

    @Override
    public void download(RomEntry e, File dest, Progress cb) throws Exception {
        if (e.urls == null || e.urls.length == 0)
            throw new Fail(Fail.Kind.BAD_FEED, "no url for this entry");
        final Progress p = cb;
        Net.Progress adapter =
                p == null
                        ? null
                        : new Net.Progress() {
                            @Override
                            public void onProgress(long got, long total) {
                                p.onProgress(got, total);
                            }
                        };
        Exception last = null;
        for (String url : e.urls) {
            try {
                File got = Net.getFile(url, dest, e.size, e.crc32, 60000, adapter);
                if (got == null) { // 404：这个镜像没有，换下一个
                    last = new Fail(Fail.Kind.NOT_FOUND, "404 " + e.file);
                    continue;
                }
                checkContainer(e, got);
                return;
            } catch (Exception ex) {
                last = ex; // 传输失败 / crc 不符：换下一个镜像
            }
        }
        throw last != null ? last : new Fail(Fail.Kind.NETWORK, "download failed: " + e.file);
    }

    @Override
    public long probe() throws Exception {
        String origin = Feed.manifest().romOrigin;
        if (origin == null) throw new Fail(Fail.Kind.BAD_FEED, "no usable url in catalog");
        long t0 = System.currentTimeMillis();
        try {
            int code = Net.status(origin + "/", 8000);
            if (code >= 400) throw new Exception("HTTP " + code);
        } catch (Exception e) {
            Log.w(TAG, "rom source probe failed " + origin + " -> " + e);
            throw e;
        }
        return System.currentTimeMillis() - t0;
    }

    /** 目录读不出来时把它当异常摆到界面上（下载页会显示这句话）。 */
    private static Feed check(Platform platform) throws Exception {
        Feed feed = Feed.of(platform);
        if (feed.error() != null) throw new Exception(feed.error());
        return feed;
    }

    private static RomEntry toEntry(FeedGame g) {
        RomEntry e = new RomEntry();
        e.name = g.name;
        e.file = g.fileName();
        e.platform = g.platform;
        e.size = g.size;
        e.crc32 = g.crc32;
        e.urls = g.urls;
        return e;
    }

    // ---------------------------------------------------------------- 下完验一下

    /** 下来的确实是能打开的包，而且里面的 ROM 和目录说的一致。 字节数与容器 crc 在上一步已经比过，这里只花一次开包的代价。 */
    private static void checkContainer(RomEntry e, File dest) {
        boolean looksZip = dest.getName().toLowerCase().endsWith(".zip");
        ZipFile zf;
        try {
            zf = new ZipFile(dest);
        } catch (Exception ex) {
            // 裸 ROM（不是 zip）是合法的容器：字节数/crc 已经校验过，够了
            if (looksZip)
                Log.w(TAG, "downloaded but cannot open: " + dest.getName() + " (" + ex + ")");
            return;
        }
        try {
            ZipEntry inner = null;
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                if (!ze.isDirectory()) {
                    inner = ze;
                    break;
                }
            }
            if (inner == null) {
                Log.w(TAG, "downloaded but archive is empty: " + dest.getName());
                return;
            }
            String have = crc32Of(zf, inner);
            FeedGame g = Feed.of(e.platform).find(e.name);
            if (g != null && g.romCrc32 != null && have != null) {
                if (have.equalsIgnoreCase(g.romCrc32)) {
                    Log.i(TAG, "download ok: " + e.name + " (inner rom crc " + have + " matches)");
                } else {
                    Log.w(
                            TAG,
                            "inner rom crc mismatch: "
                                    + e.name
                                    + " got "
                                    + have
                                    + ", feed says "
                                    + g.romCrc32
                                    + " (different dump, still usable)");
                }
            } else {
                Log.i(
                        TAG,
                        "download ok: "
                                + e.name
                                + "（"
                                + dest.length()
                                + "B, contains "
                                + inner.getName()
                                + "）");
            }
        } catch (Exception ex) {
            Log.w(TAG, "verify " + dest.getName() + " failed: " + ex);
        } finally {
            try {
                zf.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static String crc32Of(ZipFile zf, ZipEntry ze) {
        InputStream in = null;
        try {
            in = zf.getInputStream(ze);
            CRC32 crc = new CRC32();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) crc.update(buf, 0, n);
            return String.format("%08x", crc.getValue());
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null)
                try {
                    in.close();
                } catch (Exception ignored) {
                }
        }
    }
}
