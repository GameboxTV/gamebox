package org.local.gamebox.feed;

import android.content.res.AssetManager;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.Log;

import org.local.gamebox.App;
import org.local.gamebox.Platform;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * 内置目录：`assets/gamebox-feed.json.gz` 的内存形态。
 *
 * 这是「网上有什么、怎么下」的唯一入口。手机/盒子里没有第二份目录。
 * 规范见 docs/feed.md；口径由 docs/adr/0001..0006 定。
 *
 * ---- 为什么是流式 ----
 * 原文 3 MB。`new JSONObject(整串)` 在这台 2014 年的 Cortex-A7 上要先把 3 MB 变成
 * 一个 String、再建一棵几万个结点的树，内存和耗时都吃不下。JsonReader 顺着文档走，
 * 走完只留下我们要的两样东西：每条一个 FeedGame，和一个 i18n 表。
 *
 * ---- 为什么一次读全部平台 ----
 * 试过「按平台过滤、只物化当前平台」，但 i18n 在文档里排在 games 前面，
 * 每换一个平台就要重新解压重读整份文件（4 个平台 = 4 次）。一次读完大约是
 * 3.6 MB 的堆，换来一次 0.5 秒的解析，之后切平台是零成本。
 *
 * ---- 失败的样子 ----
 * 只有一种情况整份拒绝：`schema` 不认识（ADR-0005）。其余错误（文件读不出来、
 * count 对不上）都只是记日志 + 把 error 摆出来，能读到多少算多少。
 */
public final class Feed {
    private static final String TAG = "gamebox";
    private static final String FILE = "gamebox-feed.json.gz";
    private static final String SCHEMA = "gamebox.feed/v1";

    private static Feed current;

    private String schema, id, updatedAt;
    private int declaredCount;
    private String error;

    /** platform.id → 条目（按名字排序）。 */
    private final Map<String, List<FeedGame>> byPlatform = new HashMap<>();
    /** 语言 tag → platform.id → 规范名 → 本地化名。加一种语言＝feed 里多一个键。 */
    private final Map<String, Map<String, Map<String, String>>> langs = new HashMap<>();
    /** 显示名的回退顺序：当前界面语言 → en → 规范名。 */
    private static final String[] LANG_ORDER = {"zh-Hans", "en"};
    /** 第一个用得上 url 的 scheme://host，连通性检查用。 */
    private String origin;
    private String coverOrigin;

    private Feed() { }

    // ---------------------------------------------------------------- 取

    /** 内置 feed，进程内只解析一次。第一次调用会阻塞（后台线程里调）。 */
    public static synchronized Feed bundled() {
        if (current == null) current = load();
        return current;
    }

    /** 丢掉缓存重读一遍（设置页的「校验下载目录」）。 */
    public static synchronized Feed reload() {
        current = load();
        return current;
    }

    /** null = 正常；非 null = 整份或部分读不出来的原因。 */
    public String error() { return error; }

    public String id() { return id; }
    /** 内容时间戳（"2026-11-29T17:32:48Z"），没有则 null。 */
    public String updatedAt() { return updatedAt; }
    /** 实际装进来多少条（所有平台）。 */
    public int size() {
        int n = 0;
        for (List<FeedGame> l : byPlatform.values()) n += l.size();
        return n;
    }

    /** 一个平台的全部条目。没有就是空表，不返回 null。 */
    public List<FeedGame> games(Platform platform) {
        if (platform == null) return Collections.emptyList();
        List<FeedGame> l = byPlatform.get(platform.id);
        return l == null ? Collections.<FeedGame>emptyList() : l;
    }

    public FeedGame find(Platform platform, String gameName) {
        if (platform == null || gameName == null) return null;
        for (FeedGame g : games(platform)) if (gameName.equals(g.name)) return g;
        return null;
    }

    /**
     * 显示名：zh-Hans → en → 规范名。
     *
     * 名字只有这一个来源（feed 的 i18n 段）。街机的 name 是驱动名（mslug），
     * en 那层给的是官方名（Metal Slug - Super Vehicle-001），所以中文缺了也不会露出驱动名。
     */
    public String displayName(Platform platform, String gameName) {
        if (platform == null || gameName == null) return gameName;
        for (String tag : LANG_ORDER) {
            Map<String, Map<String, String>> perPlatform = langs.get(tag);
            if (perPlatform == null) continue;
            Map<String, String> table = perPlatform.get(platform.id);
            if (table == null) continue;
            String v = table.get(gameName);
            if (v != null && v.length() > 0) return v;
        }
        return gameName;
    }

    /** "https://archive.org"。探活时用；认不出来返回 null。 */
    public String origin() { return origin; }

    /** 封面图所在的主机（"https://fastly.jsdelivr.net"），探活时用。 */
    public String coverOrigin() { return coverOrigin; }

