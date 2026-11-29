// Game Box — FBA arcade bridge.
//
// Thin JNI shim that dlopen()s XiaoJi's libfba.so (FBA v0.2.97.x) and forwards
// to its exported fba* C symbols. Reverse engineered from XiaoJi TV v1.1.8:
//
//   fbaInit(path, unused, ret)     -> returns ret; stores path in globals+0x10
//   fbaLoadRom(romPath)            -> int (0 = ok), loads + DrvInit
//   fbaUnloadRom()                 -> DrvExit/BurnLibExit/memset globals
//   fbaCoreLoop(draw)              -> int; draw!=0: InpMake + RunOneFrame(1)
//   fbaSetKeyState(player, mask)   -> writes 32-bit input mask per player
//                                     (UP=1<<0 DN=1<<1 L=1<<2 R=1<<3 COIN=1<<4
//                                      START=1<<5 A=1<<6 B=1<<7 C=1<<8 D=1<<9
//                                      E=1<<10 F=1<<11 — from AppConfig.keyMapValue)
//   fbaSetSoundEnable(on)          -> globals+8
//   fbaGetVideoData()              -> uint16_t* RGB565, pitch == width*2
//                                     (proven by libmain drawGL: glTexSubImage2D
//                                      with 1024x512 texture, width*2 stride)
//   fbaGetVideoWidth/Height()      -> int
//   fbaNeedRotVideo()              -> BurnDrvGetFlags() (bits 1&2 = vertical)
//   fbaSaveState(path)/fbaLoadState(path) -> BurnStateSave/Load(path, 1)
//
// GL upload is done here on the GL thread because the app links GLESv1 via JNI
// anyway; keeping it native keeps EmuActivity's renderer identical to the
// existing FC/SFC/MD path (getTextureId() -> glBindTexture -> draw).

#include <jni.h>
#include <stdio.h>
#include <string.h>

// ---- minimal bionic/GLES declarations (no NDK on the build host; ABI-stable) ----
extern void *dlopen(const char *filename, int flag);
extern void *dlsym(void *handle, const char *symbol);
extern char *dlerror(void);
#define RTLD_NOW 2
#define RTLD_GLOBAL 0x100  // bionic value, not glibc's 4

extern int __android_log_print(int prio, const char *tag, const char *fmt, ...);
#define ANDROID_LOG_INFO 4
#define ANDROID_LOG_ERROR 6

// GLES 1.1 fixed-function subset (ABI-stable since API 4)
typedef unsigned int GLenum;
typedef unsigned int GLbitfield;
typedef int GLint;
typedef int GLsizei;
typedef unsigned int GLuint;
extern void glGenTextures(GLsizei n, GLuint *textures);
extern void glBindTexture(GLenum target, GLuint texture);
extern void glTexParameteri(GLenum target, GLenum pname, GLint param);
extern void glTexImage2D(GLenum target, GLint level, GLint internalformat,
                         GLsizei width, GLsizei height, GLint border,
                         GLenum format, GLenum type, const void *pixels);
extern void glTexSubImage2D(GLenum target, GLint level, GLint xoffset,
                            GLint yoffset, GLsizei width, GLsizei height,
                            GLenum format, GLenum type, const void *pixels);
extern void glDeleteTextures(GLsizei n, const GLuint *textures);
#define GL_TEXTURE_2D 0x0DE1
#define GL_TEXTURE_MIN_FILTER 0x2801
#define GL_TEXTURE_MAG_FILTER 0x2800
#define GL_NEAREST 0x2600
#define GL_TEXTURE_WRAP_S 0x2802
#define GL_TEXTURE_WRAP_T 0x2803
#define GL_CLAMP_TO_EDGE 0x812F
#define GL_RGB 0x1907
#define GL_UNSIGNED_SHORT_5_6_5 0x8363

#define TAG "arcadebridge"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(5, TAG, __VA_ARGS__)

static void *g_lib = NULL;

