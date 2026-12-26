#define _GNU_SOURCE
#include "rufus_block_io.h"
#include "rufus_ntfs_compat.h"

#include <errno.h>
#include <fcntl.h>
#include <linux/fs.h>
#include <linux/hdreg.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/sysmacros.h>
#include <time.h>

#include "config.h"
#include "types.h"
#include "device.h"
#include "device_io.h"

static pthread_mutex_t g_block_mutex = PTHREAD_MUTEX_INITIALIZER;
static RufusBlockContext *g_active_ctx = NULL;

static int64_t monotonic_ns(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) {
        return 0;
    }
    return (int64_t)ts.tv_sec * 1000000000LL + (int64_t)ts.tv_nsec;
}

static void sanitize_ascii(char *dst, size_t dst_size, const char *src) {
    if (dst_size == 0) return;
    if (!src) {
        dst[0] = '\0';
        return;
    }
    size_t j = 0;
    for (size_t i = 0; src[i] != '\0' && j + 1 < dst_size; i++) {
        unsigned char ch = (unsigned char)src[i];
        if (ch == '\r' || ch == '\n') {
            dst[j++] = ' ';
        } else if (ch >= 0x20 && ch <= 0x7E) {
            dst[j++] = (char)ch;
        } else if (ch == '\t') {
            dst[j++] = ' ';
        } else {
            dst[j++] = '?';
        }
    }
    while (j > 0 && dst[j - 1] == ' ') {
        j--;
    }
    dst[j] = '\0';
}

int rufus_block_ctx_init(
    RufusBlockContext *ctx,
    JNIEnv *env,
    jobject callback,
    int32_t block_size,
    int64_t part_start_lba,
    int64_t part_sector_count
) {
    memset(ctx, 0, sizeof(*ctx));
    if (!env || !callback || block_size <= 0 || (block_size & (block_size - 1)) != 0 ||
        part_start_lba < 0 || part_sector_count <= 0) {
        return -1;
    }

    jclass cls = (*env)->GetObjectClass(env, callback);
    if (!cls) return -1;

    ctx->env = env;
    ctx->callback = callback;
    ctx->mid_read_sectors = (*env)->GetMethodID(env, cls, "readSectors", "(JI[B)I");
    ctx->mid_write_sectors = (*env)->GetMethodID(env, cls, "writeSectors", "(JI[B)I");
    ctx->mid_sync_cache = (*env)->GetMethodID(env, cls, "syncCache", "()I");
    ctx->mid_is_cancelled = (*env)->GetMethodID(env, cls, "isCancelled", "()Z");
    ctx->mid_log = (*env)->GetMethodID(env, cls, "log", "(Ljava/lang/String;)V");
    ctx->mid_progress = (*env)->GetMethodID(env, cls, "progress", "(FLjava/lang/String;)V");
    (*env)->DeleteLocalRef(env, cls);

    if (!ctx->mid_read_sectors || !ctx->mid_write_sectors || !ctx->mid_sync_cache ||
        !ctx->mid_is_cancelled || !ctx->mid_log || !ctx->mid_progress ||
        (*env)->ExceptionCheck(env)) {
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionClear(env);
        }
        return -1;
    }

    ctx->transfer_buf = (*env)->NewByteArray(env, RUFUS_IO_CHUNK_BYTES);
    if (!ctx->transfer_buf) {
        return -1;
    }

    ctx->block_size = block_size;
    ctx->part_start_lba = part_start_lba;
    ctx->part_sector_count = part_sector_count;
    ctx->part_size_bytes = part_sector_count * (int64_t)block_size;
    ctx->pos = 0;

    /* Heuristic for mkntfs -Q total metadata write size (mostly $LogFile + $MFT + $Bitmap) */
    uint64_t est = (uint64_t)ctx->part_size_bytes / 512ULL;
    const uint64_t min_est = 4ULL * 1024ULL * 1024ULL;
    const uint64_t max_est = 64ULL * 1024ULL * 1024ULL;
    if (est < min_est) est = min_est;
    if (est > max_est) est = max_est;
    ctx->est_total_write_bytes = est;
    ctx->progress_label = "Menulis struktur NTFS...";
    int64_t now_init = monotonic_ns();
    ctx->last_progress_ns = now_init - 200000000LL;
    ctx->last_cancel_check_ns = now_init - 100000000LL;
    return 0;
}

