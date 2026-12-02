package org.local.gamebox.ui;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * 运行时（外部 App）在前台时的提示条。
 *
 * <p>为什么不直接用 {@link Notify}：Notify 挂在当前 Activity 的 DecorView 上， 而玩游戏时前台是另一个 App。这里用 {@code
 * TYPE_SYSTEM_ALERT} 悬浮窗把**同一条样式**画在最上层， 于是"大厅里的提示"和"游戏里的提示"看起来是同一个产品画的（样式只有 {@link
 * Notify#buildBar} 一份）。
 *
 * <p>权限：{@code SYSTEM_ALERT_WINDOW}，4.4 安装即授予，不需要引导页。
 */
public final class Hud {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 与大厅一致的摆放：右上角、离顶 76dp、离右 40dp。 */
    private static final int MARGIN_TOP_DP = 76;

    private static final int MARGIN_RIGHT_DP = 40;

    private static WindowManager wm;
    private static View bar;
    private static Runnable dismiss;

    private Hud() {}

    public static void show(final Context context, final int level, final String msg) {
        show(context, level, msg, 0);
    }

    /**
     * @param ttlMs 停留时长；0 = 按 level 的默认值（提示 2s / 成功 3s / 错误 4s）。
     */
    public static void show(
            final Context context, final int level, final String msg, final long ttlMs) {
        MAIN.post(
                new Runnable() {
                    @Override
                    public void run() {
                        showNow(context.getApplicationContext(), level, msg, ttlMs);
                    }
                });
    }

    public static void info(Context c, String msg) {
        show(c, Notify.INFO, msg);
    }

    public static void info(Context c, String msg, long ttlMs) {
        show(c, Notify.INFO, msg, ttlMs);
    }

    public static void error(Context c, String msg) {
        show(c, Notify.ERROR, msg);
    }

    public static void success(Context c, String msg) {
        show(c, Notify.SUCCESS, msg);
    }

    private static void showNow(Context c, int level, String msg, long ttlMs) {
        if (wm == null) {
            wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
            if (wm == null) return;
        }
        removeNow(); // 一次只显示一条，后到的覆盖前面的

        View v = Notify.buildBar(c, level, msg);
        WindowManager.LayoutParams lp =
                new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.RIGHT;
        lp.x = Ui.dp(MARGIN_RIGHT_DP);
        lp.y = Ui.dp(MARGIN_TOP_DP);

        try {
            wm.addView(v, lp);
        } catch (Throwable t) {
            return; // 没权限/窗口正在销毁：静默跳过，不能干扰游戏
        }
        bar = v;

        v.setAlpha(0f);
        v.setTranslationX(Ui.dp(80));
        v.animate().alpha(1f).translationX(0f).setDuration(180).start();

        final long ttl =
                ttlMs > 0
                        ? ttlMs
                        : (level == Notify.INFO ? 2000 : (level == Notify.SUCCESS ? 3000 : 4000));
        dismiss =
                new Runnable() {
                    @Override
                    public void run() {
                        removeNow();
                    }
                };
        MAIN.postDelayed(dismiss, ttl);
    }

    /** 收尾：退出游戏 / 进程回收前调用，避免悬浮窗残留。 */
    public static void clear() {
        MAIN.post(
                new Runnable() {
                    @Override
                    public void run() {
                        removeNow();
                    }
                });
    }

    private static void removeNow() {
        if (dismiss != null) {
            MAIN.removeCallbacks(dismiss);
            dismiss = null;
        }
        View v = bar;
        bar = null;
        if (v != null && wm != null) {
            try {
                wm.removeView(v);
            } catch (Throwable ignored) {
            }
        }
    }
}
