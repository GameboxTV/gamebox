package org.local.gamebox.core;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.local.gamebox.ArcadeBridge;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * 街机核：拖 jni/arcade_bridge.c（dlopen libfba.so 再 dlsym）。
 *
 * <p>这个内核的特殊之处全关在这个类里： - 启动前要把随包的 BIOS zip 拷到 rom 旁边（fbaInit 的 dir 就是搜索根） - 输入是每玩家 32
 * 位掩码；竖屏板上的方向输入还要转 90° - 帧缓冲是固定的 1024x512 RGB565 纹理，只用左上角一块 - 竖屏 / 翻转板的采样坐标要转 - 没有 reset 导出，重启 =
 * unload + loadRom - 存档路径只有它知道（rom + ".state0"）
 */
public class ArcadeCore implements CoreSession {
    private static final String TAG = "gamebox";

    // 输入位掩码（来自 XiaoJi AppConfig.keyMapValue）
    private static final int BIT_UP = 1 << 0,
            BIT_DOWN = 1 << 1,
            BIT_LEFT = 1 << 2,
            BIT_RIGHT = 1 << 3,
            BIT_COIN = 1 << 4,
            BIT_START = 1 << 5;
    private static final int DIR_BITS = BIT_UP | BIT_DOWN | BIT_LEFT | BIT_RIGHT;

    // 方向模式：竖屏游戏的方向输入在板子自己的坐标系里，要不要转、往哪转依赖板子
    private static final int DIR_AUTO = 0, DIR_NEVER = 1, DIR_REVERSE = 2;
    private static final int[] DIR_LABEL_RES = {
        org.local.gamebox.R.string.dir_auto,
        org.local.gamebox.R.string.dir_never,
        org.local.gamebox.R.string.dir_reverse
    };

    private final Context ctx;
    private final String romPath;
    private final Intent debug;

    private final int[] padMask = new int[4];
    private int dirMode;

    private boolean vertical, flipped;
    private int rawW, rawH; // 内核帧缓冲原始尺寸（未换轴）
    private int dumpAtFrame;
    private int frames;

    public ArcadeCore(Context ctx, String romPath, Intent debug) {
        this.ctx = ctx;
        this.romPath = romPath;
        this.debug = debug;
        this.dirMode = ctx.getSharedPreferences("gamebox", 0).getInt("arcadeDirMode", DIR_AUTO);
    }

    @Override
    public boolean start() {
        System.loadLibrary("arcadebridge");
        Log.i(TAG, "loaded libarcadebridge");

        File romFile = new File(romPath);
        File romDir = romFile.getParentFile();
        ensureBios(romDir);

        String lib = ctx.getApplicationInfo().nativeLibraryDir + "/libfba.so";
        int r = ArcadeBridge.nativeInit(lib, romDir == null ? null : romDir.getAbsolutePath());
        int lr = r == 0 ? ArcadeBridge.nativeLoadRom(romPath) : -1;
        Log.i(TAG, "arcade nativeInit -> " + r + " loadRom -> " + lr);
        if (r != 0 || lr != 0) {
            Log.e(TAG, "arcade init failed init=" + r + " rom=" + lr);
            return false;
        }

        // 板子方向只能载入 rom 之后才知道
        rawW = ArcadeBridge.nativeGetWidth();
        rawH = ArcadeBridge.nativeGetHeight();
        // BurnDrvGetFlags(): bit2 = ORIENTATION_VERTICAL, bit1 = _FLIPPED
        int flags = ArcadeBridge.nativeFlags();
        vertical = (flags & 4) != 0;
        flipped = (flags & 2) != 0;
        Log.i(
                TAG,
                "arcade flags 0x"
                        + Integer.toHexString(flags)
                        + " src "
                        + rawW
                        + "x"
                        + rawH
                        + (vertical ? " vertical" : "")
                        + (flipped ? " flipped" : ""));

        ArcadeBridge.nativeSetSound(1);
        diagnostics();
        return true;
    }

