package org.local.gamebox;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

/** User-selectable primary color theme (Material-style presets). */
public class Theme {
    public static final String[] NAMES  = {"amber",  "cyan",   "violet", "green",  "red"};
    public static final String[] LABELS = {"琥珀橙", "青",     "紫罗兰", "松绿",   "珊瑚红"};
    private static final int[][] PRESETS = {
        // primary,      strong,      dim(bg tint),  glow,        border,     onPrimary
        {0xFFF5A623, 0xFFF77F00, 0x1FF5A623, 0x47F5A623, 0xFF5A4A2C, 0xFF14161A},
        {0xFF4FC3F7, 0xFF039BE5, 0x1F4FC3F7, 0x474FC3F7, 0xFF2C4A5A, 0xFF0D1014},
        {0xFFB39DDB, 0xFF7E57C2, 0x1FB39DDB, 0x47B39DDB, 0xFF453A5E, 0xFF14101D},
        {0xFF81C784, 0xFF43A047, 0x1F81C784, 0x4781C784, 0xFF2C4A34, 0xFF0D140E},
        {0xFFE57373, 0xFFE53935, 0x1FE57373, 0x47E57373, 0xFF5E2C2C, 0xFF1A0D0D},
    };

    // fixed neutrals (not theme-dependent)
    public static final int BG0 = 0xFF0D1014, BG1 = 0xFF101216, BG2 = 0xFF1B1F26, BG3 = 0xFF232A33;
    public static final int TEXT = 0xFFE8E6E3, TEXT2 = 0xFF9AA3AF, TEXT3 = 0xFF5F6875;
    public static final int OK = 0xFF7BA889, OK_BORDER = 0xFF2C4A34;

    public int primary, strong, dim, glow, border, onPrimary, index;

    private Theme(int i) {
        index = i;
        int[] p = PRESETS[i];
        primary = p[0]; strong = p[1]; dim = p[2]; glow = p[3]; border = p[4]; onPrimary = p[5];
    }

    public static Theme at(int index) { return new Theme(index); }

    public static Theme load(Context c) {
        String name = prefs(c).getString("theme", "amber");
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(name)) return new Theme(i);
        return new Theme(0);
    }

    public static void save(Context c, int index) {
        prefs(c).edit().putString("theme", NAMES[index]).commit();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("gamebox", 0);
    }
}
