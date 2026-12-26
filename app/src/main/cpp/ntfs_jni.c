#define _GNU_SOURCE
#include "rufus_block_io.h"
#include "rufus_mkntfs_hooks.h"

#include <errno.h>
#include <getopt.h>
#include <inttypes.h>
#include <pthread.h>
#include <setjmp.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "config.h"
#include "types.h"
#include "logging.h"

static pthread_mutex_t g_mkntfs_mutex = PTHREAD_MUTEX_INITIALIZER;
static RufusBlockContext g_ctx;
static jmp_buf g_exit_jmp;
static volatile int g_exit_active = 0;

#ifdef __ANDROID__
#define HOST_TRACE(fmt, ...) ((void)0)
#else
#define HOST_TRACE(fmt, ...) do { fprintf(stderr, "[ntfs_jni] " fmt "\n", ##__VA_ARGS__); fflush(stderr); } while (0)
#endif

void rufus_mkntfs_exit(int code) {
    if (g_exit_active) {
        longjmp(g_exit_jmp, code == 0 ? 1000 : code);
    }
    abort();
}

static int rufus_ntfs_log_handler(
    const char *function,
    const char *file,
    int line,
    u32 level,
    void *data,
    const char *format,
    va_list args
) {
    (void)function;
    (void)file;
    (void)line;
    (void)data;

    RufusBlockContext *ctx = rufus_block_get_active();
    if (!ctx || !format) return 0;

    char msg[512];
    int n = vsnprintf(msg, sizeof(msg), format, args);
    if (n <= 0) return 0;

    /* Append errno string for PERROR messages */
    if ((level & NTFS_LOG_LEVEL_PERROR) && errno != 0) {
        size_t len = strlen(msg);
        while (len > 0 && (msg[len - 1] == '\n' || msg[len - 1] == '\r')) {
            msg[--len] = '\0';
        }
        snprintf(msg + len, sizeof(msg) - len, ": %s", strerror(errno));
    }

    char prefixed[540];
    const char *tag = (level & (NTFS_LOG_LEVEL_ERROR | NTFS_LOG_LEVEL_CRITICAL | NTFS_LOG_LEVEL_PERROR))
        ? "NTFS ERR: "
        : (level & NTFS_LOG_LEVEL_WARNING)
            ? "NTFS WARN: "
            : "NTFS: ";
    snprintf(prefixed, sizeof(prefixed), "%s%s", tag, msg);
    rufus_block_log(ctx, prefixed);
    return n;
}

JNIEXPORT jstring JNICALL
Java_com_rufusdroid_app_engine_NativeBridge_nativeGetNtfs3gVersion(
    JNIEnv *env,
    jclass clazz
) {
    (void)clazz;
#ifdef PACKAGE_VERSION
    return (*env)->NewStringUTF(env, PACKAGE_VERSION);
#else
    return (*env)->NewStringUTF(env, "unknown");
#endif
}

