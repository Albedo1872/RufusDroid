#define _GNU_SOURCE
#include "rufus_block_io.h"
#include "rufus_fs.h"

#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "ff.h"
#include "diskio.h"

/* --- FatFs memory & RTC hooks (FF_USE_LFN=3, FF_FS_NORTC=0) --- */

void *ff_memalloc(UINT msize) {
    return malloc((size_t)msize);
}

void ff_memfree(void *mblock) {
    free(mblock);
}

DWORD get_fattime(void) {
    time_t now = time(NULL);
    struct tm tm_buf;
    if (!localtime_r(&now, &tm_buf)) {
        return ((DWORD)(2026 - 1980) << 25) | ((DWORD)1 << 21) | ((DWORD)1 << 16);
    }
    int year = tm_buf.tm_year + 1900;
    if (year < 1980) year = 1980;
    if (year > 2107) year = 2107;
    return ((DWORD)(year - 1980) << 25)
         | ((DWORD)(tm_buf.tm_mon + 1) << 21)
         | ((DWORD)tm_buf.tm_mday << 16)
         | ((DWORD)tm_buf.tm_hour << 11)
         | ((DWORD)tm_buf.tm_min << 5)
         | ((DWORD)(tm_buf.tm_sec >> 1));
}

/* --- FatFs low-level disk I/O bridge --- */

DSTATUS disk_status(BYTE pdrv) {
    if (pdrv != 0 || !rufus_block_get_active()) return STA_NOINIT;
    return 0;
}

DSTATUS disk_initialize(BYTE pdrv) {
    if (pdrv != 0 || !rufus_block_get_active()) return STA_NOINIT;
    return 0;
}

DRESULT disk_read(BYTE pdrv, BYTE *buff, LBA_t sector, UINT count) {
    RufusBlockContext *ctx = rufus_block_get_active();
    if (pdrv != 0 || !ctx || !buff) return RES_PARERR;
    if (count == 0) return RES_OK;
    int64_t off = (int64_t)sector * (int64_t)ctx->block_size;
    int64_t len = (int64_t)count * (int64_t)ctx->block_size;
    int64_t got = rufus_block_pread(ctx, buff, len, off);
    return (got == len) ? RES_OK : RES_ERROR;
}

DRESULT disk_write(BYTE pdrv, const BYTE *buff, LBA_t sector, UINT count) {
    RufusBlockContext *ctx = rufus_block_get_active();
    if (pdrv != 0 || !ctx || !buff) return RES_PARERR;
    if (count == 0) return RES_OK;
    int64_t off = (int64_t)sector * (int64_t)ctx->block_size;
    int64_t len = (int64_t)count * (int64_t)ctx->block_size;
    int64_t put = rufus_block_pwrite(ctx, buff, len, off);
    return (put == len) ? RES_OK : RES_ERROR;
}

DRESULT disk_ioctl(BYTE pdrv, BYTE cmd, void *buff) {
    RufusBlockContext *ctx = rufus_block_get_active();
    if (pdrv != 0 || !ctx) return RES_PARERR;
    switch (cmd) {
        case CTRL_SYNC:
            return (rufus_block_sync(ctx) == 0) ? RES_OK : RES_ERROR;
        case GET_SECTOR_COUNT:
            if (!buff) return RES_PARERR;
            *(LBA_t *)buff = (LBA_t)ctx->part_sector_count;
            return RES_OK;
        case GET_SECTOR_SIZE:
            if (!buff) return RES_PARERR;
            *(WORD *)buff = (WORD)ctx->block_size;
            return RES_OK;
        case GET_BLOCK_SIZE:
            if (!buff) return RES_PARERR;
            *(DWORD *)buff = 1;
            return RES_OK;
        case CTRL_TRIM:
            return RES_OK;
        default:
            return RES_PARERR;
    }
}

/* --- Helpers --- */

static void fat_log_err(RufusBlockContext *ctx, const char *op, FRESULT fr) {
    char buf[160];
    snprintf(buf, sizeof(buf), "FS(FAT) ERR: %s gagal (FRESULT=%d).", op, (int)fr);
    rufus_block_log(ctx, buf);
}

