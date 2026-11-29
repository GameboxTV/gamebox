package org.local.gamebox.provider;

import android.content.res.AssetManager;
import android.util.Log;

import org.local.gamebox.App;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Offline arcade catalog, parsed from assets bundled out of XiaoJi TV v1.1.8:
 *   drvrom.xml  — 2788 FBA driver names (the rom zip basenames)
 *   listcn.txt  — 2987 "driver","中文名" rows, GB18030 encoded
 *
 * Offline-first on purpose: the box's network cannot reach archive.org reliably,
 * so the download page must be able to list every playable driver without a
 * round trip. Downloads still resolve by driver name against the FBNeo set.
 */
public class ArcadeCatalog {
    private static final String TAG = "gamebox";

    private static boolean loaded = false;
    private static final List<String> names = new ArrayList<>();
    private static final Map<String, String> cn = new HashMap<>();
    /** board categories from drvrom.xml: driver -> board (CPS1/CPS2/NeoGeo/...) */
    private static final Map<String, String> board = new HashMap<>();

    /** Cheap streaming parse: <rom ID=..><name>x</name><board>y</board>... */
    private static void parseDrvRom(AssetManager am) throws Exception {
        InputStream in = am.open("drvrom.xml");
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        String line;
        String pendingName = null;
        while ((line = r.readLine()) != null) {
            String t = line.trim();
            String name = tag(t, "name");
            if (name != null) { pendingName = name; continue; }
            String b = tag(t, "board");
            if (b != null && pendingName != null) {
                names.add(pendingName);
                board.put(pendingName, b);
                pendingName = null;
            }
        }
        r.close();
    }

    private static String tag(String line, String name) {
        String open = "<" + name + ">";
        String close = "</" + name + ">";
        int a = line.indexOf(open);
        if (a < 0) return null;
        int b = line.indexOf(close, a);
        if (b < 0) return null;
        return line.substring(a + open.length(), b).trim();
    }

    /** listcn.txt is GB18030: driver,"中文名" — decode explicitly, not as UTF-8. */
    private static void parseCn(AssetManager am) throws Exception {
        InputStream in = am.open("listcn.txt");
        byte[] buf = new byte[(int) Math.min(in.available() + 16, 4 << 20)];
        int len = 0, n;
        byte[] chunk = new byte[8192];
        while ((n = in.read(chunk)) > 0) {
            if (len + n > buf.length) {
                byte[] bigger = new byte[buf.length * 2];
                System.arraycopy(buf, 0, bigger, 0, len);
                buf = bigger;
            }
            System.arraycopy(chunk, 0, buf, len, n);
            len += n;
        }
        in.close();
        String text = new String(buf, 0, len, "GB18030");
        String[] lines = text.split("\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.length() == 0) continue;
            int comma = line.indexOf(',');
            if (comma <= 0) continue;
            String key = line.substring(0, comma).trim();
            String val = line.substring(comma + 1).trim();
            if (val.startsWith("\"")) val = val.substring(1);
            if (val.endsWith("\"")) val = val.substring(0, val.length() - 1);
            if (key.length() > 0 && val.length() > 0) cn.put(key, val);
        }
    }

    public static List<String> drivers() {
        ensureLoaded();
        return names;
    }

    /** 中文标题，没有返回 null。 */
    public static String chineseName(String driver) {
        ensureLoaded();
        return driver == null ? null : cn.get(driver);
    }

    public static String boardOf(String driver) {
        ensureLoaded();
        return driver == null ? null : board.get(driver);
    }

    public static boolean contains(String driver) {
        ensureLoaded();
        return driver != null && names.contains(driver);
    }

    /**
     * 自己保证自己加载过。
     *
     * 以前这里靠别人先调 loadOnce(ctx)：只有 ArchiveOrgProvider.attach() 会调，
     * 而 attach 只有大厅和下载页调过。于是 Library 算中文名、设置页看板卡分类这类
     * 调用点，全都隐式依赖「你先打开过大厅」。
     */
    private static synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        if (App.ctx() == null) {
            Log.w(TAG, "arcade catalog: 没有 context，先当空表");
            return;
        }
        AssetManager am = App.ctx().getAssets();
        try {
            parseDrvRom(am);
        } catch (Exception e) {
            Log.w(TAG, "drvrom.xml: " + e);
        }
        try {
            parseCn(am);
        } catch (Exception e) {
            Log.w(TAG, "listcn.txt: " + e);
        }
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        Log.i(TAG, "arcade catalog: " + names.size() + " drivers, " + cn.size() + " cn names");
    }
}