void rufus_block_ctx_destroy(RufusBlockContext *ctx) {
    if (!ctx) return;
    if (!ctx->cancelled && !ctx->io_failed && ctx->env && ctx->callback && ctx->transfer_buf) {
        (void)rufus_block_flush(ctx);
    }
    for (int i = 0; i < RUFUS_WB_SLOTS; i++) {
        free(ctx->wb[i].data);
        ctx->wb[i].data = NULL;
        ctx->wb[i].in_use = false;
    }
    free(ctx->ra.data);
    ctx->ra.data = NULL;
    ctx->ra.valid = false;
    if (ctx->env && ctx->transfer_buf) {
        (*ctx->env)->DeleteLocalRef(ctx->env, ctx->transfer_buf);
        ctx->transfer_buf = NULL;
    }
}

void rufus_block_set_active(RufusBlockContext *ctx) {
    g_active_ctx = ctx;
}

RufusBlockContext *rufus_block_get_active(void) {
    return g_active_ctx;
}

void rufus_block_lock(void) {
    pthread_mutex_lock(&g_block_mutex);
}

void rufus_block_unlock(void) {
    pthread_mutex_unlock(&g_block_mutex);
}

void rufus_block_set_progress_hint(RufusBlockContext *ctx, uint64_t est_bytes, const char *label) {
    if (!ctx) return;
    if (est_bytes > 0) ctx->est_total_write_bytes = est_bytes;
    if (label) ctx->progress_label = label;
}

void rufus_block_set_suppress_progress(RufusBlockContext *ctx, bool suppress) {
    if (!ctx) return;
    ctx->suppress_io_progress = suppress;
}

void rufus_block_log(RufusBlockContext *ctx, const char *msg) {
    if (!ctx || !ctx->env || !ctx->callback || !ctx->mid_log || !msg) return;
    char clean[512];
    sanitize_ascii(clean, sizeof(clean), msg);
    if (clean[0] == '\0') return;
    jstring jmsg = (*ctx->env)->NewStringUTF(ctx->env, clean);
    if (!jmsg) {
        if ((*ctx->env)->ExceptionCheck(ctx->env)) (*ctx->env)->ExceptionClear(ctx->env);
        return;
    }
    (*ctx->env)->CallVoidMethod(ctx->env, ctx->callback, ctx->mid_log, jmsg);
    if ((*ctx->env)->ExceptionCheck(ctx->env)) (*ctx->env)->ExceptionClear(ctx->env);
    (*ctx->env)->DeleteLocalRef(ctx->env, jmsg);
}

void rufus_block_progress(RufusBlockContext *ctx, float fraction, const char *msg) {
    if (!ctx || !ctx->env || !ctx->callback || !ctx->mid_progress) return;
    if (fraction < 0.0f) fraction = 0.0f;
    if (fraction > 1.0f) fraction = 1.0f;
    char clean[128];
    sanitize_ascii(clean, sizeof(clean), msg ? msg : "Memformat NTFS...");
    jstring jmsg = (*ctx->env)->NewStringUTF(ctx->env, clean);
    if (!jmsg) {
        if ((*ctx->env)->ExceptionCheck(ctx->env)) (*ctx->env)->ExceptionClear(ctx->env);
        return;
    }
    (*ctx->env)->CallVoidMethod(ctx->env, ctx->callback, ctx->mid_progress, (jfloat)fraction, jmsg);
    if ((*ctx->env)->ExceptionCheck(ctx->env)) (*ctx->env)->ExceptionClear(ctx->env);
    (*ctx->env)->DeleteLocalRef(ctx->env, jmsg);
}

bool rufus_block_is_cancelled(RufusBlockContext *ctx) {
    if (ctx->cancelled) return true;
    int64_t now = monotonic_ns();
    if (now - ctx->last_cancel_check_ns < 50000000LL) {
        return false;
    }
    ctx->last_cancel_check_ns = now;
    jboolean c = (*ctx->env)->CallBooleanMethod(ctx->env, ctx->callback, ctx->mid_is_cancelled);
    if ((*ctx->env)->ExceptionCheck(ctx->env)) {
        (*ctx->env)->ExceptionClear(ctx->env);
        return false;
    }
    if (c) {
        ctx->cancelled = true;
        return true;
    }
    return false;
}

