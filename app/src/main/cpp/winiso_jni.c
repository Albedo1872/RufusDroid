#define _GNU_SOURCE
#include "iso_reader.h"
#include "rufus_block_io.h"
#include "rufus_mkntfs_hooks.h"

#include <errno.h>
#include <inttypes.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <time.h>

#include "config.h"
#include "types.h"
#include "endians.h"
#include "layout.h"
#include "device.h"
#include "volume.h"
#include "inode.h"
#include "dir.h"
#include "attrib.h"
#include "logging.h"

#define ISO_JNI_BUF_BYTES (256 * 1024)

static int64_t winiso_now_ns(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return 0;
    return (int64_t)ts.tv_sec * 1000000000LL + (int64_t)ts.tv_nsec;
}

static int winiso_ntfs_log_handler(
    const char *function,
    const char *file,
    int line,
    u32 level,
    void *data,
    const char *format,
    va_list args
) {
    (void)function; (void)file; (void)line; (void)data;
    RufusBlockContext *ctx = rufus_block_get_active();
    if (!ctx || !format) return 0;
    char msg[512];
    int n = vsnprintf(msg, sizeof(msg), format, args);
    if (n <= 0) return 0;
    char prefixed[544];
    const char *tag = (level & (NTFS_LOG_LEVEL_ERROR | NTFS_LOG_LEVEL_CRITICAL | NTFS_LOG_LEVEL_PERROR))
        ? "WINISO NTFS ERR: "
        : "WINISO NTFS: ";
    snprintf(prefixed, sizeof(prefixed), "%s%s", tag, msg);
    rufus_block_log(ctx, prefixed);
    return n;
}

/* Locale-independent UTF-8 to UTF-16LE (ntfschar) converter (max 255 UTF-16 units) */
static int utf8_to_ntfschar(const char *src, ntfschar *dst, int max_units) {
    int out = 0;
    const unsigned char *s = (const unsigned char *)src;
    while (*s) {
        uint32_t cp;
        if (s[0] < 0x80) {
            cp = s[0];
            s += 1;
        } else if ((s[0] & 0xE0) == 0xC0 && (s[1] & 0xC0) == 0x80) {
            cp = ((uint32_t)(s[0] & 0x1F) << 6) | (uint32_t)(s[1] & 0x3F);
            s += 2;
        } else if ((s[0] & 0xF0) == 0xE0 && (s[1] & 0xC0) == 0x80 && (s[2] & 0xC0) == 0x80) {
            cp = ((uint32_t)(s[0] & 0x0F) << 12) | ((uint32_t)(s[1] & 0x3F) << 6) | (uint32_t)(s[2] & 0x3F);
            s += 3;
        } else if ((s[0] & 0xF8) == 0xF0 && (s[1] & 0xC0) == 0x80 && (s[2] & 0xC0) == 0x80 && (s[3] & 0xC0) == 0x80) {
            cp = ((uint32_t)(s[0] & 0x07) << 18) | ((uint32_t)(s[1] & 0x3F) << 12)
               | ((uint32_t)(s[2] & 0x3F) << 6) | (uint32_t)(s[3] & 0x3F);
            s += 4;
        } else {
            cp = '_';
            s += 1;
        }
        /* Replace NTFS-forbidden filename characters */
        if (cp < 0x20 || cp == '<' || cp == '>' || cp == ':' || cp == '"' ||
            cp == '/' || cp == '\\' || cp == '|' || cp == '?' || cp == '*') {
            cp = '_';
        }
        if (cp <= 0xFFFFU) {
            if (out >= max_units) return -1;
            dst[out++] = cpu_to_le16((uint16_t)cp);
        } else {
            if (out + 1 >= max_units) return -1;
            cp -= 0x10000U;
            dst[out++] = cpu_to_le16((uint16_t)(0xD800U | (cp >> 10)));
            dst[out++] = cpu_to_le16((uint16_t)(0xDC00U | (cp & 0x3FFU)));
        }
    }
    return out;
}

