#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "mbedtls/build_info.h"
#include "mbedtls/ctr_drbg.h"
#include "mbedtls/entropy.h"
#include "mbedtls/error.h"
#include "mbedtls/platform_time.h"
#include "mbedtls/platform_util.h"
#include "mbedtls/ssl.h"
#include "mbedtls/threading.h"
#include "mbedtls/x509_crt.h"
#include "psa/crypto.h"

// ---- Bionic API 19 declarations (avoid musl header ABI mismatches) ----
extern int open(const char *path, int flags, ...);
extern long read(int fd, void *buf, size_t count);
extern int close(int fd);
extern int gettimeofday(void *tv, void *tz);
extern int pthread_mutex_init(void *mutex, const void *attr);
extern int pthread_mutex_destroy(void *mutex);
extern int pthread_mutex_lock(void *mutex);
extern int pthread_mutex_unlock(void *mutex);
extern int __android_log_print(int prio, const char *tag, const char *fmt, ...);

// Avoid musl stdio.h vs Bionic __sF mismatch in mbedtls_snprintf if needed:
extern int snprintf(char *str, size_t size, const char *format, ...);

#define TAG "gamebox-tls"
#define LOGI(...) __android_log_print(4, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(5, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(6, TAG, __VA_ARGS__)

// ---- Platform hooks required by tls_mbedtls_config.h ----

gamebox_time_t gamebox_time(gamebox_time_t *t) {
    struct { long tv_sec; long tv_usec; } tv;
    if (gettimeofday(&tv, NULL) != 0) tv.tv_sec = 0;
    gamebox_time_t res = (gamebox_time_t) tv.tv_sec;
    if (t != NULL) *t = res;
    return res;
}

mbedtls_ms_time_t mbedtls_ms_time(void) {
    struct { long tv_sec; long tv_usec; } tv;
    if (gettimeofday(&tv, NULL) != 0) return 0;
    return (mbedtls_ms_time_t) tv.tv_sec * 1000LL + (mbedtls_ms_time_t) (tv.tv_usec / 1000L);
}

struct tm *mbedtls_platform_gmtime_r(const mbedtls_time_t *tt, struct tm *tm_buf) {
    if (tt == NULL || tm_buf == NULL) return NULL;
    long long t = *tt;
    long long days = t >= 0 ? t / 86400LL : (t - 86399LL) / 86400LL;
    long long rem = t - days * 86400LL;
    long long z = days + 719468LL;
    long long era = (z >= 0 ? z : z - 146096LL) / 146097LL;
    unsigned doe = (unsigned) (z - era * 146097LL);
    unsigned yoe = (doe - doe / 1460U + doe / 36524U - doe / 146096U) / 365U;
    long long y = (long long) yoe + era * 400LL;
    unsigned doy = doe - (365U * yoe + yoe / 4U - yoe / 100U);
    unsigned mp = (5U * doy + 2U) / 153U;
    unsigned d = doy - (153U * mp + 2U) / 5U + 1U;
    unsigned m = mp < 10U ? mp + 3U : mp - 9U;
    y += (m <= 2U);

    memset(tm_buf, 0, sizeof(*tm_buf));
    tm_buf->tm_year = (int) (y - 1900LL);
    tm_buf->tm_mon = (int) (m - 1U);
    tm_buf->tm_mday = (int) d;
    tm_buf->tm_hour = (int) (rem / 3600LL);
    tm_buf->tm_min = (int) ((rem % 3600LL) / 60LL);
    tm_buf->tm_sec = (int) (rem % 60LL);
    return tm_buf;
}

int mbedtls_hardware_poll(void *data, unsigned char *output, size_t len, size_t *olen) {
    (void) data;
    int fd = open("/dev/urandom", 0 /* O_RDONLY */);
    if (fd < 0) return -0x003C; // MBEDTLS_ERR_ENTROPY_SOURCE_FAILED
    size_t got = 0;
    while (got < len) {
        long n = read(fd, output + got, len - got);
        if (n <= 0) {
            close(fd);
            return -0x003C;
        }
        got += (size_t) n;
    }
    close(fd);
    *olen = got;
    return 0;
}

static void gb_mutex_init(mbedtls_threading_mutex_t *m) {
    if (m == NULL) return;
    m->priv = calloc(1, 64);
    if (m->priv != NULL && pthread_mutex_init(m->priv, NULL) != 0) {
        free(m->priv);
        m->priv = NULL;
    }
}

