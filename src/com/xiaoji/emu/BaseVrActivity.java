package com.xiaoji.emu;

/**
 * JNI shim: the XiaoJi cores (libnesmain/libsnesmain/libmdmain/...) export
 * Java_com_xiaoji_emu_BaseVrActivity_* symbols. JNI resolves static natives by the declaring class
 * name, so this class must keep this exact FQN. Signatures decompiled from XiaoJi TV v1.1.8 (jadx).
 */
public class BaseVrActivity {
    public static native int startGame(String emuType, String romPath);

    public static native void runFrame(int unused);

    public static native void pauseEmu(int paused);

    public static native void resetGame();

    public static native void exitGame();

    public static native int putKey(int player, int keyCode, int down);

    public static native int getWidth();

    public static native int getHeight();

    public static native int getTextureId();

    public static native void drawBmp(android.graphics.Bitmap bitmap);

    public static native void saveState(int slot);

    public static native void loadState(int slot);

    public static native String getSlotPngPath(int slot);
}
