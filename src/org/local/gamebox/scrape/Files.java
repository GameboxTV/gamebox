package org.local.gamebox.scrape;

import android.os.Environment;

import org.local.gamebox.Platform;

import java.io.File;

/** 文件目录布局（全在 &lt;sdcard&gt; 下）。哪个平台放哪里，由 Platform 决定；这里只管拼路径。 */
public class Files {
    public static File sdcard() {
        File base = Environment.getExternalStorageDirectory();
        if (!new File(base, "Games").isDirectory()) base = new File("/mnt/sdcard");
        return base;
    }

    public static File dataRoot() {
        File d = new File(sdcard(), "GameBox");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File gamesDir(Platform platform) {
        File d = new File(sdcard(), "Games/" + platform.id);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File dbDir() {
        File d = new File(dataRoot(), "db");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File db(Platform platform) {
        return new File(dbDir(), platform.id + ".json");
    }
}