typedef struct {
    RufusBlockContext *blk_ctx;
    JNIEnv *env;
    jobject iso_source;
    jmethodID mid_read_at;
    jmethodID mid_extract_progress;
    jbyteArray iso_buf;

    ntfs_volume *vol;
    uint64_t total_files;
    uint64_t total_bytes;
    uint64_t files_done;
    uint64_t bytes_done;
    int64_t last_emit_ns;
    char current_path[256];
} WinIsoContext;

typedef struct {
    ntfs_inode *ni;
    ntfs_attr *na;
    s64 pos;
} NtfsOpenFile;

static void emit_extract_progress(WinIsoContext *w, bool force) {
    int64_t now = winiso_now_ns();
    if (!force && now - w->last_emit_ns < 150000000LL) return;
    w->last_emit_ns = now;
    jstring jpath = (*w->env)->NewStringUTF(w->env, w->current_path);
    if (!jpath) {
        if ((*w->env)->ExceptionCheck(w->env)) (*w->env)->ExceptionClear(w->env);
        return;
    }
    (*w->env)->CallVoidMethod(
        w->env,
        w->iso_source,
        w->mid_extract_progress,
        (jlong)w->bytes_done,
        (jlong)w->total_bytes,
        (jlong)w->files_done,
        (jlong)w->total_files,
        jpath
    );
    if ((*w->env)->ExceptionCheck(w->env)) (*w->env)->ExceptionClear(w->env);
    (*w->env)->DeleteLocalRef(w->env, jpath);
}

static int64_t jni_iso_read_at(void *user, uint64_t offset, void *buf, size_t len) {
    WinIsoContext *w = (WinIsoContext *)user;
    size_t chunk = len > ISO_JNI_BUF_BYTES ? ISO_JNI_BUF_BYTES : len;
    jint got = (*w->env)->CallIntMethod(
        w->env,
        w->iso_source,
        w->mid_read_at,
        (jlong)offset,
        (jint)chunk,
        w->iso_buf
    );
    if ((*w->env)->ExceptionCheck(w->env) || got < 0) {
        if ((*w->env)->ExceptionCheck(w->env)) (*w->env)->ExceptionClear(w->env);
        return -1;
    }
    if (got > 0) {
        (*w->env)->GetByteArrayRegion(w->env, w->iso_buf, 0, got, (jbyte *)buf);
        if ((*w->env)->ExceptionCheck(w->env)) {
            (*w->env)->ExceptionClear(w->env);
            return -1;
        }
    }
    return (int64_t)got;
}

static bool jni_iso_cancelled(void *user) {
    WinIsoContext *w = (WinIsoContext *)user;
    return rufus_block_is_cancelled(w->blk_ctx);
}

static void jni_iso_log(void *user, const char *msg) {
    WinIsoContext *w = (WinIsoContext *)user;
    rufus_block_log(w->blk_ctx, msg);
}

static void jni_iso_scan_done(void *user, uint64_t total_files, uint64_t total_bytes, const char *fs_type) {
    WinIsoContext *w = (WinIsoContext *)user;
    w->total_files = total_files;
    w->total_bytes = total_bytes;
    char msg[192];
    snprintf(msg, sizeof(msg), "WINISO: Ditemukan %" PRIu64 " file (%" PRIu64 " byte) di %s. Mulai ekstraksi...",
             total_files, total_bytes, fs_type ? fs_type : "ISO");
    rufus_block_log(w->blk_ctx, msg);
    emit_extract_progress(w, true);
}

