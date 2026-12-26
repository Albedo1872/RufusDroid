#define _GNU_SOURCE
#include "rufus_block_io.h"
#include "rufus_fs.h"

#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include <et/com_err.h>
#include <ext2fs/ext2_fs.h>
#include <ext2fs/ext2fs.h>

extern struct struct_io_manager rufus_ext2_io_manager;

static void e4_log_err(RufusBlockContext *ctx, const char *op, errcode_t err) {
    char buf[256];
    snprintf(buf, sizeof(buf), "FS(EXT4) ERR: %s gagal: %s (code=%ld).", op, error_message(err), (long)err);
    rufus_block_log(ctx, buf);
}

static int e4_open(RufusBlockContext *ctx, bool rw, ext2_filsys *out_fs) {
    *out_fs = NULL;
    errcode_t err = ext2fs_open(RUFUS_EXT4_DEV_PATH, rw ? EXT2_FLAG_RW : 0, 0, 0, &rufus_ext2_io_manager, out_fs);
    if (err) {
        e4_log_err(ctx, "ext2fs_open", err);
        return -2;
    }
    if (rw) {
        if (ext2fs_has_feature_journal_needs_recovery((*out_fs)->super)) {
            rufus_block_log(ctx, "FS(EXT4) ERR: Partisi ext4 kotor (journal perlu recovery di Linux).");
            ext2fs_close_free(out_fs);
            return -10;
        }
        err = ext2fs_read_bitmaps(*out_fs);
        if (err) {
            e4_log_err(ctx, "ext2fs_read_bitmaps", err);
            ext2fs_close_free(out_fs);
            return -3;
        }
    }
    return 0;
}

static int e4_close(RufusBlockContext *ctx, ext2_filsys *fs, bool dirty) {
    if (!*fs) return 0;
    if (!dirty || (ctx && (ctx->cancelled || ctx->io_failed))) {
        ext2fs_free(*fs);
        *fs = NULL;
        return 0;
    }
    (*fs)->super->s_wtime = (uint32_t)time(NULL);
    ext2fs_mark_super_dirty(*fs);
    ext2fs_set_gdt_csum(*fs);
    errcode_t err = ext2fs_close_free(fs);
    if (err) {
        e4_log_err(ctx, "ext2fs_close_free", err);
        return -9;
    }
    return 0;
}

static int e4_split_parent(const char *path, char *parent, size_t pcap, char *base, size_t bcap) {
    while (path && *path == '/') path++;
    if (!path || *path == '\0') return -1;
    size_t len = strlen(path);
    while (len > 0 && path[len - 1] == '/') len--;
    if (len == 0) return -1;

    char copy[1536];
    if (len >= sizeof(copy)) return -1;
    memcpy(copy, path, len);
    copy[len] = '\0';

    char *slash = strrchr(copy, '/');
    if (slash) {
        size_t plen = (size_t)(slash - copy);
        if (plen >= pcap) return -1;
        memcpy(parent, copy, plen);
        parent[plen] = '\0';
        snprintf(base, bcap, "%s", slash + 1);
    } else {
        parent[0] = '\0';
        snprintf(base, bcap, "%s", copy);
    }
    return base[0] != '\0' ? 0 : -1;
}

static int e4_resolve(ext2_filsys fs, const char *rel_path, ext2_ino_t *out_ino) {
    while (rel_path && *rel_path == '/') rel_path++;
    if (!rel_path || *rel_path == '\0') {
        *out_ino = EXT2_ROOT_INO;
        return 0;
    }
    errcode_t err = ext2fs_namei(fs, EXT2_ROOT_INO, EXT2_ROOT_INO, rel_path, out_ino);
    return err == 0 ? 0 : -1;
}

int rufus_ext4_statfs(RufusBlockContext *ctx, RufusFsStat *out) {
    memset(out, 0, sizeof(*out));
    ext2_filsys fs = NULL;
    int rc = e4_open(ctx, false, &fs);
    if (rc != 0) return rc;

    out->total_bytes = (uint64_t)ext2fs_blocks_count(fs->super) * (uint64_t)fs->blocksize;
    out->free_bytes = (uint64_t)ext2fs_free_blocks_count(fs->super) * (uint64_t)fs->blocksize;
    memcpy(out->label, fs->super->s_volume_name, 16);
    out->label[16] = '\0';

    ext2fs_close_free(&fs);
    return 0;
}

