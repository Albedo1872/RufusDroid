#define _GNU_SOURCE
#include "rufus_block_io.h"

#include <errno.h>
#include <inttypes.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include <et/com_err.h>
#include <ext2fs/ext2_fs.h>
#include <ext2fs/ext2fs.h>

struct struct_io_manager rufus_ext2_io_manager;

static errcode_t ext2_io_open(const char *name, int flags, io_channel *channel) {
    (void)flags;
    RufusBlockContext *ctx = rufus_block_get_active();
    if (!ctx) return ENODEV;
    if (!name || !channel) return EINVAL;

    io_channel io = NULL;
    errcode_t retval = ext2fs_get_mem(sizeof(struct struct_io_channel), &io);
    if (retval) return retval;
    memset(io, 0, sizeof(struct struct_io_channel));

    io->magic = EXT2_ET_MAGIC_IO_CHANNEL;
    io->manager = &rufus_ext2_io_manager;
    size_t nlen = strlen(name) + 1;
    retval = ext2fs_get_mem(nlen, &io->name);
    if (retval) {
        ext2fs_free_mem(&io);
        return retval;
    }
    memcpy(io->name, name, nlen);
    io->block_size = 1024;
    io->private_data = ctx;
    *channel = io;
    return 0;
}

static errcode_t ext2_io_close(io_channel channel) {
    if (!channel) return 0;
    EXT2_CHECK_MAGIC(channel, EXT2_ET_MAGIC_IO_CHANNEL);
    RufusBlockContext *ctx = (RufusBlockContext *)channel->private_data;
    if (ctx && !ctx->cancelled && !ctx->io_failed) {
        (void)rufus_block_flush(ctx);
    }
    channel->private_data = NULL;
    if (channel->name) {
        ext2fs_free_mem(&channel->name);
    }
    ext2fs_free_mem(&channel);
    return 0;
}

static errcode_t ext2_io_set_blksize(io_channel channel, int blksize) {
    EXT2_CHECK_MAGIC(channel, EXT2_ET_MAGIC_IO_CHANNEL);
    if (blksize <= 0 || (blksize & (blksize - 1)) != 0) return EINVAL;
    channel->block_size = blksize;
    return 0;
}

static errcode_t ext2_io_read_blk64(io_channel channel, unsigned long long block, int count, void *data) {
    EXT2_CHECK_MAGIC(channel, EXT2_ET_MAGIC_IO_CHANNEL);
    RufusBlockContext *ctx = (RufusBlockContext *)channel->private_data;
    if (!ctx) return EBADF;
    int64_t nbytes = (count < 0) ? (int64_t)(-count) : (int64_t)count * (int64_t)channel->block_size;
    int64_t offset = (int64_t)block * (int64_t)channel->block_size;
    int64_t got = rufus_block_pread(ctx, data, nbytes, offset);
    if (got < 0) return errno ? (errcode_t)errno : EIO;
    if (got < nbytes) {
        memset((uint8_t *)data + got, 0, (size_t)(nbytes - got));
        return EXT2_ET_SHORT_READ;
    }
    return 0;
}

static errcode_t ext2_io_read_blk(io_channel channel, unsigned long block, int count, void *data) {
    return ext2_io_read_blk64(channel, (unsigned long long)block, count, data);
}

static errcode_t ext2_io_write_blk64(io_channel channel, unsigned long long block, int count, const void *data) {
    EXT2_CHECK_MAGIC(channel, EXT2_ET_MAGIC_IO_CHANNEL);
    RufusBlockContext *ctx = (RufusBlockContext *)channel->private_data;
    if (!ctx) return EBADF;
    int64_t nbytes = (count < 0) ? (int64_t)(-count) : (int64_t)count * (int64_t)channel->block_size;
    int64_t offset = (int64_t)block * (int64_t)channel->block_size;
    int64_t put = rufus_block_pwrite(ctx, data, nbytes, offset);
    if (put < 0) return errno ? (errcode_t)errno : EIO;
    if (put < nbytes) return EXT2_ET_SHORT_WRITE;
    return 0;
}

