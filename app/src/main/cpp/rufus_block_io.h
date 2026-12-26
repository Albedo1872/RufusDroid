#ifndef RUFUS_BLOCK_IO_H
#define RUFUS_BLOCK_IO_H

#include <jni.h>
#include <stdint.h>
#include <stdbool.h>

#define RUFUS_VIRTUAL_DEV_PATH "/dev/rufusdroid-ntfs"
#define RUFUS_EXT4_DEV_PATH "/dev/rufusdroid-ext4"
#define RUFUS_IO_CHUNK_BYTES (256 * 1024)
#define RUFUS_WB_SLOTS 16

typedef struct RufusWbSlot {
    bool in_use;
    int64_t start_lba;
    int32_t count;      /* sectors buffered (1 .. RUFUS_IO_CHUNK_BYTES/block_size) */
    uint64_t last_used; /* monotonic LRU counter */
    uint8_t *data;      /* lazily allocated: RUFUS_IO_CHUNK_BYTES */
} RufusWbSlot;

typedef struct RufusRaCache {
    bool valid;
    int64_t start_lba;
    int32_t count;
    uint8_t *data;      /* lazily allocated: RUFUS_IO_CHUNK_BYTES */
} RufusRaCache;

typedef struct RufusBlockContext {
    JNIEnv *env;
    jobject callback;
    jmethodID mid_read_sectors;
    jmethodID mid_write_sectors;
    jmethodID mid_sync_cache;
    jmethodID mid_is_cancelled;
    jmethodID mid_log;
    jmethodID mid_progress;
    jbyteArray transfer_buf;

    int32_t block_size;
    int64_t part_start_lba;
    int64_t part_sector_count;
    int64_t part_size_bytes;
    int64_t pos;

    uint64_t bytes_written;
    uint64_t est_total_write_bytes;
    int64_t last_progress_ns;
    int64_t last_cancel_check_ns;
    const char *progress_label;
    bool suppress_io_progress;
    bool cancelled;
    bool io_failed;

    RufusWbSlot wb[RUFUS_WB_SLOTS];
    uint64_t wb_seq;
    RufusRaCache ra;
} RufusBlockContext;

int rufus_block_ctx_init(
    RufusBlockContext *ctx,
    JNIEnv *env,
    jobject callback,
    int32_t block_size,
    int64_t part_start_lba,
    int64_t part_sector_count
);

void rufus_block_ctx_destroy(RufusBlockContext *ctx);
void rufus_block_set_active(RufusBlockContext *ctx);
RufusBlockContext *rufus_block_get_active(void);
void rufus_block_lock(void);
void rufus_block_unlock(void);
void rufus_block_set_progress_hint(RufusBlockContext *ctx, uint64_t est_bytes, const char *label);
void rufus_block_set_suppress_progress(RufusBlockContext *ctx, bool suppress);

void rufus_block_log(RufusBlockContext *ctx, const char *msg);
void rufus_block_progress(RufusBlockContext *ctx, float fraction, const char *msg);
bool rufus_block_is_cancelled(RufusBlockContext *ctx);

int64_t rufus_block_pread(RufusBlockContext *ctx, void *buf, int64_t count, int64_t offset);
int64_t rufus_block_pwrite(RufusBlockContext *ctx, const void *buf, int64_t count, int64_t offset);
int rufus_block_zero(RufusBlockContext *ctx, int64_t offset, int64_t count);
int rufus_block_flush(RufusBlockContext *ctx);
int rufus_block_sync(RufusBlockContext *ctx);

#endif /* RUFUS_BLOCK_IO_H */
