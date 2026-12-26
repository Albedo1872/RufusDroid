#ifndef RUFUS_ISO_READER_H
#define RUFUS_ISO_READER_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

typedef int64_t (*IsoReadAtFn)(void *user, uint64_t offset, void *buf, size_t len);
typedef bool (*IsoIsCancelledFn)(void *user);
typedef void (*IsoLogFn)(void *user, const char *msg);

typedef struct IsoExtractSink {
    void *user;
    IsoReadAtFn read_at;
    IsoIsCancelledFn is_cancelled;
    IsoLogFn log;

    /* Called once after quick metadata scan before extraction starts. */
    void (*on_scan_done)(void *user, uint64_t total_files, uint64_t total_bytes, const char *fs_type);
    /* Called for each directory (rel_path has no leading slash, e.g. "efi/boot"). */
    int (*on_dir)(void *user, const char *rel_path);
    /* Called when starting a regular file; must return 0 to proceed or <0 to abort. */
    int (*on_file_begin)(void *user, const char *rel_path, uint64_t size, void **file_ctx);
    /* Called sequentially for file payload chunks. */
    int (*on_file_write)(void *user, void *file_ctx, const uint8_t *data, size_t len);
    /* Called when a file finishes (including on error if on_file_begin succeeded). */
    int (*on_file_end)(void *user, void *file_ctx, bool ok);
} IsoExtractSink;

/*
 * Extracts all directories and regular files from a UDF 1.02 (preferred) or
 * ISO9660/Joliet image of size `image_size`.
 * Returns:
 *    0  on success
 *  -99  if cancelled
 *  < 0  on error
 */
int rufus_iso_extract_all(uint64_t image_size, const IsoExtractSink *sink);

#endif /* RUFUS_ISO_READER_H */