static ntfs_inode *ntfs_ensure_dir(WinIsoContext *w, const char *rel_dir) {
    ntfs_inode *cur = ntfs_inode_open(w->vol, FILE_root);
    if (!cur) return NULL;
    if (!rel_dir || rel_dir[0] == '\0') return cur;

    char copy[2048];
    snprintf(copy, sizeof(copy), "%s", rel_dir);
    char *saveptr = NULL;
    char *tok = strtok_r(copy, "/", &saveptr);
    ntfschar uname[256];

    while (tok) {
        if (tok[0] != '\0') {
            int ulen = utf8_to_ntfschar(tok, uname, 255);
            if (ulen <= 0) {
                ntfs_inode_close(cur);
                return NULL;
            }
            u64 mref = ntfs_inode_lookup_by_name(cur, uname, ulen);
            ntfs_inode *next = NULL;
            if (mref != (u64)-1) {
                next = ntfs_inode_open(w->vol, MREF(mref));
            } else {
                next = ntfs_create(cur, 0, uname, (u8)ulen, S_IFDIR);
            }
            ntfs_inode_close(cur);
            if (!next) return NULL;
            cur = next;
        }
        tok = strtok_r(NULL, "/", &saveptr);
    }
    return cur;
}

static int jni_ntfs_on_dir(void *user, const char *rel_path) {
    WinIsoContext *w = (WinIsoContext *)user;
    ntfs_inode *ni = ntfs_ensure_dir(w, rel_path);
    if (!ni) {
        char msg[320];
        snprintf(msg, sizeof(msg), "WINISO ERR: Gagal membuat folder '%s' (errno=%d).", rel_path, errno);
        rufus_block_log(w->blk_ctx, msg);
        return -1;
    }
    ntfs_inode_close(ni);
    return 0;
}

static int ntfs_open_or_create_file(WinIsoContext *w, const char *rel_path, NtfsOpenFile **out) {
    const char *slash = strrchr(rel_path, '/');
    char parent_path[2048];
    const char *base_name;
    if (slash) {
        size_t plen = (size_t)(slash - rel_path);
        if (plen >= sizeof(parent_path)) return -1;
        memcpy(parent_path, rel_path, plen);
        parent_path[plen] = '\0';
        base_name = slash + 1;
    } else {
        parent_path[0] = '\0';
        base_name = rel_path;
    }

    ntfs_inode *parent = ntfs_ensure_dir(w, parent_path);
    if (!parent) return -1;

    ntfschar uname[256];
    int ulen = utf8_to_ntfschar(base_name, uname, 255);
    if (ulen <= 0) {
        ntfs_inode_close(parent);
        return -1;
    }

    u64 mref = ntfs_inode_lookup_by_name(parent, uname, ulen);
    ntfs_inode *fni = NULL;
    if (mref != (u64)-1) {
        fni = ntfs_inode_open(w->vol, MREF(mref));
    } else {
        fni = ntfs_create(parent, 0, uname, (u8)ulen, S_IFREG);
    }
    ntfs_inode_close(parent);
    if (!fni) return -1;

    ntfs_attr *na = ntfs_attr_open(fni, AT_DATA, AT_UNNAMED, 0);
    if (!na) {
        ntfs_inode_close(fni);
        return -1;
    }
    if (na->data_size > 0) {
        if (ntfs_attr_truncate(na, 0) != 0) {
            ntfs_attr_close(na);
            ntfs_inode_close(fni);
            return -1;
        }
    }

    NtfsOpenFile *of = (NtfsOpenFile *)calloc(1, sizeof(NtfsOpenFile));
    if (!of) {
        ntfs_attr_close(na);
        ntfs_inode_close(fni);
        return -1;
    }
    of->ni = fni;
    of->na = na;
    of->pos = 0;
    *out = of;
    return 0;
}

static int jni_ntfs_on_file_begin(void *user, const char *rel_path, uint64_t size, void **file_ctx) {
    (void)size;
    WinIsoContext *w = (WinIsoContext *)user;
    snprintf(w->current_path, sizeof(w->current_path), "%s", rel_path);
    NtfsOpenFile *of = NULL;
    if (ntfs_open_or_create_file(w, rel_path, &of) != 0) {
        char msg[320];
        snprintf(msg, sizeof(msg), "WINISO ERR: Gagal membuat file '%s' (errno=%d).", rel_path, errno);
        rufus_block_log(w->blk_ctx, msg);
        return -1;
    }
    *file_ctx = of;
    return 0;
}

