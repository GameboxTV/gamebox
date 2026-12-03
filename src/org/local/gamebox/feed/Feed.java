package org.local.gamebox.feed;

import android.util.Log;

import org.local.gamebox.App;
import org.local.gamebox.Platform;
import org.local.gamebox.R;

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
 * 本地缓存目录：`filesDir/feeddata/manifest.json.gz` + `feed/<平台>.{i18n,games}.json.gz`。规范见 docs/feed.md。
 *
 * <p>---- 为什么拆成「清单 + 每平台一份」 ---- 单文件 4.4 MB，gzip 不能随机访问 —— 想读 ARCADE 也得解压并扫过前面所有平台的数据。
 * 拆开之后：切平台只读那一份（1.1 MB），内存里也只留当前平台；清单只有 260 字节， 设置页报「目录共几条」不用解析任何游戏。
 *
 * <p>---- 为什么手写解析器 ---- 见 {@link Json} 的类注释：官方 JsonReader 在这台盒子上走一遍 token 要 2.5 秒。
 *
 * <p>---- 失败的样子 ---- 只有一种情况整份拒绝：`schema` 不认识。其余错误（文件缺失、读不出来） 都只记日志 + 把 error 摆出来，能读到多少算多少。
 */
public final class Feed {
    private static final String TAG = "gamebox";
    private static final String SCHEMA = "gamebox.feed/v1";

    /** 清单文件名；也是每条内容源地址的最后一段。 */
    public static final String MANIFEST = "manifest.json.gz";

    /** 清单：整份 feed 的封皮，不含任何游戏。 */
    public static final class Manifest {
        /** 外部运行时组件（可选）；没有这一节 = 这个源不提供组件。 */
        public final java.util.List<Plugin> plugins = new java.util.ArrayList<>();

        public String id;

        /** 源自报的名字，仅在用户没给内容源起名时用作默认显示名（见 Source.displayName）。 */
        public String name;

        public String updatedAt;

        /** platform id → 分片的**绝对地址**（清单里写全，程序不拼接）。 */
        public final Map<String, String> i18nFiles = new HashMap<>();

        public final Map<String, String> gameFiles = new HashMap<>();
        public String romOrigin;
        public String coverOrigin;

        /** 0 = 正常；否则是给用户看的文案资源。 */
        public int errorRes;

        /** 给日志的技术细节（英文），不进界面。 */
        public String errorDetail;

        public String error() {
            android.content.Context c = App.ctx();
            return c == null || errorRes == 0 ? null : c.getString(errorRes);
        }
    }

    private static Manifest manifest;
    private static final Map<String, Feed> cache = new HashMap<>();

    private final Platform platform;
    private List<FeedGame> games = Collections.emptyList();
    private int errorRes;
    private String errorDetail;

    public String error() {
        android.content.Context c = App.ctx();
        return c == null || errorRes == 0 ? null : c.getString(errorRes);
    }

    /**
     * platform.id → 语言 tag → 规范名 → {@link I18n}。人类可读的东西只有这一个来源 （当前为显示名，以后加简介等字段也只往 {@link I18n}
     * 里加，不再新增分片）。
     */
    private static final Map<String, Map<String, Map<String, I18n>>> I18N = new HashMap<>();

    /**
     * 显示名的回退顺序：设备语言 → en → 规范名。
     *
     * <p>只认 feed 里实际存在的语言标签。中文按地区分简繁（港台用 zh-Hant）， 其它语言（日语、法语……）直接落到 en —— feed 目前只有 zh-Hans 与 en
     * 两套。
     */
    private static final String[] LANG_ORDER = resolveLangOrder();

    private static String[] resolveLangOrder() {
        java.util.Locale l = java.util.Locale.getDefault();
        if ("zh".equals(l.getLanguage())) {
            String country = l.getCountry();
            boolean traditional =
                    "TW".equals(country) || "HK".equals(country) || "MO".equals(country);
            return traditional ? new String[] {"zh-Hant", "en"} : new String[] {"zh-Hans", "en"};
        }
        return new String[] {"en"};
    }

