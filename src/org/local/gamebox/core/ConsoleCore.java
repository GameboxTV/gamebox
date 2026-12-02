package org.local.gamebox.core;

import android.content.Context;
import android.content.Intent;

import com.xiaoji.emu.BaseVrActivity;

import org.local.gamebox.Platform;

/**
 * 小鸡的主机核（FC / SFC / MD）。
 *
 * <p>这些 .so 导出的都是同一批 Java_com_xiaoji_emu_BaseVrActivity_* 符号， 所以一个进程只能载一个核 —— EmuActivity 跑在 :emu
 * 进程、退出就杀进程，就是这个原因。
 */
public class ConsoleCore implements CoreSession {
    /** Android 键码 → 内核认的码（从 XiaoJi v1.1.8 反推的）。 */
    private static final int[] FROM = {
        190, 189, 191, 188, 192, 193, 194, 195, 197, 196,
    };

    /** 对应上面的目标码：A B X Y L1 R1 L2 R2 START SELECT。 */
    private static final int[] TO = {
        96, 97, 99, 100, 102, 103, 104, 105, 108, 109,
    };

    private final String emuType;
    private final String romPath;

    public ConsoleCore(Context ctx, Platform platform, String romPath, Intent debug) {
        this.emuType = platform.id;
        this.romPath = romPath;
        // 认不出来的平台交给 nesmain 兜底（和以前一样）
        String lib = platform.coreLib() != null ? platform.coreLib() : "nesmain";
        System.loadLibrary(lib);
        android.util.Log.i("gamebox", "loaded lib" + lib);
    }

    @Override
    public boolean start() {
        int r = BaseVrActivity.startGame(emuType, romPath);
        android.util.Log.i("gamebox", "startGame -> " + r);
        return true; // 主机核不看返回值（一直如此）
    }

    @Override
    public void runFrame() {
        BaseVrActivity.runFrame(0);
    }

    @Override
    public int textureId() {
        return BaseVrActivity.getTextureId();
    }

    @Override
    public int displayWidth() {
        return BaseVrActivity.getWidth();
    }

    @Override
    public int displayHeight() {
        return BaseVrActivity.getHeight();
    }

    @Override
    public void textureCoords(float[] out) {
        out[0] = 1;
        out[1] = 0;
        out[2] = 1;
        out[3] = 1;
        out[4] = 0;
        out[5] = 0;
        out[6] = 0;
        out[7] = 1;
    }

    @Override
    public boolean key(int player, int code, boolean down) {
        int mapped = mapKey(code);
        if (mapped == 0) return false;
        BaseVrActivity.putKey(player, mapped, down ? 1 : 0);
        return true;
    }

    @Override
    public void pause(boolean on) {
        BaseVrActivity.pauseEmu(on ? 1 : 0);
    }

    @Override
    public void saveState() {
        BaseVrActivity.saveState(0);
    }

    @Override
    public void loadState() {
        BaseVrActivity.loadState(0);
    }

    @Override
    public void restart() {
        BaseVrActivity.resetGame();
    }

    @Override
    public void unload() {
        BaseVrActivity.exitGame();
    }

    @Override
    public String directionModeLabel() {
        return null;
    }

    @Override
    public String cycleDirectionMode() {
        return null;
    }

    // ---- 键码 ----

    /** 这个手柄发的是旧码（188..197），换成内核认的码；其它原样返回。 */
    private static int translateLegacy(int code) {
        for (int i = 0; i < FROM.length; i++) if (FROM[i] == code) return TO[i];
        return code;
    }

    /** 返回内核认的码；0 = 不是游戏键。 */
    private static int mapKey(int rawCode) {
        switch (translateLegacy(rawCode)) {
            case android.view.KeyEvent.KEYCODE_DPAD_UP:
                return 19;
            case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                return 20;
            case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                return 21;
            case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                return 22;
            case android.view.KeyEvent.KEYCODE_BUTTON_A:
                return 96;
            case android.view.KeyEvent.KEYCODE_BUTTON_B:
                return 97;
            case android.view.KeyEvent.KEYCODE_BUTTON_X:
                return 99;
            case android.view.KeyEvent.KEYCODE_BUTTON_Y:
                return 100;
            case android.view.KeyEvent.KEYCODE_BUTTON_L1:
                return 102;
            case android.view.KeyEvent.KEYCODE_BUTTON_R1:
                return 103;
            case android.view.KeyEvent.KEYCODE_BUTTON_L2:
                return 104;
            case android.view.KeyEvent.KEYCODE_BUTTON_R2:
                return 105;
            case android.view.KeyEvent.KEYCODE_BUTTON_START:
            case android.view.KeyEvent.KEYCODE_ENTER:
                return 108; // START
            case android.view.KeyEvent.KEYCODE_BUTTON_SELECT:
            case android.view.KeyEvent.KEYCODE_MENU:
                return 109; // SELECT
            default:
                return 0;
        }
    }
}