typedef struct {
    RufusBlockContext *ctx;
    ext2_filsys fs;
    RufusFsEntryCb cb;
    void *user;
    int rc;
} E4ListCtx;

static int e4_dir_cb(ext2_ino_t dir, int entry, struct ext2_dir_entry *dirent,
                     int offset, int blocksize, char *buf, void *priv_data) {
    (void)dir; (void)entry; (void)offset; (void)blocksize; (void)buf;
    E4ListCtx *lc = (E4ListCtx *)priv_data;
    if (lc->rc != 0) return DIRENT_ABORT;
    if (rufus_block_is_cancelled(lc->ctx)) { lc->rc = -99; return DIRENT_ABORT; }
    if (!dirent->inode) return 0;

    int nlen = ext2fs_dirent_name_len(dirent);
    if (nlen <= 0 || nlen > 255) return 0;
    char name[256];
    memcpy(name, dirent->name, (size_t)nlen);
    name[nlen] = '\0';
    if (strcmp(name, ".") == 0 || strcmp(name, "..") == 0) return 0;

    struct ext2_inode ino;
    memset(&ino, 0, sizeof(ino));
    if (ext2fs_read_inode(lc->fs, dirent->inode, &ino) != 0) return 0;
    bool is_dir = LINUX_S_ISDIR(ino.i_mode);
    uint64_t size = is_dir ? 0ULL : (uint64_t)EXT2_I_SIZE(&ino);

    lc->rc = lc->cb(lc->user, name, is_dir, size);
    return lc->rc == 0 ? 0 : DIRENT_ABORT;
}

int rufus_ext4_list(RufusBlockContext *ctx, const char *dir_path, RufusFsEntryCb cb, void *user) {
    ext2_filsys fs = NULL;
    int rc = e4_open(ctx, false, &fs);
    if (rc != 0) return rc;

    ext2_ino_t dir_ino = 0;
    if (e4_resolve(fs, dir_path, &dir_ino) != 0) {
        ext2fs_close_free(&fs);
        return -3;
    }

    E4ListCtx lc = { .ctx = ctx, .fs = fs, .cb = cb, .user = user, .rc = 0 };
    errcode_t err = ext2fs_dir_iterate2(fs, dir_ino, 0, NULL, e4_dir_cb, &lc);
    ext2fs_close_free(&fs);
    if (lc.rc != 0) return lc.rc;
    return err == 0 ? 0 : -4;
}

static int e4_ensure_dir_ino(ext2_filsys fs, const char *rel_path, ext2_ino_t *out_ino) {
    ext2_ino_t cur = EXT2_ROOT_INO;
    while (rel_path && *rel_path == '/') rel_path++;
    if (!rel_path || *rel_path == '\0') { *out_ino = cur; return 0; }

    char copy[1536];
    snprintf(copy, sizeof(copy), "%s", rel_path);
    char *saveptr = NULL;
    char *tok = strtok_r(copy, "/", &saveptr);
    while (tok) {
        if (tok[0] != '\0') {
            ext2_ino_t next = 0;
            if (ext2fs_lookup(fs, cur, tok, (int)strlen(tok), NULL, &next) != 0) {
                errcode_t err = ext2fs_mkdir(fs, cur, 0, tok);
                if (err) return -1;
                if (ext2fs_lookup(fs, cur, tok, (int)strlen(tok), NULL, &next) != 0) return -1;
            }
            cur = next;
        }
        tok = strtok_r(NULL, "/", &saveptr);
    }
    *out_ino = cur;
    return 0;
}

int rufus_ext4_mkdir(RufusBlockContext *ctx, const char *dir_path) {
    ext2_filsys fs = NULL;
    int rc = e4_open(ctx, true, &fs);
    if (rc != 0) return rc;

    ext2_ino_t ino = 0;
    rc = (e4_ensure_dir_ino(fs, dir_path, &ino) == 0) ? 0 : -4;
    int crc = e4_close(ctx, &fs, rc == 0);
    return rc != 0 ? rc : crc;
}