static void gb_mutex_free(mbedtls_threading_mutex_t *m) {
    if (m == NULL || m->priv == NULL) return;
    pthread_mutex_destroy(m->priv);
    free(m->priv);
    m->priv = NULL;
}

static int gb_mutex_lock(mbedtls_threading_mutex_t *m) {
    if (m == NULL || m->priv == NULL) return MBEDTLS_ERR_THREADING_BAD_INPUT_DATA;
    return pthread_mutex_lock(m->priv) == 0 ? 0 : MBEDTLS_ERR_THREADING_MUTEX_ERROR;
}

static int gb_mutex_unlock(mbedtls_threading_mutex_t *m) {
    if (m == NULL || m->priv == NULL) return MBEDTLS_ERR_THREADING_BAD_INPUT_DATA;
    return pthread_mutex_unlock(m->priv) == 0 ? 0 : MBEDTLS_ERR_THREADING_MUTEX_ERROR;
}

// ---- Global TLS state ----

static int g_inited = 0;
static mbedtls_entropy_context g_entropy;
static mbedtls_ctr_drbg_context g_drbg;
static mbedtls_x509_crt g_ca;

static jmethodID g_mid_send = NULL;
static jmethodID g_mid_recv = NULL;
static jfieldID g_fid_err = NULL;

#define IO_BUF_CAP 16384

typedef struct {
    mbedtls_ssl_context ssl;
    mbedtls_ssl_config conf;
    JNIEnv *env;
    jobject jthis;
    jbyteArray jbuf;
} tls_conn_t;

static void set_java_err(JNIEnv *env, jobject jthis, const char *prefix, int ret, uint32_t verify_flags) {
    char msg[384];
    char errbuf[160];
    mbedtls_strerror(ret, errbuf, sizeof(errbuf));
    if (verify_flags != 0) {
        char vbuf[160];
        mbedtls_x509_crt_verify_info(vbuf, sizeof(vbuf), "", verify_flags);
        snprintf(msg, sizeof(msg), "%s (-0x%04x: %s; cert: %s)", prefix, (unsigned) -ret, errbuf, vbuf);
    } else {
        snprintf(msg, sizeof(msg), "%s (-0x%04x: %s)", prefix, (unsigned) -ret, errbuf);
    }
    jstring js = (*env)->NewStringUTF(env, msg);
    if (js != NULL) {
        (*env)->SetObjectField(env, jthis, g_fid_err, js);
        (*env)->DeleteLocalRef(env, js);
    }
}

static int bio_send(void *ctx, const unsigned char *buf, size_t len) {
    tls_conn_t *c = (tls_conn_t *) ctx;
    JNIEnv *env = c->env;
    size_t chunk = len > IO_BUF_CAP ? IO_BUF_CAP : len;
    (*env)->SetByteArrayRegion(env, c->jbuf, 0, (jsize) chunk, (const jbyte *) buf);
    int n = (*env)->CallIntMethod(env, c->jthis, g_mid_send, c->jbuf, (jint) chunk);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return MBEDTLS_ERR_SSL_INTERNAL_ERROR;
    }
    if (n <= 0) return -0x004E; // send failed
    return n;
}

static int bio_recv(void *ctx, unsigned char *buf, size_t len) {
    tls_conn_t *c = (tls_conn_t *) ctx;
    JNIEnv *env = c->env;
    size_t chunk = len > IO_BUF_CAP ? IO_BUF_CAP : len;
    int n = (*env)->CallIntMethod(env, c->jthis, g_mid_recv, c->jbuf, (jint) chunk);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return MBEDTLS_ERR_SSL_INTERNAL_ERROR;
    }
    if (n > 0) {
        (*env)->GetByteArrayRegion(env, c->jbuf, 0, (jsize) n, (jbyte *) buf);
        return n;
    }
    if (n == 0) return 0;                          // EOF
    if (n == -1) return MBEDTLS_ERR_SSL_TIMEOUT;   // SocketTimeoutException
    return -0x004C;                                // IOException
}

