package org.local.gamebox;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.local.gamebox.ui.Hud;

/**
 * 外部运行时发来的事件（见 docs/runtime-protocol.md §3）。
 *
 * <p>运行时前台时大厅不可见，所以提示走 {@link Hud}（同一个样式的悬浮窗）， 文案在这里决定 —— 运行时不再自己弹 Toast。
 */
public class RuntimeEventReceiver extends BroadcastReceiver {

    public static final String ACTION = "org.local.gamebox.action.RUNTIME_EVENT";
    private static final String TAG = "GameBoxRuntimeEvent";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION.equals(intent.getAction())) return;
        String event = intent.getStringExtra("gb.event");
        if (event == null) return;
        Log.i(TAG, "event=" + event + " session=" + intent.getStringExtra("gb.session"));

        if ("mode".equals(event)) {
            String mode = intent.getStringExtra("gb.mode");
            Hud.info(
                    context,
                    context.getString(
                            "mouse".equals(mode)
                                    ? R.string.runtime_mode_mouse
                                    : R.string.runtime_mode_keys));
        } else if ("pad".equals(event)) {
            String msg = intent.getStringExtra("gb.pad");
            if (msg != null) Hud.info(context, msg);
        } else if ("error".equals(event)) {
            String why = intent.getStringExtra("gb.error");
            Hud.error(context, why == null ? context.getString(R.string.runtime_play_error) : why);
        }
    }
}