static int jni_read_sectors(RufusBlockContext *ctx, int64_t rel_lba, int32_t count, uint8_t *dst) {
    if (ctx->io_failed) { errno = EIO; return -1; }
    if (rufus_block_is_cancelled(ctx)) {
        errno = ECANCELED;
        return -1;
    }
    int32_t max_sectors = RUFUS_IO_CHUNK_BYTES / ctx->block_size;
    int64_t cur = rel_lba;
    int32_t rem = count;
    size_t off = 0;

    while (rem > 0) {
        int32_t chunk = rem < max_sectors ? rem : max_sectors;
        int32_t nbytes = chunk * ctx->block_size;
        jint rc = (*ctx->env)->CallIntMethod(
            ctx->env,
            ctx->callback,
            ctx->mid_read_sectors,
            (jlong)(ctx->part_start_lba + cur),
            (jint)chunk,
            ctx->transfer_buf
        );
        if ((*ctx->env)->ExceptionCheck(ctx->env) || rc != 0) {
            if ((*ctx->env)->ExceptionCheck(ctx->env)) (*ctx->env)->ExceptionClear(ctx->env);
            ctx->io_failed = true;
            errno = EIO;
            return -1;
        }
        (*ctx->env)->GetByteArrayRegion(ctx->env, ctx->transfer_buf, 0, nbytes, (jbyte *)(dst + off));
        if ((*ctx->env)->ExceptionCheck(ctx->env)) {
            (*ctx->env)->ExceptionClear(ctx->env);
            errno = EIO;
            return -1;
        }
        cur += chunk;
        rem -= chunk;
        off += (size_t)nbytes;
    }
    return 0;
}

static int jni_write_sectors(RufusBlockContext *ctx, int64_t rel_lba, int32_t count, const uint8_t *src) {
    if (ctx->io_failed) { errno = EIO; return -1; }
    int32_t max_sectors = RUFUS_IO_CHUNK_BYTES / ctx->block_size;
    int64_t cur = rel_lba;
    int32_t rem = count;
    size_t off = 0;

    while (rem > 0) {
        if (rufus_block_is_cancelled(ctx)) {
            errno = ECANCELED;
            return -1;
        }
        int32_t chunk = rem < max_sectors ? rem : max_sectors;
        int32_t nbytes = chunk * ctx->block_size;
        (*ctx->env)->SetByteArrayRegion(ctx->env, ctx->transfer_buf, 0, nbytes, (const jbyte *)(src + off));
        if ((*ctx->env)->ExceptionCheck(ctx->env)) {
            (*ctx->env)->ExceptionClear(ctx->env);
            errno = EIO;
            return -1;
        }
        jint rc = (*ctx->env)->CallIntMethod(
            ctx->env,
            ctx->callback,
            ctx->mid_write_sectors,
            (jlong)(ctx->part_start_lba + cur),
            (jint)chunk,
            ctx->transfer_buf
        );
        if ((*ctx->env)->ExceptionCheck(ctx->env) || rc != 0) {
            if ((*ctx->env)->ExceptionCheck(ctx->env)) (*ctx->env)->ExceptionClear(ctx->env);
            ctx->io_failed = true;
            errno = EIO;
            return -1;
        }
        cur += chunk;
        rem -= chunk;
        off += (size_t)nbytes;
        ctx->bytes_written += (uint64_t)nbytes;
    }

    int64_t now = monotonic_ns();
    if (!ctx->suppress_io_progress && now - ctx->last_progress_ns >= 150000000LL) {
        float frac = 0.05f + 0.87f * ((float)ctx->bytes_written / (float)ctx->est_total_write_bytes);
        if (frac > 0.92f) frac = 0.92f;
        rufus_block_progress(ctx, frac, ctx->progress_label ? ctx->progress_label : "Menulis struktur filesystem...");
        ctx->last_progress_ns = now;
    }
    return 0;
}


/* --- Write-back coalescing & read-ahead sector cache ---
 * Invariant: all in_use wb[] slots cover strictly non-overlapping LBA ranges
 * and each has 1 <= count <= (RUFUS_IO_CHUNK_BYTES / ctx->block_size).
 */

static int wb_flush_slot(RufusBlockContext *ctx, int idx) {
    RufusWbSlot *s = &ctx->wb[idx];
    if (!s->in_use) return 0;
    int rc = jni_write_sectors(ctx, s->start_lba, s->count, s->data);
    if (rc == 0) {
        s->in_use = false;
        s->count = 0;
    }
    return rc;
}

static void sort_slot_indices(RufusBlockContext *ctx, int *idxs, int n) {
    for (int i = 1; i < n; i++) {
        int key = idxs[i];
        int64_t key_lba = ctx->wb[key].start_lba;
        int j = i - 1;
        while (j >= 0 && ctx->wb[idxs[j]].start_lba > key_lba) {
            idxs[j + 1] = idxs[j];
            j--;
        }
        idxs[j + 1] = key;
    }
}

