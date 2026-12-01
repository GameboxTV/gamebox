package org.local.gamebox.core;

import android.content.Context;
import android.content.Intent;

import org.local.gamebox.Platform;

/** 按平台挑一个内核 adapter。加第三个内核时只改这里。 */
public class Cores {
    public static CoreSession create(Context ctx, Platform platform, String romPath, Intent debug) {
        Platform p = platform != null ? platform : Platform.FC;
        if (p.external) {
            // 外部运行时平台没有内核；走到这里说明启动路径漏了改道（FlashRuntime）
            throw new IllegalArgumentException("平台 " + p.id + " 由外部运行时跑，不该创建内核 session");
        }
        if (p.arcade) return new ArcadeCore(ctx, romPath, debug);
        return new ConsoleCore(ctx, p, romPath, debug);
    }
}
