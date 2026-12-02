package org.local.gamebox.feed;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.local.gamebox.App;
import org.local.gamebox.Net;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * 当前内容源的「根」：默认官方源（GitHub Raw）或用户自定义 URL（ADR-0010）。
 *
 * 目录文件不再随 APK 打包，统一从远端下载到 {@code filesDir/feeddata/} 后按需读取。
 * 切换或更新时先整份下到 {@code feeddata.new/}，全部成功才原子替换，失败则丢弃临时目录，
 * 旧的缓存保持可用。
 */
public final class Source {
    private static final String TAG = "gamebox";
    private static final String PREFS = "feed";
    private static final String KEY_ROOT = "root";

    public static final String DEFAULT_URL =
            "https://raw.githubusercontent.com/GameboxTV/gamebox-feed/main/";

    private static final Object INSTALL_LOCK = new Object();
    private static final Object DIR_LOCK = new Object();

    private Source() { }

    /** 当前生效的内容源根 URL（始终以 "/" 结尾）。 */
    public static String root() {
        SharedPreferences p = prefs();
        String r = p == null ? null : p.getString(KEY_ROOT, null);
        if (r == null || r.trim().length() == 0) return DEFAULT_URL;
        return r;
    }

    public static boolean isDefault() { return DEFAULT_URL.equals(root()); }

    /** 本地是否已经有可用的目录缓存。 */
    public static boolean hasCache() {
        synchronized (DIR_LOCK) {
            return new File(dir(), "manifest.json.gz").isFile();
        }
    }

    /** 界面上显示的名字。 */
    public static String label() {
        return isDefault() ? "官方目录（GitHub Raw）" : root();
    }

    /** 读一份本地缓存的 feed 文件（相对路径，如 "feed/FC.i18n.json.gz"）。 */
    public static InputStream open(String relPath) throws IOException {
        synchronized (DIR_LOCK) {
            File f = new File(dir(), relPath);
            if (!f.isFile()) throw new IOException("目录文件不存在：" + relPath);
            return new FileInputStream(f);
        }
    }

    public interface Progress { void onStep(int done, int total, String name); }

    /**
     * 若本地尚无目录缓存，则下载当前内容源；已有缓存时直接返回 false。
     */
    public static boolean ensureInstalled(Progress cb) throws Exception {
        if (hasCache()) return false;
        synchronized (INSTALL_LOCK) {
            if (hasCache()) return false;
            install(root(), cb);
            return true;
        }
    }

    /**
     * 后台同步当前内容源：
     * - 本地尚无缓存：整份下载；
     * - 本地已有缓存：先拉一次 manifest.json.gz 比对 updatedAt / count，有变化才整份更新。
     * 返回 true 表示本地目录已更新。
     */
    public static boolean sync() throws Exception {
        String base = root();
        if (!hasCache()) {
            return ensureInstalled(null);
        }
        Context ctx = App.ctx();
        if (ctx == null) throw new IOException("没有 context");

        Feed.Manifest cur = Feed.manifest();
        File tmpManifest = File.createTempFile("manifest-", ".json.gz", ctx.getCacheDir());
        try {
            if (Net.getFile(base + "manifest.json.gz", tmpManifest, 0, null, 15000, null) == null) {
                return false;
            }
            Feed.Manifest remote;
            InputStream in = new FileInputStream(tmpManifest);
            try {
                remote = Feed.parseManifest(in);
            } finally {
                in.close();
            }
            if (remote.error != null || remote.count <= 0) return false;
            boolean same = cur.error == null
                    && cur.updatedAt != null
                    && cur.updatedAt.equals(remote.updatedAt)
                    && cur.count == remote.count;
            if (same) return false;
        } finally {
            tmpManifest.delete();
        }
        if (!base.equals(root())) return false;
        install(base, null);
        return true;
    }

    /**
     * 整份下载并切换到这个源。成功返回目录条数，失败抛异常（旧的源不受影响）。
     */
    public static int install(String url, Progress cb) throws Exception {
        String base = normalize(url);
        Context ctx = App.ctx();
        if (ctx == null) throw new IOException("没有 context");

        synchronized (INSTALL_LOCK) {
            File tmp = new File(ctx.getFilesDir(), "feeddata.new");
            delete(tmp);
            if (!tmp.mkdirs()) throw new IOException("建不了目录");

            // 1. 清单
            if (cb != null) cb.onStep(0, 1, "manifest.json.gz");
            File manifestFile = new File(tmp, "manifest.json.gz");
            if (Net.getFile(base + "manifest.json.gz", manifestFile, 0, null, 30000, null) == null) {
                delete(tmp);
                throw new IOException("这个地址没有 manifest.json.gz");
            }
            Feed.Manifest m;
            InputStream in = new FileInputStream(manifestFile);
            try {
                m = Feed.parseManifest(in);
            } finally {
                in.close();
            }
            if (m.error != null) { delete(tmp); throw new IOException(m.error); }
            if (m.count <= 0) { delete(tmp); throw new IOException("清单里一个游戏都没有"); }

            // 2. 各分片（i18n / 条目）。遍历的就是清单里登记的那几份，不再分两处写。
            int files = m.i18nFiles.size() + m.gameFiles.size() + 1;
            int done = 1;
            for (String rel : concat(m.i18nFiles.values(), m.gameFiles.values())) {
                if (cb != null) cb.onStep(done++, files, rel);
                File dest = new File(tmp, rel);
                File parent = dest.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                    delete(tmp);
                    throw new IOException("建不了目录 " + rel);
                }
                if (Net.getFile(base + rel, dest, 0, null, 60000, null) == null) {
                    delete(tmp);
                    throw new IOException("下载失败（404）：" + rel);
                }
                if (dest.length() <= 0) {
                    delete(tmp);
                    throw new IOException("下载到空文件：" + rel);
                }
            }

            // 3. 全部成功才切换
            File dir = dir();
            File old = new File(ctx.getFilesDir(), "feeddata.old");
            synchronized (DIR_LOCK) {
                delete(old);
                if (dir.exists() && !dir.renameTo(old)) {
                    delete(tmp);
                    throw new IOException("切换失败（备份旧目录）");
                }
                if (!tmp.renameTo(dir)) {
                    if (old.exists()) old.renameTo(dir);
                    delete(tmp);
                    throw new IOException("切换失败（重命名）");
                }
            }
            delete(old);

            SharedPreferences p = prefs();
            if (p != null) {
                if (DEFAULT_URL.equals(base)) p.edit().remove(KEY_ROOT).commit();
                else p.edit().putString(KEY_ROOT, base).commit();
            }
            Feed.reload();
            Log.i(TAG, "内容源已切到 " + base + "（" + m.count + " 条）");
            return m.count;
        }
    }

    /** 恢复并下载默认官方源。 */
    public static int reset(Progress cb) throws Exception {
        return install(DEFAULT_URL, cb);
    }

    // ---------------------------------------------------------------- 内部

    /** 规范化：补 https://，补尾部 "/"，只认 http/https。 */
    static String normalize(String url) throws IOException {
        String u = url == null ? "" : url.trim();
        if (u.length() == 0) throw new IOException("地址是空的");
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
        if (!u.endsWith("/")) u = u + "/";
        return u;
    }

    private static File dir() {
        return new File(App.ctx().getFilesDir(), "feeddata");
    }

    private static SharedPreferences prefs() {
        Context c = App.ctx();
        return c == null ? null : c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static Iterable<String> concat(Iterable<String> a, Iterable<String> b) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String s : a) out.add(s);
        for (String s : b) out.add(s);
        return out;
    }

    private static void delete(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) delete(k);
        f.delete();
    }
}
