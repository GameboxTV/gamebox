package org.local.gamebox.scrape;

import android.os.Environment;

import java.io.File;

/** Filesystem layout of Game Box data (all under <sdcard>/GameBox). */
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

    public static File gamesDir(String platform) {
        File d = new File(sdcard(), "Games/" + platform);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File dbDir() {
        File d = new File(dataRoot(), "db");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File db(String platform) {
        return new File(dbDir(), platform + ".json");
    }
}