JNIEXPORT jint JNICALL
Java_org_local_gamebox_TlsSocket_nativeInit(JNIEnv *env, jclass cls, jbyteArray caPem) {
    if (g_inited) return 0;

    g_mid_send = (*env)->GetMethodID(env, cls, "bioSend", "([BI)I");
    g_mid_recv = (*env)->GetMethodID(env, cls, "bioRecv", "([BI)I");
    g_fid_err = (*env)->GetFieldID(env, cls, "nativeErr", "Ljava/lang/String;");
    if (!g_mid_send || !g_mid_recv || !g_fid_err) return -1;

    mbedtls_threading_set_alt(gb_mutex_init, gb_mutex_free, gb_mutex_lock, gb_mutex_unlock);

    psa_status_t pstat = psa_crypto_init();
    if (pstat != PSA_SUCCESS) {
        LOGE("psa_crypto_init failed: %d", (int) pstat);
        return -2;
    }

    mbedtls_entropy_init(&g_entropy);
    mbedtls_ctr_drbg_init(&g_drbg);
    mbedtls_x509_crt_init(&g_ca);

    const char *pers = "gamebox";
    int ret = mbedtls_ctr_drbg_seed(&g_drbg, mbedtls_entropy_func, &g_entropy,
                                    (const unsigned char *) pers, strlen(pers));
    if (ret != 0) {
        LOGE("ctr_drbg_seed failed: -0x%04x", (unsigned) -ret);
        return ret;
    }

    jsize len = (*env)->GetArrayLength(env, caPem);
    unsigned char *buf = (unsigned char *) malloc((size_t) len + 1U);
    if (!buf) return -3;
    (*env)->GetByteArrayRegion(env, caPem, 0, len, (jbyte *) buf);
    buf[len] = '\0';

    ret = mbedtls_x509_crt_parse(&g_ca, buf, (size_t) len + 1U);
    free(buf);
    if (ret < 0) {
        LOGE("x509_crt_parse failed: -0x%04x", (unsigned) -ret);
        return ret;
    }
    if (ret > 0) {
        LOGW("x509_crt_parse skipped %d cert(s)", ret);
    }

    g_inited = 1;
    LOGI("mbedTLS 3.6.8 initialized");
    return 0;
}

JNIEXPORT jlong JNICALL
Java_org_local_gamebox_TlsSocket_nativeOpen(JNIEnv *env, jobject jthis, jstring jhost) {
    if (!g_inited) return 0;

    tls_conn_t *c = (tls_conn_t *) calloc(1, sizeof(tls_conn_t));
    if (!c) return 0;

    mbedtls_ssl_init(&c->ssl);
    mbedtls_ssl_config_init(&c->conf);
    c->env = env;
    c->jthis = jthis;

    jbyteArray local = (*env)->NewByteArray(env, IO_BUF_CAP);
    if (!local) {
        free(c);
        return 0;
    }
    c->jbuf = (jbyteArray) (*env)->NewGlobalRef(env, local);
    (*env)->DeleteLocalRef(env, local);
    if (!c->jbuf) {
        free(c);
        return 0;
    }

    int ret = mbedtls_ssl_config_defaults(&c->conf,
                                          MBEDTLS_SSL_IS_CLIENT,
                                          MBEDTLS_SSL_TRANSPORT_STREAM,
                                          MBEDTLS_SSL_PRESET_DEFAULT);
    if (ret != 0) {
        set_java_err(env, jthis, "ssl_config_defaults", ret, 0);
        goto fail;
    }

    mbedtls_ssl_conf_authmode(&c->conf, MBEDTLS_SSL_VERIFY_REQUIRED);
    mbedtls_ssl_conf_ca_chain(&c->conf, &g_ca, NULL);
    mbedtls_ssl_conf_rng(&c->conf, mbedtls_ctr_drbg_random, &g_drbg);

    ret = mbedtls_ssl_setup(&c->ssl, &c->conf);
    if (ret != 0) {
        set_java_err(env, jthis, "ssl_setup", ret, 0);
        goto fail;
    }

    const char *host = (*env)->GetStringUTFChars(env, jhost, NULL);
    if (!host) goto fail;
    ret = mbedtls_ssl_set_hostname(&c->ssl, host);
    (*env)->ReleaseStringUTFChars(env, jhost, host);
    if (ret != 0) {
        set_java_err(env, jthis, "ssl_set_hostname", ret, 0);
        goto fail;
    }

    mbedtls_ssl_set_bio(&c->ssl, c, bio_send, bio_recv, NULL);

    while ((ret = mbedtls_ssl_handshake(&c->ssl)) != 0) {
        if (ret != MBEDTLS_ERR_SSL_WANT_READ &&
            ret != MBEDTLS_ERR_SSL_WANT_WRITE &&
            ret != MBEDTLS_ERR_SSL_CRYPTO_IN_PROGRESS) {
            uint32_t vf = mbedtls_ssl_get_verify_result(&c->ssl);
            set_java_err(env, jthis, "TLS handshake failed", ret, vf);
            goto fail;
        }
    }

    return (jlong) (uintptr_t) c;

fail:
    if (c->jbuf) (*env)->DeleteGlobalRef(env, c->jbuf);
    mbedtls_ssl_free(&c->ssl);
    mbedtls_ssl_config_free(&c->conf);
    free(c);
    return 0;
}

