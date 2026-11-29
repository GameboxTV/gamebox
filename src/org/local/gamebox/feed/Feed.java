package org.local.gamebox.feed;

import android.util.Log;

import org.local.gamebox.App;
import org.local.gamebox.Platform;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * 内置目录：`assets/manifest.json.gz` + `assets/feed/<平台>.json.gz`。规范见 docs/feed.md。
 *
 * ---- 为什么是「清单 + 每平台一份」而不是一个大文件 ----
 * 单文件 4.4 MB，gzip 不能随机访问 —— 想读 ARCADE 也得解压并扫过前面所有平台的数据。
 * 拆开之后：切平台只读那一份（1.1 MB），内存里也只留当前平台；清单只有 260 字节，
 * 设置页报「目录共几条」不用解析任何游戏。
 *
 * ---- 为什么手写解析器 ----
 * 见 {@link Json} 的类注释：官方 JsonReader 在这台盒子上走一遍 token 要 2.5 秒。
 *
 * ---- 失败的样子 ----
 * 只有一种情况整份拒绝：`schema` 不认识。其余错误（文件缺失、读不出来、count 对不上）
 * 都只记日志 + 把 error 摆出来，能读到多少算多少。
 */
public final class Feed {
    private static final String TAG = "gamebox";
    private static final String SCHEMA = "gamebox.feed/v1";
    private static final String MANIFEST = "manifest.json.gz";

    /** 清单：整份 feed 的封皮，不含任何游戏。 */
    public static final class Manifest {
        public String id;
        public String updatedAt;
        public int count;
        /** 平台 id → 条数（读清单就有，不用解析游戏）。 */
        public final Map<String, Integer> counts = new HashMap<>();
        /** 平台 id → 资源路径：名字表 / 条目。两份分开装，按需读（见 §2）。 */
        public final Map<String, String> nameFiles = new HashMap<>();
        public final Map<String, String> gameFiles = new HashMap<>();
        public String romOrigin;
        public String coverOrigin;
        /** null = 正常。 */
        public String error;

        public int countOf(Platform p) {
            Integer n = p == null ? null : counts.get(p.id);
            return n == null ? 0 : n;
        }
    }

    private static Manifest manifest;
    private static final Map<String, Feed> cache = new HashMap<>();

    private final Platform platform;
    private List<FeedGame> games = Collections.emptyList();
    private String error;

    /** platform.id → (语言 tag → 规范名 → 显示名)。名字只有这一个来源（docs/feed.md §5）。 */
    private static final Map<String, Map<String, Map<String, String>>> NAMES = new HashMap<>();

    /** 显示名的回退顺序：当前界面语言 → en → 规范名。 */
    private static final String[] LANG_ORDER = {"zh-Hans", "en"};

    private Feed(Platform p) { this.platform = p; }

    // ---------------------------------------------------------------- 取

    public static synchronized Manifest manifest() {
        if (manifest == null) manifest = loadManifest();
        return manifest;
    }

    /**
     * 某平台的目录，第一次调用时解析并把结果留着。
     *
     * 同一平台只解析一次：大厅扫描、封面补图、后台预热可能同时要它，
     * 各解析一遍既费时又互相抢 GC（实测会从 0.4 s 涨到 1.3 s）。
     * 等的是「正在解析这份」的线程 —— 它本来就是要这份数据，等是对的。
     */
    public static Feed of(Platform platform) {
        if (platform == null) {
            Feed f = new Feed(null);
            f.error = "没有平台";
            return f;
        }
        synchronized (Feed.class) {
            Feed f = cache.get(platform.id);
            if (f != null) return f;
        }
        synchronized (lockFor(platform.id)) {
            synchronized (Feed.class) {
                Feed f = cache.get(platform.id);
                if (f != null) return f;
            }
            Feed f = load(platform);
            synchronized (Feed.class) { cache.put(platform.id, f); }
            return f;
        }
    }

    private static final Map<String, Object> LOCKS = new HashMap<>();

    private static Object lockFor(String id) {
        synchronized (Feed.class) {
            Object o = LOCKS.get(id);
            if (o == null) { o = new Object(); LOCKS.put(id, o); }
            return o;
        }
    }

    /** 丢掉全部缓存重新读（设置页的「校验下载目录」）。 */
    public static synchronized Manifest reload() {
        cache.clear();
        NAMES.clear();
        manifest = null;
        return manifest();
    }