    /**
     * 按名字搜一个平台。规范名和每种语言的名字都参与匹配。
     * 排序：精确基名 > 精确本地化名 > 基名前缀 > 本地化名前缀 >
     * 名字前缀 > 词按序出现 > 子串；同档短的先。
     */
    public List<FeedGame> search(Platform platform, String query, int limit) {
        List<FeedGame> out = new ArrayList<>();
        String q = query == null ? "" : query.trim();
        String fq = Name.fold(q);
        if (fq.length() == 0) return out;
        String[] terms = q.split("\\s+");
        for (FeedGame g : games(platform)) {
            // 每种语言的名字都算一遍（中文名、英文官方名都能搜到），取最好的那个
            int best = Name.rank(g, null, fq, terms);
            for (Map<String, Map<String, String>> perPlatform : langs.values()) {
                Map<String, String> table = perPlatform.get(platform.id);
                if (table == null) continue;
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

    // ---------------------------------------------------------------- 读

    private static Feed load() {
        Feed f = new Feed();
        if (App.ctx() == null) {
            f.error = "没有 context";
            return f;
        }
        long t0 = System.currentTimeMillis();
        InputStream in = null;
        try {
            in = open(App.ctx().getAssets());
            f.parse(in);
        } catch (UnknownSchema e) {
            f.error = "不认识的 schema：" + e.tag + "（只认 " + SCHEMA + "）";
            f.byPlatform.clear();
        } catch (Exception e) {
            f.error = "目录读取失败：" + e;
        } finally {
            close(in);
        }
        if (f.error == null && f.declaredCount != 0 && f.declaredCount != f.size()) {
            Log.w(TAG, "feed: count 写的是 " + f.declaredCount + "，实际 " + f.size());
        }
        Log.i(TAG, "feed " + f.id + ": " + f.size() + " 条，名字 " + f.nameCount()
                + " 条，解析 " + (System.currentTimeMillis() - t0) + " ms"
                + (f.error == null ? "" : "，问题：" + f.error));
        return f;
    }

    private int nameCount() {
        int n = 0;
        for (Map<String, Map<String, String>> perPlatform : langs.values()) {
            for (Map<String, String> m : perPlatform.values()) n += m.size();
        }
        return n;
    }

    /** 按魔数判断要不要解压（不信扩展名）。 */
    private static InputStream open(AssetManager am) throws IOException {
        InputStream raw = am.open(FILE);
        BufferedInputStream buf = new BufferedInputStream(raw, 1 << 15);
        buf.mark(2);
        int a = buf.read(), b = buf.read();
        buf.reset();
        return (a == 0x1f && b == 0x8b) ? new GZIPInputStream(buf, 1 << 15) : buf;
    }

    private static void close(InputStream in) {
        if (in != null) try { in.close(); } catch (IOException ignored) { }
    }

    private void parse(InputStream in) throws IOException {
        JsonReader r = new JsonReader(new InputStreamReader(in, "UTF-8"));
        boolean sawSchema = false;
        r.beginObject();
        while (r.hasNext()) {
            String k = r.nextName();
            if ("feed".equals(k)) sawSchema = readMeta(r);
            else if ("i18n".equals(k)) readI18n(r);
            else if ("games".equals(k)) readGames(r);
            else r.skipValue();
        }
        r.endObject();
        if (!sawSchema) throw new UnknownSchema(String.valueOf(schema));
        if (schema != null && !SCHEMA.equals(schema)) throw new UnknownSchema(schema);
        for (List<FeedGame> l : byPlatform.values()) {
            Collections.sort(l, new Comparator<FeedGame>() {
                @Override public int compare(FeedGame a, FeedGame b) {
                    return a.name.compareToIgnoreCase(b.name);
                }
            });
        }
    }

    /** 封皮。返回是否读到了 schema 字段。 */
    private boolean readMeta(JsonReader r) throws IOException {
        boolean saw = false;
        r.beginObject();
        while (r.hasNext()) {
            String k = r.nextName();
            if ("schema".equals(k)) { schema = str(r); saw = schema != null; }
            else if ("id".equals(k)) id = str(r);
            else if ("updatedAt".equals(k)) updatedAt = str(r);
            else if ("name".equals(k)) r.skipValue();
            else if ("generator".equals(k) || "filter".equals(k)) r.skipValue();
            else if ("count".equals(k)) declaredCount = num(r);
            else r.skipValue();
        }
        r.endObject();
        return saw;
    }

    /** 每种语言照单全收：feed 里加语言就是多一个键，app 不用改。 */
    private void readI18n(JsonReader r) throws IOException {
        r.beginObject();
        while (r.hasNext()) {
            String lang = r.nextName();
            boolean keep = lang != null && lang.length() > 0;
            r.beginObject();
            Map<String, Map<String, String>> perPlatform = new HashMap<>();
            while (r.hasNext()) {
                String k = r.nextName();
                if (!keep || !"names".equals(k)) { r.skipValue(); continue; }
                r.beginObject();
                while (r.hasNext()) {
                    String pid = r.nextName();
                    Map<String, String> table = new HashMap<>();
                    r.beginObject();
                    while (r.hasNext()) {
                        String key = r.nextName();
                        String val = str(r);
                        if (val != null && val.length() > 0) table.put(key, val);
                    }
                    r.endObject();
                    perPlatform.put(pid, table);
                }
                r.endObject();
            }
            r.endObject();
            if (keep) langs.put(lang, perPlatform);
        }
        r.endObject();
    }

    private void readGames(JsonReader r) throws IOException {
        r.beginArray();
        while (r.hasNext()) {
            Draft d = new Draft();
            String pid = null, gname = null;
            r.beginObject();
            while (r.hasNext()) {
                String k = r.nextName();
                if ("platform".equals(k)) pid = str(r);
                else if ("name".equals(k)) gname = str(r);
                else if ("files".equals(k)) readFiles(r, d);
                else if ("rom".equals(k)) readRom(r, d);
                else if ("cover".equals(k)) d.cover = str(r);
                else r.skipValue();
            }
            r.endObject();
            Platform p = Platform.of(pid);
            if (p == null) {
                Log.w(TAG, "feed: 不认识的平台 " + pid + "，丢弃 " + gname);
                continue;
            }
            if (gname == null || gname.length() == 0 || d.urls.isEmpty()) continue;
            FeedGame g = new FeedGame();
            g.platform = p;
            g.name = gname;
            g.urls = d.urls.toArray(new String[0]);
            g.crc32 = d.crc32;
            g.size = d.size;
            g.romFile = d.romFile;
            g.romCrc32 = d.romCrc;
            g.romSize = d.romSize;
            g.cover = d.cover;
            List<FeedGame> list = byPlatform.get(p.id);
            if (list == null) {
                list = new ArrayList<>();
                byPlatform.put(p.id, list);
            }
            list.add(g);
            if (origin == null) origin = originOf(g.urls[0]);
            if (coverOrigin == null && g.cover != null) coverOrigin = originOf(g.cover);
        }
        r.endArray();
    }

    /** files[] 是同一份数据的镜像：url 取并集（按顺序），crc/size 认第一个给了的。 */
    private void readFiles(JsonReader r, Draft d) throws IOException {
        r.beginArray();
        while (r.hasNext()) {
            r.beginObject();
            while (r.hasNext()) {
                String k = r.nextName();
                if ("urls".equals(k)) {
                    r.beginArray();
                    while (r.hasNext()) {
                        String u = str(r);
                        if (u != null && u.length() > 0) d.urls.add(u);
                    }
                    r.endArray();
                } else if ("crc32".equals(k)) {
                    String c = str(r);
                    if (d.crc32 == null && c != null && c.length() > 0) d.crc32 = c.toLowerCase();
                } else if ("size".equals(k)) {
                    int n = num(r);
                    if (d.size == 0 && n > 0) d.size = n;
                } else r.skipValue();
            }
            r.endObject();
        }
        r.endArray();
    }

    private void readRom(JsonReader r, Draft d) throws IOException {
        r.beginObject();
        while (r.hasNext()) {
            String k = r.nextName();
            if ("file".equals(k)) d.romFile = str(r);
            else if ("crc32".equals(k)) {
                String c = str(r);
                d.romCrc = c == null || c.length() == 0 ? null : c.toLowerCase();
            } else if ("size".equals(k)) d.romSize = num(r);
            else r.skipValue();
        }
        r.endObject();
    }

    private static String originOf(String url) {
        int at = url.indexOf("://");
        if (at < 0) return null;
        int slash = url.indexOf('/', at + 3);
        return slash < 0 ? url : url.substring(0, slash);
    }

    /** 下一个 token 当字符串读；null / 对象 / 数组都安全跳过。 */
    private static String str(JsonReader r) throws IOException {
        JsonToken t = r.peek();
        if (t == JsonToken.NULL) { r.nextNull(); return null; }
        if (t == JsonToken.STRING || t == JsonToken.NUMBER) return r.nextString();
        r.skipValue();
        return null;
    }

    /** 下一个 token 当整数读（JSON 里可能写 129656，也可能写 "129656"）。 */
    private static int num(JsonReader r) throws IOException {
        String s = str(r);
        if (s == null) return 0;
        try {
            return (int) Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static final class Draft {
        final List<String> urls = new ArrayList<>(2);
        String crc32;
        long size;
        String romFile;
        String romCrc;
        long romSize;
        String cover;
    }

    private static final class UnknownSchema extends IOException {
        final String tag;
        UnknownSchema(String tag) { this.tag = tag; }
    }
}
