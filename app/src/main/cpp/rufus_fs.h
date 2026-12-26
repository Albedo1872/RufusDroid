#ifndef RUFUS_FS_H
#define RUFUS_FS_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#define RUFUS_FS_TYPE_NTFS      1
#define RUFUS_FS_TYPE_EXT4      2
#define RUFUS_FS_TYPE_FAT_EXFAT 3

#define RUFUS_FS_STREAM_CHUNK (256U * 1024U)
#define RUFUS_FS_MAX_DEPTH    48

typedef struct RufusBlockContext RufusBlockContext;

typedef struct RufusFsStat {
    uint64_t total_bytes;
    uint64_t free_bytes;
    char label[64];
} RufusFsStat;

typedef int (*RufusFsEntryCb)(void *user, const char *name, bool is_dir, uint64_t size_bytes);
typedef int64_t (*RufusFsReadCb)(void *user, void *buf, size_t len);
typedef int (*RufusFsWriteCb)(void *user, const void *buf, size_t len);
typedef void (*RufusFsProgressCb)(void *user, uint64_t done_bytes);

int rufus_ntfs_statfs(RufusBlockContext *ctx, RufusFsStat *out);
int rufus_ntfs_list(RufusBlockContext *ctx, const char *dir_path, RufusFsEntryCb cb, void *user);
int rufus_ntfs_mkdir(RufusBlockContext *ctx, const char *dir_path);
int rufus_ntfs_delete(RufusBlockContext *ctx, const char *target_path);
int rufus_ntfs_rename(RufusBlockContext *ctx, const char *old_path, const char *new_path);
int rufus_ntfs_copy(RufusBlockContext *ctx, const char *src_path, const char *dst_path, RufusFsProgressCb prog_cb, void *user);
int rufus_ntfs_import(RufusBlockContext *ctx, const char *dest_path, RufusFsReadCb read_cb, RufusFsProgressCb prog_cb, void *user);
int rufus_ntfs_export(RufusBlockContext *ctx, const char *src_path, RufusFsWriteCb write_cb, RufusFsProgressCb prog_cb, void *user);

int rufus_ext4_statfs(RufusBlockContext *ctx, RufusFsStat *out);
int rufus_ext4_list(RufusBlockContext *ctx, const char *dir_path, RufusFsEntryCb cb, void *user);
int rufus_ext4_mkdir(RufusBlockContext *ctx, const char *dir_path);
int rufus_ext4_delete(RufusBlockContext *ctx, const char *target_path);
int rufus_ext4_rename(RufusBlockContext *ctx, const char *old_path, const char *new_path);
int rufus_ext4_copy(RufusBlockContext *ctx, const char *src_path, const char *dst_path, RufusFsProgressCb prog_cb, void *user);
int rufus_ext4_import(RufusBlockContext *ctx, const char *dest_path, RufusFsReadCb read_cb, RufusFsProgressCb prog_cb, void *user);
int rufus_ext4_export(RufusBlockContext *ctx, const char *src_path, RufusFsWriteCb write_cb, RufusFsProgressCb prog_cb, void *user);

int rufus_fat_statfs(RufusBlockContext *ctx, RufusFsStat *out);
int rufus_fat_list(RufusBlockContext *ctx, const char *dir_path, RufusFsEntryCb cb, void *user);
int rufus_fat_mkdir(RufusBlockContext *ctx, const char *dir_path);
int rufus_fat_delete(RufusBlockContext *ctx, const char *target_path);
int rufus_fat_rename(RufusBlockContext *ctx, const char *old_path, const char *new_path);
int rufus_fat_copy(RufusBlockContext *ctx, const char *src_path, const char *dst_path, RufusFsProgressCb prog_cb, void *user);
int rufus_fat_import(RufusBlockContext *ctx, const char *dest_path, RufusFsReadCb read_cb, RufusFsProgressCb prog_cb, void *user);
int rufus_fat_export(RufusBlockContext *ctx, const char *src_path, RufusFsWriteCb write_cb, RufusFsProgressCb prog_cb, void *user);

#endif /* RUFUS_FS_H */
