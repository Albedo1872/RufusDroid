#ifndef RUFUS_BLOCK_IO_H
#define RUFUS_BLOCK_IO_H

#include <jni.h>
#include <stdint.h>
#include <stdbool.h>

#define RUFUS_VIRTUAL_DEV_PATH "/dev/rufusdroid-ntfs"
#define RUFUS_IO_CHUNK_BYTES (256 * 1024)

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
    bool cancelled;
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

void rufus_block_log(RufusBlockContext *ctx, const char *msg);
void rufus_block_progress(RufusBlockContext *ctx, float fraction, const char *msg);

#endif /* RUFUS_BLOCK_IO_H */