static int wb_flush_overlapping(RufusBlockContext *ctx, int64_t start_lba, int64_t end_lba) {
    int idxs[RUFUS_WB_SLOTS];
    int n = 0;
    for (int i = 0; i < RUFUS_WB_SLOTS; i++) {
        RufusWbSlot *s = &ctx->wb[i];
        if (s->in_use && s->start_lba < end_lba && start_lba < s->start_lba + s->count) {
            idxs[n++] = i;
        }
    }
    if (n == 0) return 0;
    if (n > 1) sort_slot_indices(ctx, idxs, n);
    for (int i = 0; i < n; i++) {
        if (wb_flush_slot(ctx, idxs[i]) != 0) return -1;
    }
    return 0;
}

int rufus_block_flush(RufusBlockContext *ctx) {
    if (!ctx) { errno = EBADF; return -1; }
    if (ctx->io_failed) { errno = EIO; return -1; }
    int idxs[RUFUS_WB_SLOTS];
    int n = 0;
    for (int i = 0; i < RUFUS_WB_SLOTS; i++) {
        if (ctx->wb[i].in_use) idxs[n++] = i;
    }
    if (n == 0) return 0;
    if (n > 1) sort_slot_indices(ctx, idxs, n);

    int32_t max_sec = RUFUS_IO_CHUNK_BYTES / ctx->block_size;
    int32_t bs = ctx->block_size;
    for (int i = 0; i < n; i++) {
        int cur_idx = idxs[i];
        RufusWbSlot *cur = &ctx->wb[cur_idx];
        if (!cur->in_use) continue;
        /* Merge immediately adjacent dirty slots when they fit in one 256 KB write */
        while (i + 1 < n) {
            RufusWbSlot *nxt = &ctx->wb[idxs[i + 1]];
            if (nxt->in_use &&
                cur->start_lba + cur->count == nxt->start_lba &&
                cur->count + nxt->count <= max_sec) {
                memcpy(cur->data + (size_t)cur->count * (size_t)bs,
                       nxt->data,
                       (size_t)nxt->count * (size_t)bs);
                cur->count += nxt->count;
                nxt->in_use = false;
                nxt->count = 0;
                i++;
            } else {
                break;
            }
        }
        if (wb_flush_slot(ctx, cur_idx) != 0) {
            return -1;
        }
    }
    return 0;
}

static int cached_write_sectors(RufusBlockContext *ctx, int64_t rel_lba, int32_t count, const uint8_t *src) {
    if (count <= 0) return 0;
    if (ctx->io_failed) { errno = EIO; return -1; }
    if (rufus_block_is_cancelled(ctx)) {
        errno = ECANCELED;
        return -1;
    }

    int32_t bs = ctx->block_size;
    int32_t max_sec = RUFUS_IO_CHUNK_BYTES / bs;

    /* Invalidate read-ahead cache if the write overlaps it */
    if (ctx->ra.valid &&
        ctx->ra.start_lba < rel_lba + count &&
        rel_lba < ctx->ra.start_lba + ctx->ra.count) {
        ctx->ra.valid = false;
    }

    int64_t cur = rel_lba;
    int32_t rem = count;
    size_t src_off = 0;

    while (rem > 0) {
        int32_t piece = rem < max_sec ? rem : max_sec;
        int64_t end = cur + piece;

        /* Check overlaps with existing dirty slots */
        int ov_count = 0;
        int ov_idx = -1;
        for (int i = 0; i < RUFUS_WB_SLOTS; i++) {
            RufusWbSlot *s = &ctx->wb[i];
            if (s->in_use && s->start_lba < end && cur < s->start_lba + s->count) {
                ov_count++;
                ov_idx = i;
            }
        }

        if (ov_count == 1 &&
            cur >= ctx->wb[ov_idx].start_lba &&
            end <= ctx->wb[ov_idx].start_lba + ctx->wb[ov_idx].count) {
            /* Fully contained overwrite inside a single dirty slot */
            RufusWbSlot *s = &ctx->wb[ov_idx];
            memcpy(s->data + (size_t)(cur - s->start_lba) * (size_t)bs,
                   src + src_off,
                   (size_t)piece * (size_t)bs);
            s->last_used = ++ctx->wb_seq;
        } else {
            if (ov_count > 0) {
                if (wb_flush_overlapping(ctx, cur, end) != 0) return -1;
            }

            /* Try contiguous append to an existing dirty slot */
            int app_idx = -1;
            for (int i = 0; i < RUFUS_WB_SLOTS; i++) {
                RufusWbSlot *s = &ctx->wb[i];
                if (s->in_use &&
                    s->start_lba + s->count == cur &&
                    s->count + piece <= max_sec) {
                    app_idx = i;
                    break;
                }
            }

            if (app_idx >= 0) {
                RufusWbSlot *s = &ctx->wb[app_idx];
                memcpy(s->data + (size_t)s->count * (size_t)bs,
                       src + src_off,
                       (size_t)piece * (size_t)bs);
                s->count += piece;
                s->last_used = ++ctx->wb_seq;
                if (s->count == max_sec) {
                    if (wb_flush_slot(ctx, app_idx) != 0) return -1;
                }
            } else if (piece == max_sec) {
                /* Already a full 256 KB aligned write with no overlap: bypass cache */
                if (jni_write_sectors(ctx, cur, piece, src + src_off) != 0) return -1;
            } else {
                /* Pick a free slot, or evict LRU slot */
                int slot_idx = -1;
                int lru_idx = 0;
                uint64_t lru_seq = UINT64_MAX;
                for (int i = 0; i < RUFUS_WB_SLOTS; i++) {
                    if (!ctx->wb[i].in_use) {
                        slot_idx = i;
                        break;
                    }
                    if (ctx->wb[i].last_used < lru_seq) {
                        lru_seq = ctx->wb[i].last_used;
                        lru_idx = i;
                    }
                }
                if (slot_idx < 0) {
                    if (wb_flush_slot(ctx, lru_idx) != 0) return -1;
                    slot_idx = lru_idx;
                }
                RufusWbSlot *s = &ctx->wb[slot_idx];
                if (!s->data) {
                    s->data = (uint8_t *)malloc(RUFUS_IO_CHUNK_BYTES);
                    if (!s->data) {
                        if (jni_write_sectors(ctx, cur, piece, src + src_off) != 0) return -1;
                        cur += piece;
                        rem -= piece;
                        src_off += (size_t)piece * (size_t)bs;
                        continue;
                    }
                }
                s->in_use = true;
                s->start_lba = cur;
                s->count = piece;
                s->last_used = ++ctx->wb_seq;
                memcpy(s->data, src + src_off, (size_t)piece * (size_t)bs);
            }
        }

        cur += piece;
        rem -= piece;
        src_off += (size_t)piece * (size_t)bs;
    }
    return 0;
}

