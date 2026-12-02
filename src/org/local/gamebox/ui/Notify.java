package org.local.gamebox.ui;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * 应用内提示条（右上角滑入，info 2s / success 3s / error 5s）。
 *
 * <p>结构照 Material 的 SnackbarManager：只有一个「正在显示」的槽和一个「下一条」的槽， 新提示会先把当前这条送走。记录用 {@link WeakReference}
 * 持有 Activity， 页面销毁后弱引用自然为空，队列里不会留下任何待显示的旧消息。
 */
public final class Notify {
    public static final int INFO = 0, SUCCESS = 1, ERROR = 2;

    private static final int MSG_TIMEOUT = 0;
    private static final int MSG_FORCE_DISMISS = 1;
    private static final int EXIT_MS = 160;

    /** 退场动画结束后最多再等这么久，防止回调不执行导致卡住。 */
    private static final int EXIT_GUARD_MS = 400;

    private static final Object LOCK = new Object();
    private static final Handler HANDLER =
            new Handler(
                    Looper.getMainLooper(),
                    new Handler.Callback() {
                        @Override
                        public boolean handleMessage(Message msg) {
                            Record r = (Record) msg.obj;
                            synchronized (LOCK) {
                                if (msg.what == MSG_TIMEOUT) {
                                    if (current == r) {
                                        dismissLocked(r);
                                    }
                                } else if (msg.what == MSG_FORCE_DISMISS) {
                                    if (current == r) {
                                        onDismissedLocked(r);
                                    }
                                }
                            }
                            return true;
                        }
                    });

    private static WeakReference<Activity> attached;
    private static Record current;
    private static Record next;

    private Notify() {}

    /** 一条待显示或正在显示的提示。 */
    private static final class Record {
        final WeakReference<Activity> target;
        final int level;
        final String msg;
        View view;

        Record(Activity a, int level, String msg) {
            this.target = new WeakReference<>(a);
            this.level = level;
            this.msg = msg;
        }
    }

    public static void attach(Activity a) {
        synchronized (LOCK) {
            // 上一个页面遗留的一律丢掉：提示只对当前页面有意义
            attached = new WeakReference<>(a);
            current = null;
            next = null;
        }
    }

    public static void detach(Activity a) {
        synchronized (LOCK) {
            Activity target = attached == null ? null : attached.get();
            if (target != a) {
                return;
            }
            attached = null;
            if (current != null) {
                HANDLER.removeMessages(MSG_TIMEOUT, current);
                HANDLER.removeMessages(MSG_FORCE_DISMISS, current);
                removeView(current);
                current = null;
            }
            next = null;
        }
    }

    public static void info(String msg) {
        show(INFO, msg);
    }

    public static void success(String msg) {
        show(SUCCESS, msg);
    }

    public static void error(String msg) {
        show(ERROR, msg);
    }

    private static void show(int level, String msg) {
        Activity a = attached == null ? null : attached.get();
        if (a == null || msg == null) {
            return;
        }
        synchronized (LOCK) {
            Record r = new Record(a, level, msg);
            if (current != null) {
                // 先把正在显示的送走；退场结束后由 onDismissedLocked 接手
                next = r;
                dismissLocked(current);
            } else {
                current = r;
                showLocked(r);
            }
        }
    }

    /** 开始退场；结束后（或兜底超时）由 onDismissedLocked 推进。 */
    private static void dismissLocked(final Record r) {
        HANDLER.removeMessages(MSG_TIMEOUT, r);
        Activity a = r.target.get();
        final View view = r.view;
        if (a == null || view == null) {
            onDismissedLocked(r);
            return;
        }
        view.animate()
                .alpha(0f)
                .translationX(Ui.dp(80))
                .setDuration(EXIT_MS)
                .withEndAction(
                        new Runnable() {
                            @Override
                            public void run() {
                                synchronized (LOCK) {
                                    onDismissedLocked(r);
                                }
                            }
                        })
                .start();
        HANDLER.sendMessageDelayed(Message.obtain(HANDLER, MSG_FORCE_DISMISS, r), EXIT_GUARD_MS);
    }

    /** 当前这条彻底没了：清 View、清超时，把下一条接上。 */
    private static void onDismissedLocked(Record r) {
        if (current != r) {
            return;
        }
        HANDLER.removeMessages(MSG_TIMEOUT, r);
        HANDLER.removeMessages(MSG_FORCE_DISMISS, r);
        removeView(r);
        current = null;
        if (next != null) {
            Record n = next;
            next = null;
            Activity a = n.target.get();
            if (a != null) {
                current = n;
                showLocked(n);
            }
        }
    }

    private static void showLocked(Record r) {
        Activity a = r.target.get();
        if (a == null) {
            current = null;
            return;
        }
        View bar = buildBar(a, r.level, r.msg);
        r.view = bar;
        android.widget.FrameLayout.LayoutParams lp =
                new android.widget.FrameLayout.LayoutParams(
                        -2, -2, android.view.Gravity.TOP | android.view.Gravity.RIGHT);
        lp.setMargins(0, Ui.dp(76), Ui.dp(40), 0);
        Ui.decor(a).addView(bar, lp);

        bar.setAlpha(0f);
        bar.setTranslationX(Ui.dp(80));
        bar.animate().alpha(1f).translationX(0f).setDuration(180).start();

        long ttl = r.level == INFO ? 2000 : (r.level == SUCCESS ? 3000 : 5000);
        HANDLER.sendMessageDelayed(Message.obtain(HANDLER, MSG_TIMEOUT, r), ttl);
    }

    private static void removeView(Record r) {
        Activity a = r.target.get();
        View v = r.view;
        r.view = null;
        if (a == null || v == null) {
            return;
        }
        try {
            Ui.decor(a).removeView(v);
        } catch (Exception ignored) {
            // 页面已经销毁，View 跟着没了
        }
    }

    /**
     * 画一条提示条（图标 + 一行字），主题色跟当前主题。 大厅里挂在 DecorView 上；运行时前台时挂在 {@code TYPE_SYSTEM_ALERT} 悬浮窗上（见 {@link
     * Hud}）—— 两种用法共用这一份样式，才不会有"两套 UI"。
     */
    public static View buildBar(android.content.Context c, int level, String msg) {
        org.local.gamebox.Theme t = org.local.gamebox.Theme.load(c);
        int accent =
                level == SUCCESS
                        ? org.local.gamebox.Theme.OK
                        : (level == ERROR ? org.local.gamebox.Theme.DANGER : t.primary);

        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        bar.setBackgroundDrawable(Ui.card(org.local.gamebox.Theme.BG2, 10, 0));
        bar.setPadding(Ui.dp(16), Ui.dp(10), Ui.dp(18), Ui.dp(10));

        TextView icon = new TextView(c);
        icon.setTypeface(Ui.icons(c));
        icon.setText(Icons.INFO);
        icon.setTextSize(16);
        icon.setTextColor(accent);
        bar.addView(icon);

        TextView tv = new TextView(c);
        tv.setText("  " + msg);
        tv.setTextSize(14);
        tv.setTextColor(org.local.gamebox.Theme.TEXT);
        bar.addView(tv);
        return bar;
    }
}
