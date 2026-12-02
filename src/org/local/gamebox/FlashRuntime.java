package org.local.gamebox;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;

import org.local.gamebox.scrape.GameEntry;

/**
 * Flash 运行时（外部 App）的唯一入口。
 *
 * <p>Flash 平台不由 App 自己跑：{@link EmuActivity} 那条「内核 + GLSurfaceView」的路 只服务真正有 `.so`
 * 内核的平台。这里只做三件事：查装没装、拼启动请求、装不上时给一句人话。
 *
 * <p>请求内容（与运行时的契约，见 {@code docs/runtime-protocol.md}）：
 *
 * <ul>
 *   <li>{@code ACTION_VIEW} + {@code file://<swf 绝对路径>} —— 要跑哪个游戏；
 *   <li>{@code gb.keymap}（{@code int[]} 三元组 {@code [player, src, dst, …]}）—— 这个游戏的键位， 来自 feed 的
 *       {@code controls} 与玩家改键合并；没有就整个不传；
 *   <li>{@code gb.theme}（{@code #RRGGBB}）—— 主题色，鼠标箭头等自绘元素联动使用；
 *   <li>{@code gb.gameid}（{@code FLASH/<romBase>}）—— 游戏标识，{@code gb.session} 匹配本次会话。
 * </ul>
 *
 * <p>运行时是独立包，Android 不允许静默安装，所以这里只负责「下 + 起安装框」， 装完由用户再点一次游戏（或 <see>下载页</see> 的引导）。
 *
 * <p>运行时本身<b>不随宿主包内嵌</b>：地址来自当前内容源的 {@code plugins[]} （见 {@code docs/feed.md} §3.1）。源里没有这一节 =
 * 这个源不提供组件，点游戏只提示一句。
 */
public final class FlashRuntime {

    /** 运行时包名。改了要同步 POC 那边的 applicationId。 */
    public static final String PKG = "com.gamebox.runtime.flash";

    /** 真正跑 SWF 的 Adobe Flash 插件包。 运行时只提供浏览器内核，SWF 的解码/执行在这个包里（11.1.115.81）。 */
    public static final String PLUGIN_PKG = "com.adobe.flashplayer";

    /** 插件最低版本（versionCode）。低了这个版本连 4399 的老 SWF 都跑不利索。 */
    private static final int PLUGIN_MIN_VERSION = 111115081;

    private FlashRuntime() {}

    private static volatile boolean sInstalling;

    /** 装没装。 */
    public static boolean installed(Context c) {
        return versionCode(c) > 0;
    }

    /** 运行时包名：清单里有就用清单的，否则用常量。 */
    public static String packageName() {
        org.local.gamebox.feed.Plugin p = org.local.gamebox.feed.Feed.plugin("flash");
        return p != null && p.pkg != null && p.pkg.length() > 0 ? p.pkg : PKG;
    }

    /** 已装版本号；没装返回 0。 */
    public static int versionCode(Context c) {
        return packageVersion(c, packageName());
    }

