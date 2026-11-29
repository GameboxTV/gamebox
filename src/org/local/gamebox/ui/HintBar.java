package org.local.gamebox.ui;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.local.gamebox.Theme;

/** 底部提示条：彩色键帽 + 文字。颜色取自 {@link Theme}。 */
public class HintBar {
    public static View build(Activity a, String[][] hints) {
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(24), Ui.dp(8), Ui.dp(24), Ui.dp(10));
        bar.setBackgroundColor(Theme.BG0);
        for (String[] h : hints) {
            bar.addView(key(a, h[0], colorFor(h[0])));
            bar.addView(label(a, h[1]));
        }
        return bar;
    }

    private static int colorFor(String key) {
        if ("A".equals(key)) return Theme.KEY_A;
        if ("B".equals(key)) return Theme.KEY_B;
        if ("X".equals(key)) return Theme.KEY_X;
        if ("Y".equals(key)) return Theme.KEY_Y;
        return Theme.KEY_NEUTRAL;
    }

    private static View key(Activity a, String text, int color) {
        TextView k = new TextView(a);
        k.setText(text);
        k.setTextSize(12);
        k.setTextColor(0xFFFFFFFF);
        k.getPaint().setFakeBoldText(true);
        k.setBackgroundDrawable(Ui.round(color, 13));
        k.setPadding(Ui.dp(8), Ui.dp(3), Ui.dp(8), Ui.dp(3));
        return k;
    }

    private static View label(Activity a, String text) {
        TextView l = new TextView(a);
        l.setText("  " + text + "    ");
        l.setTextSize(13);
        l.setTextColor(Theme.TEXT2);
        return l;
    }
}