    private Feed(Platform p) {
        this.platform = p;
    }

    /** 分片落地到本地缓存时的相对路径（清单里给的是绝对地址，本地布局归软件）。 */
    public static String localPath(String platformId, boolean i18n) {
        return "feed/" + platformId + (i18n ? ".i18n.json.gz" : ".games.json.gz");
    }

    // ---------------------------------------------------------------- 取

    public static synchronized Manifest manifest() {
        if (manifest == null) manifest = loadManifest();
        return manifest;
    }

    /**
     * 某平台的目录，第一次调用时解析并把结果留着。
     *
     * <p>同一平台只解析一次：大厅扫描、封面补图、后台预热可能同时要它， 各解析一遍既费时又互相抢 GC（实测会从 0.4 s 涨到 1.3 s）。 等的是「正在解析这份」的线程 ——
     * 它本来就是要这份数据，等是对的。
     */
    public static Feed of(Platform platform) {
        if (platform == null) {
            Feed f = new Feed(null);
            f.errorRes = R.string.feed_err_no_platform;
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
            synchronized (Feed.class) {
                cache.put(platform.id, f);
            }
            return f;
        }
    }

    /** i18n 里一条游戏的全部人类可读字段。缺哪个字段就是 null。 */
    public static final class I18n {
        /** 显示名（必填）。 */
        public String name;
    }

    private static final Map<String, Object> LOCKS = new HashMap<>();

    private static Object lockFor(String id) {
        synchronized (Feed.class) {
            Object o = LOCKS.get(id);
            if (o == null) {
                o = new Object();
                LOCKS.put(id, o);
            }
            return o;
        }
    }

    /** 丢掉全部缓存重新读（设置页的「校验下载目录」）。 */
    public static synchronized Manifest reload() {
        cache.clear();
        I18N.clear();
        manifest = null;
        return manifest();
    }

    public Platform platform() {
        return platform;
    }

    public String errorDetail() {
        return errorDetail;
    }

    public int size() {
        return games.size();
    }

    /**
     * 某平台的 i18n 表：语言 tag → 规范名 → {@link I18n}。第一次调用时才读（一份几十 KB 的 gz）。 大厅只靠它显示中文名 —— 不需要解析任何游戏条目。
     */
    public static Map<String, Map<String, I18n>> i18n(Platform platform) {
        if (platform == null) return Collections.emptyMap();
        synchronized (Feed.class) {
            Map<String, Map<String, I18n>> m = I18N.get(platform.id);
            if (m != null) return m;
        }
        synchronized (lockFor("i18n:" + platform.id)) {
            synchronized (Feed.class) {
                Map<String, Map<String, I18n>> m = I18N.get(platform.id);
                if (m != null) return m;
            }
            Map<String, Map<String, I18n>> m = loadI18n(platform);
            synchronized (Feed.class) {
                I18N.put(platform.id, m);
            }
            return m;
        }
    }

    /** 某个游戏某个语言的 i18n 条目；没有就 null。 */
    private static I18n entry(Platform platform, String gameName) {
        if (platform == null || gameName == null) return null;
        Map<String, Map<String, I18n>> all;
        try {
            all = i18n(platform);
        } catch (Exception e) {
            return null;
        }
        for (String tag : LANG_ORDER) {
            Map<String, I18n> table = all.get(tag);
            if (table == null) continue;
            I18n e = table.get(gameName);
            if (e != null && e.name != null && e.name.length() > 0) return e;
        }
        return null;
    }

    /** 这个平台的全部条目（按名字排序）。没有就是空表。 */
    public List<FeedGame> games() {
        return games;
    }

    public FeedGame find(String gameName) {
        if (gameName == null) return null;
        for (FeedGame g : games) if (gameName.equals(g.name)) return g;
        return null;
    }

