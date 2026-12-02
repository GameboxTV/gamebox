/* Game Box mbedTLS 3.6.x user overrides for Android API 19 (no NDK, zig + Bionic). */
#ifndef GAMEBOX_TLS_MBEDTLS_CONFIG_H
#define GAMEBOX_TLS_MBEDTLS_CONFIG_H

/* Disable POSIX/stdio/filesystem/socket/timing modules that depend on musl vs Bionic ABIs. */
#undef MBEDTLS_FS_IO
#undef MBEDTLS_PSA_ITS_FILE_C
#undef MBEDTLS_PSA_CRYPTO_STORAGE_C
#undef MBEDTLS_NET_C
#undef MBEDTLS_TIMING_C
#undef MBEDTLS_DEBUG_C
#undef MBEDTLS_SELF_TEST
#undef MBEDTLS_SSL_SRV_C
#undef MBEDTLS_SSL_PROTO_DTLS
#undef MBEDTLS_SSL_DTLS_ANTI_REPLAY
#undef MBEDTLS_SSL_DTLS_HELLO_VERIFY
#undef MBEDTLS_SSL_DTLS_CONNECTION_ID
#undef MBEDTLS_SSL_DTLS_SRTP
#undef MBEDTLS_SSL_COOKIE_C
#undef MBEDTLS_PK_WRITE_C
#undef MBEDTLS_X509_CREATE_C
#undef MBEDTLS_X509_CRT_WRITE_C
#undef MBEDTLS_X509_CSR_WRITE_C
#undef MBEDTLS_KEY_EXCHANGE_PSK_ENABLED
#undef MBEDTLS_KEY_EXCHANGE_DHE_PSK_ENABLED
#undef MBEDTLS_KEY_EXCHANGE_ECDHE_PSK_ENABLED
#undef MBEDTLS_KEY_EXCHANGE_RSA_PSK_ENABLED
#undef MBEDTLS_KEY_EXCHANGE_ECJPAKE_ENABLED
#undef MBEDTLS_ECJPAKE_C

/* Use /dev/urandom directly via Bionic open/read/close. */
#define MBEDTLS_NO_PLATFORM_ENTROPY
#define MBEDTLS_ENTROPY_HARDWARE_ALT

/* Avoid Bionic vs musl time_t / struct tm ABI mismatch while still checking X.509 cert expiry. */
typedef long long gamebox_time_t;
gamebox_time_t gamebox_time(gamebox_time_t *t);
#define MBEDTLS_HAVE_TIME
#define MBEDTLS_HAVE_TIME_DATE
#define MBEDTLS_PLATFORM_TIME_TYPE_MACRO gamebox_time_t
#define MBEDTLS_PLATFORM_TIME_MACRO gamebox_time
#define MBEDTLS_PLATFORM_MS_TIME_ALT
#define MBEDTLS_PLATFORM_GMTIME_R_ALT

/* Thread-safe global PSA / DRBG state via Bionic pthread_mutex_*. */
#define MBEDTLS_THREADING_C
#define MBEDTLS_THREADING_ALT

#endif
