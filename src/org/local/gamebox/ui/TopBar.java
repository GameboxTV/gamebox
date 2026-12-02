package org.local.gamebox.ui;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.local.gamebox.Theme;

/** Top bar: logo + breadcrumb (left), cloud status icon (right, color = state). */
public class TopBar {
    public static final int NET_CHECKING = 0, NET_OK = 1, NET_BAD = 2;
    private static TextView cloud;
    private static int state = NET_CHECKING;

    public static View build(Activity a, Theme t, String breadcrumb) {
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(24), Ui.dp(10), Ui.dp(24), Ui.dp(6));

        TextView logo = new TextView(a);
        logo.setText(breadcrumb);
        logo.setTextSize(16);
        logo.setTextColor(Theme.TEXT);
        logo.getPaint().setFakeBoldText(true);
        bar.addView(logo);

        cloud = new TextView(a);
        cloud.setTypeface(Ui.icons(a));
        cloud.setTextSize(18);
        cloud.setPadding(Ui.dp(10), 0, 0, 0);
        // top-right corner belongs to the box's system status bar; keep our indicator adjacent to
        // the title
        bar.addView(cloud, new LinearLayout.LayoutParams(0, -2, 1));
        applyState(t);
        return bar;
    }

    public static void setNetState(Activity a, int s) {
        state = s;
        final Activity act = a;
        act.runOnUiThread(
                new Runnable() {
                    @Override
                    public void run() {
                        applyState(Theme.load(act));
                    }
                });
    }

    private static void applyState(Theme t) {
        if (cloud == null) return;
        switch (state) {
            case NET_OK:
                cloud.setText(Icons.CLOUD_DONE);
                cloud.setTextColor(t.primary);
                break;
            case NET_BAD:
                cloud.setText(Icons.CLOUD_OFF);
                cloud.setTextColor(Theme.DANGER);
                break;
            default:
                cloud.setText(Icons.CLOUD_QUEUE);
                cloud.setTextColor(Theme.TEXT3);
        }
    }
}