    public Platform platform() { return platform; }
    public String error() { return error; }
    public int size() { return games.size(); }

    /**
     * 某平台的名字表：语言 tag → 规范名 → 显示名。第一次调用时才读（一份 24–59 KB gz）。
     * 大厅只靠它显示中文名 —— 不需要解析任何游戏条目。
     */
    public static Map<String, Map<String, String>> names(Platform platform) {
        if (platform == null) return Collections.emptyMap();
        synchronized (Feed.class) {
            Map<String, Map<String, String>> m = NAMES.get(platform.id);
            if (m != null) return m;
        }
        synchronized (lockFor("names:" + platform.id)) {
            synchronized (Feed.class) {
                Map<String, Map<String, String>> m = NAMES.get(platform.id);
                if (m != null) return m;
            }
            Map<String, Map<String, String>> m = loadNames(platform);
            synchronized (Feed.class) { NAMES.put(platform.id, m); }
            return m;
        }
    }

    /** 这个平台的全部条目（按名字排序）。没有就是空表。 */
    public List<FeedGame> games() { return games; }

    public FeedGame find(String gameName) {
        if (gameName == null) return null;
        for (FeedGame g : games) if (gameName.equals(g.name)) return g;
        return null;
    }

    /** 显示名：zh-Hans → en → 规范名。名字只有 names 一个来源。 */
    public static String displayName(Platform platform, String gameName) {
        if (platform == null || gameName == null) return gameName;
        Map<String, Map<String, String>> names;
        try {
            names = names(platform);
        } catch (Exception e) {
            return gameName;
        }
        for (String tag : LANG_ORDER) {
            Map<String, String> table = names.get(tag);
            if (table == null) continue;
            String v = table.get(gameName);
            if (v != null && v.length() > 0) return v;
        }
        return gameName;
    }

    public List<FeedGame> search(String query, int limit) {
        List<FeedGame> out = new ArrayList<>();
        String q = query == null ? "" : query.trim();
        String fq = Name.fold(q);
        if (fq.length() == 0) return out;
        String[] terms = q.split("\\s+");
        for (FeedGame g : games) {
            // 每种语言的名字都参与匹配（中文名、英文官方名都能搜到），取最好的那个
            int best = Name.rank(g, null, fq, terms);
            for (Map<String, String> table : names(platform).values()) {
                String alt = table.get(g.name);
                if (alt == null) continue;
                int sc = Name.rank(g, alt, fq, terms);
                if (sc >= 0 && (best < 0 || sc < best)) best = sc;
            }
            if (best < 0) continue;
            g.score = best;
            out.add(g);
        }
        Collections.sort(out, BY_SCORE);
        if (out.size() > limit) return new ArrayList<>(out.subList(0, limit));
        return out;
    }

    private static final Comparator<FeedGame> BY_SCORE = new Comparator<FeedGame>() {
        @Override public int compare(FeedGame a, FeedGame b) {
            int d = a.score - b.score;
            return d != 0 ? d : a.name.compareToIgnoreCase(b.name);
        }
    };

    // ---------------------------------------------------------------- 快捷方式（大多数调用点只用这些）

    // ---------------------------------------------------------------- 读

    private static final String[] MANIFEST_KEYS =
            {"feed", "schema", "id", "name", "updatedAt", "generator", "filter",
             "count", "platforms", "names", "games", "origins", "rom", "cover", "file"};

    private static Manifest loadManifest() {
        long t0 = System.currentTimeMillis();
        Manifest m;
        try {
            InputStream in = Source.open(MANIFEST);
            try {
                m = parseManifest(in);
            } finally {
                in.close();
            }
        } catch (Exception e) {
            m = new Manifest();
            m.error = "清单读取失败：" + e;
            Log.w(TAG, m.error);
            return m;
        }
        Log.i(TAG, "feed 清单 " + m.id + ": " + m.count + " 条，"
                + m.gameFiles.size() + " 个平台，" + (System.currentTimeMillis() - t0) + " ms");
        return m;
    }