typedef struct {
    char **names;
    size_t count;
    size_t cap;
    int rc;
} E4Names;

static int e4_collect_cb(ext2_ino_t dir, int entry, struct ext2_dir_entry *dirent,
                         int offset, int blocksize, char *buf, void *priv_data) {
    (void)dir; (void)entry; (void)offset; (void)blocksize; (void)buf;
    E4Names *nl = (E4Names *)priv_data;
    if (!dirent->inode) return 0;
    int nlen = ext2fs_dirent_name_len(dirent);
    if (nlen <= 0 || nlen > 255) return 0;
    char name[256];
    memcpy(name, dirent->name, (size_t)nlen);
    name[nlen] = '\0';
    if (strcmp(name, ".") == 0 || strcmp(name, "..") == 0) return 0;
    if (nl->count == nl->cap) {
        size_t ncap = nl->cap == 0 ? 16 : nl->cap * 2;
        char **nn = (char **)realloc(nl->names, ncap * sizeof(char *));
        if (!nn) { nl->rc = -1; return DIRENT_ABORT; }
        nl->names = nn;
        nl->cap = ncap;
    }
    nl->names[nl->count] = strdup(name);
    if (!nl->names[nl->count]) { nl->rc = -1; return DIRENT_ABORT; }
    nl->count++;
    return 0;
}

static int e4_delete_rec(RufusBlockContext *ctx, ext2_filsys fs, ext2_ino_t parent_ino,
                         const char *base_name, int depth) {
    if (depth > RUFUS_FS_MAX_DEPTH) return -1;
    if (rufus_block_is_cancelled(ctx)) return -99;

    ext2_ino_t ino = 0;
    if (ext2fs_lookup(fs, parent_ino, base_name, (int)strlen(base_name), NULL, &ino) != 0) {
        return 0;
    }
    if (ino == EXT2_ROOT_INO) return -1;

    struct ext2_inode inode;
    memset(&inode, 0, sizeof(inode));
    if (ext2fs_read_inode(fs, ino, &inode) != 0) return -4;

    bool is_dir = LINUX_S_ISDIR(inode.i_mode);
    if (is_dir) {
        E4Names nl = {0};
        ext2fs_dir_iterate2(fs, ino, 0, NULL, e4_collect_cb, &nl);
        int rc = nl.rc;
        for (size_t i = 0; i < nl.count && rc == 0; i++) {
            rc = e4_delete_rec(ctx, fs, ino, nl.names[i], depth + 1);
        }
        for (size_t i = 0; i < nl.count; i++) free(nl.names[i]);
        free(nl.names);
        if (rc != 0) return rc;
        /* Re-read inode after recursive child deletions */
        if (ext2fs_read_inode(fs, ino, &inode) != 0) return -4;
    }

    if (ext2fs_unlink(fs, parent_ino, base_name, ino, 0) != 0) return -5;

    if (is_dir) {
        struct ext2_inode pino;
        if (ext2fs_read_inode(fs, parent_ino, &pino) == 0 && pino.i_links_count > 0) {
            pino.i_links_count--;
            ext2fs_write_inode(fs, parent_ino, &pino);
        }
    }

    if (!is_dir && inode.i_links_count > 1) {
        inode.i_links_count--;
        ext2fs_write_inode(fs, ino, &inode);
        return 0;
    }

    if (ext2fs_inode_has_valid_blocks2(fs, &inode)) {
        errcode_t perr = ext2fs_punch(fs, ino, &inode, NULL, 0, ~0ULL);
        if (perr) {
            e4_log_err(ctx, "ext2fs_punch", perr);
            return -6;
        }
    }
    inode.i_dtime = (uint32_t)time(NULL);
    inode.i_links_count = 0;
    ext2fs_write_inode(fs, ino, &inode);
    ext2fs_inode_alloc_stats2(fs, ino, -1, is_dir ? 1 : 0);
    return 0;
}

