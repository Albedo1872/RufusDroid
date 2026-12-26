#define _GNU_SOURCE
#include "rufus_block_io.h"
#include "rufus_fs.h"

#include <stdlib.h>
#include <string.h>
#include <time.h>

static int64_t fs_now_ns(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return 0;
    return (int64_t)ts.tv_sec * 1000000000LL + (int64_t)ts.tv_nsec;
}

typedef struct {
    JNIEnv *env;
    jobject cb_obj;
    jmethodID mid_on_entry;
    jmethodID mid_read;
    jmethodID mid_write;
    jmethodID mid_progress;
    jmethodID mid_stat;
    jbyteArray xfer_buf;
    int64_t last_emit_ns;
} JniFsStream;

static int jni_entry_cb(void *user, const char *name, bool is_dir, uint64_t size_bytes) {
    JniFsStream *s = (JniFsStream *)user;
    jstring jname = (*s->env)->NewStringUTF(s->env, name ? name : "");
    if (!jname) {
        if ((*s->env)->ExceptionCheck(s->env)) (*s->env)->ExceptionClear(s->env);
        return -1;
    }
    (*s->env)->CallVoidMethod(s->env, s->cb_obj, s->mid_on_entry, jname, (jboolean)(is_dir ? 1 : 0), (jlong)size_bytes);
    bool exc = (*s->env)->ExceptionCheck(s->env) != 0;
    if (exc) (*s->env)->ExceptionClear(s->env);
    (*s->env)->DeleteLocalRef(s->env, jname);
    return exc ? -1 : 0;
}

static int64_t jni_read_cb(void *user, void *buf, size_t len) {
    JniFsStream *s = (JniFsStream *)user;
    jint chunk = (jint)(len > RUFUS_FS_STREAM_CHUNK ? RUFUS_FS_STREAM_CHUNK : len);
    jint got = (*s->env)->CallIntMethod(s->env, s->cb_obj, s->mid_read, s->xfer_buf, chunk);
    if ((*s->env)->ExceptionCheck(s->env) || got < 0) {
        if ((*s->env)->ExceptionCheck(s->env)) (*s->env)->ExceptionClear(s->env);
        return -1;
    }
    if (got > 0) {
        (*s->env)->GetByteArrayRegion(s->env, s->xfer_buf, 0, got, (jbyte *)buf);
        if ((*s->env)->ExceptionCheck(s->env)) {
            (*s->env)->ExceptionClear(s->env);
            return -1;
        }
    }
    return (int64_t)got;
}

static int jni_write_cb(void *user, const void *buf, size_t len) {
    JniFsStream *s = (JniFsStream *)user;
    size_t off = 0;
    while (off < len) {
        jint chunk = (jint)((len - off) > RUFUS_FS_STREAM_CHUNK ? RUFUS_FS_STREAM_CHUNK : (len - off));
        (*s->env)->SetByteArrayRegion(s->env, s->xfer_buf, 0, chunk, (const jbyte *)((const uint8_t *)buf + off));
        if ((*s->env)->ExceptionCheck(s->env)) {
            (*s->env)->ExceptionClear(s->env);
            return -1;
        }
        jint rc = (*s->env)->CallIntMethod(s->env, s->cb_obj, s->mid_write, s->xfer_buf, chunk);
        if ((*s->env)->ExceptionCheck(s->env) || rc != 0) {
            if ((*s->env)->ExceptionCheck(s->env)) (*s->env)->ExceptionClear(s->env);
            return -1;
        }
        off += (size_t)chunk;
    }
    return 0;
}

static void jni_progress_cb(void *user, uint64_t done_bytes) {
    JniFsStream *s = (JniFsStream *)user;
    int64_t now = fs_now_ns();
    if (now - s->last_emit_ns < 150000000LL) return;
    s->last_emit_ns = now;
    (*s->env)->CallVoidMethod(s->env, s->cb_obj, s->mid_progress, (jlong)done_bytes);
    if ((*s->env)->ExceptionCheck(s->env)) (*s->env)->ExceptionClear(s->env);
}