typedef void *(*fn_fbaInit)(const char *, void *, void *);
typedef int (*fn_fbaLoadRom)(const char *);
typedef void (*fn_fbaUnloadRom)(void);
typedef int (*fn_fbaCoreLoop)(int);
typedef void (*fn_fbaSetKeyState)(int, int);
typedef void (*fn_fbaSetSoundEnable)(int);
typedef unsigned short *(*fn_fbaGetVideoData)(void);
typedef int (*fn_fbaGetVideoWidth)(void);
typedef int (*fn_fbaGetVideoHeight)(void);
typedef int (*fn_fbaNeedRotVideo)(void);
typedef int (*fn_fbaSaveState)(const char *);
typedef int (*fn_fbaLoadState)(const char *);

// Standard FBA ABI: {szName, nType(u8), pVal, nMask, szInfo} = 20 bytes on arm32.
typedef struct {
    char *szName;
    unsigned char nType;
    void *pVal;
    unsigned int nMask;
    char *szInfo;
} BurnInputInfo;
typedef int (*fn_BurnDrvGetInputInfo)(BurnInputInfo *, unsigned int);
// XiaoJi's FBA keeps a private input remap table; InpMake() bails out until
// InpInit() has built it. Their glue layer (libmain.so, signature-gated) calls
// it — we must call it ourselves or no input ever reaches a driver.
typedef int (*fn_InpInit)(void);
// InpDIP() applies the driver's DIP defaults — also normally called by the
// sign-gated glue layer. Without it every dip cell stays 0, which on the older
// Capcom boards means "free play + operator/test page" and the game never boots
// past its settings screen.
typedef void (*fn_InpDIP)(void);
static fn_fbaInit p_fbaInit;
static fn_fbaLoadRom p_fbaLoadRom;
static fn_fbaUnloadRom p_fbaUnloadRom;
static fn_fbaCoreLoop p_fbaCoreLoop;
static fn_fbaSetKeyState p_fbaSetKeyState;
static fn_fbaSetSoundEnable p_fbaSetSoundEnable;
static fn_fbaGetVideoData p_fbaGetVideoData;
static fn_fbaGetVideoWidth p_fbaGetVideoWidth;
static fn_fbaGetVideoHeight p_fbaGetVideoHeight;
static fn_fbaNeedRotVideo p_fbaNeedRotVideo;
static fn_fbaSaveState p_fbaSaveState;
static fn_fbaLoadState p_fbaLoadState;
static fn_BurnDrvGetInputInfo p_BurnDrvGetInputInfo;
static fn_InpInit p_InpInit;
static fn_InpDIP p_InpDIP;

static GLuint g_tex = 0;
// Core frames are uploaded into a fixed 1024x512 RGB565 texture: FBA's largest
// board surface, so a driver change never needs a texture realloc.
#define TEX_W 1024
#define TEX_H 512

// Input latch: a press shorter than one frame would be missed by the core (it
// samples inputs once per RunOneFrame). Keep pressed bits asserted for at least
// one frame so taps always register, like a real gamepad's minimum hold.
static long g_frame_no = 0;
static int g_debug = 0;
static int g_mask[4];
static int g_sticky[4];

// Bound input cells, name-matched from BurnDrvGetInputInfo. In this FBA build
// each digital input owns its own byte (P1 Up/Down/Left are adjacent bytes), so
// there is no 32-bit mask to OR — we write 1/0 to the driver's own variable.
// This bypasses XiaoJi's InpMake(), whose private remap table is only filled by
// their (signature-gated) glue layer.
//   slot: 0=UP 1=DOWN 2=LEFT 3=RIGHT 4=COIN 5=START 6..11=A..F
static unsigned char *g_slot[4][12];
static int g_inp_init_ok = 0;

static void clear_slots(void) {
    for (int p = 0; p < 4; p++)
        for (int s = 0; s < 12; s++) g_slot[p][s] = NULL;
}

static int ci_eq(const char *a, const char *b) {
    while (*a && *b) {
        char ca = *a, cb = *b;
        if (ca >= 'A' && ca <= 'Z') ca += 32;
        if (cb >= 'A' && cb <= 'Z') cb += 32;
        if (ca != cb) return 0;
        a++; b++;
    }
    return *a == 0 && *b == 0;
}

