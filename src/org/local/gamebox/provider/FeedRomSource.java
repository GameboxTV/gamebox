package org.local.gamebox.provider;

import android.util.Log;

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
    public String label() {
        return "内容源 " + org.local.gamebox.feed.Source.label();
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
            Log.w(TAG, "搜索失败：" + e);
        }
        return out;
    }

    @Override
    public void download(RomEntry e, File dest, Progress cb) throws Exception {
        if (e.urls == null || e.urls.length == 0) throw new Exception("这条没有下载地址");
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
                    last = new Exception("上游没有这个文件：" + e.file);
                    continue;
                }
                checkContainer(e, got);
                return;
            } catch (Exception ex) {
                last = ex; // 传输失败 / crc 不符：换下一个镜像
            }
        }
        throw last != null ? last : new Exception("下载失败：" + e.file);
    }

    @Override
    public long probe() throws Exception {
        String origin = Feed.manifest().romOrigin;
        if (origin == null) throw new Exception("目录里没有可用地址");
        long t0 = System.currentTimeMillis();
        try {
            int code = Net.status(origin + "/", 8000);
            if (code >= 400) throw new Exception("HTTP " + code);
        } catch (Exception e) {
            Log.w(TAG, "ROM 源探活失败 " + origin + " -> " + e);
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
            if (looksZip) Log.w(TAG, "下载完成但打不开：" + dest.getName() + "（" + ex + "）");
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
                Log.w(TAG, "下载完成但包是空的：" + dest.getName());
                return;
            }
            String have = crc32Of(zf, inner);
            FeedGame g = Feed.of(e.platform).find(e.name);
            if (g != null && g.romCrc32 != null && have != null) {
                if (have.equalsIgnoreCase(g.romCrc32)) {
                    Log.i(TAG, "下载 ok：" + e.name + "（内层 rom crc " + have + " 对上了）");
                } else {
                    Log.w(
                            TAG,
                            "内层 rom crc 不符："
                                    + e.name
                                    + " 下到 "
                                    + have
                                    + "，feed 说 "
                                    + g.romCrc32
                                    + "（另一份 dump，照常可用）");
                }
            } else {
                Log.i(
                        TAG,
                        "下载 ok：" + e.name + "（" + dest.length() + "B，内含 " + inner.getName() + "）");
            }
        } catch (Exception ex) {
            Log.w(TAG, "校验 " + dest.getName() + " 时出错：" + ex);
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