JNIEXPORT jint JNICALL
Java_com_rufusdroid_app_engine_NativeBridge_nativeFormatNtfs(
    JNIEnv *env,
    jclass clazz,
    jint blockSize,
    jlong partStartLba,
    jlong partSectorCount,
    jint clusterSizeBytes,
    jstring volumeLabel,
    jobject callback
) {
    (void)clazz;

    pthread_mutex_lock(&g_mkntfs_mutex);

    HOST_TRACE("enter bs=%d start=%" PRId64 " count=%" PRId64 " cluster=%d", (int)blockSize, (int64_t)partStartLba, (int64_t)partSectorCount, (int)clusterSizeBytes);
    if (rufus_block_ctx_init(&g_ctx, env, callback, (int32_t)blockSize, (int64_t)partStartLba, (int64_t)partSectorCount) != 0) {
        HOST_TRACE("ctx_init failed");
        pthread_mutex_unlock(&g_mkntfs_mutex);
        return -10;
    }
    HOST_TRACE("ctx_init ok");

    char sector_arg[32];
    char start_arg[32];
    char count_arg[32];
    char cluster_arg[32];
    char label_arg[128];
    label_arg[0] = '\0';

    snprintf(sector_arg, sizeof(sector_arg), "%d", (int)blockSize);
    snprintf(start_arg, sizeof(start_arg), "%" PRId64, (int64_t)partStartLba);
    snprintf(count_arg, sizeof(count_arg), "%" PRId64, (int64_t)partSectorCount);

    if (volumeLabel != NULL) {
        const char *utf = (*env)->GetStringUTFChars(env, volumeLabel, NULL);
        if (utf) {
            snprintf(label_arg, sizeof(label_arg), "%s", utf);
            (*env)->ReleaseStringUTFChars(env, volumeLabel, utf);
        }
    }

    char *argv[20];
    int argc = 0;
    argv[argc++] = "mkntfs";
    argv[argc++] = "-F";
    argv[argc++] = "-Q";
    argv[argc++] = "-I";
    argv[argc++] = "-s";
    argv[argc++] = sector_arg;
    argv[argc++] = "-p";
    argv[argc++] = start_arg;
    argv[argc++] = "-H";
    argv[argc++] = "255";
    argv[argc++] = "-S";
    argv[argc++] = "63";
    if (clusterSizeBytes > 0) {
        snprintf(cluster_arg, sizeof(cluster_arg), "%d", (int)clusterSizeBytes);
        argv[argc++] = "-c";
        argv[argc++] = cluster_arg;
    }
    if (label_arg[0] != '\0') {
        argv[argc++] = "-L";
        argv[argc++] = label_arg;
    }
    argv[argc++] = RUFUS_VIRTUAL_DEV_PATH;
    argv[argc++] = count_arg;
    argv[argc] = NULL;

    rufus_block_set_active(&g_ctx);
    rufus_block_progress(&g_ctx, 0.03f, "Menjalankan mkntfs (ntfs-3g)...");

    /* Configure ntfs-3g logging to route into RufusDroid Live Log */
    ntfs_log_set_handler(rufus_ntfs_log_handler);
    ntfs_log_clear_levels(0xFFFFFFFFU);
    ntfs_log_set_levels(
        NTFS_LOG_LEVEL_QUIET |
        NTFS_LOG_LEVEL_INFO |
        NTFS_LOG_LEVEL_WARNING |
        NTFS_LOG_LEVEL_ERROR |
        NTFS_LOG_LEVEL_PERROR |
        NTFS_LOG_LEVEL_CRITICAL
    );
    ntfs_log_clear_flags(NTFS_LOG_FLAG_ONLYNAME | NTFS_LOG_FLAG_FILENAME | NTFS_LOG_FLAG_LINE | NTFS_LOG_FLAG_FUNCTION);

    /* Reset embedded mkntfs static state & getopt_long globals */
    rufus_mkntfs_reset_statics();
    opterr = 0;
#if defined(__GLIBC__)
    optind = 0;
#elif defined(__ANDROID__) || defined(__BIONIC__) || defined(__APPLE__) || defined(__FreeBSD__)
    optreset = 1;
    optind = 1;
#else
    optind = 1;
#endif

    HOST_TRACE("calling rufus_mkntfs_main argc=%d label='%s'", argc, label_arg);
    g_exit_active = 1;
    int jmp_rc = setjmp(g_exit_jmp);
    volatile int rc = -1;
    if (jmp_rc == 0) {
        rc = rufus_mkntfs_main(argc, argv);
    } else {
        rc = (jmp_rc == 1000) ? 0 : jmp_rc;
    }
    g_exit_active = 0;
    HOST_TRACE("rufus_mkntfs_main returned rc=%d jmp_rc=%d cancelled=%d", (int)rc, jmp_rc, (int)g_ctx.cancelled);

    if (g_ctx.cancelled) {
        rc = -99;
    } else if (rc == 0) {
        rufus_block_progress(&g_ctx, 0.96f, "Format NTFS selesai.");
    }

    ntfs_log_set_handler(ntfs_log_handler_null);
    rufus_block_set_active(NULL);
    rufus_block_ctx_destroy(&g_ctx);
    HOST_TRACE("exit rc=%d", (int)rc);
    pthread_mutex_unlock(&g_mkntfs_mutex);
    return (jint)rc;
}
