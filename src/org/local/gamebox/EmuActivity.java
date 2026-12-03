package org.local.gamebox;

import android.content.Intent;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Window;
import android.view.WindowManager;

import org.local.gamebox.core.CoreSession;
import org.local.gamebox.core.Cores;
import org.local.gamebox.scrape.GameEntry;
import org.local.gamebox.scrape.Library;
import org.local.gamebox.ui.Icons;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.HashMap;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * 模拟器界面。跑在 :emu 进程（见 manifest）—— 所有小鸡核心导出同一批 Java_com_xiaoji_emu_BaseVrActivity_*
 * 符号，一个进程只能载一个核，退出就杀进程。
 *
 * <p>这里只做三件事：把按键翻译成「玩家 + 原始码」交给内核、管菜单、铺一块 GL 画布。 内核之间的差异（载哪个 so、认什么键、帧缓冲什么形状、怎么存档）都在 {@link
 * CoreSession} 的两个 adapter 里。
 *
 * <p>GL 约定： - GLSurfaceView + 默认 EGL 配置（RGB565），Java 侧用 GLES1 固定管线 - 每帧：内核跑一帧 → 拿它渲染好的纹理 →
 * 按比例居中画一个带纹理的四边形 - 音频由内核自己出（OpenSL ES）
 */
public class EmuActivity extends org.local.gamebox.ui.BaseActivity {
    private static final String TAG = "gamebox";

    private String emuType = "FC";
    private String romPath;
    private CoreSession session;
    private GLSurfaceView view;
    private EmuRenderer renderer;
    private volatile boolean coreReady = false;
    private boolean menuShowing = false;
    private boolean selectDown = false, startDown = false;
    private boolean logInput = false;

    // 统一热插拔玩家槽位（0=1P, 1=2P, ...）
    private final GamepadPorts gamepadPorts = new GamepadPorts();
    // deviceId -> 摇杆推出来的方向位（UP=1 DOWN=2 LEFT=4 RIGHT=8）
    private final HashMap<Integer, Integer> stickState = new HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow()
                .setFlags(
                        WindowManager.LayoutParams.FLAG_FULLSCREEN,
                        WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        Intent intent = getIntent();
        if (intent != null) {
            String e = intent.getStringExtra("emu");
            String r = intent.getStringExtra("rom");
            if (e != null) emuType = e;
            if (r != null) romPath = r;
        }
        if (romPath == null) {
            finish();
            return;
        }
        logInput = intent.getBooleanExtra("loginput", false);
        Log.i(TAG, "emu=" + emuType + " rom=" + romPath);

        // 外部运行时平台（FLASH）不该走到这里：改道，然后自己退出
        Platform p0 = Platform.of(emuType);
        if (p0 != null && p0.external) {
            GameEntry ge = Library.find(p0, romPath);
            if (ge == null) {
                ge = new GameEntry();
                ge.platform = p0;
                ge.file = new java.io.File(romPath);
                ge.romBase = GameEntry.stripExt(ge.file.getName());
            }
            FlashRuntime.launch(this, ge);
            finish();
            return;
        }

        session = Cores.create(getApplicationContext(), Platform.of(emuType), romPath, intent);
        gamepadPorts.attach(
                this,
                new GamepadPorts.Listener() {
                    @Override
                    public void onConnected(int player, int deviceId, String name) {
                        org.local.gamebox.ui.Notify.info(
                                getString(R.string.emu_pad_connected, player + 1));
                    }

                    @Override
                    public void onDisconnected(int player, int deviceId) {
                        Integer old = stickState.remove(deviceId);
                        if (old != null && old != 0 && coreReady) {
                            for (int i = 0; i < 4; i++) {
                                if ((old & (1 << i)) != 0)
                                    session.key(player, STICK_CODES[i], false);
                            }
                        }
                        org.local.gamebox.ui.Notify.info(
                                getString(R.string.emu_pad_disconnected, player + 1));
                    }
                });

        view = new GLSurfaceView(this);
        view.setKeepScreenOn(true);
        view.setFocusable(true);
        view.setFocusableInTouchMode(true);
        view.requestFocus();
        renderer = new EmuRenderer();
        view.setRenderer(renderer);
        setContentView(view);
    }

    // ---- 按键：翻译成「玩家 + 原始码」，内核自己认 ----

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (org.local.gamebox.ui.ActionMenu.handleKeyEvent(ev)) {
            if (menuShowing && !org.local.gamebox.ui.ActionMenu.isOpen()) resumeGame();
            return true;
        }
        int code = ev.getKeyCode();
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;