static int fat_norm_path(const char *rel, char *out, size_t cap) {
    while (rel && *rel == '/') rel++;
    int n;
    if (!rel || *rel == '\0') {
        n = snprintf(out, cap, "0:/");
    } else {
        n = snprintf(out, cap, "0:/%s", rel);
    }
    return (n > 0 && (size_t)n < cap) ? 0 : -1;
}

static FRESULT fat_mount(RufusBlockContext *ctx, FATFS *fs) {
    memset(fs, 0, sizeof(*fs));
    FRESULT fr = f_mount(fs, "0:", 1);
    if (fr != FR_OK) fat_log_err(ctx, "f_mount", fr);
    return fr;
}

static void fat_unmount(void) {
    f_mount(NULL, "0:", 0);
}

int rufus_fat_statfs(RufusBlockContext *ctx, RufusFsStat *out) {
    memset(out, 0, sizeof(*out));
    FATFS *fs = (FATFS *)malloc(sizeof(FATFS));
    if (!fs) return -1;
    if (fat_mount(ctx, fs) != FR_OK) { free(fs); return -2; }

    DWORD fre_clust = 0;
    FATFS *pfs = NULL;
    FRESULT fr = f_getfree("0:", &fre_clust, &pfs);
    if (fr == FR_OK && pfs && pfs->n_fatent >= 2) {
        uint64_t total_clust = (uint64_t)(pfs->n_fatent - 2);
        uint64_t cbytes = (uint64_t)pfs->csize * (uint64_t)ctx->block_size;
        out->total_bytes = total_clust * cbytes;
        out->free_bytes = (uint64_t)fre_clust * cbytes;
    }
    char lbl[64];
    memset(lbl, 0, sizeof(lbl));
    if (f_getlabel("0:", lbl, NULL) == FR_OK) {
        snprintf(out->label, sizeof(out->label), "%s", lbl);
    }

    fat_unmount();
    free(fs);
    return (fr == FR_OK) ? 0 : -3;
}

int rufus_fat_list(RufusBlockContext *ctx, const char *dir_path, RufusFsEntryCb cb, void *user) {
    char fpath[1024];
    if (fat_norm_path(dir_path, fpath, sizeof(fpath)) != 0) return -1;

    FATFS *fs = (FATFS *)malloc(sizeof(FATFS));
    DIR *dir = (DIR *)malloc(sizeof(DIR));
    FILINFO *fno = (FILINFO *)malloc(sizeof(FILINFO));
    if (!fs || !dir || !fno) { free(fs); free(dir); free(fno); return -1; }

    int rc = 0;
    if (fat_mount(ctx, fs) != FR_OK) { rc = -2; goto done; }

    FRESULT fr = f_opendir(dir, fpath);
    if (fr != FR_OK) {
        fat_log_err(ctx, "f_opendir", fr);
        rc = -3;
        goto umount;
    }

    for (;;) {
        if (rufus_block_is_cancelled(ctx)) { rc = -99; break; }
        fr = f_readdir(dir, fno);
        if (fr != FR_OK) { fat_log_err(ctx, "f_readdir", fr); rc = -4; break; }
        if (fno->fname[0] == '\0') break;
        if (strcmp(fno->fname, ".") == 0 || strcmp(fno->fname, "..") == 0) continue;
        bool is_dir = (fno->fattrib & AM_DIR) != 0;
        rc = cb(user, fno->fname, is_dir, is_dir ? 0ULL : (uint64_t)fno->fsize);
        if (rc != 0) break;
    }
    f_closedir(dir);

umount:
    fat_unmount();
done:
    free(fno);
    free(dir);
    free(fs);
    return rc;
}

int rufus_fat_mkdir(RufusBlockContext *ctx, const char *dir_path) {
    char fpath[1024];
    if (fat_norm_path(dir_path, fpath, sizeof(fpath)) != 0) return -1;

    FATFS *fs = (FATFS *)malloc(sizeof(FATFS));
    if (!fs) return -1;
    if (fat_mount(ctx, fs) != FR_OK) { free(fs); return -2; }

    FRESULT fr = f_mkdir(fpath);
    int rc = 0;
    if (fr != FR_OK && fr != FR_EXIST) {
        fat_log_err(ctx, "f_mkdir", fr);
        rc = -3;
    } else {
        rufus_block_sync(ctx);
    }
    fat_unmount();
    free(fs);
    return rc;
}