int rufus_ext4_delete(RufusBlockContext *ctx, const char *target_path) {
    char parent_path[1536], base_name[256];
    if (e4_split_parent(target_path, parent_path, sizeof(parent_path), base_name, sizeof(base_name)) != 0) {
        return -1;
    }
    ext2_filsys fs = NULL;
    int rc = e4_open(ctx, true, &fs);
    if (rc != 0) return rc;

    ext2_ino_t parent_ino = 0;
    if (e4_resolve(fs, parent_path, &parent_ino) != 0) {
        ext2fs_close_free(&fs);
        return -3;
    }
    rc = e4_delete_rec(ctx, fs, parent_ino, base_name, 0);
    int crc = e4_close(ctx, &fs, rc == 0);
    return rc != 0 ? rc : crc;
}

int rufus_ext4_import(RufusBlockContext *ctx, const char *dest_path,
                      RufusFsReadCb read_cb, RufusFsProgressCb prog_cb, void *user) {
    char parent_path[1536], base_name[256];
    if (e4_split_parent(dest_path, parent_path, sizeof(parent_path), base_name, sizeof(base_name)) != 0) {
        return -1;
    }
    ext2_filsys fs = NULL;
    int rc = e4_open(ctx, true, &fs);
    if (rc != 0) return rc;

    ext2_ino_t parent_ino = 0;
    if (e4_ensure_dir_ino(fs, parent_path, &parent_ino) != 0) {
        ext2fs_close_free(&fs);
        return -3;
    }

    /* Replace existing regular file if present */
    ext2_ino_t existing = 0;
    if (ext2fs_lookup(fs, parent_ino, base_name, (int)strlen(base_name), NULL, &existing) == 0) {
        struct ext2_inode eino;
        if (ext2fs_read_inode(fs, existing, &eino) == 0 && LINUX_S_ISDIR(eino.i_mode)) {
            ext2fs_close_free(&fs);
            return -4;
        }
        rc = e4_delete_rec(ctx, fs, parent_ino, base_name, 0);
        if (rc != 0) { e4_close(ctx, &fs, true); return rc; }
    }

    ext2_ino_t ino = 0;
    errcode_t err = ext2fs_new_inode(fs, parent_ino, LINUX_S_IFREG | 0644, NULL, &ino);
    if (err) { e4_log_err(ctx, "ext2fs_new_inode", err); ext2fs_close_free(&fs); return -5; }

    uint32_t now = (uint32_t)time(NULL);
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
    if (err) { e4_log_err(ctx, "ext2fs_write_new_inode", err); ext2fs_close_free(&fs); return -5; }
    ext2fs_inode_alloc_stats2(fs, ino, 1, 0);

    err = ext2fs_link(fs, parent_ino, base_name, ino, EXT2_FT_REG_FILE);
    if (err == EXT2_ET_DIR_NO_SPACE) {
        if (ext2fs_expand_dir(fs, parent_ino) == 0) {
            err = ext2fs_link(fs, parent_ino, base_name, ino, EXT2_FT_REG_FILE);
        }
    }
    if (err) { e4_log_err(ctx, "ext2fs_link", err); ext2fs_close_free(&fs); return -6; }

    ext2_file_t e2f = NULL;
    err = ext2fs_file_open(fs, ino, EXT2_FILE_WRITE, &e2f);
    if (err) { e4_log_err(ctx, "ext2fs_file_open(w)", err); ext2fs_close_free(&fs); return -7; }

    uint8_t *buf = (uint8_t *)malloc(RUFUS_FS_STREAM_CHUNK);
    if (!buf) { ext2fs_file_close(e2f); ext2fs_close_free(&fs); return -1; }

    uint64_t total = 0;
    for (;;) {
        if (rufus_block_is_cancelled(ctx)) { rc = -99; break; }
        int64_t got = read_cb(user, buf, RUFUS_FS_STREAM_CHUNK);
        if (got < 0) { rc = -8; break; }
        if (got == 0) break;
        unsigned int written = 0;
        err = ext2fs_file_write(e2f, buf, (unsigned int)got, &written);
        if (err || written != (unsigned int)got) {
            e4_log_err(ctx, "ext2fs_file_write", err);
            rc = rufus_block_is_cancelled(ctx) ? -99 : -8;
            break;
        }
        total += written;
        if (prog_cb) prog_cb(user, total);
    }

    free(buf);
    errcode_t cerr = ext2fs_file_close(e2f);
    if (rc == 0 && cerr) { e4_log_err(ctx, "ext2fs_file_close", cerr); rc = -9; }
    int crc = e4_close(ctx, &fs, rc == 0);
    return rc != 0 ? rc : crc;
}