static int cached_read_sectors(RufusBlockContext *ctx, int64_t rel_lba, int32_t count, uint8_t *dst) {
    if (count <= 0) return 0;
    if (ctx->io_failed) { errno = EIO; return -1; }
    if (rel_lba < 0 || rel_lba >= ctx->part_sector_count) {
        errno = EINVAL;
        return -1;
    }

    int32_t bs = ctx->block_size;
    int32_t max_sec = RUFUS_IO_CHUNK_BYTES / bs;
    int64_t r_end = rel_lba + count;

    /* Fast path: completely satisfied by a single dirty write-back slot */
    for (int i = 0; i < RUFUS_WB_SLOTS; i++) {
        RufusWbSlot *s = &ctx->wb[i];
        if (s->in_use && rel_lba >= s->start_lba && r_end <= s->start_lba + s->count) {
            memcpy(dst,
                   s->data + (size_t)(rel_lba - s->start_lba) * (size_t)bs,
                   (size_t)count * (size_t)bs);
            s->last_used = ++ctx->wb_seq;
            return 0;
        }
    }

    if (count >= max_sec / 2) {
        if (jni_read_sectors(ctx, rel_lba, count, dst) != 0) return -1;
    } else if (ctx->ra.valid &&
               rel_lba >= ctx->ra.start_lba &&
               r_end <= ctx->ra.start_lba + ctx->ra.count) {
        memcpy(dst,
               ctx->ra.data + (size_t)(rel_lba - ctx->ra.start_lba) * (size_t)bs,
               (size_t)count * (size_t)bs);
    } else {
        if (!ctx->ra.data) {
            ctx->ra.data = (uint8_t *)malloc(RUFUS_IO_CHUNK_BYTES);
        }
        if (!ctx->ra.data) {
            if (jni_read_sectors(ctx, rel_lba, count, dst) != 0) return -1;
        } else {
            int64_t avail = ctx->part_sector_count - rel_lba;
            int32_t want = (avail < (int64_t)max_sec) ? (int32_t)avail : max_sec;
            if (want < count) want = count;
            if (jni_read_sectors(ctx, rel_lba, want, ctx->ra.data) != 0) return -1;
            ctx->ra.valid = true;
            ctx->ra.start_lba = rel_lba;
            ctx->ra.count = want;
            memcpy(dst, ctx->ra.data, (size_t)count * (size_t)bs);
        }
    }

    /* Overlay any dirty write-back slots overlapping [rel_lba, r_end) */
    for (int i = 0; i < RUFUS_WB_SLOTS; i++) {
        RufusWbSlot *s = &ctx->wb[i];
        if (!s->in_use) continue;
        int64_t s_end = s->start_lba + s->count;
        int64_t ov_start = rel_lba > s->start_lba ? rel_lba : s->start_lba;
        int64_t ov_end = r_end < s_end ? r_end : s_end;
        if (ov_start < ov_end) {
            size_t n = (size_t)(ov_end - ov_start) * (size_t)bs;
            memcpy(dst + (size_t)(ov_start - rel_lba) * (size_t)bs,
                   s->data + (size_t)(ov_start - s->start_lba) * (size_t)bs,
                   n);
        }
    }
    return 0;
}

