package org.local.gamebox;

import org.local.gamebox.ui.Icons;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Window;
import android.view.WindowManager;

import com.xiaoji.emu.BaseVrActivity;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.HashMap;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Emulation activity. Runs in process ":emu" (see manifest) because all
 * XiaoJi core libs export the same Java_com_xiaoji_emu_BaseVrActivity_*
 * symbols — one core per process, kill the process to unload.
 *
 * Contract (reverse engineered from XiaoJi TV v1.1.8):
 *  - GLSurfaceView with DEFAULT EGL config (RGB565, GLES1 fixed-function Java side)
 *  - on GL thread: startGame(emuType, romPath) once, then runFrame(0) per frame;
 *    the core renders into its own GL texture, getTextureId() returns it.
 *  - Audio is handled natively by the core (OpenSL ES).
 *  - Input: putKey(player, androidKeyCode, 1|0). Standard codes:
 *    DPAD 19-22, A=96 B=97 X=99 Y=100, L1=102 R1=103 L2=104 R2=105,
 *    SELECT=109 START=108.
 *  - Saves: saveState(slot)/loadState(slot); menu via BACK or SELECT+START.
 */
public class EmuActivity extends org.local.gamebox.ui.BaseActivity {
    private static final String TAG = "gamebox";

    private String emuType = "FC";
    private String romPath;
    private boolean arcade = false;
    private boolean arcadeVertical = false;
    private GLSurfaceView view;
    private EmuRenderer renderer;
    private volatile boolean coreReady = false;
    private boolean menuShowing = false;
    private boolean selectDown = false, startDown = false;

    // deviceId -> player index (0=1P, 1=2P, ...), first-seen gets lowest slot
    private final HashMap<Integer, Integer> devicePlayer = new HashMap<>();
    // deviceId -> pressed dpad bitmask from analog sticks (UP=1 DOWN=2 LEFT=4 RIGHT=8)
    private final HashMap<Integer, Integer> stickState = new HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        if (getIntent() != null) {
            String e = getIntent().getStringExtra("emu");
            String r = getIntent().getStringExtra("rom");
            if (e != null) emuType = e;
            if (r != null) romPath = r;
        }
        if (romPath == null) { finish(); return; }
        logInput = getIntent().getBooleanExtra("loginput", false);
        dirMode = getSharedPreferences("gamebox", 0).getInt("arcadeDirMode", 0);
        Log.i(TAG, "emu=" + emuType + " rom=" + romPath);
        Platform platform = Platform.of(emuType);
        arcade = platform != null && platform.arcade;

        if (arcade) {
            // bridge 会 dlopen app lib 目录里的 libfba.so；BIOS zip 必须紧挨着 rom
            // （fbaInit 的 dir 就是搜索根）
            System.loadLibrary("arcadebridge");
            Log.i(TAG, "loaded libarcadebridge");
            ensureArcadeBios(new java.io.File(romPath).getParentFile());
        } else {
            // 认不出来的平台名交给 nesmain 兜底（和以前一样）
            String lib = (platform != null && platform.coreLib() != null) ? platform.coreLib() : "nesmain";
            System.loadLibrary(lib);
            Log.i(TAG, "loaded lib" + lib);
        }