static int jni_ntfs_on_file_write(void *user, void *file_ctx, const uint8_t *data, size_t len) {
    WinIsoContext *w = (WinIsoContext *)user;
    NtfsOpenFile *of = (NtfsOpenFile *)file_ctx;
    size_t done = 0;
    while (done < len) {
        if (rufus_block_is_cancelled(w->blk_ctx)) return -99;
        s64 put = ntfs_attr_pwrite(of->na, of->pos, (s64)(len - done), data + done);
        if (put <= 0) {
            if (rufus_block_is_cancelled(w->blk_ctx)) return -99;
            char msg[320];
            snprintf(msg, sizeof(msg), "WINISO ERR: Gagal menulis '%s' (errno=%d).", w->current_path, errno);
            rufus_block_log(w->blk_ctx, msg);
            return -1;
        }
        of->pos += put;
        done += (size_t)put;
        w->bytes_done += (uint64_t)put;
        emit_extract_progress(w, false);
    }
    return 0;
}

static int jni_ntfs_on_file_end(void *user, void *file_ctx, bool ok) {
    WinIsoContext *w = (WinIsoContext *)user;
    NtfsOpenFile *of = (NtfsOpenFile *)file_ctx;
    if (of) {
        if (of->na) ntfs_attr_close(of->na);
        if (of->ni) ntfs_inode_close(of->ni);
        free(of);
    }
    if (ok) {
        w->files_done++;
        emit_extract_progress(w, false);
    }
    return 0;
}