/* --- Hooks for embedded mkntfs / utils --- */

static void fill_virtual_stat(RufusBlockContext *ctx, struct stat *buf) {
    memset(buf, 0, sizeof(*buf));
    buf->st_mode = S_IFBLK | 0660;
    buf->st_nlink = 1;
    buf->st_rdev = makedev(8, 1);
    buf->st_size = ctx->part_size_bytes;
    buf->st_blksize = ctx->block_size;
    buf->st_blocks = ctx->part_size_bytes / 512;
}

int rufus_mkntfs_stat(const char *path, struct stat *buf) {
    if (path && buf && g_active_ctx && strcmp(path, RUFUS_VIRTUAL_DEV_PATH) == 0) {
        fill_virtual_stat(g_active_ctx, buf);
        return 0;
    }
    return stat(path, buf);
}

int rufus_check_if_mounted(const char *file, unsigned long *mnt_flags) {
    (void)file;
    if (mnt_flags) *mnt_flags = 0;
    return 0;
}


int64_t rufus_block_pread(RufusBlockContext *ctx, void *buf, int64_t count, int64_t offset) {
    if (!ctx) { errno = EBADF; return -1; }
    if (count < 0 || offset < 0) { errno = EINVAL; return -1; }
    if (count == 0 || offset >= ctx->part_size_bytes) return 0;

    int64_t avail = ctx->part_size_bytes - offset;
    int64_t to_read = count < avail ? count : avail;
    int32_t bs = ctx->block_size;
    uint8_t *out = (uint8_t *)buf;

    if ((offset % bs) == 0 && (to_read % bs) == 0) {
        if (cached_read_sectors(ctx, offset / bs, (int32_t)(to_read / bs), out) != 0) {
            return -1;
        }
        return to_read;
    }

    uint8_t *sec = (uint8_t *)malloc((size_t)bs);
    if (!sec) { errno = ENOMEM; return -1; }

    int64_t cur_off = offset;
    int64_t rem = to_read;
    size_t dst_off = 0;

    int32_t head_in_sec = (int32_t)(cur_off % bs);
    if (head_in_sec != 0) {
        if (cached_read_sectors(ctx, cur_off / bs, 1, sec) != 0) {
            free(sec);
            return -1;
        }
        int32_t take = bs - head_in_sec;
        if ((int64_t)take > rem) take = (int32_t)rem;
        memcpy(out + dst_off, sec + head_in_sec, (size_t)take);
        cur_off += take;
        dst_off += (size_t)take;
        rem -= take;
    }

    if (rem >= bs) {
        int32_t full_sectors = (int32_t)(rem / bs);
        if (cached_read_sectors(ctx, cur_off / bs, full_sectors, out + dst_off) != 0) {
            free(sec);
            return -1;
        }
        int64_t bytes = (int64_t)full_sectors * bs;
        cur_off += bytes;
        dst_off += (size_t)bytes;
        rem -= bytes;
    }

    if (rem > 0) {
        if (cached_read_sectors(ctx, cur_off / bs, 1, sec) != 0) {
            free(sec);
            return -1;
        }
        memcpy(out + dst_off, sec, (size_t)rem);
    }

    free(sec);
    return to_read;
}