        view = new GLSurfaceView(this);
        view.setKeepScreenOn(true);
        view.setFocusable(true);
        view.setFocusableInTouchMode(true);
        view.requestFocus();
        renderer = new EmuRenderer();
        view.setRenderer(renderer);
        setContentView(view);
    }

    // ---- key mapping ----

    /** 把随包的 BIOS 拷到 rom 旁边（缺的跳过）。名单来自 Platform。 */
    private void ensureArcadeBios(java.io.File romDir) {
        if (romDir == null) return;
        for (String base : Platform.ARCADE.biosNames()) {
            String name = base + ".zip";
            java.io.File dest = new java.io.File(romDir, name);
            if (dest.exists()) continue;
            java.io.InputStream in = null;
            java.io.FileOutputStream out = null;
            try {
                in = getAssets().open("bios/" + name);
                out = new java.io.FileOutputStream(dest);
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                Log.i(TAG, "installed bios " + name);
            } catch (java.io.FileNotFoundException e) {
                // 这个 BIOS 没随包带（只带了 neogeo / pgm），用不到就算了
                dest.delete();
            } catch (Exception e) {
                Log.w(TAG, "bios " + name + " not installed: " + e);
                dest.delete();
            } finally {
                try { if (in != null) in.close(); } catch (Exception ignored) {}
                try { if (out != null) out.close(); } catch (Exception ignored) {}
            }
        }
    }

    // ---- arcade input: per-player 32-bit mask (AppConfig.keyMapValue order) ----
    //
    // The bundled pad reports generic KEYCODE_BUTTON_1..8 (188..195) rather than
    // BUTTON_A/B/X/Y, and XiaoJi's own arcade keymap (AppConfig.fbaDefaultKeymap)
    // pairs them as 191=A 190=B 188=C 189=D — so arcade input must be mapped from
    // the RAW code, not through translateLegacy() (which exists for the console
    // cores and would scramble the face buttons).
    // Standard gamepad codes stay supported for other pads.

    private final int[] padMask = new int[4];
    private boolean logInput = false;

    // Vertical boards: FBA stores the frame rotated 90°, and the game's own
    // direction inputs live in that rotated frame — so pressing "up" on an
    // upright portrait picture scrolls sideways. XiaoJi ships two keymaps for
    // exactly this (AppConfig.keyMapValue vs keyMapValueRot); ours defaults to
    // "auto" and can be flipped live from the in-game menu because the sign
    // depends on which way a given board's artwork was rotated.
    //   0 = auto (rotate when the driver is vertical)
    //   1 = never rotate
    //   2 = always rotate the other way
    private int dirMode = 0;

    private static final int BIT_UP = 1 << 0, BIT_DOWN = 1 << 1,
            BIT_LEFT = 1 << 2, BIT_RIGHT = 1 << 3,
            BIT_COIN = 1 << 4, BIT_START = 1 << 5;

    /** Bit for a raw key code, or 0 when the key is not a game input. */
    private static int arcadeBitFor(int code) {
        switch (code) {
            // bundled pad: generic buttons, XiaoJi arcade order
            case 191: return 1 << 6;   // A
            case 190: return 1 << 7;   // B
            case 188: return 1 << 8;   // C
            case 189: return 1 << 9;   // D
            case 193: return 1 << 10;  // E
            case 195: return 1 << 11;  // F
            case 196: return BIT_COIN;
            case 197: return BIT_START;
            case 192: return 1 << 10;  // L1 -> E
            case 194: return 1 << 11;  // L2 -> F
            // standard gamepad
            case KeyEvent.KEYCODE_BUTTON_A: return 1 << 6;
            case KeyEvent.KEYCODE_BUTTON_B: return 1 << 7;
            case KeyEvent.KEYCODE_BUTTON_X: return 1 << 8;
            case KeyEvent.KEYCODE_BUTTON_Y: return 1 << 9;
            case KeyEvent.KEYCODE_BUTTON_L1: return 1 << 10;
            case KeyEvent.KEYCODE_BUTTON_R1: return 1 << 11;
            case KeyEvent.KEYCODE_BUTTON_SELECT: return BIT_COIN;
            case KeyEvent.KEYCODE_BUTTON_START:
            case KeyEvent.KEYCODE_ENTER: return BIT_START;
            // directions (dpad keys and stick-derived codes)
            case KeyEvent.KEYCODE_DPAD_UP: return BIT_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return BIT_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return BIT_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return BIT_RIGHT;
            default: return 0;
        }
    }

    /** Rotate a direction bit by 90° (physical -> game axes). */
    private int rotateDir(int bit) {
        switch (bit) {
            case BIT_UP:    return BIT_RIGHT;
            case BIT_RIGHT: return BIT_DOWN;
            case BIT_DOWN:  return BIT_LEFT;
            case BIT_LEFT:  return BIT_UP;
            default:        return bit;
        }
    }

    private int rotateDirReverse(int bit) {
        switch (bit) {
            case BIT_UP:    return BIT_LEFT;
            case BIT_LEFT:  return BIT_DOWN;
            case BIT_DOWN:  return BIT_RIGHT;
            case BIT_RIGHT: return BIT_UP;
            default:        return bit;
        }
    }

    private boolean dirRotated() {
        if (dirMode == 1) return false;
        if (dirMode == 2) return true;
        return arcadeVertical;   // auto
    }

    /** @return true when the event was an arcade input and was consumed. */
    private boolean arcadeKey(int player, int code, boolean down) {
        int bit = arcadeBitFor(code);
        if (bit == 0 || player < 0 || player > 3) return false;
        if ((bit & (BIT_UP | BIT_DOWN | BIT_LEFT | BIT_RIGHT)) != 0) {
            if (dirRotated()) bit = (dirMode == 2) ? rotateDirReverse(bit) : rotateDir(bit);
        }
        if (logInput) Log.i(TAG, "arcade key " + code + " -> bit 0x"
                + Integer.toHexString(bit) + (down ? " down" : " up"));
        if (down) padMask[player] |= bit; else padMask[player] &= ~bit;
        ArcadeBridge.nativeSetKey(player, padMask[player]);
        return true;
    }

    private void putKey(int player, int mapped, int down) {
        if (arcade) arcadeKey(player, mapped, down != 0);
        else BaseVrActivity.putKey(player, mapped, down);
    }

    private String statePath() {
        return romPath + ".state0";
    }

    private static int translateLegacy(int code) {
        switch (code) {
            case 190: return 96;  // A
            case 189: return 97;  // B
            case 191: return 99;  // X
            case 188: return 100; // Y
            case 192: return 102; // L1
            case 193: return 103; // R1
            case 194: return 104; // L2
            case 195: return 105; // R2
            case 197: return 108; // START
            case 196: return 109; // SELECT
            default:  return code;
        }
    }

    /** Return what the core expects; 0 = not a game key. */
    private static int mapKey(int rawCode) {
        switch (translateLegacy(rawCode)) {
            case KeyEvent.KEYCODE_DPAD_UP:    return 19;
            case KeyEvent.KEYCODE_DPAD_DOWN:  return 20;
            case KeyEvent.KEYCODE_DPAD_LEFT:  return 21;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return 22;
            case KeyEvent.KEYCODE_BUTTON_A:   return 96;
            case KeyEvent.KEYCODE_BUTTON_B:   return 97;
            case KeyEvent.KEYCODE_BUTTON_X:   return 99;
            case KeyEvent.KEYCODE_BUTTON_Y:   return 100;
            case KeyEvent.KEYCODE_BUTTON_L1:  return 102;
            case KeyEvent.KEYCODE_BUTTON_R1:  return 103;
            case KeyEvent.KEYCODE_BUTTON_L2:  return 104;
            case KeyEvent.KEYCODE_BUTTON_R2:  return 105;
            case KeyEvent.KEYCODE_BUTTON_START:
            case KeyEvent.KEYCODE_ENTER:      return 108; // START
            case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_MENU:       return 109; // SELECT
            default:                          return 0;
        }
    }

    private int playerFor(int deviceId) {
        Integer p = devicePlayer.get(deviceId);
        if (p == null) {
            p = devicePlayer.size();
            devicePlayer.put(deviceId, p);
            Log.i(TAG, "input device " + deviceId + " assigned to player " + (p + 1));
        }
        return p;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (org.local.gamebox.ui.ActionMenu.handleKeyEvent(ev)) {
            if (menuShowing && !org.local.gamebox.ui.ActionMenu.isOpen()) resumeGame();
            return true;
        }
        int code = ev.getKeyCode();
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;
        // while the in-game menu is open, don't feed the core or re-open the menu
        if (menuShowing) return true;
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_MODE) {
            if (!down) showMenu();
            return true;
        }
        if (!coreReady) return true;
        if (arcade) {
            // raw-code path: the pad's 188..195 must not go through translateLegacy
            if (code == KeyEvent.KEYCODE_BUTTON_SELECT || code == 196) selectDown = down;
            if (code == KeyEvent.KEYCODE_BUTTON_START || code == 197 || code == KeyEvent.KEYCODE_ENTER) startDown = down;
            if (down && selectDown && startDown) {
                selectDown = startDown = false;
                showMenu();
                return true;
            }
            if (logInput) Log.i(TAG, "rawkey code=" + code + " action=" + ev.getAction()
                    + " dev=" + ev.getDeviceId() + " src=0x" + Integer.toHexString(ev.getSource()));
            if (arcadeKey(playerFor(ev.getDeviceId()), code, down)) return true;
            return super.dispatchKeyEvent(ev);
        }
        int mapped = mapKey(code);
        if (mapped == 0) return super.dispatchKeyEvent(ev);

        // SELECT+START combo opens menu
        if (mapped == 109) selectDown = down;
        if (mapped == 108) startDown = down;
        if (down && selectDown && startDown) {
            selectDown = startDown = false;
            showMenu();
            return true;
        }
        putKey(playerFor(ev.getDeviceId()), mapped, down ? 1 : 0);
        return true;
    }

    // ---- analog stick -> digital dpad (XiaoJi EmuJoystick equivalent) ----

    // press/release thresholds differ so a stick resting near the edge does not
    // oscillate, and diagonals are easier to reach than with a single 0.5 cut
    private static final float STICK_PRESS = 0.45f;
    private static final float STICK_RELEASE = 0.30f;

    @Override
    public boolean onGenericMotionEvent(MotionEvent ev) {
        if (org.local.gamebox.ui.ActionMenu.handleMotionEvent(ev)) return true;
        if ((ev.getSource() & InputDevice.SOURCE_CLASS_JOYSTICK) == 0) {
            return super.onGenericMotionEvent(ev);
        }
        if (!coreReady || menuShowing) return true;
        float x = ev.getAxisValue(MotionEvent.AXIS_HAT_X);
        float y = ev.getAxisValue(MotionEvent.AXIS_HAT_Y);
        if (Math.abs(x) < 0.01f && Math.abs(y) < 0.01f) {
            x = ev.getAxisValue(MotionEvent.AXIS_X);
            y = ev.getAxisValue(MotionEvent.AXIS_Y);
        }
        int dev = ev.getDeviceId();
        Integer oldObj = stickState.get(dev);
        int old = oldObj == null ? 0 : oldObj;

        int bits = 0;
        bits |= axisToBit(y, -1, (old & 1) != 0) ? 1 : 0;   // UP
        bits |= axisToBit(y, +1, (old & 2) != 0) ? 2 : 0;   // DOWN
        bits |= axisToBit(x, -1, (old & 4) != 0) ? 4 : 0;   // LEFT
        bits |= axisToBit(x, +1, (old & 8) != 0) ? 8 : 0;   // RIGHT
        if (logInput && bits != old) {
            float hx = ev.getAxisValue(MotionEvent.AXIS_HAT_X);
            float hy = ev.getAxisValue(MotionEvent.AXIS_HAT_Y);
            Log.i(TAG, "stick bits " + old + " -> " + bits + "  X=" + x + " Y=" + y
                    + " HAT=" + hx + "," + hy + " dev=" + dev);
        }
        if (bits != old) {
            stickState.put(dev, bits);
            int player = playerFor(dev);
            int[] codes = {19, 20, 21, 22}; // UP DOWN LEFT RIGHT
            for (int i = 0; i < 4; i++) {
                int b = 1 << i;
                if ((bits & b) != (old & b)) {
                    putKey(player, codes[i], (bits & b) != 0 ? 1 : 0);
                }
            }
        }
        return true;
    }

    /** Hysteresis: latch at STICK_PRESS, drop only below STICK_RELEASE. */
    private static boolean axisToBit(float v, int sign, boolean wasOn) {
        float t = wasOn ? STICK_RELEASE : STICK_PRESS;
        return sign > 0 ? v > t : v < -t;
    }

    // ---- in-game menu ----

    private static final String[] DIR_MODE_LABELS = {"自动", "不旋转", "反向旋转"};

    private void showMenu() {
        if (menuShowing) return;
        menuShowing = true;
        renderer.paused = true;
        if (coreReady && !arcade) BaseVrActivity.pauseEmu(1);
        java.util.ArrayList<org.local.gamebox.ui.ActionMenu.Item> items = new java.util.ArrayList<>();
        items.add(new org.local.gamebox.ui.ActionMenu.Item(Icons.PLAY_ARROW, "继续游戏"));
        items.add(new org.local.gamebox.ui.ActionMenu.Item(Icons.SAVE, "保存进度"));
        items.add(new org.local.gamebox.ui.ActionMenu.Item(Icons.RESTORE, "读取进度"));
        items.add(new org.local.gamebox.ui.ActionMenu.Item(Icons.REFRESH, "重新开始"));
        if (arcade) items.add(new org.local.gamebox.ui.ActionMenu.Item(
                Icons.TUNE, "方向：" + DIR_MODE_LABELS[dirMode]));
        final int exitIndex = items.size();
        items.add(new org.local.gamebox.ui.ActionMenu.Item(Icons.LOGOUT, "退出游戏").danger());
        org.local.gamebox.ui.ActionMenu.show(this, "游戏菜单",
                items.toArray(new org.local.gamebox.ui.ActionMenu.Item[0]),
                new org.local.gamebox.ui.ActionMenu.OnPick() {
            @Override public void onPick(int i) {
                if (i == exitIndex) { exitGame(); return; }
                if (arcade && i == 4) {
                    dirMode = (dirMode + 1) % 3;
                    getSharedPreferences("gamebox", 0).edit().putInt("arcadeDirMode", dirMode).commit();
                    org.local.gamebox.ui.Notify.info("方向：" + DIR_MODE_LABELS[dirMode]
                            + (arcadeVertical ? "（竖屏游戏）" : "（横屏游戏不受影响）"));
                    resumeGame();
                    return;
                }
                if (coreReady) {
                    switch (i) {
                        case 1:
                            if (arcade) ArcadeBridge.nativeSaveState(statePath());
                            else BaseVrActivity.saveState(0);
                            org.local.gamebox.ui.Notify.success("进度已保存");
                            break;
                        case 2:
                            if (arcade) ArcadeBridge.nativeLoadState(statePath());
                            else BaseVrActivity.loadState(0);
                            org.local.gamebox.ui.Notify.success("进度已读取");
                            break;
                        case 3:
                            if (arcade) {
                                // no fbaReset export; restart = unload + load
                                ArcadeBridge.nativeUnload();
                                ArcadeBridge.nativeLoadRom(romPath);
                            } else {
                                BaseVrActivity.resetGame();
                            }
                            org.local.gamebox.ui.Notify.info("游戏已重新开始");
                            break;
                    }
                }
                resumeGame();
            }
        }, new Runnable() {
            @Override public void run() { resumeGame(); }
        });
    }

    private void resumeGame() {
        menuShowing = false;
        if (coreReady && !arcade) BaseVrActivity.pauseEmu(0);
        renderer.paused = false;
    }

    private void exitGame() {
        boolean wasReady = coreReady;
        coreReady = false;
        if (wasReady) {
            try {
                if (arcade) ArcadeBridge.nativeUnload();
                else BaseVrActivity.exitGame();
            } catch (Throwable ignored) {}
        }
        finish();
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    @Override
    protected void onResume() {
        super.onResume();
        view.onResume();
        renderer.paused = menuShowing;
    }

    @Override
    protected void onPause() {
        renderer.paused = true;
        view.onPause();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        showMenu();
    }

    /**
     * One core per process: once a core has been initialised the process must
     * not be reused for another game (the core keeps global state and would
     * SIGSEGV on a second startGame). Leaving the game unloads it.
     */
    @Override
    protected void onStop() {
        super.onStop();
        if (!isFinishing()) {
            exitGame();
        }
    }

    private class EmuRenderer implements GLSurfaceView.Renderer {
        volatile boolean paused = false;
        private boolean started = false;
        private boolean vertexInit = false;
        private int surfaceW, surfaceH;
        private int dumpAtFrame = getIntent().getBooleanExtra("dumpframe", false) ? 240 : 0;
        { if (dumpAtFrame > 0) ArcadeBridge.nativeSetDebug(1); }
        private int framesSinceDump = 0;
        private long fpsT0 = 0;
        private int fpsFrames = 0;
        private FloatBuffer vtx, tex;
        private ShortBuffer idx;

        @Override
        public void onSurfaceCreated(GL10 gl, EGLConfig config) {
            gl.glHint(GL10.GL_PERSPECTIVE_CORRECTION_HINT, GL10.GL_FASTEST);
            gl.glClearColor(0f, 0f, 0f, 1f);
            gl.glClear(GL10.GL_COLOR_BUFFER_BIT | GL10.GL_DEPTH_BUFFER_BIT);
            gl.glShadeModel(GL10.GL_FLAT);
            gl.glEnable(GL10.GL_TEXTURE_2D);
            gl.glDisable(GL10.GL_DITHER);
            gl.glDisable(GL10.GL_LIGHTING);
            gl.glDisable(GL10.GL_BLEND);
            gl.glDisable(GL10.GL_CULL_FACE);
            gl.glDisable(GL10.GL_DEPTH_TEST);
            gl.glEnableClientState(GL10.GL_VERTEX_ARRAY);
            gl.glEnableClientState(GL10.GL_TEXTURE_COORD_ARRAY);
            vertexInit = false;
        }

        @Override
        public void onSurfaceChanged(GL10 gl, int w, int h) {
            surfaceW = w;
            surfaceH = h;
            gl.glViewport(0, 0, w, h);
            gl.glMatrixMode(GL10.GL_PROJECTION);
            gl.glLoadIdentity();
            gl.glOrthof(0, w, h, 0, -1, 1);
            gl.glFrontFace(GL10.GL_CCW);
            vertexInit = false;
        }

        private void initVertexes() {
            int gw, gh;
            boolean vertical = false, flipped = false;
            if (arcade) {
                gw = ArcadeBridge.nativeGetWidth();
                gh = ArcadeBridge.nativeGetHeight();
                // BurnDrvGetFlags(): bit2 = ORIENTATION_VERTICAL, bit1 = _FLIPPED.
                // Vertical boards come out of FBA already rotated 90° CW inside
                // a landscape-sized buffer (verified against a raw frame dump of
                // 1942: 256x224 holding an upright 224x256 picture), so the
                // renderer has to rotate the sampling back.
                int flags = ArcadeBridge.nativeFlags();
                vertical = (flags & 4) != 0;
                arcadeVertical = vertical;
                flipped = (flags & 2) != 0;
                Log.i(TAG, "arcade flags 0x" + Integer.toHexString(flags)
                        + " src " + gw + "x" + gh + (vertical ? " vertical" : "")
                        + (flipped ? " flipped" : ""));
                if (vertical) { int t = gw; gw = gh; gh = t; }   // display is portrait
            } else {
                gw = BaseVrActivity.getWidth();
                gh = BaseVrActivity.getHeight();
            }
            Log.i(TAG, "core framebuffer " + gw + "x" + gh);
            if (gw <= 0 || gh <= 0) { gw = 4; gh = 3; }

            vtx = ByteBuffer.allocateDirect(48).order(ByteOrder.nativeOrder()).asFloatBuffer();
            tex = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
            idx = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder()).asShortBuffer();

            // aspect-correct: pillarbox or letterbox, centered
            float fitW = surfaceH * (float) gw / gh;
            float fitH = surfaceH;
            if (fitW > surfaceW) {
                fitW = surfaceW;
                fitH = fitW * gh / gw;
            }
            float x0 = (surfaceW - fitW) / 2f;
            float x1 = x0 + fitW;
            float y0 = (surfaceH - fitH) / 2f;
            float y1 = y0 + fitH;
            vtx.put(new float[]{x1, y0, 0, x1, y1, 0, x0, y0, 0, x0, y1, 0});
            if (arcade) {
                // bridge texture is a fixed 1024x512 RGB565 surface; u/v span the
                // used sub-rect so a resolution change never reallocates it.
                // vertices: 0=(x1,y0) 1=(x1,y1) 2=(x0,y0) 3=(x0,y1)
                int sw = ArcadeBridge.nativeGetWidth();
                int sh = ArcadeBridge.nativeGetHeight();
                float su = sw / 1024f;
                float sv = sh / 512f;
                if (!vertical) {
                    tex.put(new float[]{su, 0, su, sv, 0, 0, 0, sv});
                } else if (!flipped) {
                    // 90° CCW: screen x follows the source v axis, y follows -u
                    tex.put(new float[]{su, sv, 0, sv, su, 0, 0, 0});
                } else {
                    // vertical + flipped board: 180° away from the above
                    tex.put(new float[]{0, 0, su, 0, 0, sv, su, sv});
                }
            } else {
                tex.put(new float[]{1, 0, 1, 1, 0, 0, 0, 1});
            }
            idx.put(new short[]{0, 1, 2, 3});
            vtx.position(0);
            tex.position(0);
            idx.position(0);
        }

        @Override
        public void onDrawFrame(GL10 gl) {
            if (!started) {
                started = true;
                if (arcade) {
                    String lib = getApplicationInfo().nativeLibraryDir + "/libfba.so";
                    String dir = new java.io.File(romPath).getParent();
                    int r = ArcadeBridge.nativeInit(lib, dir);
                    int lr = r == 0 ? ArcadeBridge.nativeLoadRom(romPath) : -1;
                    Log.i(TAG, "arcade nativeInit -> " + r + " loadRom -> " + lr);
                    if (getIntent().getBooleanExtra("dumpinputs", false)) {
                        Log.i(TAG, "inputs:" + ArcadeBridge.nativeDumpInputs().replace('\n', ' '));
                    }
                    if (getIntent().getBooleanExtra("noinputs", false)) {
                        ArcadeBridge.nativeSetInputsEnabled(0);
                        Log.i(TAG, "inputs disabled for this run");
                    }
                    if (getIntent().getBooleanExtra("dumproms", false)) {
                        String roms = ArcadeBridge.nativeDumpRoms();
                        if (roms != null) Log.i(TAG, "expected roms:\n" + roms);
                    }
                    if (r == 0 && lr == 0) {
                        ArcadeBridge.nativeSetSound(1);
                        coreReady = true;

                    } else {
                        coreReady = false;
                        Log.e(TAG, "arcade init failed init=" + r + " rom=" + lr);
                        org.local.gamebox.ui.Notify.error(
                                "这个 ROM 与内核版本不匹配（loadRom=" + lr + "），换个源的游戏包试试");
                    }
                } else {
                    int r = BaseVrActivity.startGame(emuType, romPath);
                    Log.i(TAG, "startGame -> " + r);
                    coreReady = true;
                }
                vertexInit = false; // re-read framebuffer size now that a rom is loaded
            }
            if (!vertexInit) {
                vertexInit = true;
                initVertexes();
            }
            if (!paused && coreReady) {
                if (arcade) ArcadeBridge.nativeRunFrame(1);
                else BaseVrActivity.runFrame(0);
            }
            // debug: dump the raw core frame once things are up and running
            if (dumpAtFrame > 0 && ++framesSinceDump == dumpAtFrame) {
                Log.i(TAG, "dumpFrame -> " + ArcadeBridge.nativeDumpFrame(
                        "/mnt/sdcard/" + new java.io.File(romPath).getName() + ".raw"));
                dumpAtFrame = 0;
            }
            // rolling fps report (frame budget on this box is ~16.7ms)
            fpsFrames++;
            long now = System.currentTimeMillis();
            if (fpsT0 == 0) fpsT0 = now;
            else if (now - fpsT0 >= 3000) {
                Log.i(TAG, "fps " + (fpsFrames * 1000L / (now - fpsT0))
                        + (paused ? " (paused)" : ""));
                fpsT0 = now;
                fpsFrames = 0;
            }
            int texId = arcade ? ArcadeBridge.nativeUploadFrame()
                               : BaseVrActivity.getTextureId();
            gl.glBindTexture(GL10.GL_TEXTURE_2D, texId);
            gl.glVertexPointer(3, GL10.GL_FLOAT, 0, vtx);
            gl.glTexCoordPointer(2, GL10.GL_FLOAT, 0, tex);
            gl.glDrawElements(GL10.GL_TRIANGLE_STRIP, 4, GL10.GL_UNSIGNED_SHORT, idx);
        }
    }
}