JNIEXPORT jint JNICALL
Java_com_rufusdroid_app_engine_NativeBridge_nativeFsList(
    JNIEnv *env,
    jclass clazz,
    jint fsType,
    jint blockSize,
    jlong partStartLba,
    jlong partSectorCount,
    jstring dirPath,
    jobject blockCallback,
    jobject fsCallback
) {
    (void)clazz;
    if (!dirPath || !blockCallback || !fsCallback) return -10;

    rufus_block_lock();
    RufusBlockContext ctx;
    if (rufus_block_ctx_init(&ctx, env, blockCallback, (int32_t)blockSize, (int64_t)partStartLba, (int64_t)partSectorCount) != 0) {
        rufus_block_unlock();
        return -11;
    }
    rufus_block_set_suppress_progress(&ctx, true);

    jclass cls = (*env)->GetObjectClass(env, fsCallback);
    jmethodID mid_entry = cls ? (*env)->GetMethodID(env, cls, "onEntry", "(Ljava/lang/String;ZJ)V") : NULL;
    jmethodID mid_stat = cls ? (*env)->GetMethodID(env, cls, "onStat", "(JJLjava/lang/String;)V") : NULL;
    if (cls) (*env)->DeleteLocalRef(env, cls);
    if (!mid_entry || !mid_stat || (*env)->ExceptionCheck(env)) {
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        rufus_block_ctx_destroy(&ctx);
        rufus_block_unlock();
        return -12;
    }

    const char *path_utf = (*env)->GetStringUTFChars(env, dirPath, NULL);
    if (!path_utf) {
        rufus_block_ctx_destroy(&ctx);
        rufus_block_unlock();
        return -13;
    }

    rufus_block_set_active(&ctx);
    RufusFsStat st;
    memset(&st, 0, sizeof(st));
    int src = -1;
    if (fsType == RUFUS_FS_TYPE_NTFS) src = rufus_ntfs_statfs(&ctx, &st);
    else if (fsType == RUFUS_FS_TYPE_EXT4) src = rufus_ext4_statfs(&ctx, &st);
    else if (fsType == RUFUS_FS_TYPE_FAT_EXFAT) src = rufus_fat_statfs(&ctx, &st);

    if (src == 0) {
        jstring jlbl = (*env)->NewStringUTF(env, st.label);
        if (jlbl) {
            (*env)->CallVoidMethod(env, fsCallback, mid_stat, (jlong)st.total_bytes, (jlong)st.free_bytes, jlbl);
            if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
            (*env)->DeleteLocalRef(env, jlbl);
        }
    }

    JniFsStream stream;
    memset(&stream, 0, sizeof(stream));
    stream.env = env;
    stream.cb_obj = fsCallback;
    stream.mid_on_entry = mid_entry;

    int rc = -1;
    if (fsType == RUFUS_FS_TYPE_NTFS) rc = rufus_ntfs_list(&ctx, path_utf, jni_entry_cb, &stream);
    else if (fsType == RUFUS_FS_TYPE_EXT4) rc = rufus_ext4_list(&ctx, path_utf, jni_entry_cb, &stream);
    else if (fsType == RUFUS_FS_TYPE_FAT_EXFAT) rc = rufus_fat_list(&ctx, path_utf, jni_entry_cb, &stream);

    if (ctx.cancelled) rc = -99;
    rufus_block_set_active(NULL);
    (*env)->ReleaseStringUTFChars(env, dirPath, path_utf);
    rufus_block_ctx_destroy(&ctx);
    rufus_block_unlock();
    return (jint)rc;
}

JNIEXPORT jint JNICALL
Java_com_rufusdroid_app_engine_NativeBridge_nativeFsMkdir(
    JNIEnv *env,
    jclass clazz,
    jint fsType,
    jint blockSize,
    jlong partStartLba,
    jlong partSectorCount,
    jstring dirPath,
    jobject blockCallback
) {
    (void)clazz;
    if (!dirPath || !blockCallback) return -10;

    rufus_block_lock();
    RufusBlockContext ctx;
    if (rufus_block_ctx_init(&ctx, env, blockCallback, (int32_t)blockSize, (int64_t)partStartLba, (int64_t)partSectorCount) != 0) {
        rufus_block_unlock();
        return -11;
    }
    rufus_block_set_suppress_progress(&ctx, true);

    const char *path_utf = (*env)->GetStringUTFChars(env, dirPath, NULL);
    if (!path_utf) {
        rufus_block_ctx_destroy(&ctx);
        rufus_block_unlock();
        return -13;
    }

    rufus_block_set_active(&ctx);
    int rc = -1;
    if (fsType == RUFUS_FS_TYPE_NTFS) rc = rufus_ntfs_mkdir(&ctx, path_utf);
    else if (fsType == RUFUS_FS_TYPE_EXT4) rc = rufus_ext4_mkdir(&ctx, path_utf);
    else if (fsType == RUFUS_FS_TYPE_FAT_EXFAT) rc = rufus_fat_mkdir(&ctx, path_utf);

    if (ctx.cancelled) rc = -99;
    rufus_block_set_active(NULL);
    (*env)->ReleaseStringUTFChars(env, dirPath, path_utf);
    rufus_block_ctx_destroy(&ctx);
    rufus_block_unlock();
    return (jint)rc;
}

