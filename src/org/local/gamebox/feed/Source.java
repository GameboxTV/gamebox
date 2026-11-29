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
 * 当前内容源的「根」：内置（assets）或者一个 URL（ADR-0010）。
 *
 * 订阅不是另一套逻辑 —— 它是同一组文件换了个根：
 *
 *   内置：根 = assets/                → getAssets().open("feed/FC.names.json.gz")
 *   订阅：根 = https://…/             → 先整份下到 filesDir/feeddata/，之后读本地文件
 *
 * 清单里所有路径都是相对的，所以「换源」在这里只是一个字符串。
 * 下完才切换：新文件落在 feeddata.new/，全部成功才改名，失败就丢掉，旧的还能用。
 */
public final class Source {
    private static final String TAG = "gamebox";
    private static final String PREFS = "feed";
    private static final String KEY_ROOT = "root";

    private Source() { }

    /** "" = 内置；否则以 "/" 结尾的 URL。 */
    public static String root() {
        SharedPreferences p = prefs();
        String r = p == null ? "" : p.getString(KEY_ROOT, "");
        return r == null ? "" : r;
    }

    public static boolean isRemote() { return root().length() > 0; }

    /** 界面上显示的名字。 */
    public static String label() {
        String r = root();
        return r.length() == 0 ? "内置" : r;
    }

    /** 读一份 feed 文件（相对路径，如 "feed/FC.names.json.gz"）。 */
    public static InputStream open(String relPath) throws IOException {
        if (isRemote()) return new FileInputStream(new File(dir(), relPath));
        return App.ctx().getAssets().open(relPath);
    }

    public interface Progress { void onStep(int done, int total, String name); }

    /**
     * 整份下载并切换到这个源。成功返回目录条数，失败抛异常（旧的源不受影响）。
     */
    public static int install(String url, Progress cb) throws Exception {
        String base = normalize(url);
        Context ctx = App.ctx();
        if (ctx == null) throw new IOException("没有 context");

        File tmp = new File(ctx.getFilesDir(), "feeddata.new");
        delete(tmp);
        if (!tmp.mkdirs()) throw new IOException("建不了目录");

        // 1. 清单
        cb.onStep(0, 1, "manifest.json.gz");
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

        // 2. 各分片（名字 / 条目）
        int total = 0;
        for (String f : m.gameFiles.values()) total++;
        for (String f : m.nameFiles.values()) total++;
        int done = 1;
        int files = total + 1;
        for (String rel : concat(m.nameFiles.values(), m.gameFiles.values())) {
            cb.onStep(done++, files, rel);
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
        delete(dir);
        if (!tmp.renameTo(dir)) {
            delete(tmp);
            throw new IOException("切换失败（重命名）");
        }
        SharedPreferences p = prefs();
        if (p != null) p.edit().putString(KEY_ROOT, base).commit();
        Feed.reload();
        Log.i(TAG, "内容源已切到 " + base + "（" + m.count + " 条）");
        return m.count;
    }

    /** 切回内置。 */
    public static void reset() {
        SharedPreferences p = prefs();
        if (p != null) p.edit().remove(KEY_ROOT).commit();
        delete(dir());
        Feed.reload();
    }

    // ---------------------------------------------------------------- 内部

    /** 规范化：补 http://，补尾部 "/"，只认 http/https。 */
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