static int fat_delete_rec(RufusBlockContext *ctx, const char *fpath, int depth) {
    if (depth > RUFUS_FS_MAX_DEPTH) return -1;
    if (rufus_block_is_cancelled(ctx)) return -99;

    FILINFO *fno = (FILINFO *)malloc(sizeof(FILINFO));
    if (!fno) return -1;
    FRESULT fr = f_stat(fpath, fno);
    if (fr != FR_OK) {
        free(fno);
        return (fr == FR_NO_FILE || fr == FR_NO_PATH) ? 0 : -2;
    }
    bool is_dir = (fno->fattrib & AM_DIR) != 0;
    free(fno);

    if (is_dir) {
        DIR *dir = (DIR *)malloc(sizeof(DIR));
        FILINFO *child = (FILINFO *)malloc(sizeof(FILINFO));
        if (!dir || !child) { free(dir); free(child); return -1; }
        fr = f_opendir(dir, fpath);
        if (fr != FR_OK) { free(dir); free(child); return -3; }

        char **names = NULL;
        size_t count = 0, cap = 0;
        int rc = 0;
        for (;;) {
            fr = f_readdir(dir, child);
            if (fr != FR_OK) { rc = -4; break; }
            if (child->fname[0] == '\0') break;
            if (strcmp(child->fname, ".") == 0 || strcmp(child->fname, "..") == 0) continue;
            if (count == cap) {
                size_t ncap = cap == 0 ? 16 : cap * 2;
                char **nn = (char **)realloc(names, ncap * sizeof(char *));
                if (!nn) { rc = -1; break; }
                names = nn;
                cap = ncap;
            }
            names[count] = strdup(child->fname);
            if (!names[count]) { rc = -1; break; }
            count++;
        }
        f_closedir(dir);
        free(child);
        free(dir);

        for (size_t i = 0; i < count && rc == 0; i++) {
            char sub[1536];
            int n = snprintf(sub, sizeof(sub), "%s/%s", fpath, names[i]);
            if (n <= 0 || (size_t)n >= sizeof(sub)) { rc = -1; break; }
            rc = fat_delete_rec(ctx, sub, depth + 1);
        }
        for (size_t i = 0; i < count; i++) free(names[i]);
        free(names);
        if (rc != 0) return rc;
    }

    fr = f_unlink(fpath);
    if (fr != FR_OK) {
        fat_log_err(ctx, "f_unlink", fr);
        return -5;
    }
    return 0;
}

int rufus_fat_delete(RufusBlockContext *ctx, const char *target_path) {
    char fpath[1024];
    if (fat_norm_path(target_path, fpath, sizeof(fpath)) != 0 || strcmp(fpath, "0:/") == 0) return -1;

    FATFS *fs = (FATFS *)malloc(sizeof(FATFS));
    if (!fs) return -1;
    if (fat_mount(ctx, fs) != FR_OK) { free(fs); return -2; }

    int rc = fat_delete_rec(ctx, fpath, 0);
    if (rc == 0) rufus_block_sync(ctx);
    fat_unmount();
    free(fs);
    return rc;
}

int rufus_fat_import(RufusBlockContext *ctx, const char *dest_path,
                     RufusFsReadCb read_cb, RufusFsProgressCb prog_cb, void *user) {
    char fpath[1024];
    if (fat_norm_path(dest_path, fpath, sizeof(fpath)) != 0) return -1;

    FATFS *fs = (FATFS *)malloc(sizeof(FATFS));
    FIL *fp = (FIL *)malloc(sizeof(FIL));
    uint8_t *buf = (uint8_t *)malloc(RUFUS_FS_STREAM_CHUNK);
    if (!fs || !fp || !buf) { free(fs); free(fp); free(buf); return -1; }

    int rc = 0;
    if (fat_mount(ctx, fs) != FR_OK) { rc = -2; goto done; }

    FRESULT fr = f_open(fp, fpath, FA_WRITE | FA_CREATE_ALWAYS);
    if (fr != FR_OK) { fat_log_err(ctx, "f_open(write)", fr); rc = -3; goto umount; }

    uint64_t total = 0;
    for (;;) {
        if (rufus_block_is_cancelled(ctx)) { rc = -99; break; }
        int64_t got = read_cb(user, buf, RUFUS_FS_STREAM_CHUNK);
        if (got < 0) { rc = -4; break; }
        if (got == 0) break;
        UINT bw = 0;
        fr = f_write(fp, buf, (UINT)got, &bw);
        if (fr != FR_OK || bw != (UINT)got) {
            fat_log_err(ctx, "f_write", fr);
            rc = (fr == FR_OK) ? -5 : -6;
            break;
        }
        total += bw;
        if (prog_cb) prog_cb(user, total);
    }

    FRESULT cfr = f_close(fp);
    if (rc == 0 && cfr != FR_OK) { fat_log_err(ctx, "f_close", cfr); rc = -7; }
    if (rc == 0) rufus_block_sync(ctx);

umount:
    fat_unmount();
done:
    free(buf);
    free(fp);
    free(fs);
    return rc;
}

