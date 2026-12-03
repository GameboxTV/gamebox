package org.local.gamebox.ui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;

import org.local.gamebox.Fail;
import org.local.gamebox.Net;
import org.local.gamebox.R;

import java.io.File;

/**
 * 下载一个 APK 并拉起系统安装框。
 *
 * <p>Flash 组件和 App 自更新都走这里：Android 不允许静默安装，能做的只有「下 + 把安装框拉起来」， 用户在系统界面上点一次「安装」。
 */
public final class ApkInstall {
    private static volatile boolean busy;

    private ApkInstall() {}

    /**
     * @param urls 按顺序尝试的地址
     * @param size 期望字节数（0 = 不校验）
     * @param crc32 期望 CRC32（null = 不校验）
     * @param fileName 落到 Downloads 下的文件名
     * @param what 提示里怎么称呼它（「Flash 组件」/「新版本」）
     */
    public static void fetch(
            final Activity from,
            final String[] urls,
            final long size,
            final String crc32,
            final String fileName,
            final String what) {
        if (busy) {
            Notify.info(from.getString(R.string.apk_downloading, what));
            return;
        }
        busy = true;
        final String sizeText = size > 0 ? String.format("（%.1f MB）", size / 1048576f) : "";
        Notify.info(from.getString(R.string.apk_start, what, sizeText));
        new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    File dir =
                                            Environment.getExternalStoragePublicDirectory(
                                                    Environment.DIRECTORY_DOWNLOADS);
                                    if (dir != null && !dir.exists()) {
                                        dir.mkdirs();
                                    }
                                    File dest =
                                            new File(
                                                    dir != null ? dir : from.getCacheDir(),
                                                    fileName);
                                    File apk = null;
                                    Exception last = null;
                                    for (String url : urls) {
                                        try {
                                            apk = Net.getFile(url, dest, size, crc32, 20000, null);
                                            if (apk != null) {
                                                break;
                                            }
                                            last = new java.io.IOException("HTTP 404：" + url);
                                        } catch (Exception e) {
                                            last = e;
                                        }
                                    }
                                    if (apk == null) {
                                        Notify.error(
                                                from.getString(
                                                        R.string.download_fail,
                                                        from.getString(
                                                                last == null
                                                                        ? R.string.apk_no_url
                                                                        : Fail.textOf(last))));
                                        return;
                                    }
                                    Notify.success(from.getString(R.string.apk_installing, what));
                                    Intent i = new Intent(Intent.ACTION_VIEW);
                                    i.setDataAndType(
                                            Uri.fromFile(apk),
                                            "application/vnd.android.package-archive");
                                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    from.startActivity(i);
                                } catch (Exception e) {
                                    Notify.error(
                                            from.getString(
                                                    R.string.download_fail,
                                                    from.getString(Fail.textOf(e))));
                                } finally {
                                    busy = false;
                                }
                            }
                        })
                .start();
    }
}