JNIEXPORT jint JNICALL
Java_com_rufusdroid_app_engine_NativeBridge_nativeFsDelete(
    JNIEnv *env,
    jclass clazz,
    jint fsType,
    jint blockSize,
    jlong partStartLba,
    jlong partSectorCount,
    jstring targetPath,
    jobject blockCallback
) {
    (void)clazz;
    if (!targetPath || !blockCallback) return -10;

    rufus_block_lock();
    RufusBlockContext ctx;
    if (rufus_block_ctx_init(&ctx, env, blockCallback, (int32_t)blockSize, (int64_t)partStartLba, (int64_t)partSectorCount) != 0) {
        rufus_block_unlock();
        return -11;
    }
    rufus_block_set_suppress_progress(&ctx, true);

    const char *path_utf = (*env)->GetStringUTFChars(env, targetPath, NULL);
    if (!path_utf) {
        rufus_block_ctx_destroy(&ctx);
        rufus_block_unlock();
        return -13;
    }

    rufus_block_set_active(&ctx);
    int rc = -1;
    if (fsType == RUFUS_FS_TYPE_NTFS) rc = rufus_ntfs_delete(&ctx, path_utf);
    else if (fsType == RUFUS_FS_TYPE_EXT4) rc = rufus_ext4_delete(&ctx, path_utf);
    else if (fsType == RUFUS_FS_TYPE_FAT_EXFAT) rc = rufus_fat_delete(&ctx, path_utf);

    if (ctx.cancelled) rc = -99;
    rufus_block_set_active(NULL);
    (*env)->ReleaseStringUTFChars(env, targetPath, path_utf);
    rufus_block_ctx_destroy(&ctx);
    rufus_block_unlock();
    return (jint)rc;
}

JNIEXPORT jint JNICALL
Java_com_rufusdroid_app_engine_NativeBridge_nativeFsImportFile(
    JNIEnv *env,
    jclass clazz,
    jint fsType,
    jint blockSize,
    jlong partStartLba,
    jlong partSectorCount,
    jstring destPath,
    jobject blockCallback,
    jobject streamCallback
) {
    (void)clazz;
    if (!destPath || !blockCallback || !streamCallback) return -10;

    rufus_block_lock();
    RufusBlockContext ctx;
    if (rufus_block_ctx_init(&ctx, env, blockCallback, (int32_t)blockSize, (int64_t)partStartLba, (int64_t)partSectorCount) != 0) {
        rufus_block_unlock();
        return -11;
    }
    rufus_block_set_suppress_progress(&ctx, true);

    jclass cls = (*env)->GetObjectClass(env, streamCallback);
    jmethodID mid_read = cls ? (*env)->GetMethodID(env, cls, "readChunk", "([BI)I") : NULL;
    jmethodID mid_prog = cls ? (*env)->GetMethodID(env, cls, "onProgress", "(J)V") : NULL;
    if (cls) (*env)->DeleteLocalRef(env, cls);
    if (!mid_read || !mid_prog || (*env)->ExceptionCheck(env)) {
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        rufus_block_ctx_destroy(&ctx);
        rufus_block_unlock();
        return -12;
    }

    jbyteArray xbuf = (*env)->NewByteArray(env, (jsize)RUFUS_FS_STREAM_CHUNK);
    if (!xbuf) {
        rufus_block_ctx_destroy(&ctx);
        rufus_block_unlock();
        return -13;
    }

    const char *path_utf = (*env)->GetStringUTFChars(env, destPath, NULL);
    if (!path_utf) {
        (*env)->DeleteLocalRef(env, xbuf);
        rufus_block_ctx_destroy(&ctx);
        rufus_block_unlock();
        return -13;
    }

    JniFsStream stream;
    memset(&stream, 0, sizeof(stream));
    stream.env = env;
    stream.cb_obj = streamCallback;
    stream.mid_read = mid_read;
    stream.mid_progress = mid_prog;
    stream.xfer_buf = xbuf;
    stream.last_emit_ns = fs_now_ns() - 200000000LL;

    rufus_block_set_active(&ctx);
    int rc = -1;
    if (fsType == RUFUS_FS_TYPE_NTFS) rc = rufus_ntfs_import(&ctx, path_utf, jni_read_cb, jni_progress_cb, &stream);
    else if (fsType == RUFUS_FS_TYPE_EXT4) rc = rufus_ext4_import(&ctx, path_utf, jni_read_cb, jni_progress_cb, &stream);
    else if (fsType == RUFUS_FS_TYPE_FAT_EXFAT) rc = rufus_fat_import(&ctx, path_utf, jni_read_cb, jni_progress_cb, &stream);

    if (ctx.cancelled) rc = -99;
    rufus_block_set_active(NULL);
    (*env)->ReleaseStringUTFChars(env, destPath, path_utf);
    (*env)->DeleteLocalRef(env, xbuf);
    rufus_block_ctx_destroy(&ctx);
    rufus_block_unlock();
    return (jint)rc;
}