static errcode_t ext2_io_write_blk(io_channel channel, unsigned long block, int count, const void *data) {
    return ext2_io_write_blk64(channel, (unsigned long long)block, count, data);
}

static errcode_t ext2_io_write_byte(io_channel channel, unsigned long offset, int count, const void *data) {
    EXT2_CHECK_MAGIC(channel, EXT2_ET_MAGIC_IO_CHANNEL);
    RufusBlockContext *ctx = (RufusBlockContext *)channel->private_data;
    if (!ctx) return EBADF;
    if (count < 0) return EINVAL;
    int64_t put = rufus_block_pwrite(ctx, data, (int64_t)count, (int64_t)offset);
    if (put < 0) return errno ? (errcode_t)errno : EIO;
    if (put < (int64_t)count) return EXT2_ET_SHORT_WRITE;
    return 0;
}

static errcode_t ext2_io_zeroout(io_channel channel, unsigned long long block, unsigned long long count) {
    EXT2_CHECK_MAGIC(channel, EXT2_ET_MAGIC_IO_CHANNEL);
    RufusBlockContext *ctx = (RufusBlockContext *)channel->private_data;
    if (!ctx) return EBADF;
    int64_t offset = (int64_t)block * (int64_t)channel->block_size;
    int64_t nbytes = (int64_t)count * (int64_t)channel->block_size;
    if (rufus_block_zero(ctx, offset, nbytes) != 0) {
        return errno ? (errcode_t)errno : EIO;
    }
    return 0;
}

static errcode_t ext2_io_flush(io_channel channel) {
    EXT2_CHECK_MAGIC(channel, EXT2_ET_MAGIC_IO_CHANNEL);
    RufusBlockContext *ctx = (RufusBlockContext *)channel->private_data;
    if (!ctx) return EBADF;
    if (rufus_block_sync(ctx) != 0) return errno ? (errcode_t)errno : EIO;
    return 0;
}

struct struct_io_manager rufus_ext2_io_manager = {
    .magic       = EXT2_ET_MAGIC_IO_MANAGER,
    .name        = "RufusDroid JNI I/O Manager",
    .open        = ext2_io_open,
    .close       = ext2_io_close,
    .set_blksize = ext2_io_set_blksize,
    .read_blk    = ext2_io_read_blk,
    .write_blk   = ext2_io_write_blk,
    .flush       = ext2_io_flush,
    .write_byte  = ext2_io_write_byte,
    .read_blk64  = ext2_io_read_blk64,
    .write_blk64 = ext2_io_write_blk64,
    .zeroout     = ext2_io_zeroout,
};

static void log_ext2_err(RufusBlockContext *ctx, const char *step, errcode_t err) {
    char buf[256];
    snprintf(buf, sizeof(buf), "EXT4 ERR: %s gagal: %s (code=%ld)", step, error_message(err), (long)err);
    rufus_block_log(ctx, buf);
}

static errcode_t write_initial_file(
    ext2_filsys fs,
    const char *filename,
    const uint8_t *data,
    size_t data_len,
    uint32_t now
) {
    ext2_ino_t ino = 0;
    errcode_t err = ext2fs_new_inode(fs, EXT2_ROOT_INO, LINUX_S_IFREG | 0644, NULL, &ino);
    if (err) return err;

    struct ext2_inode inode;
    memset(&inode, 0, sizeof(inode));
    inode.i_mode = LINUX_S_IFREG | 0644;
    inode.i_uid = 0;
    inode.i_gid = 0;
    inode.i_links_count = 1;
    inode.i_ctime = now;
    inode.i_mtime = now;
    inode.i_atime = now;
    inode.i_size = 0;
    inode.i_flags = 0;

    err = ext2fs_write_new_inode(fs, ino, &inode);
    if (err) return err;

    ext2fs_inode_alloc_stats2(fs, ino, 1, 0);

    err = ext2fs_link(fs, EXT2_ROOT_INO, filename, ino, EXT2_FT_REG_FILE);
    if (err) return err;

    if (data && data_len > 0) {
        ext2_file_t e2f = NULL;
        err = ext2fs_file_open(fs, ino, EXT2_FILE_WRITE, &e2f);
        if (err) return err;
        unsigned int written = 0;
        err = ext2fs_file_write(e2f, data, (unsigned int)data_len, &written);
        errcode_t close_err = ext2fs_file_close(e2f);
        if (err) return err;
        if (close_err) return close_err;
        if (written != (unsigned int)data_len) return EXT2_ET_SHORT_WRITE;
    }
    return 0;
}

