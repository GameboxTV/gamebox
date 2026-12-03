package org.local.gamebox;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.local.gamebox.ui.ApkInstall;

/** 从 GitHub Releases 检查更新。 */
public final class Update {
    private static final String API =
            "https://api.github.com/repos/GameboxTV/gamebox/releases/latest";

    /** 一次检查的结果。 */
    public static final class Info {
        public String tag = "";
        public int code;
        public String url;
        public long size;
    }

    private Update() {}

    /** 同步请求最新 release；调用方自己起线程。 */
    public static Info check() throws Exception {
        String json = Net.getText(API, 15000);
        if (json == null) {
            throw new Fail(Fail.Kind.NOT_FOUND, "no published release");
        }
        JSONObject o = new JSONObject(json);
        Info info = new Info();
        info.tag = o.optString("tag_name", "");
        info.code = codeOf(info.tag);
        JSONArray assets = o.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.optJSONObject(i);
                if (a == null) {
                    continue;
                }
                if (!a.optString("name", "").endsWith(".apk")) {
                    continue;
                }
                info.url = a.optString("browser_download_url", "");
                info.size = a.optLong("size", 0);
                break;
            }
        }
        if (info.url == null || info.url.length() == 0) {
            throw new Fail(Fail.Kind.NOT_FOUND, "release has no apk asset");
        }
        Log.i("gamebox", "update check: latest " + info.tag + " (code " + info.code + ")");
        return info;
    }

    /** v0.6.0 -> 600，和 CI 里的 versionCode 规则一致。 */
    static int codeOf(String tag) {
        String v = tag.startsWith("v") ? tag.substring(1) : tag;
        String[] p = v.split("\\.");
        try {
            return Integer.parseInt(p[0]) * 10000
                    + (p.length > 1 ? Integer.parseInt(p[1]) : 0) * 100
                    + (p.length > 2 ? Integer.parseInt(p[2]) : 0);
        } catch (Exception e) {
            return 0;
        }
    }

    public static int installedCode(Context c) {
        return packageInfo(c).versionCode;
    }

    public static String installedName(Context c) {
        String name = packageInfo(c).versionName;
        return name == null ? "?" : name;
    }

    private static android.content.pm.PackageInfo packageInfo(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException("package not found");
        }
    }

    /** 下载新版本并拉起系统安装框。 */
    public static void install(Activity from, Info info) {
        ApkInstall.fetch(
                from,
                new String[] {info.url},
                info.size,
                null,
                "gamebox-" + info.tag + ".apk",
                from.getString(R.string.update_new_version));
    }
}