    /** 显示名：zh-Hans → en → 规范名。名字只有 i18n 一个来源。 */
    public static String displayName(Platform platform, String gameName) {
        I18n e = entry(platform, gameName);
        return e == null || e.name == null || e.name.length() == 0 ? gameName : e.name;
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
            for (Map<String, I18n> table : i18n(platform).values()) {
                I18n e = table.get(g.name);
                String alt = e == null ? null : e.name;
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

    private static final Comparator<FeedGame> BY_SCORE =
            new Comparator<FeedGame>() {
                @Override
                public int compare(FeedGame a, FeedGame b) {
                    int d = a.score - b.score;
                    return d != 0 ? d : a.name.compareToIgnoreCase(b.name);
                }
            };

    // ---------------------------------------------------------------- 快捷方式（大多数调用点只用这些）

    // ---------------------------------------------------------------- 读

    private static final String[] MANIFEST_KEYS = {
        "feed",
        "schema",
        "id",
        "name",
        "updatedAt",
        "generator",
        "filter",
        "count",
        "platforms",
        "i18n",
        "games",
        "origins",
        "rom",
        "cover",
        "file",
        "plugins",
        "urls",
        "version",
        "package",
        "abi",
        "minSdk",
        "crc32",
        "size"
    };

    private static Manifest loadManifest() {
        long t0 = System.currentTimeMillis();
        if (!Source.hasCache()) {
            Manifest m = new Manifest();
            m.errorRes = R.string.feed_err_not_downloaded;
            return m;
        }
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
            m.errorRes = R.string.feed_err_read_failed;
            m.errorDetail = "manifest read failed: " + e;
            Log.w(TAG, m.errorDetail);
            return m;
        }
        Log.i(
                TAG,
                "feed manifest "
                        + m.id
                        + ": "
                        + m.gameFiles.size()
                        + " platforms, "
                        + (System.currentTimeMillis() - t0)
                        + " ms");
        return m;
    }

    /** 解析清单（从任意流）。安装新源时先用它校验，再决定要不要落盘。 */
    public static Manifest parseManifest(InputStream raw) {
        Manifest m = new Manifest();
        if (App.ctx() == null) {
            m.errorRes = R.string.feed_err_read_failed;
            return m;
        }
        try {
            Json j = Json.read(gunzip(raw));
            j.expect('{');
            while (!j.closed('}')) {
                int k = j.keyOf(MANIFEST_KEYS);
                if (k == 0) { // feed
                    j.expect('{');
                    while (!j.closed('}')) {
                        int f = j.keyOf(MANIFEST_KEYS);
                        if (f == 1) {
                            String s = j.string();
                            if (!SCHEMA.equals(s)) {
                                m.errorRes = R.string.feed_err_bad_schema;
                                m.errorDetail = "unknown schema: " + s;
                                return m;
                            }
                        } else if (f == 2) m.id = j.string();
                        else if (f == 3) m.name = j.string();
                        else if (f == 4) m.updatedAt = j.string();
                        else if (f == 8) readPlatforms(j, m);
                        else if (f == 11) readOrigins(j, m);
                        else if (f == 15) readPlugins(j, m);
                        else j.skip();
                        j.commaUnlessEnd();
                    }
                } else {
                    j.skip();
                }
                j.commaUnlessEnd();
            }
        } catch (Exception e) {
            m.errorRes = R.string.feed_err_read_failed;
            m.errorDetail = "manifest parse failed: " + e;
        }
        return m;
    }

    private static void readPlugins(Json j, Manifest m) throws IOException {
        j.expect('[');
        while (!j.closed(']')) {
            Plugin p = new Plugin();
            j.expect('{');
            while (!j.closed('}')) {
                int k = j.keyOf(MANIFEST_KEYS);
                if (k == 2) p.id = j.string();
                else if (k == 18) p.pkg = j.string();
                else if (k == 17) p.version = (int) j.number();
                else if (k == 16) p.urls = readUrls(j);
                else if (k == 22) p.size = j.number();
                else if (k == 21) p.crc32 = lower(j.string());
                else if (k == 19) p.abi = j.string();
                else if (k == 20) p.minSdk = (int) j.number();
                else j.skip();
                j.commaUnlessEnd();
            }
            if (p.id != null && p.pkg != null && p.urls != null && p.urls.length > 0) {
                m.plugins.add(p);
            }
            j.commaUnlessEnd();
        }
    }

    private static String lower(String s) {
        return s == null ? null : s.toLowerCase();
    }

    /** urls[]：按顺序的镜像。 */
    private static String[] readUrls(Json j) throws IOException {
        List<String> out = new ArrayList<>(2);
        j.expect('[');
        while (!j.closed(']')) {
            String u = j.string();
            if (u.length() > 0) out.add(u);
            j.commaUnlessEnd();
        }
        return out.toArray(new String[0]);
    }

    /** 按 id 取组件条目；源里没有就 null（不是错误）。 */
    public static Plugin plugin(String id) {
        Manifest m = manifest();
        if (m == null) return null;
        for (Plugin p : m.plugins) if (p.id.equals(id)) return p;
        return null;
    }

    private static void readPlatforms(Json j, Manifest m) throws IOException {
        j.expect('[');
        while (!j.closed(']')) {
            String id = null, i18n = null, games = null;
            j.expect('{');
            while (!j.closed('}')) {
                int k = j.keyOf(MANIFEST_KEYS);
                if (k == 2) id = j.string();
                else if (k == 9) i18n = j.string();
                else if (k == 10) games = j.string();
                else j.skip();
                j.commaUnlessEnd();
            }
            if (id != null && i18n != null && games != null) {
                m.i18nFiles.put(id, i18n);
                m.gameFiles.put(id, games);
            }
            j.commaUnlessEnd();
        }
    }

    private static void readOrigins(Json j, Manifest m) throws IOException {
        j.expect('{');
        while (!j.closed('}')) {
            int k = j.keyOf(MANIFEST_KEYS);
            if (k == 12) m.romOrigin = j.string(); // "rom"
            else if (k == 13) m.coverOrigin = j.string();
            else j.skip();
            j.commaUnlessEnd();
        }
    }

    private static final String[] PART_KEYS = {
        "feed",
        "schema",
        "id",
        "platform",
        "count",
        "i18n",
        "games",
        "name",
        "files",
        "crc32",
        "size",
        "urls",
        "rom",
        "cover",
        "file",
        "controls"
    };

    /** 条目（url / crc / 封面 / 内层 rom）。下载页要它，大厅不要。 */
    private static Feed load(Platform p) {
        Feed f = new Feed(p);
        Manifest m = manifest();
        if (m.errorRes != 0) {
            f.errorRes = m.errorRes;
            f.errorDetail = m.errorDetail;
            return f;
        }
        if (!m.gameFiles.containsKey(p.id)) {
            f.errorRes = R.string.feed_err_no_platform_data;
            f.errorDetail = "platform missing from manifest: " + p.id;
            return f;
        }
        String file = localPath(p.id, false);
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
            Collections.sort(
                    f.games,
                    new Comparator<FeedGame>() {
                        @Override
                        public int compare(FeedGame a, FeedGame b) {
                            return a.name.compareToIgnoreCase(b.name);
                        }
                    });
            Log.i(
                    TAG,
                    "feed "
                            + p.id
                            + " entries: "
                            + f.games.size()
                            + " entries, "
                            + (System.currentTimeMillis() - t0)
                            + " ms");
        } catch (Exception e) {
            f.errorRes = R.string.feed_err_platform_read;
            f.errorDetail = "platform " + p.id + " read failed: " + e;
            Log.w(TAG, f.errorDetail);
        }
        return f;
    }