    /** 解析清单（从任意流）。安装新源时先用它校验，再决定要不要落盘。 */
    public static Manifest parseManifest(InputStream raw) {
        Manifest m = new Manifest();
        if (App.ctx() == null) { m.error = "没有 context"; return m; }
        try {
            Json j = Json.read(gunzip(raw));
            j.expect('{');
            while (!j.closed('}')) {
                int k = j.keyOf(MANIFEST_KEYS);
                if (k == 0) {                       // feed
                    j.expect('{');
                    while (!j.closed('}')) {
                        int f = j.keyOf(MANIFEST_KEYS);
                        if (f == 1) {
                            String s = j.string();
                            if (!SCHEMA.equals(s)) {
                                m.error = "不认识的 schema：" + s + "（只认 " + SCHEMA + "）";
                                return m;
                            }
                        } else if (f == 2) m.id = j.string();
                        else if (f == 4) m.updatedAt = j.string();
                        else if (f == 7) m.count = (int) j.number();
                        else if (f == 8) readPlatforms(j, m);
                        else if (f == 11) readOrigins(j, m);
                        else j.skip();
                        j.commaUnlessEnd();
                    }
                } else {
                    j.skip();
                }
                j.commaUnlessEnd();
            }
        } catch (Exception e) {
            m.error = "清单读取失败：" + e;
        }
        return m;
    }

    private static void readPlatforms(Json j, Manifest m) throws IOException {
        j.expect('[');
        while (!j.closed(']')) {
            String id = null, names = null, games = null;
            int count = 0;
            j.expect('{');
            while (!j.closed('}')) {
                int k = j.keyOf(MANIFEST_KEYS);
                if (k == 2) id = j.string();
                else if (k == 9) names = j.string();
                else if (k == 10) games = j.string();
                else if (k == 7) count = (int) j.number();
                else j.skip();
                j.commaUnlessEnd();
            }
            if (id != null && names != null && games != null) {
                m.nameFiles.put(id, names);
                m.gameFiles.put(id, games);
                m.counts.put(id, count);
            }
            j.commaUnlessEnd();
        }
    }

    private static void readOrigins(Json j, Manifest m) throws IOException {
        j.expect('{');
        while (!j.closed('}')) {
            int k = j.keyOf(MANIFEST_KEYS);
            if (k == 12) m.romOrigin = j.string();       // "rom"
            else if (k == 13) m.coverOrigin = j.string();
            else j.skip();
            j.commaUnlessEnd();
        }
    }

    private static final String[] PART_KEYS =
            {"feed", "schema", "id", "platform", "count", "names", "games",
             "name", "files", "crc32", "size", "urls", "rom", "cover", "file"};

    /** 条目（url / crc / 封面 / 内层 rom）。下载页要它，大厅不要。 */
    private static Feed load(Platform p) {
        Feed f = new Feed(p);
        Manifest m = manifest();
        if (m.error != null) { f.error = m.error; return f; }
        String file = m.gameFiles.get(p.id);
        if (file == null) { f.error = "清单里没有平台 " + p.id; return f; }
        long t0 = System.currentTimeMillis();
        try {
            Json j = Json.read(gunzip(Source.open(file)));
            j.expect('{');
            while (!j.closed('}')) {
                int k = j.keyOf(PART_KEYS);
                if (k == 0) readHeader(j, p);
                else if (k == 6) readGames(j, f);
                else j.skip();
                j.commaUnlessEnd();
            }
            Collections.sort(f.games, new Comparator<FeedGame>() {
                @Override public int compare(FeedGame a, FeedGame b) {
                    return a.name.compareToIgnoreCase(b.name);
                }
            });
            Log.i(TAG, "feed " + p.id + " 条目: " + f.games.size() + " 条，"
                    + (System.currentTimeMillis() - t0) + " ms");
        } catch (Exception e) {
            f.error = "平台 " + p.id + " 读取失败：" + e;
            Log.w(TAG, f.error);
        }
        return f;
    }

    /** 名字表（只有名字）。大厅、本地搜索要它，按需读一份 24–59 KB 的文件。 */
    private static Map<String, Map<String, String>> loadNames(Platform p) {
        Map<String, Map<String, String>> out = new HashMap<>();
        Manifest m = manifest();
        if (m.error != null) { Log.w(TAG, "名字表跳过：" + m.error); return out; }
        String file = m.nameFiles.get(p.id);
        if (file == null) return out;
        long t0 = System.currentTimeMillis();
        try {
            Json j = Json.read(gunzip(Source.open(file)));
            j.expect('{');
            while (!j.closed('}')) {
                int k = j.keyOf(PART_KEYS);
                if (k == 5) readNames(j, out);
                else j.skip();
                j.commaUnlessEnd();
            }
            int n = 0;
            for (Map<String, String> t : out.values()) n += t.size();
            Log.i(TAG, "feed " + p.id + " 名字: " + n + " 条，"
                    + (System.currentTimeMillis() - t0) + " ms");
        } catch (Exception e) {
            Log.w(TAG, "平台 " + p.id + " 名字表读取失败：" + e);
        }
        return out;
    }