/** Parse a driver input name into (player, slot); slot<0 = ignore.
 *  Handles every naming style seen so far:
 *    "P1 Coin" / "p1 fire 1" / "P1 Button A"   (NeoGeo, CPS, PGM)
 *    "Coin 1" / "Start 1" / "Up" / "Fire 1"    (1942 and other classic boards)
 *  Cocktail/duplicate rows ("Up (Cocktail)") are rejected: the direction
 *  keywords must be the whole remainder of the name.
 */
static int slot_of(const char *name, int *player) {
    if (!name) return -1;
    const char *s = name;
    int p = -1;
    if ((s[0] == 'P' || s[0] == 'p') && s[1] >= '1' && s[1] <= '4'
            && (s[2] == ' ' || s[2] == 0)) {
        p = s[1] - '1';
        s += 2;
    }
    while (*s == ' ') s++;
    char kw[8];
    int n = 0;
    while (*s && *s != ' ' && n < 7) kw[n++] = *s++;
    kw[n] = 0;
    while (*s == ' ') s++;
    const char *arg = s;

    static const char *dir[4] = {"up", "down", "left", "right"};
    for (int i = 0; i < 4; i++) {
        if (ci_eq(kw, dir[i]) && arg[0] == 0) { *player = p < 0 ? 0 : p; return i; }
    }
    if (ci_eq(kw, "coin") || ci_eq(kw, "start")) {
        if (p < 0) p = (arg[0] >= '1' && arg[0] <= '4' && arg[1] == 0) ? arg[0] - '1' : 0;
        *player = p;
        return ci_eq(kw, "coin") ? 4 : 5;
    }
    if (ci_eq(kw, "fire") || ci_eq(kw, "button")) {
        *player = p < 0 ? 0 : p;
        char c = arg[0];
        if (arg[1] != 0) return -1;
        if (c >= '1' && c <= '6') return 6 + (c - '1');
        if (c >= 'A' && c <= 'F') return 6 + (c - 'A');
        if (c >= 'a' && c <= 'f') return 6 + (c - 'a');
        return -1;
    }
    return -1;
}

static void build_inputs(void) {
    clear_slots();
    if (!p_BurnDrvGetInputInfo) return;
    int bound = 0;
    for (unsigned int i = 0; i < 96; i++) {
        BurnInputInfo ii;
        memset(&ii, 0, sizeof(ii));
        if (p_BurnDrvGetInputInfo(&ii, i) != 0) break;
        if (ii.nType != 1) continue;             // 1 = BIT_DIGITAL
        if (!ii.pVal) continue;
        int player = 0;
        int slot = slot_of(ii.szName, &player);
        if (slot < 0) continue;
        g_slot[player][slot] = (unsigned char *)ii.pVal;
        bound++;
    }
    LOGI("bound %d input cells", bound);
    if (bound < 8) {
        // unusual naming: log the raw table so the parser can be extended
        for (unsigned int i = 0; i < 12; i++) {
            BurnInputInfo ii;
            memset(&ii, 0, sizeof(ii));
            if (p_BurnDrvGetInputInfo(&ii, i) != 0) break;
            LOGI("  in[%u] type=%d name=%s", i, ii.nType, ii.szName ? ii.szName : "?");
        }
    }
}

static int g_inputs_enabled = 1;

static void apply_inputs(void) {
    if (!g_inputs_enabled) return;
    if (g_inp_init_ok && p_fbaSetKeyState) {
        // normal path: masks -> core's own input table (InpMake consumes them)
        for (int p = 0; p < 4; p++)
            p_fbaSetKeyState(p, g_mask[p] | g_sticky[p]);
        return;
    }
    // fallback: poke the driver's input cells directly
    for (int p = 0; p < 4; p++) {
        int m = g_mask[p] | g_sticky[p];
        for (int s = 0; s < 12; s++) {
            unsigned char *cell = g_slot[p][s];
            if (cell) *cell = (unsigned char)((m >> s) & 1);
        }
    }
}