int rufus_fat_export(RufusBlockContext *ctx, const char *src_path,
                     RufusFsWriteCb write_cb, RufusFsProgressCb prog_cb, void *user) {
    char fpath[1024];
    if (fat_norm_path(src_path, fpath, sizeof(fpath)) != 0) return -1;

    FATFS *fs = (FATFS *)malloc(sizeof(FATFS));
    FIL *fp = (FIL *)malloc(sizeof(FIL));
    uint8_t *buf = (uint8_t *)malloc(RUFUS_FS_STREAM_CHUNK);
    if (!fs || !fp || !buf) { free(fs); free(fp); free(buf); return -1; }

    int rc = 0;
    if (fat_mount(ctx, fs) != FR_OK) { rc = -2; goto done; }

    FRESULT fr = f_open(fp, fpath, FA_READ);
    if (fr != FR_OK) { fat_log_err(ctx, "f_open(read)", fr); rc = -3; goto umount; }

    uint64_t total = 0;
    for (;;) {
        if (rufus_block_is_cancelled(ctx)) { rc = -99; break; }
        UINT br = 0;
        fr = f_read(fp, buf, RUFUS_FS_STREAM_CHUNK, &br);
        if (fr != FR_OK) { fat_log_err(ctx, "f_read", fr); rc = -4; break; }
        if (br == 0) break;
        if (write_cb(user, buf, br) != 0) { rc = -5; break; }
        total += br;
        if (prog_cb) prog_cb(user, total);
    }
    f_close(fp);

umount:
    fat_unmount();
done:
    free(buf);
    free(fp);
    free(fs);
    return rc;
}

int rufus_fat_rename(RufusBlockContext *ctx, const char *old_path, const char *new_path) {
    char old_fp[1024], new_fp[1024];
    if (fat_norm_path(old_path, old_fp, sizeof(old_fp)) != 0 ||
        fat_norm_path(new_path, new_fp, sizeof(new_fp)) != 0) {
        return -1;
    }
    /* Strip trailing slashes except root "0:/" */
    size_t olen = strlen(old_fp);
    while (olen > 3 && old_fp[olen - 1] == '/') old_fp[--olen] = '\0';
    size_t nlen = strlen(new_fp);
    while (nlen > 3 && new_fp[nlen - 1] == '/') new_fp[--nlen] = '\0';

    if (strcmp(old_fp, "0:/") == 0 || strcmp(new_fp, "0:/") == 0) return -1;
    if (strcmp(old_fp, new_fp) == 0) return 0;
    if (nlen > olen && strncmp(new_fp, old_fp, olen) == 0 && new_fp[olen] == '/') return -5;

    FATFS *fs = (FATFS *)malloc(sizeof(FATFS));
    FILINFO *fno = (FILINFO *)malloc(sizeof(FILINFO));
    if (!fs || !fno) { free(fs); free(fno); return -1; }

    int rc = 0;
    if (fat_mount(ctx, fs) != FR_OK) { rc = -2; goto done; }

    if (f_stat(old_fp, fno) != FR_OK) {
        rc = -3;
        goto umount;
    }
    if (f_stat(new_fp, fno) == FR_OK) {
        rc = -4; /* destination already exists */
        goto umount;
    }

    /* FatFs f_rename expects path_new WITHOUT the "0:" drive prefix */
    FRESULT fr = f_rename(old_fp, new_fp + 2);
    if (fr != FR_OK) {
        fat_log_err(ctx, "f_rename", fr);
        rc = (fr == FR_EXIST) ? -4 : -6;
    } else {
        rufus_block_sync(ctx);
    }

umount:
    fat_unmount();
done:
    free(fno);
    free(fs);
    return rc;
}