    /** i18n 表：一层语言 → 规范名 → {"name": "…"}。大厅和本地搜索都读它。 */
    private static Map<String, Map<String, I18n>> loadI18n(Platform p) {
        Map<String, Map<String, I18n>> out = new HashMap<>();
        Manifest m = manifest();
        if (m.errorRes != 0) {
            Log.w(TAG, "i18n skipped: " + m.errorDetail);
            return out;
        }
        if (!m.i18nFiles.containsKey(p.id)) return out;
        String file = localPath(p.id, true);
        long t0 = System.currentTimeMillis();
        try {
            Json j = Json.read(gunzip(Source.open(file)));
            j.expect('{');
            while (!j.closed('}')) {
                int k = j.keyOf(PART_KEYS);
                if (k == 5) readI18n(j, out); // "i18n"
                else j.skip();
                j.commaUnlessEnd();
            }
            int n = 0;
            for (Map<String, I18n> t : out.values()) n += t.size();
            Log.i(
                    TAG,
                    "feed "
                            + p.id
                            + " i18n: "
                            + n
                            + " entries, "
                            + (System.currentTimeMillis() - t0)
                            + " ms");
        } catch (Exception e) {
            Log.w(TAG, "platform " + p.id + " i18n read failed: " + e);
        }
        return out;
    }