    /** 只有街机才有的一套诊断开关，靠 Intent extra 触发。 */
    private void diagnostics() {
        if (debug == null) return;
        if (debug.getBooleanExtra("dumpframe", false)) {
            ArcadeBridge.nativeSetDebug(1);
            dumpAtFrame = 240; // 等它跑稳了再 dump
        }
        if (debug.getBooleanExtra("dumpinputs", false)) {
            Log.i(TAG, "inputs:" + ArcadeBridge.nativeDumpInputs().replace('\n', ' '));
        }
        if (debug.getBooleanExtra("noinputs", false)) {
            ArcadeBridge.nativeSetInputsEnabled(0);
            Log.i(TAG, "inputs disabled for this run");
        }
        if (debug.getBooleanExtra("dumproms", false)) {
            String roms = ArcadeBridge.nativeDumpRoms();
            if (roms != null) Log.i(TAG, "expected roms:\n" + roms);
        }
    }

    /** 把随包的 BIOS 拷到 rom 旁边（缺的跳过）。 */
    private void ensureBios(File romDir) {
        if (romDir == null) return;
        for (String base : org.local.gamebox.Platform.ARCADE.biosNames()) {
            String name = base + ".zip";
            File dest = new File(romDir, name);
            if (dest.exists()) continue;
            InputStream in = null;
            FileOutputStream out = null;
            try {
                in = ctx.getAssets().open("bios/" + name);
                out = new FileOutputStream(dest);
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                Log.i(TAG, "installed bios " + name);
            } catch (FileNotFoundException e) {
                dest.delete(); // 没随包带（只带了 neogeo / pgm），用不到
            } catch (Exception e) {
                Log.w(TAG, "bios " + name + " not installed: " + e);
                dest.delete();
            } finally {
                try {
                    if (in != null) in.close();
                } catch (Exception ignored) {
                }
                try {
                    if (out != null) out.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    @Override
    public void runFrame() {
        ArcadeBridge.nativeRunFrame(1);
        if (dumpAtFrame > 0 && ++frames == dumpAtFrame) {
            dumpAtFrame = 0;
            Log.i(
                    TAG,
                    "dumpFrame -> "
                            + ArcadeBridge.nativeDumpFrame(
                                    "/mnt/sdcard/" + new File(romPath).getName() + ".raw"));
        }
    }

    @Override
    public int textureId() {
        return ArcadeBridge.nativeUploadFrame();
    }

    @Override
    public int displayWidth() {
        return vertical ? rawH : rawW;
    }

    @Override
    public int displayHeight() {
        return vertical ? rawW : rawH;
    }

    @Override
    public void textureCoords(float[] out) {
        // bridge 的纹理是固定的 1024x512，u/v 只覆盖用到的那一块，
        // 这样换游戏改分辨率也不用重新分配纹理
        float su = rawW / 1024f;
        float sv = rawH / 512f;
        if (!vertical) {
            out[0] = su;
            out[1] = 0;
            out[2] = su;
            out[3] = sv;
            out[4] = 0;
            out[5] = 0;
            out[6] = 0;
            out[7] = sv;
        } else if (!flipped) {
            // 竖屏板在缓冲里已经躺着了（实测 1942：256x224 缓冲里是一张正立的 224x256），
            // 采样要转回来：屏幕 x 跟源 v 走，y 跟 -u 走
            out[0] = su;
            out[1] = sv;
            out[2] = 0;
            out[3] = sv;
            out[4] = su;
            out[5] = 0;
            out[6] = 0;
            out[7] = 0;
        } else {
            // 竖屏 + 翻转板：跟上面差 180°
            out[0] = 0;
            out[1] = 0;
            out[2] = su;
            out[3] = 0;
            out[4] = 0;
            out[5] = sv;
            out[6] = su;
            out[7] = sv;
        }
    }

    @Override
    public boolean key(int player, int code, boolean down) {
        int bit = bitFor(code);
        if (bit == 0 || player < 0 || player > 3) return false;
        if ((bit & DIR_BITS) != 0 && rotated()) {
            bit = (dirMode == DIR_REVERSE) ? rotateReverse(bit) : rotate(bit);
        }
        if (down) padMask[player] |= bit;
        else padMask[player] &= ~bit;
        ArcadeBridge.nativeSetKey(player, padMask[player]);
        return true;
    }

    @Override
    public void pause(boolean on) {
        /* 不推进帧就是暂停 */
    }

    @Override
    public void saveState() {
        ArcadeBridge.nativeSaveState(statePath());
    }

    @Override
    public void loadState() {
        ArcadeBridge.nativeLoadState(statePath());
    }

    @Override
    public void restart() {
        // 没有 fbaReset 导出，重启 = 卸载再载入
        ArcadeBridge.nativeUnload();
        ArcadeBridge.nativeLoadRom(romPath);
    }

    @Override
    public void unload() {
        ArcadeBridge.nativeUnload();
    }

    @Override
    public String directionModeLabel() {
        return ctx.getString(
                org.local.gamebox.R.string.dir_label, ctx.getString(DIR_LABEL_RES[dirMode]));
    }

    @Override
    public String cycleDirectionMode() {
        dirMode = (dirMode + 1) % DIR_LABEL_RES.length;
        ctx.getSharedPreferences("gamebox", 0).edit().putInt("arcadeDirMode", dirMode).commit();
        return ctx.getString(
                        org.local.gamebox.R.string.dir_label, ctx.getString(DIR_LABEL_RES[dirMode]))
                + ctx.getString(
                        vertical
                                ? org.local.gamebox.R.string.dir_vertical
                                : org.local.gamebox.R.string.dir_horizontal);
    }

    private String statePath() {
        return romPath + ".state0";
    }

    private boolean rotated() {
        if (dirMode == DIR_NEVER) return false;
        if (dirMode == DIR_REVERSE) return true;
        return vertical; // 自动：竖屏板才转
    }

    /** 方向位转 90°。 */
    private static int rotate(int bit) {
        switch (bit) {
            case BIT_UP:
                return BIT_RIGHT;
            case BIT_RIGHT:
                return BIT_DOWN;
            case BIT_DOWN:
                return BIT_LEFT;
            case BIT_LEFT:
                return BIT_UP;
            default:
                return bit;
        }
    }

    /** 反方向转 90°。 */
    private static int rotateReverse(int bit) {
        switch (bit) {
            case BIT_UP:
                return BIT_LEFT;
            case BIT_LEFT:
                return BIT_DOWN;
            case BIT_DOWN:
                return BIT_RIGHT;
            case BIT_RIGHT:
                return BIT_UP;
            default:
                return bit;
        }
    }

    /**
     * 原始键码 → 掩码位。 随包的这套手柄发的是通用 KEYCODE_BUTTON_1..8（188..195），而不是 BUTTON_A/B/X/Y， 而 XiaoJi
     * 自己的街机键位把它们配成 191=A 190=B 188=C 189=D —— 所以这里必须按原始码翻译，不能过 translateLegacy（那是给主机核用的，会把面板键搅乱）。
     */
    private static int bitFor(int code) {
        switch (code) {
            // 随包手柄：通用按钮，XiaoJi 街机键序
            case 191:
                return 1 << 6; // A
            case 190:
                return 1 << 7; // B
            case 188:
                return 1 << 8; // C
            case 189:
                return 1 << 9; // D
            case 193:
                return 1 << 10; // E
            case 195:
                return 1 << 11; // F
            case 196:
                return BIT_COIN;
            case 197:
                return BIT_START;
            case 192:
                return 1 << 10; // L1 → E
            case 194:
                return 1 << 11; // L2 → F
            // 标准手柄
            case android.view.KeyEvent.KEYCODE_BUTTON_A:
                return 1 << 6;
            case android.view.KeyEvent.KEYCODE_BUTTON_B:
                return 1 << 7;
            case android.view.KeyEvent.KEYCODE_BUTTON_X:
                return 1 << 8;
            case android.view.KeyEvent.KEYCODE_BUTTON_Y:
                return 1 << 9;
            case android.view.KeyEvent.KEYCODE_BUTTON_L1:
                return 1 << 10;
            case android.view.KeyEvent.KEYCODE_BUTTON_R1:
                return 1 << 11;
            case android.view.KeyEvent.KEYCODE_BUTTON_SELECT:
                return BIT_COIN;
            case android.view.KeyEvent.KEYCODE_BUTTON_START:
            case android.view.KeyEvent.KEYCODE_ENTER:
                return BIT_START;
            // 方向（方向键，以及摇杆合成出来的码）
            case android.view.KeyEvent.KEYCODE_DPAD_UP:
                return BIT_UP;
            case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                return BIT_DOWN;
            case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                return BIT_LEFT;
            case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                return BIT_RIGHT;
            default:
                return 0;
        }
    }
}
