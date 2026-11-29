package org.local.gamebox.scrape;

import org.json.JSONObject;
import org.local.gamebox.Platform;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.PrintWriter;
import java.util.HashMap;
import java.util.Map;

/** Persistent per-platform metadata database: romBase -> GameEntry fields (JSON). */
public class GameDb {
    private static final Map<String, Map<String, JSONObject>> cache = new HashMap<>();

    private static Map<String, JSONObject> load(Platform platform) {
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
            } catch (Exception ignored) {}
        }
        cache.put(platform.id, m);
        return m;
    }

    public static JSONObject get(Platform platform, String romBase) {
        return load(platform).get(romBase);
    }

    public static void put(Platform platform, String romBase, GameEntry g) {
        load(platform).put(romBase, g.toJson());
    }

    public static synchronized void save(Platform platform) {
        Map<String, JSONObject> m = load(platform);
        try {
            JSONObject root = new JSONObject();
            for (Map.Entry<String, JSONObject> e : m.entrySet()) root.put(e.getKey(), e.getValue());
            PrintWriter w = new PrintWriter(Files.db(platform));
            w.print(root.toString());
            w.close();
        } catch (Exception ignored) {}
    }

    /** Apply stored metadata onto a freshly scanned entry. */
    public static void hydrate(GameEntry g) {
        JSONObject o = get(g.platform, g.romBase);
        if (o != null) GameEntry.apply(g, o);
    }

    public static void store(GameEntry g) {
        put(g.platform, g.romBase, g);
        save(g.platform);
    }
}