int rufus_ext4_export(RufusBlockContext *ctx, const char *src_path,
                      RufusFsWriteCb write_cb, RufusFsProgressCb prog_cb, void *user) {
    ext2_filsys fs = NULL;
    int rc = e4_open(ctx, false, &fs);
    if (rc != 0) return rc;

    ext2_ino_t ino = 0;
    if (e4_resolve(fs, src_path, &ino) != 0) {
        ext2fs_close_free(&fs);
        return -3;
    }

    ext2_file_t e2f = NULL;
    errcode_t err = ext2fs_file_open(fs, ino, 0, &e2f);
    if (err) { e4_log_err(ctx, "ext2fs_file_open(r)", err); ext2fs_close_free(&fs); return -4; }

    uint8_t *buf = (uint8_t *)malloc(RUFUS_FS_STREAM_CHUNK);
    if (!buf) { ext2fs_file_close(e2f); ext2fs_close_free(&fs); return -1; }

    uint64_t total = 0;
    for (;;) {
        if (rufus_block_is_cancelled(ctx)) { rc = -99; break; }
        unsigned int got = 0;
        err = ext2fs_file_read(e2f, buf, RUFUS_FS_STREAM_CHUNK, &got);
        if (err) { e4_log_err(ctx, "ext2fs_file_read", err); rc = rufus_block_is_cancelled(ctx) ? -99 : -5; break; }
        if (got == 0) break;
        if (write_cb(user, buf, got) != 0) { rc = -6; break; }
        total += got;
        if (prog_cb) prog_cb(user, total);
    }

    free(buf);
    ext2fs_file_close(e2f);
    ext2fs_close_free(&fs);
    return rc;
}

static bool e4_is_ancestor(ext2_filsys fs, ext2_ino_t maybe_anc, ext2_ino_t node) {
    ext2_ino_t cur = node;
    for (int i = 0; i < RUFUS_FS_MAX_DEPTH; i++) {
        if (cur == maybe_anc) return true;
        if (cur == EXT2_ROOT_INO || cur == 0) return false;
        ext2_ino_t parent = 0;
        if (ext2fs_lookup(fs, cur, "..", 2, NULL, &parent) != 0) return false;
        if (parent == cur) return false;
        cur = parent;
    }
    return false;
}

