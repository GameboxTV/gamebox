package org.local.gamebox;

import android.app.Application;
import android.content.Context;

/**
 * 全 App 的 application context 存放处。
 *
 * <p>以前 provider 需要 context 时才去读随包的资源表，而 context 是各个 Activity 在自己 onCreate 里「顺手」灌进去的 —— 只有 Hall 和
 * Download 灌过。 从 adb 直接起设置页，按「同步下载目录」就会撞到 provider 抛的「未初始化」。
 *
 * <p>现在由 Application 在进程启动时放好，谁需要谁取，不再依赖「你先打开过哪个页面」。
 */
public class App extends Application {
    private static Context ctx;

    public static Context ctx() {
        return ctx;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ctx = this;
    }
}