int rufus_fat_copy(RufusBlockContext *ctx, const char *src_path, const char *dst_path,
                   RufusFsProgressCb prog_cb, void *user) {
    char src_fp[1024], dst_fp[1024];
    if (fat_norm_path(src_path, src_fp, sizeof(src_fp)) != 0 ||
        fat_norm_path(dst_path, dst_fp, sizeof(dst_fp)) != 0) {
        return -1;
    }
    size_t slen = strlen(src_fp);
    while (slen > 3 && src_fp[slen - 1] == '/') src_fp[--slen] = '\0';
    size_t dlen = strlen(dst_fp);
    while (dlen > 3 && dst_fp[dlen - 1] == '/') dst_fp[--dlen] = '\0';

    if (strcmp(src_fp, "0:/") == 0 || strcmp(dst_fp, "0:/") == 0) return -1;
    if (strcmp(src_fp, dst_fp) == 0) return -4;

    FATFS *fs = (FATFS *)malloc(sizeof(FATFS));
    FIL *src = (FIL *)malloc(sizeof(FIL));
    FIL *dst = (FIL *)malloc(sizeof(FIL));
    FILINFO *fno = (FILINFO *)malloc(sizeof(FILINFO));
    uint8_t *buf = (uint8_t *)malloc(RUFUS_FS_STREAM_CHUNK);
    if (!fs || !src || !dst || !fno || !buf) {
        free(buf); free(fno); free(dst); free(src); free(fs);
        return -1;
    }

    int rc = 0;
    bool src_open = false;
    bool dst_open = false;
    bool dst_created = false;

    if (fat_mount(ctx, fs) != FR_OK) { rc = -2; goto done; }

    if (f_stat(src_fp, fno) != FR_OK) { rc = -3; goto umount; }
    if (fno->fattrib & AM_DIR) { rc = -5; goto umount; }
    if (f_stat(dst_fp, fno) == FR_OK) { rc = -4; goto umount; }

    FRESULT fr = f_open(src, src_fp, FA_READ);
    if (fr != FR_OK) { fat_log_err(ctx, "f_open(copy-src)", fr); rc = -3; goto umount; }
    src_open = true;

    fr = f_open(dst, dst_fp, FA_WRITE | FA_CREATE_NEW);
    if (fr != FR_OK) {
        fat_log_err(ctx, "f_open(copy-dst)", fr);
        rc = (fr == FR_EXIST) ? -4 : -6;
        goto cleanup;
    }
    dst_open = true;
    dst_created = true;

    uint64_t total = 0;
    for (;;) {
        if (rufus_block_is_cancelled(ctx)) { rc = -99; break; }
        UINT br = 0;
        fr = f_read(src, buf, RUFUS_FS_STREAM_CHUNK, &br);
        if (fr != FR_OK) {
            fat_log_err(ctx, "f_read(copy)", fr);
            rc = rufus_block_is_cancelled(ctx) ? -99 : -7;
            break;
        }
        if (br == 0) break;

        UINT bw = 0;
        fr = f_write(dst, buf, br, &bw);
        if (fr != FR_OK || bw != br) {
            fat_log_err(ctx, "f_write(copy)", fr);
            rc = rufus_block_is_cancelled(ctx) ? -99 : -8;
            break;
        }
        total += bw;
        if (prog_cb) prog_cb(user, total);
    }

cleanup:
    if (dst_open) {
        FRESULT cfr = f_close(dst);
        if (rc == 0 && cfr != FR_OK) { fat_log_err(ctx, "f_close(copy-dst)", cfr); rc = -9; }
    }
    if (src_open) {
        f_close(src);
    }
    if (rc != 0 && dst_created && !ctx->io_failed) {
        (void)f_unlink(dst_fp);
    }
    if (rc == 0) {
        rufus_block_sync(ctx);
    }

umount:
    fat_unmount();
done:
    free(buf);
    free(fno);
    free(dst);
    free(src);
    free(fs);
    return rc;
}