int rufus_ext4_rename(RufusBlockContext *ctx, const char *old_path, const char *new_path) {
    char old_parent_path[1536], new_parent_path[1536];
    char old_base[256], new_base[256];
    if (e4_split_parent(old_path, old_parent_path, sizeof(old_parent_path), old_base, sizeof(old_base)) != 0 ||
        e4_split_parent(new_path, new_parent_path, sizeof(new_parent_path), new_base, sizeof(new_base)) != 0) {
        return -1;
    }
    if (strcmp(old_base, ".") == 0 || strcmp(old_base, "..") == 0 ||
        strcmp(new_base, ".") == 0 || strcmp(new_base, "..") == 0) {
        return -1;
    }
    if (strcmp(old_parent_path, new_parent_path) == 0 && strcmp(old_base, new_base) == 0) {
        return 0;
    }

    ext2_filsys fs = NULL;
    int rc = e4_open(ctx, true, &fs);
    if (rc != 0) return rc;

    ext2_ino_t old_parent_ino = 0, new_parent_ino = 0;
    if (e4_resolve(fs, old_parent_path, &old_parent_ino) != 0 ||
        e4_resolve(fs, new_parent_path, &new_parent_ino) != 0) {
        e4_close(ctx, &fs, false);
        return -3;
    }

    ext2_ino_t ino = 0;
    if (ext2fs_lookup(fs, old_parent_ino, old_base, (int)strlen(old_base), NULL, &ino) != 0) {
        e4_close(ctx, &fs, false);
        return -3;
    }
    if (ino == EXT2_ROOT_INO) {
        e4_close(ctx, &fs, false);
        return -5;
    }

    ext2_ino_t existing = 0;
    if (ext2fs_lookup(fs, new_parent_ino, new_base, (int)strlen(new_base), NULL, &existing) == 0) {
        e4_close(ctx, &fs, false);
        return -4; /* destination already exists */
    }

    struct ext2_inode inode;
    memset(&inode, 0, sizeof(inode));
    if (ext2fs_read_inode(fs, ino, &inode) != 0) {
        e4_close(ctx, &fs, false);
        return -5;
    }
    bool is_dir = LINUX_S_ISDIR(inode.i_mode);
    if (is_dir && old_parent_ino != new_parent_ino && e4_is_ancestor(fs, ino, new_parent_ino)) {
        e4_close(ctx, &fs, false);
        return -5; /* cannot move directory into its own subtree */
    }

    int ft = is_dir ? EXT2_FT_DIR : EXT2_FT_REG_FILE;
    errcode_t err = ext2fs_link(fs, new_parent_ino, new_base, ino, ft);
    if (err == EXT2_ET_DIR_NO_SPACE) {
        if (ext2fs_expand_dir(fs, new_parent_ino) == 0) {
            err = ext2fs_link(fs, new_parent_ino, new_base, ino, ft);
        }
    }
    if (err) {
        e4_log_err(ctx, "ext2fs_link(rename)", err);
        e4_close(ctx, &fs, false);
        return -6;
    }

    err = ext2fs_unlink(fs, old_parent_ino, old_base, ino, 0);
    if (err) {
        e4_log_err(ctx, "ext2fs_unlink(rename)", err);
        (void)ext2fs_unlink(fs, new_parent_ino, new_base, ino, 0);
        e4_close(ctx, &fs, false);
        return -6;
    }

    if (is_dir && old_parent_ino != new_parent_ino) {
        (void)ext2fs_unlink(fs, ino, "..", 0, 0);
        (void)ext2fs_link(fs, ino, "..", new_parent_ino, EXT2_FT_DIR);

        struct ext2_inode op, np;
        if (ext2fs_read_inode(fs, old_parent_ino, &op) == 0 && op.i_links_count > 0) {
            op.i_links_count--;
            (void)ext2fs_write_inode(fs, old_parent_ino, &op);
        }
        if (ext2fs_read_inode(fs, new_parent_ino, &np) == 0) {
            np.i_links_count++;
            (void)ext2fs_write_inode(fs, new_parent_ino, &np);
        }
    }

    return e4_close(ctx, &fs, true);
}