JNIEXPORT jint JNICALL
Java_org_local_gamebox_TlsSocket_nativeWrite(JNIEnv *env, jobject jthis, jlong handle,
                                             jbyteArray data, jint off, jint len) {
    tls_conn_t *c = (tls_conn_t *) (uintptr_t) handle;
    if (!c || len <= 0) return 0;

    c->env = env;
    c->jthis = jthis;

    unsigned char stack_buf[4096];
    unsigned char *buf = len <= (jint) sizeof(stack_buf) ? stack_buf : (unsigned char *) malloc((size_t) len);
    if (!buf) return -2;

    (*env)->GetByteArrayRegion(env, data, off, len, (jbyte *) buf);

    jint written = 0;
    while (written < len) {
        int ret = mbedtls_ssl_write(&c->ssl, buf + written, (size_t) (len - written));
        if (ret > 0) {
            written += ret;
        } else if (ret == MBEDTLS_ERR_SSL_WANT_READ || ret == MBEDTLS_ERR_SSL_WANT_WRITE) {
            continue;
        } else {
            set_java_err(env, jthis, "TLS write failed", ret, 0);
            if (buf != stack_buf) free(buf);
            return -2;
        }
    }

    if (buf != stack_buf) free(buf);
    return written;
}

JNIEXPORT jint JNICALL
Java_org_local_gamebox_TlsSocket_nativeRead(JNIEnv *env, jobject jthis, jlong handle,
                                            jbyteArray out, jint off, jint len) {
    tls_conn_t *c = (tls_conn_t *) (uintptr_t) handle;
    if (!c || len <= 0) return -1;

    c->env = env;
    c->jthis = jthis;

    unsigned char stack_buf[16384];
    unsigned char *buf = len <= (jint) sizeof(stack_buf) ? stack_buf : (unsigned char *) malloc((size_t) len);
    if (!buf) return -2;

    for (;;) {
        int ret = mbedtls_ssl_read(&c->ssl, buf, (size_t) len);
        if (ret > 0) {
            (*env)->SetByteArrayRegion(env, out, off, (jsize) ret, (const jbyte *) buf);
            if (buf != stack_buf) free(buf);
            return ret;
        }
        if (ret == 0 || ret == MBEDTLS_ERR_SSL_PEER_CLOSE_NOTIFY || ret == MBEDTLS_ERR_SSL_CONN_EOF) {
            if (buf != stack_buf) free(buf);
            return -1; // EOF
        }
        if (ret == MBEDTLS_ERR_SSL_WANT_READ ||
            ret == MBEDTLS_ERR_SSL_WANT_WRITE ||
            ret == MBEDTLS_ERR_SSL_RECEIVED_NEW_SESSION_TICKET) {
            continue;
        }
        set_java_err(env, jthis, "TLS read failed", ret, 0);
        if (buf != stack_buf) free(buf);
        return -2;
    }
}

JNIEXPORT void JNICALL
Java_org_local_gamebox_TlsSocket_nativeClose(JNIEnv *env, jobject jthis, jlong handle) {
    (void) jthis;
    tls_conn_t *c = (tls_conn_t *) (uintptr_t) handle;
    if (!c) return;
    if (c->jbuf) (*env)->DeleteGlobalRef(env, c->jbuf);
    mbedtls_ssl_free(&c->ssl);
    mbedtls_ssl_config_free(&c->conf);
    free(c);
}