#define LOAD(name)                                                  \
    do {                                                            \
        p_##name = (fn_##name)dlsym(g_lib, #name);                  \
        if (!p_##name) { LOGE("dlsym %s failed", #name); return -1; } \
    } while (0)

static int load_core(JNIEnv *env, jstring libPath) {
    if (g_lib) return 0;
    const char *path = (*env)->GetStringUTFChars(env, libPath, NULL);
    LOGI("dlopen %s", path);
    // KitKat's linker rejects RTLD_GLOBAL (added in L), so RTLD_NOW alone:
    // libfba resolves its own deps and we dlsym through the returned handle.
    g_lib = dlopen(path, RTLD_NOW);
    (*env)->ReleaseStringUTFChars(env, libPath, path);
    if (!g_lib) { LOGE("dlopen failed: %s", dlerror()); return -1; }
    LOAD(fbaInit);
    LOAD(fbaLoadRom);
    LOAD(fbaUnloadRom);
    LOAD(fbaCoreLoop);
    LOAD(fbaSetKeyState);
    LOAD(fbaSetSoundEnable);
    LOAD(fbaGetVideoData);
    LOAD(fbaGetVideoWidth);
    LOAD(fbaGetVideoHeight);
    LOAD(fbaNeedRotVideo);
    LOAD(fbaSaveState);
    LOAD(fbaLoadState);
    p_BurnDrvGetInputInfo = (fn_BurnDrvGetInputInfo)dlsym(g_lib, "BurnDrvGetInputInfo");
    if (!p_BurnDrvGetInputInfo) LOGW("BurnDrvGetInputInfo missing");
    p_InpInit = (fn_InpInit)dlsym(g_lib, "_Z7InpInitv");   // InpInit()
    if (!p_InpInit) LOGW("InpInit missing");
    p_InpDIP = (fn_InpDIP)dlsym(g_lib, "_Z6InpDIPv");      // InpDIP()
    if (!p_InpDIP) LOGW("InpDIP missing");
    LOGI("all fba symbols resolved");
    return 0;
}


JNIEXPORT jint JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeInit(JNIEnv *env, jclass cls,
                                               jstring libPath, jstring romDir) {
    (void)cls;
    if (load_core(env, libPath) != 0) return -1;
    const char *dir = (*env)->GetStringUTFChars(env, romDir, NULL);
    // fbaInit(path, unused, ret) stores path in globals+0x10 (non-null = use the
    // core's 5-buffer ring for getVideoData) and returns its 3rd argument
    // verbatim, so pass a sentinel to distinguish "called" from "failed".
    // NULL (single live buffer) was tried and leaves NeoGeo drivers black — the
    // ring is required, it just costs one frame of latency.
    void *r = p_fbaInit(dir, NULL, (void *)1);
    (*env)->ReleaseStringUTFChars(env, romDir, dir);
    LOGI("fbaInit -> %p", r);
    return r == (void *)1 ? 0 : -1;
}

JNIEXPORT jint JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeLoadRom(JNIEnv *env, jclass cls,
                                                  jstring romPath) {
    (void)env; (void)cls;
    if (!g_lib) return -1;
    const char *p = (*env)->GetStringUTFChars(env, romPath, NULL);
    int r = p_fbaLoadRom(p);
    (*env)->ReleaseStringUTFChars(env, romPath, p);
    LOGI("fbaLoadRom -> %d", r);
    if (r == 0) {
        build_inputs();
        if (p_InpInit) {
            g_inp_init_ok = (p_InpInit() == 0);
            LOGI("InpInit -> ok=%d", g_inp_init_ok);
        }
        if (p_InpDIP) {
            p_InpDIP();
            LOGI("InpDIP applied");
        }
    }
    return r;
}

JNIEXPORT void JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeSetKey(JNIEnv *env, jclass cls,
                                                 jint player, jint mask) {
    (void)env; (void)cls;
    if (player < 0 || player > 3) return;
    int pressed = mask & ~g_mask[player];
    g_mask[player] = mask;
    g_sticky[player] |= pressed;
}

JNIEXPORT jint JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeRunFrame(JNIEnv *env, jclass cls,
                                                   jint draw) {
    (void)env; (void)cls;
    if (!p_fbaCoreLoop) return -1;
    apply_inputs();
    int r = p_fbaCoreLoop(draw);
    if (g_debug && g_frame_no % 300 == 0 && p_fbaGetVideoData) {
        unsigned short *fb = p_fbaGetVideoData();
        if (fb) {
            unsigned int sum = 0;
            for (int i = 0; i < 4096; i++) sum = sum * 31u + fb[i * 17];
            LOGI("frame %d checksum %08x", g_frame_no, sum);
        }
    }
    g_frame_no++;
    for (int p = 0; p < 4; p++) g_sticky[p] = 0;
    return r;
}

JNIEXPORT void JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeSetSound(JNIEnv *env, jclass cls,
                                                   jint on) {
    (void)env; (void)cls;
    if (p_fbaSetSoundEnable) p_fbaSetSoundEnable(on);
}

JNIEXPORT jint JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeGetWidth(JNIEnv *env, jclass cls) {
    (void)env; (void)cls;
    return p_fbaGetVideoWidth ? p_fbaGetVideoWidth() : 0;
}

JNIEXPORT jint JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeGetHeight(JNIEnv *env, jclass cls) {
    (void)env; (void)cls;
    return p_fbaGetVideoHeight ? p_fbaGetVideoHeight() : 0;
}

JNIEXPORT jint JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeFlags(JNIEnv *env, jclass cls) {
    (void)env; (void)cls;
    // BurnDrvGetFlags(): bits 1/2 are ORIENTATION_VERTICAL / _FLIPPED. FBA has
    // already rotated the frame buffer for vertical boards by this point, so
    // this is informational (logged) rather than a scaling input.
    return p_fbaNeedRotVideo ? p_fbaNeedRotVideo() : 0;
}

// Upload core framebuffer into a 1024x512 RGB565 texture; returns texture id.
// Must be called on the GL thread.
JNIEXPORT jint JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeUploadFrame(JNIEnv *env, jclass cls) {
    (void)env; (void)cls;
    if (!p_fbaGetVideoData) return 0;
    unsigned short *fb = p_fbaGetVideoData();
    if (!fb) return (jint)g_tex;
    int w = p_fbaGetVideoWidth();
    int h = p_fbaGetVideoHeight();
    if (w <= 0 || h <= 0 || w > TEX_W || h > TEX_H) return (jint)g_tex;
    if (!g_tex) {
        glGenTextures(1, &g_tex);
        glBindTexture(GL_TEXTURE_2D, g_tex);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB, TEX_W, TEX_H, 0, GL_RGB,
                     GL_UNSIGNED_SHORT_5_6_5, NULL);
    } else {
        glBindTexture(GL_TEXTURE_2D, g_tex);
    }
    glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, w, h, GL_RGB,
                    GL_UNSIGNED_SHORT_5_6_5, fb);
    return (jint)g_tex;
}

