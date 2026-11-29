package org.local.gamebox.core;

import android.content.Context;
import android.content.Intent;

import org.local.gamebox.Platform;

/** 按平台挑一个内核 adapter。加第三个内核时只改这里。 */
public class Cores {
    public static CoreSession create(Context ctx, Platform platform, String romPath, Intent debug) {
        Platform p = platform != null ? platform : Platform.FC;
        if (p.arcade) return new ArcadeCore(ctx, romPath, debug);
        return new ConsoleCore(ctx, p, romPath, debug);
    }
}