int rufus_ext4_copy(RufusBlockContext *ctx, const char *src_path, const char *dst_path,
                    RufusFsProgressCb prog_cb, void *user) {
    char src_parent_path[1536], dst_parent_path[1536];
    char src_base[256], dst_base[256];
    if (e4_split_parent(src_path, src_parent_path, sizeof(src_parent_path), src_base, sizeof(src_base)) != 0 ||
        e4_split_parent(dst_path, dst_parent_path, sizeof(dst_parent_path), dst_base, sizeof(dst_base)) != 0) {
        return -1;
    }
    if (strcmp(src_base, ".") == 0 || strcmp(src_base, "..") == 0 ||
        strcmp(dst_base, ".") == 0 || strcmp(dst_base, "..") == 0) {
        return -1;
    }
    if (strcmp(src_parent_path, dst_parent_path) == 0 && strcmp(src_base, dst_base) == 0) {
        return -4;
    }

    ext2_filsys fs = NULL;
    int rc = e4_open(ctx, true, &fs);
    if (rc != 0) return rc;

    ext2_ino_t src_ino = 0;
    if (e4_resolve(fs, src_path, &src_ino) != 0) {
        e4_close(ctx, &fs, false);
        return -3;
    }
    struct ext2_inode src_inode;
    memset(&src_inode, 0, sizeof(src_inode));
    if (ext2fs_read_inode(fs, src_ino, &src_inode) != 0) {
        e4_close(ctx, &fs, false);
        return -3;
    }
    if (LINUX_S_ISDIR(src_inode.i_mode)) {
        e4_close(ctx, &fs, false);
        return -5; /* source is a directory */
    }

    ext2_ino_t dst_parent_ino = 0;
    if (e4_resolve(fs, dst_parent_path, &dst_parent_ino) != 0) {
        e4_close(ctx, &fs, false);
        return -3;
    }
    ext2_ino_t existing = 0;
    if (ext2fs_lookup(fs, dst_parent_ino, dst_base, (int)strlen(dst_base), NULL, &existing) == 0) {
        e4_close(ctx, &fs, false);
        return -4; /* destination already exists */
    }

    ext2_ino_t dst_ino = 0;
    errcode_t err = ext2fs_new_inode(fs, dst_parent_ino, LINUX_S_IFREG | 0644, NULL, &dst_ino);
    if (err) { e4_log_err(ctx, "ext2fs_new_inode(copy)", err); e4_close(ctx, &fs, false); return -6; }

    uint32_t now = (uint32_t)time(NULL);
    struct ext2_inode dst_inode;
    memset(&dst_inode, 0, sizeof(dst_inode));
    dst_inode.i_mode = LINUX_S_IFREG | 0644;
    dst_inode.i_uid = 0;
    dst_inode.i_gid = 0;
    dst_inode.i_links_count = 1;
    dst_inode.i_ctime = now;
    dst_inode.i_mtime = now;
    dst_inode.i_atime = now;
    dst_inode.i_size = 0;
    dst_inode.i_flags = 0;

    err = ext2fs_write_new_inode(fs, dst_ino, &dst_inode);
    if (err) { e4_log_err(ctx, "ext2fs_write_new_inode(copy)", err); e4_close(ctx, &fs, false); return -6; }
    ext2fs_inode_alloc_stats2(fs, dst_ino, 1, 0);

    err = ext2fs_link(fs, dst_parent_ino, dst_base, dst_ino, EXT2_FT_REG_FILE);
    if (err == EXT2_ET_DIR_NO_SPACE) {
        if (ext2fs_expand_dir(fs, dst_parent_ino) == 0) {
            err = ext2fs_link(fs, dst_parent_ino, dst_base, dst_ino, EXT2_FT_REG_FILE);
        }
    }
    if (err) { e4_log_err(ctx, "ext2fs_link(copy)", err); e4_close(ctx, &fs, false); return -6; }

    ext2_file_t src_f = NULL, dst_f = NULL;
    err = ext2fs_file_open(fs, src_ino, 0, &src_f);
    if (err) { e4_log_err(ctx, "ext2fs_file_open(copy-src)", err); e4_close(ctx, &fs, false); return -7; }
    err = ext2fs_file_open(fs, dst_ino, EXT2_FILE_WRITE, &dst_f);
    if (err) {
        e4_log_err(ctx, "ext2fs_file_open(copy-dst)", err);
        ext2fs_file_close(src_f);
        e4_close(ctx, &fs, false);
        return -7;
    }

    uint8_t *buf = (uint8_t *)malloc(RUFUS_FS_STREAM_CHUNK);
    if (!buf) {
        ext2fs_file_close(dst_f);
        ext2fs_file_close(src_f);
        e4_close(ctx, &fs, false);
        return -1;
    }

    uint64_t total = 0;
    for (;;) {
        if (rufus_block_is_cancelled(ctx)) { rc = -99; break; }
        unsigned int got = 0;
        err = ext2fs_file_read(src_f, buf, RUFUS_FS_STREAM_CHUNK, &got);
        if (err) {
            e4_log_err(ctx, "ext2fs_file_read(copy)", err);
            rc = rufus_block_is_cancelled(ctx) ? -99 : -7;
            break;
        }
        if (got == 0) break;
        unsigned int written = 0;
        err = ext2fs_file_write(dst_f, buf, got, &written);
        if (err || written != got) {
            e4_log_err(ctx, "ext2fs_file_write(copy)", err);
            rc = rufus_block_is_cancelled(ctx) ? -99 : -8;
            break;
        }
        total += written;
        if (prog_cb) prog_cb(user, total);
    }

    free(buf);
    errcode_t cerr = ext2fs_file_close(dst_f);
    ext2fs_file_close(src_f);
    if (rc == 0 && cerr) { e4_log_err(ctx, "ext2fs_file_close(copy-dst)", cerr); rc = -9; }
    int crc = e4_close(ctx, &fs, rc == 0);
    return rc != 0 ? rc : crc;
}
