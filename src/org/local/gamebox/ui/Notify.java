package org.local.gamebox.ui;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.local.gamebox.Theme;

/**
 * Unified in-app notification banner: top-right slide-in, icon + one line, auto dismiss (info 2s /
 * success 3s / error 5s), queued. Color semantics match the TopBar cloud: info=primary, success=ok,
 * error=red.
 */
public class Notify {
    public static final int INFO = 0, SUCCESS = 1, ERROR = 2;

    private static Activity current;
    private static boolean showing = false;
    private static final java.util.ArrayDeque<String[]> queue = new java.util.ArrayDeque<>();

    public static void attach(Activity a) {
        current = a;
    }

    public static void detach(Activity a) {
        if (current == a) {
            current = null;
            showing = false;
        }
    }

    public static void info(String msg) {
        enqueue(INFO, msg);
    }

    public static void success(String msg) {
        enqueue(SUCCESS, msg);
    }

    public static void error(String msg) {
        enqueue(ERROR, msg);
    }

    private static void enqueue(int level, String msg) {
        synchronized (Notify.class) {
            queue.add(new String[] {"" + level, msg});
        }
        pump();
    }

    private static void pump() {
        final Activity a = current;
        if (a == null) return;
        a.runOnUiThread(
                new Runnable() {
                    @Override
                    public void run() {
                        if (showing) return;
                        String[] item;
                        synchronized (Notify.class) {
                            item = queue.poll();
                        }
                        if (item == null) return;
                        showNow(a, Integer.parseInt(item[0]), item[1]);
                    }
                });
    }

    /**
     * 画一条提示条（图标 + 一行字），主题色跟当前主题。 大厅里挂在 DecorView 上；运行时前台时挂在 {@code TYPE_SYSTEM_ALERT} 悬浮窗上（见 {@link
     * Hud}）—— 两种用法共用这一份样式，才不会有"两套 UI"。
     */
    public static View buildBar(android.content.Context c, int level, String msg) {
        Theme t = Theme.load(c);
        int accent = level == SUCCESS ? Theme.OK : (level == ERROR ? Theme.DANGER : t.primary);

        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(16), Ui.dp(10));
        bar.setBackgroundDrawable(Ui.card(Theme.BG2, 10, 0));

        TextView ic = new TextView(c);
        ic.setTypeface(Ui.icons(c));
        ic.setText(
                level == SUCCESS
                        ? Icons.CHECK_CIRCLE
                        : (level == ERROR ? Icons.ERROR : Icons.INFO));
        ic.setTextSize(16);
        ic.setTextColor(accent);
        bar.addView(ic);

        TextView tv = new TextView(c);
        tv.setText("  " + msg);
        tv.setTextSize(14);
        tv.setTextColor(Theme.TEXT);
        bar.addView(tv);
        return bar;
    }

    private static void showNow(final Activity a, final int level, final String msg) {
        showing = true;
        View bar = buildBar(a, level, msg);

        android.widget.FrameLayout.LayoutParams lp =
                new android.widget.FrameLayout.LayoutParams(
                        -2, -2, android.view.Gravity.TOP | android.view.Gravity.RIGHT);
        lp.setMargins(0, Ui.dp(76), Ui.dp(40), 0);
        Ui.decor(a).addView(bar, lp);

        bar.setAlpha(0f);
        bar.setTranslationX(Ui.dp(80));
        bar.animate().alpha(1f).translationX(0f).setDuration(180).start();

        long ttl = level == INFO ? 2000 : (level == SUCCESS ? 3000 : 5000);
        bar.postDelayed(
                new Runnable() {
                    @Override
                    public void run() {
                        bar.animate()
                                .alpha(0f)
                                .translationX(Ui.dp(80))
                                .setDuration(180)
                                .withEndAction(
                                        new Runnable() {
                                            @Override
                                            public void run() {
                                                Ui.decor(a).removeView(bar);
                                                showing = false;
                                                pump();
                                            }
                                        })
                                .start();
                    }
                },
                ttl);
    }
}