JNIEXPORT jint JNICALL
Java_com_rufusdroid_app_engine_NativeBridge_nativeFsExportFile(
    JNIEnv *env,
    jclass clazz,
    jint fsType,
    jint blockSize,
    jlong partStartLba,
    jlong partSectorCount,
    jstring srcPath,
    jobject blockCallback,
    jobject streamCallback
) {
    (void)clazz;
    if (!srcPath || !blockCallback || !streamCallback) return -10;

    rufus_block_lock();
    RufusBlockContext ctx;
    if (rufus_block_ctx_init(&ctx, env, blockCallback, (int32_t)blockSize, (int64_t)partStartLba, (int64_t)partSectorCount) != 0) {
        rufus_block_unlock();
        return -11;
    }
    rufus_block_set_suppress_progress(&ctx, true);

    jclass cls = (*env)->GetObjectClass(env, streamCallback);
    jmethodID mid_write = cls ? (*env)->GetMethodID(env, cls, "writeChunk", "([BI)I") : NULL;
    jmethodID mid_prog = cls ? (*env)->GetMethodID(env, cls, "onProgress", "(J)V") : NULL;
    if (cls) (*env)->DeleteLocalRef(env, cls);
    if (!mid_write || !mid_prog || (*env)->ExceptionCheck(env)) {
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        rufus_block_ctx_destroy(&ctx);
        rufus_block_unlock();
        return -12;
    }

    jbyteArray xbuf = (*env)->NewByteArray(env, (jsize)RUFUS_FS_STREAM_CHUNK);
    if (!xbuf) {
        rufus_block_ctx_destroy(&ctx);
        rufus_block_unlock();
        return -13;
    }

    const char *path_utf = (*env)->GetStringUTFChars(env, srcPath, NULL);
    if (!path_utf) {
        (*env)->DeleteLocalRef(env, xbuf);
        rufus_block_ctx_destroy(&ctx);
        rufus_block_unlock();
        return -13;
    }

    JniFsStream stream;
    memset(&stream, 0, sizeof(stream));
    stream.env = env;
    stream.cb_obj = streamCallback;
    stream.mid_write = mid_write;
    stream.mid_progress = mid_prog;
    stream.xfer_buf = xbuf;
    stream.last_emit_ns = fs_now_ns() - 200000000LL;

    rufus_block_set_active(&ctx);
    int rc = -1;
    if (fsType == RUFUS_FS_TYPE_NTFS) rc = rufus_ntfs_export(&ctx, path_utf, jni_write_cb, jni_progress_cb, &stream);
    else if (fsType == RUFUS_FS_TYPE_EXT4) rc = rufus_ext4_export(&ctx, path_utf, jni_write_cb, jni_progress_cb, &stream);
    else if (fsType == RUFUS_FS_TYPE_FAT_EXFAT) rc = rufus_fat_export(&ctx, path_utf, jni_write_cb, jni_progress_cb, &stream);

    if (ctx.cancelled) rc = -99;
    rufus_block_set_active(NULL);
    (*env)->ReleaseStringUTFChars(env, srcPath, path_utf);
    (*env)->DeleteLocalRef(env, xbuf);
    rufus_block_ctx_destroy(&ctx);
    rufus_block_unlock();
    return (jint)rc;
}