    /** i18n{}：语言 → 规范名 → {"name": "…"}（不认识的字段跳过，方便以后扩字段）。 */
    private static void readI18n(Json j, Map<String, Map<String, I18n>> out) throws IOException {
        j.expect('{');
        while (!j.closed('}')) {
            String lang = j.key();
            Map<String, I18n> games = new HashMap<>();
            j.expect('{');
            while (!j.closed('}')) {
                String game = j.key();
                I18n e = new I18n();
                j.expect('{');
                while (!j.closed('}')) {
                    String field = j.key();
                    if ("name".equals(field)) e.name = j.string();
                    else j.skip();
                    j.commaUnlessEnd();
                }
                if (e.name != null && e.name.length() > 0) games.put(game, e);
                j.commaUnlessEnd();
            }
            if (!games.isEmpty()) out.put(lang, games);
            j.commaUnlessEnd();
        }
    }

    private static void readHeader(Json j, Platform p) throws IOException {
        j.expect('{');
        while (!j.closed('}')) {
            int k = j.keyOf(PART_KEYS);
            if (k == 1) { // schema
                String s = j.string();
                if (!SCHEMA.equals(s)) throw new IOException("unknown schema: " + s);
            } else if (k == 3) { // platform
                String s = j.string();
                if (!p.id.equals(s)) throw new IOException("platform mismatch: " + s);
            } else {
                j.skip(); // count / updatedAt / id：清单里已经有了
            }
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
                else if (k == 15) g.remap = readControls(j);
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

    /** controls{}：{"1P": [[游戏键, 设备键], …], "2P": […]} 纯键码对键码，没有名字；不提供就是"这个游戏不改键"。 */
    private static java.util.Map<String, int[][]> readControls(Json j) throws IOException {
        java.util.Map<String, int[][]> out = new java.util.LinkedHashMap<>();
        j.expect('{');
        while (!j.closed('}')) {
            String player = j.key();
            int[][] pairs = readPairs(j);
            if (pairs.length > 0) out.put(player, pairs);
            j.commaUnlessEnd();
        }
        return out;
    }

    /** 一组 = [游戏键, 设备键]，恰好两个数；不是两个（或不是正数）就丢这一组。 */
    private static int[][] readPairs(Json j) throws IOException {
        java.util.List<int[]> list = new java.util.ArrayList<>();
        j.expect('[');
        while (!j.closed(']')) {
            j.expect('[');
            int a = 0, b = 0, n = 0;
            while (!j.closed(']')) {
                int v = (int) j.number();
                if (n == 0) a = v;
                else if (n == 1) b = v;
                n++;
                j.commaUnlessEnd();
            }
            if (n == 2 && a > 0 && b > 0) list.add(new int[] {a, b});
            j.commaUnlessEnd();
        }
        return list.toArray(new int[list.size()][]);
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
