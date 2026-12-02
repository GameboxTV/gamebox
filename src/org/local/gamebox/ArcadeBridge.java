package org.local.gamebox;

/**
 * JNI bridge to XiaoJi's libfba.so (FBA v0.2.97.x) for the ARCADE platform. The bridge .so
 * (jni/arcade_bridge.c) dlopen()s libfba.so and forwards to its exported fba* C symbols — no XiaoJi
 * glue (libmain.so has a signature check).
 *
 * <p>Input is a per-player 32-bit mask (from XiaoJi AppConfig.keyMapValue): UP=1<<0 DOWN=1<<1
 * LEFT=1<<2 RIGHT=1<<3 COIN=1<<4 START=1<<5 A=1<<6 B=1<<7 C=1<<8 D=1<<9 E=1<<10 F=1<<11
 */
public class ArcadeBridge {
    /** libPath = absolute path of libfba.so; romDir = directory of the rom (BIOS search root). */
    public static native int nativeInit(String libPath, String romDir);

    public static native int nativeLoadRom(String romPath);

    public static native int nativeRunFrame(int draw);

    public static native void nativeSetKey(int player, int mask);

    public static native void nativeSetSound(int on);

    public static native int nativeGetWidth();

    public static native int nativeGetHeight();

    /** BurnDrvGetFlags(); bits 1/2 = vertical/flipped orientation (informational). */
    public static native int nativeFlags();

    /** Upload core framebuffer to a 1024x512 RGB565 texture; returns texture id. GL thread only. */
    public static native int nativeUploadFrame();

    public static native int nativeSaveState(String path);

    public static native int nativeLoadState(String path);

    public static native void nativeUnload();

    /** Diagnostics: dump raw frame (header w,h,flags + RGB565) for offline inspection. */
    public static native int nativeDumpFrame(String path);

    /** Verbose diagnostics (frame checksums) on/off. */
    public static native void nativeSetDebug(int on);

    /** A/B diagnostic: disable all input writes (isolates dip vs input issues). */
    public static native void nativeSetInputsEnabled(int on);

    /** Diagnostics: "name,len,crc" per ROM the loaded driver expects. */
    public static native String nativeDumpRoms();

    /** Diagnostics: "i:name/tType/mMask ..." for the loaded driver's inputs. */
    public static native String nativeDumpInputs();
}