    private static void readHeader(Json j, Platform p) throws IOException {
        j.expect('{');
        while (!j.closed('}')) {
            int k = j.keyOf(PART_KEYS);
            if (k == 1) {                       // schema
                String s = j.string();
                if (!SCHEMA.equals(s)) throw new IOException("不认识的 schema：" + s);
            } else if (k == 3) {                // platform
                String s = j.string();
                if (!p.id.equals(s)) throw new IOException("平台对不上：" + s);
            } else {
                j.skip();                       // count / updatedAt / id：清单里已经有了
            }
            j.commaUnlessEnd();
        }
    }

    private static void readNames(Json j, Map<String, Map<String, String>> out) throws IOException {
        j.expect('{');
        while (!j.closed('}')) {
            String lang = j.key();
            Map<String, String> table = new HashMap<>();
            j.expect('{');
            while (!j.closed('}')) {
                String key = j.key();
                table.put(key, j.string());
                j.commaUnlessEnd();
            }
            out.put(lang, table);
            j.commaUnlessEnd();
        }
    }

    private static void readGames(Json j, Feed f) throws IOException {
        List<FeedGame> list = new ArrayList<>(4096);
        j.expect('[');
        while (!j.closed(']')) {
            FeedGame g = new FeedGame();
            g.platform = f.platform;
            j.expect('{');
            while (!j.closed('}')) {
                int k = j.keyOf(PART_KEYS);
                if (k == 7) g.name = j.string();
                else if (k == 8) readFiles(j, g);
                else if (k == 12) readRom(j, g);
                else if (k == 13) g.cover = j.string();
                else j.skip();
                j.commaUnlessEnd();
            }
            if (g.name != null && g.urls != null && g.urls.length > 0) list.add(g);
            j.commaUnlessEnd();
        }
        f.games = list;
    }

    /** files[]：同一份数据的镜像。url 取并集（按顺序），crc/size 认第一个给了的。 */
    private static void readFiles(Json j, FeedGame g) throws IOException {
        List<String> urls = new ArrayList<>(2);
        String crc = null;
        long size = 0;
        j.expect('[');
        while (!j.closed(']')) {
            j.expect('{');
            while (!j.closed('}')) {
                int k = j.keyOf(PART_KEYS);
                if (k == 11) {
                    j.expect('[');
                    while (!j.closed(']')) {
                        String u = j.string();
                        if (u.length() > 0) urls.add(u);
                        j.commaUnlessEnd();
                    }
                } else if (k == 9) {
                    String c = j.string();
                    if (crc == null && c.length() > 0) crc = c.toLowerCase();
                } else if (k == 10) {
                    long v = j.number();
                    if (size == 0 && v > 0) size = v;
                } else j.skip();
                j.commaUnlessEnd();
            }
            j.commaUnlessEnd();
        }
        g.urls = urls.toArray(new String[0]);
        g.crc32 = crc;
        g.size = size;
    }

    private static void readRom(Json j, FeedGame g) throws IOException {
        j.expect('{');
        while (!j.closed('}')) {
            int k = j.keyOf(PART_KEYS);
            if (k == 14) g.romFile = j.string();
            else if (k == 9) {
                String c = j.string();
                g.romCrc32 = c == null || c.length() == 0 ? null : c.toLowerCase();
            } else if (k == 10) g.romSize = j.number();
            else j.skip();
            j.commaUnlessEnd();
        }
    }

    // ---------------------------------------------------------------- 底层

    /** 按魔数判断要不要解压（不信扩展名）。 */
    private static InputStream gunzip(InputStream raw) throws IOException {
        BufferedInputStream buf = new BufferedInputStream(raw, 1 << 15);
        buf.mark(2);
        int a = buf.read(), b = buf.read();
        buf.reset();
        return (a == 0x1f && b == 0x8b) ? new GZIPInputStream(buf, 1 << 15) : buf;
    }
}