JNIEXPORT jstring JNICALL
Java_com_rufusdroid_app_engine_NativeBridge_nativeGetE2fsprogsVersion(
    JNIEnv *env,
    jclass clazz
) {
    (void)clazz;
    const char *ver = NULL;
    ext2fs_get_library_version(&ver, NULL);
    return (*env)->NewStringUTF(env, ver ? ver : "unknown");
}

JNIEXPORT jint JNICALL
Java_com_rufusdroid_app_engine_NativeBridge_nativeFormatExt4(
    JNIEnv *env,
    jclass clazz,
    jint blockSize,
    jlong partStartLba,
    jlong partSectorCount,
    jint fsBlockSize,
    jstring volumeLabel,
    jbyteArray uuidBytes,
    jstring initialFileName,
    jbyteArray initialFileContent,
    jobject callback
) {
    (void)clazz;

    int32_t fs_bs = (int32_t)fsBlockSize;
    if (fs_bs <= 0) fs_bs = 4096;
    if (fs_bs != 1024 && fs_bs != 2048 && fs_bs != 4096) {
        return -11;
    }
    uint32_t log_bs = (fs_bs == 1024) ? 0U : (fs_bs == 2048 ? 1U : 2U);

    rufus_block_lock();

    RufusBlockContext ctx;
    if (rufus_block_ctx_init(&ctx, env, callback, (int32_t)blockSize, (int64_t)partStartLba, (int64_t)partSectorCount) != 0) {
        rufus_block_unlock();
        return -10;
    }

    uint64_t num_blocks = (uint64_t)ctx.part_size_bytes / (uint64_t)fs_bs;
    if (num_blocks < 256ULL || num_blocks > 0xFFFFFFFFULL) {
        rufus_block_log(&ctx, "EXT4 ERR: Jumlah blok partisi di luar rentang yang didukung.");
        rufus_block_ctx_destroy(&ctx);
        rufus_block_unlock();
        return -12;
    }

    char label[17];
    memset(label, 0, sizeof(label));
    if (volumeLabel != NULL) {
        const char *utf = (*env)->GetStringUTFChars(env, volumeLabel, NULL);
        if (utf) {
            size_t len = strlen(utf);
            if (len > 16) len = 16;
            memcpy(label, utf, len);
            (*env)->ReleaseStringUTFChars(env, volumeLabel, utf);
        }
    }

    uint8_t uuid[16];
    memset(uuid, 0, sizeof(uuid));
    if (uuidBytes != NULL && (*env)->GetArrayLength(env, uuidBytes) >= 16) {
        (*env)->GetByteArrayRegion(env, uuidBytes, 0, 16, (jbyte *)uuid);
    }

    char init_fname[128];
    init_fname[0] = '\0';
    if (initialFileName != NULL) {
        const char *utf = (*env)->GetStringUTFChars(env, initialFileName, NULL);
        if (utf) {
            snprintf(init_fname, sizeof(init_fname), "%s", utf);
            (*env)->ReleaseStringUTFChars(env, initialFileName, utf);
        }
    }

    uint8_t *init_data = NULL;
    size_t init_data_len = 0;
    if (init_fname[0] != '\0' && initialFileContent != NULL) {
        jsize alen = (*env)->GetArrayLength(env, initialFileContent);
        if (alen > 0) {
            init_data = (uint8_t *)malloc((size_t)alen);
            if (init_data) {
                (*env)->GetByteArrayRegion(env, initialFileContent, 0, alen, (jbyte *)init_data);
                init_data_len = (size_t)alen;
            }
        }
    }

    int jblocks = ext2fs_default_journal_size(num_blocks);
    if (jblocks < 0) jblocks = 0;
    uint64_t est_write = (uint64_t)(jblocks > 0 ? jblocks : 512) * (uint64_t)fs_bs + (4ULL * 1024ULL * 1024ULL);
    rufus_block_set_progress_hint(&ctx, est_write, "Menulis struktur ext4...");
    rufus_block_set_active(&ctx);
    rufus_block_progress(&ctx, 0.03f, "Menyiapkan superblock ext4...");

    int rc = 0;
    ext2_filsys fs = NULL;
    errcode_t err = 0;
    uint32_t now = (uint32_t)time(NULL);

    /* Wipe first 64 KiB (or partition size if smaller) so stale FS signatures cannot linger */
    int64_t wipe_bytes = 64 * 1024;
    if (wipe_bytes > ctx.part_size_bytes) wipe_bytes = ctx.part_size_bytes;
    if (rufus_block_zero(&ctx, 0, wipe_bytes) != 0) {
        log_ext2_err(&ctx, "wipe header", errno ? (errcode_t)errno : EIO);
        rc = -13;
        goto cleanup;
    }

    struct ext2_super_block param;
    memset(&param, 0, sizeof(param));
    param.s_rev_level = EXT2_DYNAMIC_REV;
    param.s_log_block_size = log_bs;
    param.s_log_cluster_size = log_bs;
    ext2fs_blocks_count_set(&param, num_blocks);

    uint64_t inodes = (uint64_t)ctx.part_size_bytes / 16384ULL;
    if (inodes < 128ULL) inodes = 128ULL;
    if (inodes > 0x7FFFFFFFULL) inodes = 0x7FFFFFFFULL;
    param.s_inodes_count = (uint32_t)inodes;
    param.s_inode_size = 256;
    param.s_r_blocks_count = 0;

    param.s_feature_compat = EXT2_FEATURE_COMPAT_EXT_ATTR
                           | EXT2_FEATURE_COMPAT_DIR_INDEX;
    param.s_feature_incompat = EXT2_FEATURE_INCOMPAT_FILETYPE
                             | EXT3_FEATURE_INCOMPAT_EXTENTS;
    param.s_feature_ro_compat = EXT2_FEATURE_RO_COMPAT_SPARSE_SUPER
                              | EXT2_FEATURE_RO_COMPAT_LARGE_FILE
                              | EXT4_FEATURE_RO_COMPAT_HUGE_FILE
                              | EXT4_FEATURE_RO_COMPAT_DIR_NLINK
                              | EXT4_FEATURE_RO_COMPAT_EXTRA_ISIZE
                              | EXT4_FEATURE_RO_COMPAT_GDT_CSUM;

    err = ext2fs_initialize(RUFUS_EXT4_DEV_PATH, EXT2_FLAG_EXCLUSIVE, &param, &rufus_ext2_io_manager, &fs);
    if (err) {
        log_ext2_err(&ctx, "ext2fs_initialize", err);
        rc = -14;
        goto cleanup;
    }

    fs->super->s_creator_os = EXT2_OS_LINUX;
    fs->super->s_errors = EXT2_ERRORS_CONTINUE;
    fs->super->s_max_mnt_count = -1;
    fs->super->s_checkinterval = 0;
    fs->super->s_mkfs_time = now;
    fs->super->s_wtime = now;
    fs->super->s_lastcheck = now;
    fs->super->s_mtime = 0;
    fs->super->s_min_extra_isize = 32;
    fs->super->s_want_extra_isize = 32;
    fs->super->s_def_hash_version = EXT2_HASH_HALF_MD4;
    memcpy(fs->super->s_uuid, uuid, 16);
    memcpy(fs->super->s_hash_seed, uuid, 16);
    fs->super->s_hash_seed[0] ^= 0x9E3779B9U;
    fs->super->s_hash_seed[2] ^= 0x85EBCA6BU;
    memcpy(fs->super->s_volume_name, label, 16);

    err = ext2fs_allocate_tables(fs);
    if (err) {
        log_ext2_err(&ctx, "ext2fs_allocate_tables", err);
        rc = -15;
        goto cleanup;
    }

    for (dgrp_t i = 0; i < fs->group_desc_count; i++) {
        ext2fs_reserve_super_and_bgd(fs, i, fs->block_map);
    }

    /* Zero group 0 inode table immediately (holds reserved inodes 1..11 & root) */
    if (fs->group_desc_count > 0) {
        blk64_t it_loc = ext2fs_inode_table_loc(fs, 0);
        if (rufus_block_zero(&ctx, (int64_t)it_loc * (int64_t)fs_bs, (int64_t)fs->inode_blocks_per_group * (int64_t)fs_bs) != 0) {
            log_ext2_err(&ctx, "zero inode table 0", errno ? (errcode_t)errno : EIO);
            rc = -16;
            goto cleanup;
        }
    }

    /* Create root directory */
    err = ext2fs_mkdir(fs, EXT2_ROOT_INO, EXT2_ROOT_INO, 0);
    if (err) {
        log_ext2_err(&ctx, "ext2fs_mkdir(/)", err);
        rc = -17;
        goto cleanup;
    }
    struct ext2_inode root_inode;
    memset(&root_inode, 0, sizeof(root_inode));
    if (ext2fs_read_inode(fs, EXT2_ROOT_INO, &root_inode) == 0) {
        root_inode.i_uid = 0;
        root_inode.i_gid = 0;
        root_inode.i_mode = LINUX_S_IFDIR | 0755;
        root_inode.i_ctime = now;
        root_inode.i_mtime = now;
        root_inode.i_atime = now;
        ext2fs_write_inode(fs, EXT2_ROOT_INO, &root_inode);
    }

    /* Reserve system inodes 1 .. EXT2_FIRST_INODE - 1 */
    ext2_ino_t first_ino = EXT2_FIRST_INODE(fs->super);
    for (ext2_ino_t ino = 1; ino < first_ino; ino++) {
        if (!ext2fs_test_inode_bitmap2(fs->inode_map, ino)) {
            ext2fs_inode_alloc_stats2(fs, ino, 1, 0);
        }
    }
    err = ext2fs_update_bb_inode(fs, NULL);
    if (err) {
        log_ext2_err(&ctx, "ext2fs_update_bb_inode", err);
        rc = -18;
        goto cleanup;
    }

    /* Create lost+found */
    err = ext2fs_mkdir(fs, EXT2_ROOT_INO, 0, "lost+found");
    if (err) {
        log_ext2_err(&ctx, "ext2fs_mkdir(lost+found)", err);
        rc = -19;
        goto cleanup;
    }
    ext2_ino_t lf_ino = 0;
    if (ext2fs_lookup(fs, EXT2_ROOT_INO, "lost+found", 10, NULL, &lf_ino) == 0) {
        struct ext2_inode lf;
        memset(&lf, 0, sizeof(lf));
        if (ext2fs_read_inode(fs, lf_ino, &lf) == 0) {
            lf.i_mode = LINUX_S_IFDIR | 0700;
            ext2fs_write_inode(fs, lf_ino, &lf);
        }
    }

    /* Optional initial file (e.g., persistence.conf for Debian/Kali Live) */
    if (init_fname[0] != '\0') {
        err = write_initial_file(fs, init_fname, init_data, init_data_len, now);
        if (err) {
            log_ext2_err(&ctx, "write_initial_file", err);
            rc = -20;
            goto cleanup;
        }
        char fmsg[192];
        snprintf(fmsg, sizeof(fmsg), "EXT4: Membuat file /%s (%zu byte).", init_fname, init_data_len);
        rufus_block_log(&ctx, fmsg);
    }

    /* Create journal inode if partition is large enough */
    if (jblocks > 0 && (uint64_t)jblocks < ext2fs_free_blocks_count(fs->super) / 2ULL) {
        char jmsg[128];
        snprintf(jmsg, sizeof(jmsg), "EXT4: Membuat journal (%d blok / %llu KB)...",
                 jblocks, (unsigned long long)((uint64_t)jblocks * (uint64_t)fs_bs / 1024ULL));
        rufus_block_log(&ctx, jmsg);
        err = ext2fs_add_journal_inode(fs, (blk_t)jblocks, 0);
        if (err) {
            log_ext2_err(&ctx, "ext2fs_add_journal_inode", err);
            rc = -21;
            goto cleanup;
        }
    } else {
        rufus_block_log(&ctx, "EXT4: Partisi kecil, journal dilewati.");
    }

    /* Mark untouched inode tables in groups 1..N-1 as INODE_UNINIT for fast quick-format */
    for (dgrp_t i = 0; i < fs->group_desc_count; i++) {
        if (i == 0) {
            ext2fs_bg_flags_clear(fs, i, EXT2_BG_INODE_UNINIT);
            ext2fs_bg_flags_set(fs, i, EXT2_BG_INODE_ZEROED);
            ext2fs_bg_itable_unused_set(fs, i, 0);
        } else if (ext2fs_bg_free_inodes_count(fs, i) == fs->super->s_inodes_per_group) {
            ext2fs_bg_flags_set(fs, i, EXT2_BG_INODE_UNINIT);
            ext2fs_bg_flags_clear(fs, i, EXT2_BG_INODE_ZEROED);
            ext2fs_bg_itable_unused_set(fs, i, fs->super->s_inodes_per_group);
        } else {
            blk64_t it_loc = ext2fs_inode_table_loc(fs, i);
            if (rufus_block_zero(&ctx, (int64_t)it_loc * (int64_t)fs_bs, (int64_t)fs->inode_blocks_per_group * (int64_t)fs_bs) != 0) {
                rc = -22;
                goto cleanup;
            }
            ext2fs_bg_flags_clear(fs, i, EXT2_BG_INODE_UNINIT);
            ext2fs_bg_flags_set(fs, i, EXT2_BG_INODE_ZEROED);
            ext2fs_bg_itable_unused_set(fs, i, 0);
        }
    }

    fs->super->s_state = EXT2_VALID_FS;
    ext2fs_mark_super_dirty(fs);
    ext2fs_mark_bb_dirty(fs);
    ext2fs_mark_ib_dirty(fs);
    ext2fs_set_gdt_csum(fs);

    err = ext2fs_close_free(&fs);
    if (err) {
        log_ext2_err(&ctx, "ext2fs_close_free", err);
        rc = -23;
        goto cleanup;
    }

    char done_msg[160];
    snprintf(done_msg, sizeof(done_msg), "EXT4: Selesai (%" PRIu64 " blok @ %d B).", num_blocks, fs_bs);
    rufus_block_log(&ctx, done_msg);

cleanup:
    if (fs != NULL) {
        ext2fs_free(fs);
    }
    if (init_data != NULL) {
        free(init_data);
    }
    if (ctx.cancelled) {
        rc = -99;
    } else if (rc == 0) {
        rufus_block_progress(&ctx, 0.96f, "Format ext4 selesai.");
    }
    rufus_block_set_active(NULL);
    rufus_block_ctx_destroy(&ctx);
    rufus_block_unlock();
    return (jint)rc;
}
