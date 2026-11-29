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
                    .put("size", size);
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
    }
}
