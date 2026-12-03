package org.local.gamebox.feed;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.local.gamebox.App;
import org.local.gamebox.Fail;
import org.local.gamebox.Net;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * 内容源：一份**源列表** + 当前选中项（ADR-0010 的「同时只有一份生效」不变）。
 *
 * <p>列表存在 {@code SharedPreferences("feed")}：{@code sources} 是 JSON 数组 （{@code
 * [{id,name,url}]}），{@code current} 是当前项的 id。出厂只有一条 default 条目 （{@link
 * #DEFAULT_URL}，名字留空），它就是列表里的普通一员，可改、可删、可再加。
 *
 * <p>名字是**本地属性**：用户想叫什么叫什么；留空时依次回退到清单自报的 {@code feed.name}、URL 的 host+path。改名字不触发下载。
 *
 * <p>一条源的地址就是它**清单文件的 URL**（{@code …/manifest.json.gz}）。清单里各分片 写的也是绝对地址，所以程序拿到什么下什么，不做任何路径拼接。
 *
 * <p>目录文件不随 APK 打包，统一从当前源下载到 {@code filesDir/feeddata/} 后按需读取。 切换或更新时先整份下到 {@code
 * feeddata.new/}，全部成功才原子替换，失败则丢弃临时目录， 旧的缓存保持可用。
 */
public final class Source {
    private static final String TAG = "gamebox";
    private static final String PREFS = "feed";
    private static final String KEY_SOURCES = "sources";
    private static final String KEY_CURRENT = "current";

    /** 旧版本只存一个字符串，读到就迁移成列表的一项。 */
    private static final String KEY_ROOT = "root";

    public static final String DEFAULT_URL =
            "https://raw.githubusercontent.com/GameboxTV/gamebox-feed/main/manifest.json.gz";

    private static final Object INSTALL_LOCK = new Object();
    private static final Object DIR_LOCK = new Object();

    /** 列表里的一条内容源。 */
    public static final class Entry {
        /** 本地自增 id，稳定标识（url 可改，id 不改）。 */
        public int id;

        /** 用户起的名字；空 = 用清单 / 主机名。 */
        public String name = "";

        /** 清单文件的绝对地址（{@code …/manifest.json.gz}）。 */
        public String url;
    }

    private Source() {}

    // ---------------------------------------------------------------- 列表

    /**
     * 全部内容源，按添加顺序。**可以是空的**：用户删光了就是空的，不再自动补回默认条目。 只有 {@code sources} 这个键根本不存在时（首次启动 /
     * 从老版本升级）才种下默认那条。
     */
    public static synchronized java.util.List<Entry> all() {
        SharedPreferences p = prefs();
        java.util.List<Entry> list = new java.util.ArrayList<>();
        if (p == null) {
            Entry e = new Entry();
            e.id = 1;
            e.url = DEFAULT_URL;
            list.add(e);
            return list;
        }
        String raw = p.getString(KEY_SOURCES, null);
        if (raw != null) {
            list.addAll(parse(raw));
            return list;
        }
        // 首次启动，或从「只存一个 root 字符串」的老版本升级
        Entry e = new Entry();
        e.id = 1;
        String old = p.getString(KEY_ROOT, null);
        if (old == null || old.trim().length() == 0) {
            e.url = DEFAULT_URL;
        } else {
            try {
                e.url = normalize(old);
            } catch (IOException ex) {
                e.url = DEFAULT_URL;
            }
        }
        list.add(e);
        save(list);
        if (p.getInt(KEY_CURRENT, 0) <= 0) p.edit().putInt(KEY_CURRENT, e.id).commit();
        p.edit().remove(KEY_ROOT).commit();
        Log.i(TAG, "feed source initialized: " + e.url);
        return list;
    }

    /** 当前生效的那条；一条都没有时返回 null。 */
    public static Entry current() {
        java.util.List<Entry> list = all();
        if (list.isEmpty()) return null;
        SharedPreferences p = prefs();
        int id = p == null ? 0 : p.getInt(KEY_CURRENT, 0);
        for (Entry e : list) if (e.id == id) return e;
        return list.get(0);
    }

    /** 当前生效源的清单地址；没有源时 null。 */
    public static String url() {
        Entry e = current();
        return e == null ? null : e.url;
    }

    /** 改名字（url 非空且不同时一并改；返回 false = 没有这个 id）。 */
    public static synchronized boolean update(int id, String name, String url) {
        java.util.List<Entry> list = all();
        for (Entry e : list) {
            if (e.id != id) continue;
            if (url != null && url.trim().length() > 0) {
                try {
                    e.url = normalize(url);
                } catch (IOException ex) {
                    return false;
                }
            }
            e.name = name == null ? "" : name.trim();
            save(list);
            return true;
        }
        return false;
    }

    /** 新增一条（返回新条目；url 不合法或已存在抛异常）。 */
    public static synchronized Entry add(String name, String url) throws IOException {
        java.util.List<Entry> list = all();
        String u = normalize(url);
        for (Entry old : list) {
            if (u.equals(old.url)) throw new Fail(Fail.Kind.BAD_INPUT, "url already in list");
        }
        Entry e = new Entry();
        e.id = nextId(list);
        e.name = name == null ? "" : name.trim();
        e.url = u;
        list.add(e);
        save(list);
        return e;
    }

    /** 删除一条（可以删到一条不剩）。删的是当前那条时，落到剩下的第一条。 */
    public static synchronized boolean remove(int id) {
        java.util.List<Entry> list = all();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id != id) continue;
            list.remove(i);
            save(list);
            SharedPreferences p = prefs();
            if (p != null && p.getInt(KEY_CURRENT, 0) == id) {
                if (list.isEmpty()) p.edit().remove(KEY_CURRENT).commit();
                else p.edit().putInt(KEY_CURRENT, list.get(0).id).commit();
            }
            return true;
        }
        return false;
    }

    /** 只改「当前用哪条」，不下载。 */
    public static synchronized void select(int id) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putInt(KEY_CURRENT, id).commit();
    }

    /** 界面上的显示名：用户起的 → 清单自报的 → host+path。 */
    public static String label() {
        return displayName(current());
    }

    public static String displayName(Entry e) {
        if (e == null) return "";
        String n = e.name == null ? "" : e.name.trim();
        if (n.length() > 0) return n;
        Feed.Manifest m = Feed.manifest();
        if (m != null && m.name != null && m.name.trim().length() > 0) return m.name.trim();
        return shortUrl(e.url);
    }

    /** 去掉协议的短地址，给界面看。 */
    public static String shortUrl(String url) {
        String u = url == null ? "" : url.replaceFirst("^https?://", "");
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    // ---------------------------------------------------------------- 内部

    private static int nextId(java.util.List<Entry> list) {
        int max = 0;
        for (Entry e : list) if (e.id > max) max = e.id;
        return max + 1;
    }

    private static java.util.List<Entry> parse(String raw) {
        java.util.List<Entry> out = new java.util.ArrayList<>();
        if (raw == null || raw.length() == 0) return out;
        try {
            org.json.JSONArray a = new org.json.JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                org.json.JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                Entry e = new Entry();
                e.id = o.optInt("id", 0);
                e.name = o.optString("name", "");
                e.url = o.optString("url", "");
                if (e.id <= 0 || e.url.length() == 0) continue;
                out.add(e);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void save(java.util.List<Entry> list) {
        SharedPreferences p = prefs();
        if (p == null) return;
        org.json.JSONArray a = new org.json.JSONArray();
        for (Entry e : list) {
            org.json.JSONObject o = new org.json.JSONObject();
            try {
                o.put("id", e.id);
                o.put("name", e.name == null ? "" : e.name);
                o.put("url", e.url);
            } catch (Exception ignored) {
            }
            a.put(o);
        }
        p.edit().putString(KEY_SOURCES, a.toString()).commit();
    }

    /** 本地是否已经有可用的目录缓存。 */
    public static boolean hasCache() {
        synchronized (DIR_LOCK) {
            return new File(dir(), "manifest.json.gz").isFile();
        }
    }

    /** 读一份本地缓存的 feed 文件（相对路径，如 "feed/FC.i18n.json.gz"）。 */
    public static InputStream open(String relPath) throws IOException {
        synchronized (DIR_LOCK) {
            File f = new File(dir(), relPath);
            if (!f.isFile()) throw new Fail(Fail.Kind.IO, "missing cache file: " + relPath);
            return new FileInputStream(f);
        }
    }

    public interface Progress {
        void onStep(int done, int total, String name);
    }

    /** 若本地尚无目录缓存，则下载当前内容源；已有缓存时直接返回 false。 */
    public static boolean ensureInstalled(Progress cb) throws Exception {
        if (url() == null) return false;
        if (hasCache()) return false;
        synchronized (INSTALL_LOCK) {
            if (hasCache()) return false;
            install(url(), cb);
            return true;
        }
    }

    /** 后台同步当前内容源： - 本地尚无缓存：整份下载； - 本地已有缓存：先拉一次清单比对 updatedAt，变了才整份更新。 返回 true 表示本地目录已更新。 */
    public static boolean sync() throws Exception {
        String base = url();
        if (base == null) return false;
        if (!hasCache()) {
            return ensureInstalled(null);
        }
        Context ctx = App.ctx();
        if (ctx == null) throw new Fail(Fail.Kind.IO, "no context");

        Feed.Manifest cur = Feed.manifest();
        File tmpManifest = File.createTempFile("manifest-", ".json.gz", ctx.getCacheDir());
        try {
            if (Net.getFile(base, tmpManifest, 0, null, 15000, null) == null) {
                return false;
            }
            Feed.Manifest remote;
            InputStream in = new FileInputStream(tmpManifest);
            try {
                remote = Feed.parseManifest(in);
            } finally {
                in.close();
            }
            if (remote.errorRes != 0 || remote.gameFiles.isEmpty()) return false;
            boolean same =
                    cur.errorRes == 0
                            && cur.updatedAt != null
                            && cur.updatedAt.equals(remote.updatedAt);
            if (same) return false;
        } finally {
            tmpManifest.delete();
        }
        if (!base.equals(url())) return false;
        install(base, null);
        return true;
    }

    /** 整份下载并切换到这个源。成功返回目录条数，失败抛异常（旧的源不受影响）。 */
    public static int install(String url, Progress cb) throws Exception {
        String base = normalize(url);
        Context ctx = App.ctx();
        if (ctx == null) throw new IOException("no context");

        synchronized (INSTALL_LOCK) {
            File tmp = new File(ctx.getFilesDir(), "feeddata.new");
            delete(tmp);
            if (!tmp.mkdirs()) throw new Fail(Fail.Kind.IO, "cannot create feed dir");

            // 1. 清单
            if (cb != null) cb.onStep(0, 1, "manifest.json.gz");
            File manifestFile = new File(tmp, Feed.MANIFEST);
            if (Net.getFile(base, manifestFile, 0, null, 30000, null) == null) {
                delete(tmp);
                throw new Fail(Fail.Kind.NOT_FOUND, "no manifest.json.gz");
            }
            Feed.Manifest m;
            InputStream in = new FileInputStream(manifestFile);
            try {
                m = Feed.parseManifest(in);
            } finally {
                in.close();
            }
            if (m.errorRes != 0) {
                delete(tmp);
                throw new Fail(Fail.Kind.BAD_FEED, m.errorDetail);
            }
            if (m.gameFiles.isEmpty()) {
                delete(tmp);
                throw new Fail(Fail.Kind.BAD_FEED, "manifest lists no platform");
            }

            // 2. 各分片（i18n / 条目）。清单里是绝对地址，落地目录按平台 id 定（本地布局是软件的事）。
            int files = m.i18nFiles.size() + m.gameFiles.size() + 1;
            int done = 1;
            for (java.util.Map.Entry<String, String> e : m.i18nFiles.entrySet()) {
                if (cb != null) cb.onStep(done++, files, e.getKey());
                fetch(tmp, e.getValue(), Feed.localPath(e.getKey(), true));
            }
            for (java.util.Map.Entry<String, String> e : m.gameFiles.entrySet()) {
                if (cb != null) cb.onStep(done++, files, e.getKey());
                fetch(tmp, e.getValue(), Feed.localPath(e.getKey(), false));
            }

            // 3. 全部成功才切换
            File dir = dir();
            File old = new File(ctx.getFilesDir(), "feeddata.old");
            synchronized (DIR_LOCK) {
                delete(old);
                if (dir.exists() && !dir.renameTo(old)) {
                    delete(tmp);
                    throw new Fail(Fail.Kind.IO, "cannot back up old feed dir");
                }
                if (!tmp.renameTo(dir)) {
                    if (old.exists()) old.renameTo(dir);
                    delete(tmp);
                    throw new Fail(Fail.Kind.IO, "cannot rename new feed dir");
                }
            }
            delete(old);

            // 4. 落盘成功才动「当前源」：按 url 找条目，没有就新建一条（名字空，用目录自报的名字）
            ensureEntry(base);
            Feed.reload();
            Log.i(TAG, "feed source set to " + base + "（" + m.gameFiles.size() + " platforms)");
            return m.gameFiles.size();
        }
    }

    /** 按 url 找条目并选为当前；没有就追加一条。 */
    private static synchronized Entry ensureEntry(String url) {
        Entry found = null;
        for (Entry e : all())
            if (url.equals(e.url)) {
                found = e;
                break;
            }
        if (found == null) {
            Entry e = new Entry();
            e.id = nextId(all());
            e.name = "";
            e.url = url;
            java.util.List<Entry> list = all();
            list.add(e);
            save(list);
            found = e;
        }
        SharedPreferences p = prefs();
        if (p != null) p.edit().putInt(KEY_CURRENT, found.id).commit();
        return found;
    }

    // ---------------------------------------------------------------- 内部

    /** 下载一个分片到本地缓存目录下的相对路径。 */
    private static void fetch(File tmp, String url, String rel) throws IOException {
        File dest = new File(tmp, rel);
        File parent = dest.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new Fail(Fail.Kind.IO, "cannot create dir " + rel);
        }
        if (Net.getFile(url, dest, 0, null, 60000, null) == null) {
            throw new Fail(Fail.Kind.NOT_FOUND, "404 " + url);
        }
        if (dest.length() <= 0) throw new Fail(Fail.Kind.VERIFY, "empty file: " + url);
    }

    /** 规范化成清单地址：补 https://；目录形式补上 manifest.json.gz。 */
    static String normalize(String url) throws IOException {
        String u = url == null ? "" : url.trim();
        if (u.length() == 0) throw new Fail(Fail.Kind.BAD_INPUT, "empty url");
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
        if (u.endsWith("/")) {
            u = u + Feed.MANIFEST;
        } else {
            String last = u.substring(u.lastIndexOf('/') + 1);
            if (last.indexOf('.') < 0) u = u + "/" + Feed.MANIFEST; // 只给了目录
        }
        return u;
    }

    private static File dir() {
        return new File(App.ctx().getFilesDir(), "feeddata");
    }

    private static SharedPreferences prefs() {
        Context c = App.ctx();
        return c == null ? null : c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void delete(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) delete(k);
        f.delete();
    }
}
