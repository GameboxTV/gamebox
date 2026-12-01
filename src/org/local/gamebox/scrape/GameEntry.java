package org.local.gamebox.scrape;

import org.json.JSONObject;
import org.local.gamebox.Platform;

import java.io.File;

/** Game entry = one local ROM file + persistent metadata. */
public class GameEntry {
    public File file;
    public Platform platform;
    public String romBase;     // inner rom name w/o extension == thumbnail key
    public String customName;  // user rename (display name override)
    public String title;       // catalog-provided title (e.g. arcade Chinese name)
    public String coverState = "none";  // none | ok | missing
    public long lastPlayed;    // epoch ms, 0 = never
    public long size;
    /** 玩家改过的按键：玩家("1P"/"2P") -> 一组一组 [游戏键, 设备键]，覆盖 feed 的值。 */
    public java.util.Map<String, int[][]> remap;

    public String displayName() {
        if (customName != null && customName.length() > 0) return customName;
        if (title != null && title.length() > 0) return title;
        return stripExt(file.getName());
    }

    public static String stripExt(String n) {
        int i = n.lastIndexOf('.');
        return i > 0 ? n.substring(0, i) : n;
    }

    public JSONObject toJson() {
        try {
            return new JSONObject()
                    .put("customName", customName == null ? "" : customName)
                    .put("coverState", coverState)
                    .put("lastPlayed", lastPlayed)
                    .put("size", size)
                    .put("remap", remapJson());
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public static void apply(GameEntry g, JSONObject o) {
        if (o == null) return;
        String c = o.optString("customName", "");
        if (c.length() > 0) g.customName = c;
        g.coverState = o.optString("coverState", "none");
        g.lastPlayed = o.optLong("lastPlayed", 0);
        g.remap = parseRemap(o.optJSONObject("remap"));
    }

    /** remap -> JSON：{"1P":[[20,96],[32,97]]}。 */
    private org.json.JSONObject remapJson() {
        org.json.JSONObject out = new org.json.JSONObject();
        if (remap == null) return out;
        try {
            for (java.util.Map.Entry<String, int[][]> e : remap.entrySet()) {
                org.json.JSONArray a = new org.json.JSONArray();
                for (int[] pair : e.getValue()) {
                    org.json.JSONArray one = new org.json.JSONArray();
                    one.put(pair[0]);
                    one.put(pair[1]);
                    a.put(one);
                }
                out.put(e.getKey(), a);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static java.util.Map<String, int[][]> parseRemap(org.json.JSONObject o) {
        if (o == null) return null;
        java.util.Map<String, int[][]> out = new java.util.LinkedHashMap<>();
        java.util.Iterator<String> keys = o.keys();
        while (keys.hasNext()) {
            String player = keys.next();
            org.json.JSONArray a = o.optJSONArray(player);
            if (a == null) continue;
            java.util.List<int[]> list = new java.util.ArrayList<>();
            for (int i = 0; i < a.length(); i++) {
                org.json.JSONArray one = a.optJSONArray(i);
                if (one == null || one.length() != 2) continue;   // 不是一组两个：丢掉
                int gameKey = one.optInt(0, 0);
                int devKey = one.optInt(1, 0);
                if (gameKey > 0 && devKey > 0) list.add(new int[]{gameKey, devKey});
            }
            if (!list.isEmpty()) out.put(player, list.toArray(new int[list.size()][]));
        }
        return out.isEmpty() ? null : out;
    }
}