    /** 任意包的已装 versionCode；没装返回 0。 */
    public static int packageVersion(Context c, String pkg) {
        try {
            return c.getPackageManager().getPackageInfo(pkg, 0).versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    /**
     * 点了一个 Flash 游戏：够版本就直接玩，不够就先下组件。
     *
     * <p>组件地址来自 feed 的 {@code plugins[]}（ADR-0011）；这个源没提供就没有组件可装。
     */
    public static void play(Activity from, GameEntry g) {
        org.local.gamebox.feed.Plugin plugin = org.local.gamebox.feed.Feed.plugin("flash");
        int have = versionCode(from);
        boolean enough =
                have > 0 && (plugin == null || plugin.version <= 0 || have >= plugin.version);
        if (enough) {
            // 运行时够了，还差真正执行 SWF 的那个插件（Adobe 的不由我们分发）
            if (packageVersion(from, PLUGIN_PKG) < PLUGIN_MIN_VERSION) {
                org.local.gamebox.ui.Notify.error(
                        "需要先安装 Adobe Flash Player 11.1（" + PLUGIN_PKG + "）");
                return;
            }
            launch(from, g);
            return;
        }
        if (plugin == null) {
            org.local.gamebox.ui.Notify.error("当前内容源没有提供 Flash 运行时组件");
            return;
        }
        if (!plugin.runnableOn(android.os.Build.VERSION.SDK_INT, abi())) {
            org.local.gamebox.ui.Notify.error(
                    "这台机器装不了 Flash 组件（"
                            + (plugin.abi != null ? plugin.abi : "?")
                            + " / minSdk "
                            + plugin.minSdk
                            + "）");
            return;
        }
        // 需要装 / 需要升级
        install(from, plugin, have > 0);
    }

    private static String abi() {
        String a = android.os.Build.CPU_ABI;
        return a == null ? "" : a;
    }

    /**
     * 下载组件 APK 并起系统安装框。
     *
     * <p>Android 不允许静默安装，所以这里只负责「下 + 把安装框拉起来」； 装完用户再点一次游戏即可（版本号够就会直接进）。
     */
    private static void install(
            final Activity from,
            final org.local.gamebox.feed.Plugin plugin,
            final boolean upgrade) {
        if (sInstalling) {
            org.local.gamebox.ui.Notify.info("正在下载 Flash 组件…");
            return;
        }
        sInstalling = true;
        final String size = plugin.size > 0 ? String.format("%.1f MB", plugin.size / 1048576f) : "";
        org.local.gamebox.ui.Notify.info((upgrade ? "开始升级" : "开始下载") + " Flash 组件 " + size);
        new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    java.io.File dir =
                                            android.os.Environment
                                                    .getExternalStoragePublicDirectory(
                                                            android.os.Environment
                                                                    .DIRECTORY_DOWNLOADS);
                                    if (dir != null && !dir.exists()) dir.mkdirs();
                                    java.io.File dest =
                                            new java.io.File(
                                                    dir != null ? dir : from.getCacheDir(),
                                                    "gamebox-flash-runtime.apk");
                                    java.io.File apk = null;
                                    Exception last = null;
                                    for (String url : plugin.urls) { // 按顺序试镜像
                                        try {
                                            apk =
                                                    Net.getFile(
                                                            url,
                                                            dest,
                                                            plugin.size,
                                                            plugin.crc32,
                                                            20000,
                                                            new Net.Progress() {
                                                                @Override
                                                                public void onProgress(
                                                                        long got, long total) {
                                                                    // 40 MB 在电视上要一会儿；这里不刷屏，只在开始时提示过
                                                                }
                                                            });
                                            if (apk != null) break;
                                            last = new java.io.IOException("HTTP 404：" + url);
                                        } catch (Exception e) {
                                            last = e;
                                        }
                                    }
                                    if (apk == null) {
                                        org.local.gamebox.ui.Notify.error(
                                                "组件下载失败："
                                                        + (last == null
                                                                ? "没有可用地址"
                                                                : last.getMessage()));
                                        return;
                                    }
                                    org.local.gamebox.ui.Notify.success("组件已下载，正在安装…装好后请再点一次游戏");
                                    Intent i = new Intent(Intent.ACTION_VIEW);
                                    i.setDataAndType(
                                            Uri.fromFile(apk),
                                            "application/vnd.android.package-archive");
                                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    from.startActivity(i);
                                } catch (Exception e) {
                                    org.local.gamebox.ui.Notify.error("组件下载失败：" + e.getMessage());
                                } finally {
                                    sInstalling = false;
                                }
                            }
                        })
                .start();
    }

    /**
     * 交给运行时去跑。
     *
     * @return true = 请求已发出；false = 没装（调用方负责提示/引导安装）
     */
    public static boolean launch(Activity from, GameEntry g) {
        if (g == null || g.file == null) return false;
        if (!installed(from)) {
            org.local.gamebox.ui.Notify.error("需要先安装 Flash 运行时组件");
            return false;
        }
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setClassName(packageName(), packageName() + ".App");
        i.setData(Uri.fromFile(g.file));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        // 键位：动作表 + 玩家绑定，合成 (player, src, dst) 三元组（见 Controls）
        org.local.gamebox.feed.FeedGame fg =
                org.local.gamebox.feed.Feed.of(g.platform).find(g.romBase);
        int[] keymap = Controls.keymap(fg, g);
        if (keymap != null) {
            i.putExtra("gb.keymap", keymap);
        }

        i.putExtra("gb.schema", 1);
        i.putExtra("gb.session", "s-" + System.currentTimeMillis());
        i.putExtra("gb.gameid", g.platform.id + "/" + g.romBase);
        // 主题色跟着走：光标箭头用当前主题的 primary（运行时自己有兜底值）
        i.putExtra("gb.theme", String.format("#%06X", 0xFFFFFF & Theme.load(from).primary));

        from.startActivity(i);
        return true;
    }

    /** 这个平台是不是交给外部运行时跑。 */
    public static boolean handles(Platform platform) {
        return platform != null && platform.external;
    }

    /** 供设置页/提示用的一句话状态。 */
    public static String status(Context c) {
        int v = versionCode(c);
        return v > 0 ? "Flash 运行时已安装（versionCode " + v + "）" : "Flash 运行时未安装";
    }
}