int64_t rufus_block_pwrite(RufusBlockContext *ctx, const void *buf, int64_t count, int64_t offset) {
    if (!ctx) { errno = EBADF; return -1; }
    if (count < 0 || offset < 0) { errno = EINVAL; return -1; }
    if (count == 0) return 0;
    if (offset >= ctx->part_size_bytes) { errno = ENOSPC; return -1; }

    int64_t avail = ctx->part_size_bytes - offset;
    int64_t to_write = count < avail ? count : avail;
    int32_t bs = ctx->block_size;
    const uint8_t *in = (const uint8_t *)buf;

    if ((offset % bs) == 0 && (to_write % bs) == 0) {
        if (cached_write_sectors(ctx, offset / bs, (int32_t)(to_write / bs), in) != 0) {
            return -1;
        }
        return to_write;
    }

    uint8_t *sec = (uint8_t *)malloc((size_t)bs);
    if (!sec) { errno = ENOMEM; return -1; }

    int64_t cur_off = offset;
    int64_t rem = to_write;
    size_t src_off = 0;

    int32_t head_in_sec = (int32_t)(cur_off % bs);
    if (head_in_sec != 0) {
        int64_t lba = cur_off / bs;
        if (cached_read_sectors(ctx, lba, 1, sec) != 0) {
            free(sec);
            return -1;
        }
        int32_t take = bs - head_in_sec;
        if ((int64_t)take > rem) take = (int32_t)rem;
        memcpy(sec + head_in_sec, in + src_off, (size_t)take);
        if (cached_write_sectors(ctx, lba, 1, sec) != 0) {
            free(sec);
            return -1;
        }
        cur_off += take;
        src_off += (size_t)take;
        rem -= take;
    }

    if (rem >= bs) {
        int32_t full_sectors = (int32_t)(rem / bs);
        if (cached_write_sectors(ctx, cur_off / bs, full_sectors, in + src_off) != 0) {
            free(sec);
            return -1;
        }
        int64_t bytes = (int64_t)full_sectors * bs;
        cur_off += bytes;
        src_off += (size_t)bytes;
        rem -= bytes;
    }

    if (rem > 0) {
        int64_t lba = cur_off / bs;
        if (cached_read_sectors(ctx, lba, 1, sec) != 0) {
            free(sec);
            return -1;
        }
        memcpy(sec, in + src_off, (size_t)rem);
        if (cached_write_sectors(ctx, lba, 1, sec) != 0) {
            free(sec);
            return -1;
        }
    }

    free(sec);
    return to_write;
}

int rufus_block_zero(RufusBlockContext *ctx, int64_t offset, int64_t count) {
    if (!ctx) { errno = EBADF; return -1; }
    if (count <= 0) return 0;
    size_t chunk_sz = RUFUS_IO_CHUNK_BYTES;
    if ((int64_t)chunk_sz > count) chunk_sz = (size_t)count;
    uint8_t *zeros = (uint8_t *)calloc(1, chunk_sz);
    if (!zeros) { errno = ENOMEM; return -1; }

    int64_t cur = offset;
    int64_t rem = count;
    int rc = 0;
    while (rem > 0) {
        if (rufus_block_is_cancelled(ctx)) {
            errno = ECANCELED;
            rc = -1;
            break;
        }
        int64_t n = rem < (int64_t)chunk_sz ? rem : (int64_t)chunk_sz;
        int64_t w = rufus_block_pwrite(ctx, zeros, n, cur);
        if (w != n) {
            if (errno == 0) errno = EIO;
            rc = -1;
            break;
        }
        cur += n;
        rem -= n;
    }
    free(zeros);
    return rc;
}

int rufus_block_sync(RufusBlockContext *ctx) {
    if (!ctx) { errno = EBADF; return -1; }
    if (ctx->io_failed) { errno = EIO; return -1; }
    if (rufus_block_flush(ctx) != 0) return -1;
    jint rc = (*ctx->env)->CallIntMethod(ctx->env, ctx->callback, ctx->mid_sync_cache);
    if ((*ctx->env)->ExceptionCheck(ctx->env) || rc != 0) {
        if ((*ctx->env)->ExceptionCheck(ctx->env)) (*ctx->env)->ExceptionClear(ctx->env);
        errno = EIO;
        return -1;
    }
    return 0;
}

/* --- struct ntfs_device_operations --- */

static int rufus_io_open(struct ntfs_device *dev, int flags) {
    if (!g_active_ctx) {
        errno = ENODEV;
        return -1;
    }
    if (NDevOpen(dev)) {
        errno = EBUSY;
        return -1;
    }
    dev->d_private = g_active_ctx;
    g_active_ctx->pos = 0;
    NDevSetOpen(dev);
    NDevSetBlock(dev);
    if ((flags & O_ACCMODE) == O_RDONLY) {
        NDevSetReadOnly(dev);
    } else {
        NDevClearReadOnly(dev);
    }
    return 0;
}

static int rufus_io_close(struct ntfs_device *dev) {
    if (!NDevOpen(dev)) {
        errno = EBADF;
        return -1;
    }
    RufusBlockContext *ctx = (RufusBlockContext *)dev->d_private;
    int frc = (ctx && !ctx->cancelled && !ctx->io_failed) ? rufus_block_flush(ctx) : 0;
    dev->d_private = NULL;
    NDevClearOpen(dev);
    return frc;
}