        if (menuShowing) return true; // 菜单开着就别喂内核，也别再开菜单
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_MODE) {
            if (!down) showMenu();
            return true;
        }
        if (!coreReady) return true;

        // SELECT+START 开菜单。这套手柄发的是 196/197，标准手柄是 BUTTON_SELECT/START
        if (code == KeyEvent.KEYCODE_BUTTON_SELECT || code == 196) selectDown = down;
        if (code == KeyEvent.KEYCODE_BUTTON_START
                || code == 197
                || code == KeyEvent.KEYCODE_ENTER) {
            startDown = down;
        }
        if (down && selectDown && startDown) {
            selectDown = false;
            startDown = false;
            showMenu();
            return true;
        }

        if (logInput) {
            Log.i(
                    TAG,
                    "rawkey code="
                            + code
                            + " action="
                            + ev.getAction()
                            + " dev="
                            + ev.getDeviceId()
                            + " src=0x"
                            + Integer.toHexString(ev.getSource()));
        }
        if (!session.key(playerFor(ev.getDeviceId()), code, down))
            return super.dispatchKeyEvent(ev);
        return true;
    }

    // ---- 摇杆 → 方向键 ----
    //
    // 按下和松开的阈值不一样，免得摇杆停在边缘时来回抖；
    // 斜方向比单阈值 0.5 更好按。
    private static final float STICK_PRESS = 0.45f;
    private static final float STICK_RELEASE = 0.30f;
    private static final int[] STICK_CODES = {19, 20, 21, 22}; // UP DOWN LEFT RIGHT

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
        bits |= axisToBit(y, -1, (old & 1) != 0) ? 1 : 0; // UP
        bits |= axisToBit(y, +1, (old & 2) != 0) ? 2 : 0; // DOWN
        bits |= axisToBit(x, -1, (old & 4) != 0) ? 4 : 0; // LEFT
        bits |= axisToBit(x, +1, (old & 8) != 0) ? 8 : 0; // RIGHT
        if (logInput && bits != old) {
            Log.i(
                    TAG,
                    "stick bits "
                            + old
                            + " -> "
                            + bits
                            + "  X="
                            + x
                            + " Y="
                            + y
                            + " HAT="
                            + ev.getAxisValue(MotionEvent.AXIS_HAT_X)
                            + ","
                            + ev.getAxisValue(MotionEvent.AXIS_HAT_Y)
                            + " dev="
                            + dev);
        }
        if (bits != old) {
            stickState.put(dev, bits);
            int player = playerFor(dev);
            for (int i = 0; i < 4; i++) {
                int b = 1 << i;
                if ((bits & b) != (old & b)) {
                    session.key(player, STICK_CODES[i], (bits & b) != 0);
                }
            }
        }
        return true;
    }

    private static boolean axisToBit(float v, int sign, boolean wasOn) {
        float t = wasOn ? STICK_RELEASE : STICK_PRESS;
        return sign > 0 ? v > t : v < -t;
    }

    private int playerFor(int deviceId) {
        return gamepadPorts.portOf(deviceId);
    }

    // ---- 游戏内菜单 ----

    private static final int DIR_INDEX = 4;

    private void showMenu() {
        if (menuShowing) return;
        menuShowing = true;
        renderer.paused = true;
        if (coreReady) session.pause(true);

        java.util.ArrayList<org.local.gamebox.ui.ActionMenu.Item> items =
                new java.util.ArrayList<>();
        items.add(
                new org.local.gamebox.ui.ActionMenu.Item(
                        Icons.PLAY_ARROW, getString(R.string.emu_menu_resume)));
        items.add(
                new org.local.gamebox.ui.ActionMenu.Item(
                        Icons.SAVE, getString(R.string.emu_menu_save)));
        items.add(
                new org.local.gamebox.ui.ActionMenu.Item(
                        Icons.RESTORE, getString(R.string.emu_menu_load)));
        items.add(
                new org.local.gamebox.ui.ActionMenu.Item(
                        Icons.REFRESH, getString(R.string.emu_menu_restart)));
        final String dirLabel = session.directionModeLabel();
        if (dirLabel != null) {
            items.add(new org.local.gamebox.ui.ActionMenu.Item(Icons.TUNE, dirLabel));
        }
        final int exitIndex = items.size();
        items.add(
                new org.local.gamebox.ui.ActionMenu.Item(
                                Icons.LOGOUT, getString(R.string.emu_menu_exit))
                        .danger());

        org.local.gamebox.ui.ActionMenu.show(
                this,
                getString(R.string.emu_menu_title),
                items.toArray(new org.local.gamebox.ui.ActionMenu.Item[0]),
                new org.local.gamebox.ui.ActionMenu.OnPick() {
                    @Override
                    public void onPick(int i) {
                        if (i == exitIndex) {
                            exitGame();
                            return;
                        }
                        if (dirLabel != null && i == DIR_INDEX) {
                            org.local.gamebox.ui.Notify.info(session.cycleDirectionMode());
                            resumeGame();
                            return;
                        }
                        if (coreReady) {
                            switch (i) {
                                case 1:
                                    session.saveState();
                                    org.local.gamebox.ui.Notify.success(
                                            getString(R.string.emu_saved));
                                    break;
                                case 2:
                                    session.loadState();
                                    org.local.gamebox.ui.Notify.success(
                                            getString(R.string.emu_loaded));
                                    break;
                                case 3:
                                    session.restart();
                                    org.local.gamebox.ui.Notify.info(
                                            getString(R.string.emu_restarted));
                                    break;
                            }
                        }
                        resumeGame();
                    }
                },
                new Runnable() {
                    @Override
                    public void run() {
                        resumeGame();
                    }
                });
    }

    private void resumeGame() {
        menuShowing = false;
        if (coreReady) session.pause(false);
        renderer.paused = false;
    }

    private void exitGame() {
        gamepadPorts.detach();
        boolean wasReady = coreReady;
        coreReady = false;
        if (wasReady) {
            try {
                session.unload();
            } catch (Throwable ignored) {
            }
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

    /** 一个进程只伺候一个内核：内核起来之后不能再换游戏（核心留着全局状态， 第二次 startGame 会 SIGSEGV）。所以离开界面就等于卸载。 */
    @Override
    protected void onStop() {
        super.onStop();
        if (!isFinishing()) {
            exitGame();
        }
    }

    @Override
    protected void onDestroy() {
        gamepadPorts.detach();
        super.onDestroy();
    }

    // ---- 画面 ----

    private class EmuRenderer implements GLSurfaceView.Renderer {
        volatile boolean paused = false;
        private boolean started = false;
        private boolean vertexInit = false;
        private int surfaceW, surfaceH;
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

        /** 按比例居中铺一个四边形：宽了加左右黑边，高了加上下黑边。 */
        private void initVertexes() {
            int gw = session.displayWidth();
            int gh = session.displayHeight();
            if (gw <= 0 || gh <= 0) {
                gw = 4;
                gh = 3;
            }
            Log.i(TAG, "core framebuffer " + gw + "x" + gh);

            vtx = ByteBuffer.allocateDirect(48).order(ByteOrder.nativeOrder()).asFloatBuffer();
            tex = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
            idx = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder()).asShortBuffer();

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
            vtx.put(new float[] {x1, y0, 0, x1, y1, 0, x0, y0, 0, x0, y1, 0});

            float[] uv = new float[8];
            session.textureCoords(uv);
            tex.put(uv);

            idx.put(new short[] {0, 1, 2, 3});
            vtx.position(0);
            tex.position(0);
            idx.position(0);
        }

        @Override
        public void onDrawFrame(GL10 gl) {
            if (!started) {
                started = true;
                coreReady = session.start();
                if (!coreReady) {
                    org.local.gamebox.ui.Notify.error(getString(R.string.emu_boot_failed));
                }
                vertexInit = false; // 内核起来了，重新读一次帧缓冲尺寸
            }
            if (!vertexInit) {
                vertexInit = true;
                initVertexes();
            }
            if (!paused && coreReady) session.runFrame();

            // 滚动报 fps（这个盒子的帧预算约 16.7ms）
            fpsFrames++;
            long now = System.currentTimeMillis();
            if (fpsT0 == 0) fpsT0 = now;
            else if (now - fpsT0 >= 3000) {
                Log.i(
                        TAG,
                        "fps " + (fpsFrames * 1000L / (now - fpsT0)) + (paused ? " (paused)" : ""));
                fpsT0 = now;
                fpsFrames = 0;
            }

            int texId = session.textureId();
            gl.glBindTexture(GL10.GL_TEXTURE_2D, texId);
            gl.glVertexPointer(3, GL10.GL_FLOAT, 0, vtx);
            gl.glTexCoordPointer(2, GL10.GL_FLOAT, 0, tex);
            gl.glDrawElements(GL10.GL_TRIANGLE_STRIP, 4, GL10.GL_UNSIGNED_SHORT, idx);
        }
    }
}