JNIEXPORT jint JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeSaveState(JNIEnv *env, jclass cls,
                                                    jstring path) {
    (void)cls;
    if (!p_fbaSaveState) return -1;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    int r = p_fbaSaveState(p);
    (*env)->ReleaseStringUTFChars(env, path, p);
    return r;
}

JNIEXPORT jint JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeLoadState(JNIEnv *env, jclass cls,
                                                    jstring path) {
    (void)cls;
    if (!p_fbaLoadState) return -1;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    int r = p_fbaLoadState(p);
    (*env)->ReleaseStringUTFChars(env, path, p);
    return r;
}

JNIEXPORT void JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeUnload(JNIEnv *env, jclass cls) {
    (void)env; (void)cls;
    if (p_fbaUnloadRom) p_fbaUnloadRom();
    if (g_tex) { glDeleteTextures(1, &g_tex); g_tex = 0; }
    for (int p = 0; p < 4; p++) { g_mask[p] = 0; g_sticky[p] = 0; }
    clear_slots();
    g_inp_init_ok = 0;
}

// ---- diagnostics: dump the loaded driver's input table ---------------------
// FBA ABI: {szName, nType(u8), pVal, nMask, szInfo} — 20 bytes on arm32.
JNIEXPORT jstring JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeDumpInputs(JNIEnv *env, jclass cls) {
    (void)cls;
    if (!p_BurnDrvGetInputInfo) return NULL;
    char buf[1800];
    buf[0] = 0;
    int n = 0;
    for (unsigned int i = 0; i < 26; i++) {
        BurnInputInfo ii;
        memset(&ii, 0, sizeof(ii));
        if (p_BurnDrvGetInputInfo(&ii, i) != 0) break;
        int used = (int)strlen(buf);
        if (used > (int)sizeof(buf) - 90) break;
        // print both candidate layouts so the real field order is obvious
        unsigned int *raw = (unsigned int *)&ii;
        snprintf(buf + used, sizeof(buf) - used, "%u:%s +8=0x%x +12=0x%x\n",
                 i, ii.szName ? ii.szName : "?", raw[2], raw[3]);
        n++;
    }
    LOGI("inputs(%d): %s", n, buf);
    return (*env)->NewStringUTF(env, buf);
}