JNIEXPORT jint JNICALL
Java_com_rufusdroid_app_engine_NativeBridge_nativeFsRename(
    JNIEnv *env,
    jclass clazz,
    jint fsType,
    jint blockSize,
    jlong partStartLba,
    jlong partSectorCount,
    jstring oldPath,
    jstring newPath,
    jobject blockCallback
) {
    (void)clazz;
    if (!oldPath || !newPath || !blockCallback) return -10;

    rufus_block_lock();
    RufusBlockContext ctx;
    if (rufus_block_ctx_init(&ctx, env, blockCallback, (int32_t)blockSize, (int64_t)partStartLba, (int64_t)partSectorCount) != 0) {
        rufus_block_unlock();
        return -11;
    }
    rufus_block_set_suppress_progress(&ctx, true);

    const char *old_utf = (*env)->GetStringUTFChars(env, oldPath, NULL);
    const char *new_utf = old_utf ? (*env)->GetStringUTFChars(env, newPath, NULL) : NULL;
    if (!old_utf || !new_utf) {
        if (old_utf) (*env)->ReleaseStringUTFChars(env, oldPath, old_utf);
        rufus_block_ctx_destroy(&ctx);
        rufus_block_unlock();
        return -13;
    }

    rufus_block_set_active(&ctx);
    int rc = -1;
    if (fsType == RUFUS_FS_TYPE_NTFS) rc = rufus_ntfs_rename(&ctx, old_utf, new_utf);
    else if (fsType == RUFUS_FS_TYPE_EXT4) rc = rufus_ext4_rename(&ctx, old_utf, new_utf);
    else if (fsType == RUFUS_FS_TYPE_FAT_EXFAT) rc = rufus_fat_rename(&ctx, old_utf, new_utf);

    if (ctx.cancelled) rc = -99;
    rufus_block_set_active(NULL);
    (*env)->ReleaseStringUTFChars(env, newPath, new_utf);
    (*env)->ReleaseStringUTFChars(env, oldPath, old_utf);
    rufus_block_ctx_destroy(&ctx);
    rufus_block_unlock();
    return (jint)rc;
}

JNIEXPORT jint JNICALL
Java_com_rufusdroid_app_engine_NativeBridge_nativeFsCopyFile(
    JNIEnv *env,
    jclass clazz,
    jint fsType,
    jint blockSize,
    jlong partStartLba,
    jlong partSectorCount,
    jstring srcPath,
    jstring dstPath,
    jobject blockCallback,
    jobject streamCallback
) {
    (void)clazz;
    if (!srcPath || !dstPath || !blockCallback || !streamCallback) return -10;

    rufus_block_lock();
    RufusBlockContext ctx;
    if (rufus_block_ctx_init(&ctx, env, blockCallback, (int32_t)blockSize, (int64_t)partStartLba, (int64_t)partSectorCount) != 0) {
        rufus_block_unlock();
        return -11;
    }
    rufus_block_set_suppress_progress(&ctx, true);

    jclass cls = (*env)->GetObjectClass(env, streamCallback);
    jmethodID mid_prog = cls ? (*env)->GetMethodID(env, cls, "onProgress", "(J)V") : NULL;
    if (cls) (*env)->DeleteLocalRef(env, cls);
    if (!mid_prog || (*env)->ExceptionCheck(env)) {
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        rufus_block_ctx_destroy(&ctx);
        rufus_block_unlock();
        return -12;
    }

    const char *src_utf = (*env)->GetStringUTFChars(env, srcPath, NULL);
    const char *dst_utf = src_utf ? (*env)->GetStringUTFChars(env, dstPath, NULL) : NULL;
    if (!src_utf || !dst_utf) {
        if (src_utf) (*env)->ReleaseStringUTFChars(env, srcPath, src_utf);
        rufus_block_ctx_destroy(&ctx);
        rufus_block_unlock();
        return -13;
    }

    JniFsStream stream;
    memset(&stream, 0, sizeof(stream));
    stream.env = env;
    stream.cb_obj = streamCallback;
    stream.mid_progress = mid_prog;
    stream.last_emit_ns = fs_now_ns() - 200000000LL;

    rufus_block_set_active(&ctx);
    int rc = -1;
    if (fsType == RUFUS_FS_TYPE_NTFS) rc = rufus_ntfs_copy(&ctx, src_utf, dst_utf, jni_progress_cb, &stream);
    else if (fsType == RUFUS_FS_TYPE_EXT4) rc = rufus_ext4_copy(&ctx, src_utf, dst_utf, jni_progress_cb, &stream);
    else if (fsType == RUFUS_FS_TYPE_FAT_EXFAT) rc = rufus_fat_copy(&ctx, src_utf, dst_utf, jni_progress_cb, &stream);

    if (ctx.cancelled) rc = -99;
    rufus_block_set_active(NULL);
    (*env)->ReleaseStringUTFChars(env, dstPath, dst_utf);
    (*env)->ReleaseStringUTFChars(env, srcPath, src_utf);
    rufus_block_ctx_destroy(&ctx);
    rufus_block_unlock();
    return (jint)rc;
}
