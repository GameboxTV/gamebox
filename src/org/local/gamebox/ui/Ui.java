package org.local.gamebox.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;

/** Shared UI helpers: density, drawables, icon font. */
public class Ui {
    private static float density = 1f;
    private static Typeface icons;

    public static void init(Context c) {
        density = c.getResources().getDisplayMetrics().density;
    }

    public static int dp(int v) {
        return (int) (v * density + 0.5f);
    }

    public static Typeface icons(Context c) {
        if (icons == null)
            icons = Typeface.createFromAsset(c.getAssets(), "fonts/MaterialIcons-Regular.ttf");
        return icons;
    }

    public static GradientDrawable round(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    public static GradientDrawable card(int fill, int radiusDp, int strokeColor) {
        GradientDrawable d = round(fill, radiusDp);
        if (strokeColor != 0) d.setStroke(dp(2), strokeColor);
        return d;
    }

    /** Focus ring animation shared by every focusable card/row. */
    public static void focusAnim(View v, boolean has, int primary) {
        v.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f).setDuration(120).start();
    }

    public static ViewGroup decor(Activity a) {
        return (ViewGroup) a.getWindow().getDecorView();
    }
}