// ---- diagnostics: dump the raw core frame so the true layout can be inspected
// offline (rotation, pitch, visible area) instead of guessing texcoords.
JNIEXPORT jint JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeDumpFrame(JNIEnv *env, jclass cls,
                                                    jstring path) {
    (void)cls;
    if (!p_fbaGetVideoData) return -1;
    unsigned short *fb = p_fbaGetVideoData();
    int w = p_fbaGetVideoWidth();
    int h = p_fbaGetVideoHeight();
    if (!fb || w <= 0 || h <= 0) return -2;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    FILE *f = fopen(p, "wb");
    (*env)->ReleaseStringUTFChars(env, path, p);
    if (!f) return -3;
    // header: magic, width, height, flags — then w*h RGB565 LE
    int flags = p_fbaNeedRotVideo ? p_fbaNeedRotVideo() : 0;
    unsigned int hdr[4] = {0x46524241 /*ABRF*/, (unsigned)w, (unsigned)h, (unsigned)flags};
    fwrite(hdr, sizeof(hdr), 1, f);
    fwrite(fb, 2, (size_t)w * h, f);
    fclose(f);
    LOGI("dumped frame %dx%d flags 0x%x", w, h, flags);
    return 0;
}

/** Enable/disable verbose diagnostics (frame checksums). */
JNIEXPORT void JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeSetDebug(JNIEnv *env, jclass cls, jint on) {
    (void)env; (void)cls;
    g_debug = on;
}

// ---- diagnostics: what ROMs does the loaded driver expect? ------------------
// FBA ABI: struct BurnRomInfo { char* szName; UINT32 nLen; UINT32 nCrc; UINT32 nType; }
typedef struct {
    char *szName;
    unsigned int nLen;
    unsigned int nCrc;
    unsigned int nType;
} BurnRomInfo;
typedef int (*fn_BurnDrvGetRomInfo)(BurnRomInfo *, unsigned int);

JNIEXPORT jstring JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeDumpRoms(JNIEnv *env, jclass cls) {
    (void)cls;
    fn_BurnDrvGetRomInfo f = (fn_BurnDrvGetRomInfo)dlsym(g_lib, "BurnDrvGetRomInfo");
    if (!f) return NULL;
    char buf[4096];
    buf[0] = 0;
    int n = 0;
    for (unsigned int i = 0; i < 64; i++) {
        BurnRomInfo ri;
        memset(&ri, 0, sizeof(ri));
        if (f(&ri, i) != 0) break;
        int used = (int)strlen(buf);
        if (used > (int)sizeof(buf) - 80) break;
        snprintf(buf + used, sizeof(buf) - used, "%s,%u,%08x\n",
                 ri.szName ? ri.szName : "?", ri.nLen, ri.nCrc);
        n++;
    }
    LOGI("driver expects %d roms", n);
    return (*env)->NewStringUTF(env, buf);
}


/** A/B diagnostic: stop touching any input cell (dip vs input isolation). */
JNIEXPORT void JNICALL
Java_org_local_gamebox_ArcadeBridge_nativeSetInputsEnabled(JNIEnv *env, jclass cls, jint on) {
    (void)env; (void)cls;
    g_inputs_enabled = on;
}