JNIEXPORT jint JNICALL
Java_com_rufusdroid_app_engine_NativeBridge_nativeExtractIsoToNtfs(
    JNIEnv *env,
    jclass clazz,
    jint blockSize,
    jlong partStartLba,
    jlong partSectorCount,
    jlong isoSizeBytes,
    jobject isoSource,
    jbyteArray unattendXmlBytes,
    jobject callback
) {
    (void)clazz;
    if (!isoSource || !callback || isoSizeBytes <= 0) return -10;

    rufus_block_lock();

    RufusBlockContext blk_ctx;
    if (rufus_block_ctx_init(&blk_ctx, env, callback, (int32_t)blockSize,
                             (int64_t)partStartLba, (int64_t)partSectorCount) != 0) {
        rufus_block_unlock();
        return -11;
    }
    rufus_block_set_suppress_progress(&blk_ctx, true);

    WinIsoContext w;
    memset(&w, 0, sizeof(w));
    w.blk_ctx = &blk_ctx;
    w.env = env;
    w.iso_source = isoSource;
    w.last_emit_ns = winiso_now_ns() - 200000000LL;

    jclass iso_cls = (*env)->GetObjectClass(env, isoSource);
    if (!iso_cls) {
        rufus_block_ctx_destroy(&blk_ctx);
        rufus_block_unlock();
        return -12;
    }
    w.mid_read_at = (*env)->GetMethodID(env, iso_cls, "readAt", "(JI[B)I");
    w.mid_extract_progress = (*env)->GetMethodID(env, iso_cls, "onExtractProgress", "(JJJJLjava/lang/String;)V");
    (*env)->DeleteLocalRef(env, iso_cls);

    if (!w.mid_read_at || !w.mid_extract_progress || (*env)->ExceptionCheck(env)) {
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        rufus_block_ctx_destroy(&blk_ctx);
        rufus_block_unlock();
        return -13;
    }

    w.iso_buf = (*env)->NewByteArray(env, ISO_JNI_BUF_BYTES);
    if (!w.iso_buf) {
        rufus_block_ctx_destroy(&blk_ctx);
        rufus_block_unlock();
        return -14;
    }

    rufus_block_set_active(&blk_ctx);
    ntfs_log_set_handler(winiso_ntfs_log_handler);
    ntfs_log_clear_levels(0xFFFFFFFFU);
    ntfs_log_set_levels(NTFS_LOG_LEVEL_WARNING | NTFS_LOG_LEVEL_ERROR | NTFS_LOG_LEVEL_PERROR | NTFS_LOG_LEVEL_CRITICAL);

    int rc = 0;
    struct ntfs_device *dev = ntfs_device_alloc(RUFUS_VIRTUAL_DEV_PATH, 0, &rufus_ntfs_io_ops, NULL);
    if (!dev) {
        rufus_block_log(&blk_ctx, "WINISO ERR: Gagal mengalokasi ntfs_device.");
        rc = -15;
        goto cleanup;
    }

    w.vol = ntfs_device_mount(dev, 0);
    if (!w.vol) {
        char msg[160];
        snprintf(msg, sizeof(msg), "WINISO ERR: Gagal me-mount partisi NTFS (errno=%d).", errno);
        rufus_block_log(&blk_ctx, msg);
        ntfs_device_free(dev);
        rc = -16;
        goto cleanup;
    }

    IsoExtractSink sink;
    memset(&sink, 0, sizeof(sink));
    sink.user = &w;
    sink.read_at = jni_iso_read_at;
    sink.is_cancelled = jni_iso_cancelled;
    sink.log = jni_iso_log;
    sink.on_scan_done = jni_iso_scan_done;
    sink.on_dir = jni_ntfs_on_dir;
    sink.on_file_begin = jni_ntfs_on_file_begin;
    sink.on_file_write = jni_ntfs_on_file_write;
    sink.on_file_end = jni_ntfs_on_file_end;

    rc = rufus_iso_extract_all((uint64_t)isoSizeBytes, &sink);
    if (rc != 0) goto cleanup;

    /* Optional /autounattend.xml for Windows 10/11 bypasses */
    if (unattendXmlBytes != NULL) {
        jsize xlen = (*env)->GetArrayLength(env, unattendXmlBytes);
        if (xlen > 0) {
            uint8_t *xbuf = (uint8_t *)malloc((size_t)xlen);
            if (!xbuf) { rc = -17; goto cleanup; }
            (*env)->GetByteArrayRegion(env, unattendXmlBytes, 0, xlen, (jbyte *)xbuf);
            NtfsOpenFile *xf = NULL;
            snprintf(w.current_path, sizeof(w.current_path), "autounattend.xml");
            if (ntfs_open_or_create_file(&w, "autounattend.xml", &xf) != 0) {
                free(xbuf);
                rc = -18;
                goto cleanup;
            }
            s64 put = ntfs_attr_pwrite(xf->na, 0, (s64)xlen, xbuf);
            ntfs_attr_close(xf->na);
            ntfs_inode_close(xf->ni);
            free(xf);
            free(xbuf);
            if (put != (s64)xlen) {
                rc = -19;
                goto cleanup;
            }
            char xmsg[128];
            snprintf(xmsg, sizeof(xmsg), "WINISO: Menulis /autounattend.xml (%d byte).", (int)xlen);
            rufus_block_log(&blk_ctx, xmsg);
        }
    }

    emit_extract_progress(&w, true);

cleanup:
    if (w.vol) {
        if (ntfs_umount(w.vol, FALSE) != 0 && rc == 0) {
            rufus_block_log(&blk_ctx, "WINISO ERR: Gagal unmount partisi NTFS.");
            rc = -20;
        }
        w.vol = NULL;
    }
    if (blk_ctx.cancelled) rc = -99;
    if (rc == 0) {
        char dmsg[160];
        snprintf(dmsg, sizeof(dmsg), "WINISO: Ekstraksi selesai (%" PRIu64 " file, %" PRIu64 " byte).",
                 w.files_done, w.bytes_done);
        rufus_block_log(&blk_ctx, dmsg);
    }
    ntfs_log_set_handler(ntfs_log_handler_null);
    rufus_block_set_active(NULL);
    (*env)->DeleteLocalRef(env, w.iso_buf);
    rufus_block_ctx_destroy(&blk_ctx);
    rufus_block_unlock();
    return (jint)rc;
}