static s64 rufus_io_seek(struct ntfs_device *dev, s64 offset, int whence) {
    RufusBlockContext *ctx = (RufusBlockContext *)dev->d_private;
    if (!ctx) {
        errno = EBADF;
        return -1;
    }
    int64_t next;
    switch (whence) {
        case SEEK_SET: next = offset; break;
        case SEEK_CUR: next = ctx->pos + offset; break;
        case SEEK_END: next = ctx->part_size_bytes + offset; break;
        default: errno = EINVAL; return -1;
    }
    if (next < 0) {
        errno = EINVAL;
        return -1;
    }
    ctx->pos = next;
    return next;
}

static s64 rufus_io_pread(struct ntfs_device *dev, void *buf, s64 count, s64 offset) {
    return (s64)rufus_block_pread((RufusBlockContext *)dev->d_private, buf, (int64_t)count, (int64_t)offset);
}

static s64 rufus_io_pwrite(struct ntfs_device *dev, const void *buf, s64 count, s64 offset) {
    return (s64)rufus_block_pwrite((RufusBlockContext *)dev->d_private, buf, (int64_t)count, (int64_t)offset);
}

static s64 rufus_io_read(struct ntfs_device *dev, void *buf, s64 count) {
    RufusBlockContext *ctx = (RufusBlockContext *)dev->d_private;
    if (!ctx) { errno = EBADF; return -1; }
    s64 n = rufus_io_pread(dev, buf, count, ctx->pos);
    if (n > 0) ctx->pos += n;
    return n;
}

static s64 rufus_io_write(struct ntfs_device *dev, const void *buf, s64 count) {
    RufusBlockContext *ctx = (RufusBlockContext *)dev->d_private;
    if (!ctx) { errno = EBADF; return -1; }
    s64 n = rufus_io_pwrite(dev, buf, count, ctx->pos);
    if (n > 0) ctx->pos += n;
    return n;
}

static int rufus_io_sync(struct ntfs_device *dev) {
    return rufus_block_sync((RufusBlockContext *)dev->d_private);
}

static int rufus_io_stat(struct ntfs_device *dev, struct stat *buf) {
    RufusBlockContext *ctx = (RufusBlockContext *)dev->d_private;
    if (!ctx) ctx = g_active_ctx;
    if (!ctx || !buf) { errno = EBADF; return -1; }
    fill_virtual_stat(ctx, buf);
    return 0;
}

static int rufus_io_ioctl(struct ntfs_device *dev, RUFUS_NTFS_IOCTL_REQ_T request, void *argp) {
    RufusBlockContext *ctx = (RufusBlockContext *)dev->d_private;
    if (!ctx) { errno = EBADF; return -1; }

    uint32_t req32 = (uint32_t)request;
    switch (req32) {
        case (uint32_t)BLKGETSIZE64:
            if (!argp) { errno = EINVAL; return -1; }
            *(uint64_t *)argp = (uint64_t)ctx->part_size_bytes;
            return 0;
        case (uint32_t)BLKGETSIZE:
            if (!argp) { errno = EINVAL; return -1; }
            *(unsigned long *)argp = (unsigned long)(ctx->part_size_bytes / 512);
            return 0;
        case (uint32_t)BLKSSZGET:
        case (uint32_t)BLKBSZGET:
            if (!argp) { errno = EINVAL; return -1; }
            *(int *)argp = ctx->block_size;
            return 0;
        case (uint32_t)BLKBSZSET:
            return 0;
        case (uint32_t)BLKROGET:
            if (!argp) { errno = EINVAL; return -1; }
            *(int *)argp = 0;
            return 0;
        case (uint32_t)HDIO_GETGEO: {
            if (!argp) { errno = EINVAL; return -1; }
            struct hd_geometry *geo = (struct hd_geometry *)argp;
            memset(geo, 0, sizeof(*geo));
            geo->heads = 255;
            geo->sectors = 63;
            uint64_t cyl = (uint64_t)ctx->part_sector_count / (255ULL * 63ULL);
            geo->cylinders = (unsigned short)(cyl > 65535ULL ? 65535ULL : cyl);
            geo->start = (unsigned long)ctx->part_start_lba;
            return 0;
        }
        default:
            errno = EOPNOTSUPP;
            return -1;
    }
}

struct ntfs_device_operations rufus_ntfs_io_ops = {
    .open   = rufus_io_open,
    .close  = rufus_io_close,
    .seek   = rufus_io_seek,
    .read   = rufus_io_read,
    .write  = rufus_io_write,
    .pread  = rufus_io_pread,
    .pwrite = rufus_io_pwrite,
    .sync   = rufus_io_sync,
    .stat   = rufus_io_stat,
    .ioctl  = rufus_io_ioctl,
};
