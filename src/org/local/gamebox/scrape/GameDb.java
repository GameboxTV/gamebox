package org.local.gamebox.scrape;

import org.json.JSONObject;
import org.local.gamebox.Platform;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.PrintWriter;
import java.util.HashMap;
import java.util.Map;

/**
 * 每平台一份的元数据存储：romBase -> GameEntry 的几个字段（JSON）。
 *
 * <p>只给 Library 用，所以是 package-private 的 —— 界面层想改东西只能走 Library， 这样「改了要存盘」这件事不可能被漏掉。
 */
class GameDb {
    private static final Map<String, Map<String, JSONObject>> cache = new HashMap<>();

    private static synchronized Map<String, JSONObject> load(Platform platform) {
        Map<String, JSONObject> m = cache.get(platform.id);
        if (m != null) return m;
        m = new HashMap<>();
        File f = Files.db(platform);
        if (f.exists()) {
            try {
                BufferedReader r = new BufferedReader(new FileReader(f));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
                r.close();
                JSONObject root = new JSONObject(sb.toString());
                java.util.Iterator<String> it = root.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    m.put(k, root.getJSONObject(k));
                }
            } catch (Exception ignored) {
            }
        }
        cache.put(platform.id, m);
        return m;
    }

    static synchronized JSONObject get(Platform platform, String romBase) {
        return load(platform).get(romBase);
    }

    static synchronized void put(Platform platform, String romBase, GameEntry g) {
        load(platform).put(romBase, g.toJson());
    }

    static synchronized int count(Platform platform) {
        return load(platform).size();
    }

    static synchronized void remove(Platform platform, String romBase) {
        if (romBase == null) return;
        if (load(platform).remove(romBase) != null) save(platform);
    }

    static synchronized void save(Platform platform) {
        Map<String, JSONObject> m = load(platform);
        try {
            JSONObject root = new JSONObject();
            for (Map.Entry<String, JSONObject> e : m.entrySet()) root.put(e.getKey(), e.getValue());
            PrintWriter w = new PrintWriter(Files.db(platform));
            w.print(root.toString());
            w.close();
        } catch (Exception ignored) {
        }
    }

    /**
     * 清空一个平台的元数据：内存和文件一起清。
     *
     * <p>以前设置页直接 `Files.db(p).delete()` 删文件，内存里的 map 还留着， 于是重新刮削时又把旧数据原样写回文件 —— 「清库」根本没清掉。
     */
    static synchronized void reset(Platform platform) {
        cache.put(platform.id, new HashMap<String, JSONObject>());
        File f = Files.db(platform);
        if (f.exists()) f.delete();
    }

    /** 把存着的元数据套到刚扫出来的条目上。 */
    static void hydrate(GameEntry g) {
        JSONObject o = get(g.platform, g.romBase);
        if (o != null) GameEntry.apply(g, o);
    }

    static void store(GameEntry g) {
        put(g.platform, g.romBase, g);
        save(g.platform);
    }
}
