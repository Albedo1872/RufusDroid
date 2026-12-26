#define _GNU_SOURCE
#include "rufus_block_io.h"
#include "rufus_fs.h"
#include "rufus_mkntfs_hooks.h"

#include <errno.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>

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

static int fs_ntfs_log_handler(const char *fn, const char *file, int line, u32 level,
                               void *data, const char *fmt, va_list ap) {
    (void)fn; (void)file; (void)line; (void)data;
    RufusBlockContext *ctx = rufus_block_get_active();
    if (!ctx || !fmt) return 0;
    char msg[512];
    int n = vsnprintf(msg, sizeof(msg), fmt, ap);
    if (n <= 0) return 0;
    char out[544];
    const char *tag = (level & (NTFS_LOG_LEVEL_ERROR | NTFS_LOG_LEVEL_CRITICAL | NTFS_LOG_LEVEL_PERROR))
        ? "FS(NTFS) ERR: " : "FS(NTFS): ";
    snprintf(out, sizeof(out), "%s%s", tag, msg);
    rufus_block_log(ctx, out);
    return n;
}

static int utf8_to_u16le(const char *src, ntfschar *dst, int max_units) {
    int out = 0;
    const unsigned char *s = (const unsigned char *)src;
    while (*s) {
        uint32_t cp;
        if (s[0] < 0x80) { cp = s[0]; s += 1; }
        else if ((s[0] & 0xE0) == 0xC0 && (s[1] & 0xC0) == 0x80) {
            cp = ((uint32_t)(s[0] & 0x1F) << 6) | (uint32_t)(s[1] & 0x3F); s += 2;
        } else if ((s[0] & 0xF0) == 0xE0 && (s[1] & 0xC0) == 0x80 && (s[2] & 0xC0) == 0x80) {
            cp = ((uint32_t)(s[0] & 0x0F) << 12) | ((uint32_t)(s[1] & 0x3F) << 6) | (uint32_t)(s[2] & 0x3F); s += 3;
        } else if ((s[0] & 0xF8) == 0xF0 && (s[1] & 0xC0) == 0x80 && (s[2] & 0xC0) == 0x80 && (s[3] & 0xC0) == 0x80) {
            cp = ((uint32_t)(s[0] & 0x07) << 18) | ((uint32_t)(s[1] & 0x3F) << 12)
               | ((uint32_t)(s[2] & 0x3F) << 6) | (uint32_t)(s[3] & 0x3F); s += 4;
        } else { cp = '_'; s += 1; }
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

static void u16le_to_utf8(const ntfschar *src, int len, char *dst, size_t cap) {
    size_t pos = 0;
    int i = 0;
    while (i < len) {
        uint16_t u1 = le16_to_cpu(src[i++]);
        uint32_t cp = u1;
        if (u1 >= 0xD800U && u1 <= 0xDBFFU && i < len) {
            uint16_t u2 = le16_to_cpu(src[i]);
            if (u2 >= 0xDC00U && u2 <= 0xDFFFU) {
                i++;
                cp = 0x10000U + (((uint32_t)(u1 - 0xD800U) << 10) | (uint32_t)(u2 - 0xDC00U));
            }
        }
        if (cp < 0x80U) {
            if (pos + 1 < cap) dst[pos++] = (char)cp;
        } else if (cp < 0x800U) {
            if (pos + 2 < cap) {
                dst[pos++] = (char)(0xC0U | (cp >> 6));
                dst[pos++] = (char)(0x80U | (cp & 0x3FU));
            }
        } else if (cp < 0x10000U) {
            if (pos + 3 < cap) {
                dst[pos++] = (char)(0xE0U | (cp >> 12));
                dst[pos++] = (char)(0x80U | ((cp >> 6) & 0x3FU));
                dst[pos++] = (char)(0x80U | (cp & 0x3FU));
            }
        } else {
            if (pos + 4 < cap) {
                dst[pos++] = (char)(0xF0U | (cp >> 18));
                dst[pos++] = (char)(0x80U | ((cp >> 12) & 0x3FU));
                dst[pos++] = (char)(0x80U | ((cp >> 6) & 0x3FU));
                dst[pos++] = (char)(0x80U | (cp & 0x3FU));
            }
        }
    }
    if (cap > 0) dst[pos] = '\0';
}

static ntfs_volume *ntfs_open_vol(RufusBlockContext *ctx, bool read_only) {
    ntfs_log_set_handler(fs_ntfs_log_handler);
    ntfs_log_clear_levels(0xFFFFFFFFU);
    ntfs_log_set_levels(NTFS_LOG_LEVEL_ERROR | NTFS_LOG_LEVEL_PERROR | NTFS_LOG_LEVEL_CRITICAL);

    struct ntfs_device *dev = ntfs_device_alloc(RUFUS_VIRTUAL_DEV_PATH, 0, &rufus_ntfs_io_ops, NULL);
    if (!dev) return NULL;
    ntfs_volume *vol = ntfs_device_mount(dev, read_only ? NTFS_MNT_RDONLY : 0);
    if (!vol) {
        char msg[128];
        snprintf(msg, sizeof(msg), "FS(NTFS) ERR: Gagal mount NTFS (errno=%d).", errno);
        rufus_block_log(ctx, msg);
        ntfs_device_free(dev);
        return NULL;
    }
    return vol;
}

static void ntfs_close_vol(ntfs_volume *vol) {
    if (vol) ntfs_umount(vol, FALSE);
    ntfs_log_set_handler(ntfs_log_handler_null);
}

static ntfs_inode *ntfs_resolve_path(ntfs_volume *vol, const char *rel_path, bool create_dirs) {
    ntfs_inode *cur = ntfs_inode_open(vol, FILE_root);
    if (!cur) return NULL;
    while (rel_path && *rel_path == '/') rel_path++;
    if (!rel_path || *rel_path == '\0') return cur;

    char copy[1536];
    snprintf(copy, sizeof(copy), "%s", rel_path);
    char *saveptr = NULL;
    char *tok = strtok_r(copy, "/", &saveptr);
    ntfschar uname[256];

    while (tok) {
        if (tok[0] != '\0') {
            int ulen = utf8_to_u16le(tok, uname, 255);
            if (ulen <= 0) { ntfs_inode_close(cur); return NULL; }
            u64 mref = ntfs_inode_lookup_by_name(cur, uname, ulen);
            ntfs_inode *next = NULL;
            if (mref != (u64)-1) {
                next = ntfs_inode_open(vol, MREF(mref));
            } else if (create_dirs) {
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

static int split_parent_base(const char *path, char *parent, size_t pcap, const char **base) {
    while (path && *path == '/') path++;
    if (!path || *path == '\0') return -1;
    size_t len = strlen(path);
    while (len > 0 && path[len - 1] == '/') len--;
    if (len == 0) return -1;

    static char copy[1536];
    if (len >= sizeof(copy)) return -1;
    memcpy(copy, path, len);
    copy[len] = '\0';

    char *slash = strrchr(copy, '/');
    if (slash) {
        size_t plen = (size_t)(slash - copy);
        if (plen >= pcap) return -1;
        memcpy(parent, copy, plen);
        parent[plen] = '\0';
        *base = slash + 1;
    } else {
        parent[0] = '\0';
        *base = copy;
    }
    return (*base)[0] != '\0' ? 0 : -1;
}

int rufus_ntfs_statfs(RufusBlockContext *ctx, RufusFsStat *out) {
    memset(out, 0, sizeof(*out));
    ntfs_volume *vol = ntfs_open_vol(ctx, true);
    if (!vol) return -2;

    ntfs_volume_get_free_space(vol);
    out->total_bytes = (uint64_t)vol->nr_clusters * (uint64_t)vol->cluster_size;
    out->free_bytes = (vol->free_clusters > 0) ? (uint64_t)vol->free_clusters * (uint64_t)vol->cluster_size : 0ULL;
    if (vol->vol_name && vol->vol_name[0] != '\0') {
        snprintf(out->label, sizeof(out->label), "%s", vol->vol_name);
    }

    ntfs_close_vol(vol);
    return 0;
}

typedef struct {
    RufusBlockContext *ctx;
    ntfs_volume *vol;
    RufusFsEntryCb cb;
    void *user;
    int rc;
} NtfsListCtx;

static int ntfs_filldir_cb(void *dirent, const ntfschar *name, const int name_len,
                           const int name_type, const s64 pos, const MFT_REF mref,
                           const unsigned dt_type) {
    (void)pos;
    NtfsListCtx *lc = (NtfsListCtx *)dirent;
    if (lc->rc != 0) return -1;
    if (rufus_block_is_cancelled(lc->ctx)) { lc->rc = -99; return -1; }
    if (name_type == FILE_NAME_DOS) return 0;
    if (MREF(mref) < FILE_first_user) return 0;

    char utf8[768];
    u16le_to_utf8(name, name_len, utf8, sizeof(utf8));
    if (utf8[0] == '\0' || strcmp(utf8, ".") == 0 || strcmp(utf8, "..") == 0) return 0;

    bool is_dir = (dt_type == NTFS_DT_DIR);
    uint64_t size = 0;
    if (!is_dir) {
        ntfs_inode *cni = ntfs_inode_open(lc->vol, MREF(mref));
        if (cni) {
            ntfs_attr *na = ntfs_attr_open(cni, AT_DATA, AT_UNNAMED, 0);
            if (na) {
                size = (na->data_size > 0) ? (uint64_t)na->data_size : 0ULL;
                ntfs_attr_close(na);
            }
            ntfs_inode_close(cni);
        }
    }
    lc->rc = lc->cb(lc->user, utf8, is_dir, size);
    return lc->rc == 0 ? 0 : -1;
}

int rufus_ntfs_list(RufusBlockContext *ctx, const char *dir_path, RufusFsEntryCb cb, void *user) {
    ntfs_volume *vol = ntfs_open_vol(ctx, true);
    if (!vol) return -2;

    ntfs_inode *dir_ni = ntfs_resolve_path(vol, dir_path, false);
    if (!dir_ni) { ntfs_close_vol(vol); return -3; }

    NtfsListCtx lc = { .ctx = ctx, .vol = vol, .cb = cb, .user = user, .rc = 0 };
    s64 pos = 0;
    ntfs_readdir(dir_ni, &pos, &lc, ntfs_filldir_cb);
    ntfs_inode_close(dir_ni);
    ntfs_close_vol(vol);
    return lc.rc;
}

int rufus_ntfs_mkdir(RufusBlockContext *ctx, const char *dir_path) {
    ntfs_volume *vol = ntfs_open_vol(ctx, false);
    if (!vol) return -2;

    ntfs_inode *ni = ntfs_resolve_path(vol, dir_path, true);
    int rc = 0;
    if (!ni) {
        rc = -3;
    } else {
        ntfs_inode_close(ni);
    }
    ntfs_close_vol(vol);
    return rc;
}

typedef struct {
    char **names;
    bool *is_dirs;
    size_t count;
    size_t cap;
    int rc;
} NameList;

static int ntfs_collect_cb(void *dirent, const ntfschar *name, const int name_len,
                           const int name_type, const s64 pos, const MFT_REF mref,
                           const unsigned dt_type) {
    (void)pos; (void)mref;
    NameList *nl = (NameList *)dirent;
    if (name_type == FILE_NAME_DOS) return 0;
    char utf8[768];
    u16le_to_utf8(name, name_len, utf8, sizeof(utf8));
    if (utf8[0] == '\0' || strcmp(utf8, ".") == 0 || strcmp(utf8, "..") == 0) return 0;
    if (nl->count == nl->cap) {
        size_t ncap = nl->cap == 0 ? 16 : nl->cap * 2;
        char **nn = (char **)realloc(nl->names, ncap * sizeof(char *));
        bool *nd = (bool *)realloc(nl->is_dirs, ncap * sizeof(bool));
        if (!nn || !nd) { free(nn); free(nd); nl->rc = -1; return -1; }
        nl->names = nn;
        nl->is_dirs = nd;
        nl->cap = ncap;
    }
    nl->names[nl->count] = strdup(utf8);
    nl->is_dirs[nl->count] = (dt_type == NTFS_DT_DIR);
    if (!nl->names[nl->count]) { nl->rc = -1; return -1; }
    nl->count++;
    return 0;
}

static int ntfs_delete_rec(RufusBlockContext *ctx, ntfs_volume *vol, const char *rel_path, int depth) {
    if (depth > RUFUS_FS_MAX_DEPTH) return -1;
    if (rufus_block_is_cancelled(ctx)) return -99;

    char parent_path[1536];
    const char *base_ptr = NULL;
    if (split_parent_base(rel_path, parent_path, sizeof(parent_path), &base_ptr) != 0) return -1;
    char base_name[512];
    snprintf(base_name, sizeof(base_name), "%s", base_ptr);

    ntfs_inode *parent_ni = ntfs_resolve_path(vol, parent_path, false);
    if (!parent_ni) return -3;

    ntfschar uname[256];
    int ulen = utf8_to_u16le(base_name, uname, 255);
    if (ulen <= 0) { ntfs_inode_close(parent_ni); return -1; }

    u64 mref = ntfs_inode_lookup_by_name(parent_ni, uname, ulen);
    if (mref == (u64)-1) { ntfs_inode_close(parent_ni); return 0; }
    if (MREF(mref) < FILE_first_user) { ntfs_inode_close(parent_ni); return -4; }

    ntfs_inode *ni = ntfs_inode_open(vol, MREF(mref));
    if (!ni) { ntfs_inode_close(parent_ni); return -5; }

    bool is_dir = (ni->mrec->flags & MFT_RECORD_IS_DIRECTORY) != 0;
    if (is_dir) {
        NameList nl = {0};
        s64 pos = 0;
        ntfs_readdir(ni, &pos, &nl, ntfs_collect_cb);
        ntfs_inode_close(ni);
        ntfs_inode_close(parent_ni);

        int rc = nl.rc;
        for (size_t i = 0; i < nl.count && rc == 0; i++) {
            char sub[1536];
            int n = snprintf(sub, sizeof(sub), "%s/%s", rel_path, nl.names[i]);
            if (n <= 0 || (size_t)n >= sizeof(sub)) { rc = -1; break; }
            rc = ntfs_delete_rec(ctx, vol, sub, depth + 1);
        }
        for (size_t i = 0; i < nl.count; i++) free(nl.names[i]);
        free(nl.names);
        free(nl.is_dirs);
        if (rc != 0) return rc;

        /* Re-open parent and now-empty directory for ntfs_delete */
        parent_ni = ntfs_resolve_path(vol, parent_path, false);
        if (!parent_ni) return -3;
        mref = ntfs_inode_lookup_by_name(parent_ni, uname, ulen);
        if (mref == (u64)-1) { ntfs_inode_close(parent_ni); return 0; }
        ni = ntfs_inode_open(vol, MREF(mref));
        if (!ni) { ntfs_inode_close(parent_ni); return -5; }
    }

    /* Note: libntfs-3g's ntfs_delete() always closes both ni and parent_ni. */
    int drc = ntfs_delete(vol, NULL, ni, parent_ni, uname, (u8)ulen);
    return (drc == 0) ? 0 : -6;
}

int rufus_ntfs_delete(RufusBlockContext *ctx, const char *target_path) {
    ntfs_volume *vol = ntfs_open_vol(ctx, false);
    if (!vol) return -2;
    int rc = ntfs_delete_rec(ctx, vol, target_path, 0);
    ntfs_close_vol(vol);
    return rc;
}

int rufus_ntfs_import(RufusBlockContext *ctx, const char *dest_path,
                      RufusFsReadCb read_cb, RufusFsProgressCb prog_cb, void *user) {
    char parent_path[1536];
    const char *base_ptr = NULL;
    if (split_parent_base(dest_path, parent_path, sizeof(parent_path), &base_ptr) != 0) return -1;
    char base_name[512];
    snprintf(base_name, sizeof(base_name), "%s", base_ptr);

    ntfs_volume *vol = ntfs_open_vol(ctx, false);
    if (!vol) return -2;

    ntfs_inode *parent = ntfs_resolve_path(vol, parent_path, true);
    if (!parent) { ntfs_close_vol(vol); return -3; }

    ntfschar uname[256];
    int ulen = utf8_to_u16le(base_name, uname, 255);
    if (ulen <= 0) { ntfs_inode_close(parent); ntfs_close_vol(vol); return -1; }

    u64 mref = ntfs_inode_lookup_by_name(parent, uname, ulen);
    ntfs_inode *fni = NULL;
    if (mref != (u64)-1) {
        fni = ntfs_inode_open(vol, MREF(mref));
    } else {
        fni = ntfs_create(parent, 0, uname, (u8)ulen, S_IFREG);
    }
    ntfs_inode_close(parent);
    if (!fni) { ntfs_close_vol(vol); return -4; }

    ntfs_attr *na = ntfs_attr_open(fni, AT_DATA, AT_UNNAMED, 0);
    if (!na) { ntfs_inode_close(fni); ntfs_close_vol(vol); return -5; }
    if (na->data_size > 0 && ntfs_attr_truncate(na, 0) != 0) {
        ntfs_attr_close(na); ntfs_inode_close(fni); ntfs_close_vol(vol); return -6;
    }

    uint8_t *buf = (uint8_t *)malloc(RUFUS_FS_STREAM_CHUNK);
    if (!buf) { ntfs_attr_close(na); ntfs_inode_close(fni); ntfs_close_vol(vol); return -1; }

    int rc = 0;
    s64 pos = 0;
    for (;;) {
        if (rufus_block_is_cancelled(ctx)) { rc = -99; break; }
        int64_t got = read_cb(user, buf, RUFUS_FS_STREAM_CHUNK);
        if (got < 0) { rc = -7; break; }
        if (got == 0) break;
        s64 off = 0;
        while (off < got) {
            s64 put = ntfs_attr_pwrite(na, pos, got - off, buf + off);
            if (put <= 0) { rc = rufus_block_is_cancelled(ctx) ? -99 : -8; break; }
            pos += put;
            off += put;
        }
        if (rc != 0) break;
        if (prog_cb) prog_cb(user, (uint64_t)pos);
    }

    free(buf);
    ntfs_attr_close(na);
    ntfs_inode_close(fni);
    ntfs_close_vol(vol);
    return rc;
}

int rufus_ntfs_export(RufusBlockContext *ctx, const char *src_path,
                      RufusFsWriteCb write_cb, RufusFsProgressCb prog_cb, void *user) {
    ntfs_volume *vol = ntfs_open_vol(ctx, true);
    if (!vol) return -2;

    ntfs_inode *fni = ntfs_resolve_path(vol, src_path, false);
    if (!fni) { ntfs_close_vol(vol); return -3; }

    ntfs_attr *na = ntfs_attr_open(fni, AT_DATA, AT_UNNAMED, 0);
    if (!na) { ntfs_inode_close(fni); ntfs_close_vol(vol); return -4; }

    uint8_t *buf = (uint8_t *)malloc(RUFUS_FS_STREAM_CHUNK);
    if (!buf) { ntfs_attr_close(na); ntfs_inode_close(fni); ntfs_close_vol(vol); return -1; }

    int rc = 0;
    s64 pos = 0;
    s64 total_size = na->data_size;
    while (pos < total_size) {
        if (rufus_block_is_cancelled(ctx)) { rc = -99; break; }
        s64 want = total_size - pos;
        if (want > (s64)RUFUS_FS_STREAM_CHUNK) want = (s64)RUFUS_FS_STREAM_CHUNK;
        s64 got = ntfs_attr_pread(na, pos, want, buf);
        if (got <= 0) { rc = rufus_block_is_cancelled(ctx) ? -99 : -5; break; }
        if (write_cb(user, buf, (size_t)got) != 0) { rc = -6; break; }
        pos += got;
        if (prog_cb) prog_cb(user, (uint64_t)pos);
    }

    free(buf);
    ntfs_attr_close(na);
    ntfs_inode_close(fni);
    ntfs_close_vol(vol);
    return rc;
}

static int ntfs_norm_and_split(const char *path, char *clean, size_t ccap,
                               char *parent, size_t pcap, char *base, size_t bcap) {
    while (path && *path == '/') path++;
    if (!path || *path == '\0') return -1;
    size_t len = strlen(path);
    while (len > 0 && path[len - 1] == '/') len--;
    if (len == 0 || len >= ccap) return -1;
    memcpy(clean, path, len);
    clean[len] = '\0';

    char *slash = strrchr(clean, '/');
    if (slash) {
        size_t plen = (size_t)(slash - clean);
        if (plen >= pcap) return -1;
        memcpy(parent, clean, plen);
        parent[plen] = '\0';
        snprintf(base, bcap, "%s", slash + 1);
    } else {
        parent[0] = '\0';
        snprintf(base, bcap, "%s", clean);
    }
    if (base[0] == '\0' || strcmp(base, ".") == 0 || strcmp(base, "..") == 0) return -1;
    return 0;
}

int rufus_ntfs_rename(RufusBlockContext *ctx, const char *old_path, const char *new_path) {
    char old_clean[1536], new_clean[1536];
    char old_parent_path[1536], new_parent_path[1536];
    char old_base[512], new_base[512];

    if (ntfs_norm_and_split(old_path, old_clean, sizeof(old_clean),
                            old_parent_path, sizeof(old_parent_path),
                            old_base, sizeof(old_base)) != 0 ||
        ntfs_norm_and_split(new_path, new_clean, sizeof(new_clean),
                            new_parent_path, sizeof(new_parent_path),
                            new_base, sizeof(new_base)) != 0) {
        return -1;
    }

    if (strcmp(old_clean, new_clean) == 0) return 0;
    size_t olen = strlen(old_clean);
    size_t nlen = strlen(new_clean);
    if (nlen > olen && strncmp(new_clean, old_clean, olen) == 0 && new_clean[olen] == '/') {
        return -5; /* cannot move directory into itself */
    }

    ntfschar old_uname[256], new_uname[256];
    int old_ulen = utf8_to_u16le(old_base, old_uname, 255);
    int new_ulen = utf8_to_u16le(new_base, new_uname, 255);
    if (old_ulen <= 0 || new_ulen <= 0) return -1;

    ntfs_volume *vol = ntfs_open_vol(ctx, false);
    if (!vol) return -2;

    /*
     * Follow upstream ntfs-3g's two-phase rename lifecycle:
     *   Phase 1: look up source inode, close old_parent, open new_parent + ni,
     *            call ntfs_link(), then close both ni and new_parent so both the
     *            MFT record and destination $I30 index are flushed cleanly with
     *            no aliasing between open parent inodes.
     *   Phase 2: re-open old_parent + ni, then call ntfs_delete() to remove the
     *            old entry.
     */
    ntfs_inode *old_parent = ntfs_resolve_path(vol, old_parent_path, false);
    if (!old_parent) { ntfs_close_vol(vol); return -3; }

    u64 old_mref = ntfs_inode_lookup_by_name(old_parent, old_uname, old_ulen);
    ntfs_inode_close(old_parent);
    if (old_mref == (u64)-1) { ntfs_close_vol(vol); return -3; }
    if (MREF(old_mref) < FILE_first_user) { ntfs_close_vol(vol); return -5; }

    ntfs_inode *new_parent = ntfs_resolve_path(vol, new_parent_path, false);
    if (!new_parent) { ntfs_close_vol(vol); return -3; }

    u64 existing_mref = ntfs_inode_lookup_by_name(new_parent, new_uname, new_ulen);
    if (existing_mref != (u64)-1) {
        ntfs_inode_close(new_parent);
        ntfs_close_vol(vol);
        return -4; /* destination already exists */
    }

    ntfs_inode *ni = ntfs_inode_open(vol, MREF(old_mref));
    if (!ni) {
        ntfs_inode_close(new_parent);
        ntfs_close_vol(vol);
        return -5;
    }

    if (ntfs_link(ni, new_parent, new_uname, (u8)new_ulen) != 0) {
        int err = errno;
        char msg[384];
        snprintf(msg, sizeof(msg), "FS(NTFS) ERR: ntfs_link '%.80s' -> '%.80s' gagal (errno=%d: %.80s).",
                 old_clean, new_clean, err, strerror(err));
        rufus_block_log(ctx, msg);
        ntfs_inode_close(ni);
        ntfs_inode_close(new_parent);
        ntfs_close_vol(vol);
        return -6;
    }
    int c1 = ntfs_inode_close(ni);
    int c2 = ntfs_inode_close(new_parent);
    if (c1 != 0 || c2 != 0) {
        int err = errno;
        char msg[256];
        snprintf(msg, sizeof(msg), "FS(NTFS) ERR: flush setelah ntfs_link gagal (c1=%d c2=%d errno=%d).",
                 c1, c2, err);
        rufus_block_log(ctx, msg);
        ntfs_close_vol(vol);
        return -6;
    }

    /* Phase 2: remove old link */
    old_parent = ntfs_resolve_path(vol, old_parent_path, false);
    if (!old_parent) {
        rufus_block_log(ctx, "FS(NTFS) ERR: gagal membuka ulang folder asal setelah ntfs_link.");
        ntfs_close_vol(vol);
        return -7;
    }
    old_mref = ntfs_inode_lookup_by_name(old_parent, old_uname, old_ulen);
    if (old_mref == (u64)-1) {
        rufus_block_log(ctx, "FS(NTFS) ERR: entri lama tidak ditemukan setelah ntfs_link.");
        ntfs_inode_close(old_parent);
        ntfs_close_vol(vol);
        return -7;
    }
    ni = ntfs_inode_open(vol, MREF(old_mref));
    if (!ni) {
        ntfs_inode_close(old_parent);
        ntfs_close_vol(vol);
        return -7;
    }

    /* ntfs_delete always closes both ni and old_parent (whether it succeeds or fails). */
    int drc = ntfs_delete(vol, NULL, ni, old_parent, old_uname, (u8)old_ulen);
    if (drc != 0) {
        int err = errno;
        char msg[384];
        snprintf(msg, sizeof(msg), "FS(NTFS) ERR: ntfs_delete '%.80s' gagal saat rename (errno=%d: %.80s).",
                 old_clean, err, strerror(err));
        rufus_block_log(ctx, msg);
        /* Best-effort rollback of the new link */
        if (!ctx->io_failed) {
            ntfs_inode *rb_parent = ntfs_resolve_path(vol, new_parent_path, false);
            if (rb_parent) {
                u64 rb_mref = ntfs_inode_lookup_by_name(rb_parent, new_uname, new_ulen);
                ntfs_inode *rb_ni = (rb_mref != (u64)-1) ? ntfs_inode_open(vol, MREF(rb_mref)) : NULL;
                if (rb_ni) {
                    (void)ntfs_delete(vol, NULL, rb_ni, rb_parent, new_uname, (u8)new_ulen);
                } else {
                    ntfs_inode_close(rb_parent);
                }
            }
        }
        ntfs_close_vol(vol);
        return -7;
    }

    ntfs_close_vol(vol);
    return 0;
}

int rufus_ntfs_copy(RufusBlockContext *ctx, const char *src_path, const char *dst_path,
                    RufusFsProgressCb prog_cb, void *user) {
    char src_clean[1536], dst_clean[1536];
    char src_parent_path[1536], dst_parent_path[1536];
    char src_base[512], dst_base[512];

    if (ntfs_norm_and_split(src_path, src_clean, sizeof(src_clean),
                            src_parent_path, sizeof(src_parent_path),
                            src_base, sizeof(src_base)) != 0 ||
        ntfs_norm_and_split(dst_path, dst_clean, sizeof(dst_clean),
                            dst_parent_path, sizeof(dst_parent_path),
                            dst_base, sizeof(dst_base)) != 0) {
        return -1;
    }
    if (strcmp(src_clean, dst_clean) == 0) return -4;

    ntfschar src_uname[256], dst_uname[256];
    int src_ulen = utf8_to_u16le(src_base, src_uname, 255);
    int dst_ulen = utf8_to_u16le(dst_base, dst_uname, 255);
    if (src_ulen <= 0 || dst_ulen <= 0) return -1;

    ntfs_volume *vol = ntfs_open_vol(ctx, false);
    if (!vol) return -2;

    ntfs_inode *src_parent = ntfs_resolve_path(vol, src_parent_path, false);
    if (!src_parent) { ntfs_close_vol(vol); return -3; }

    u64 src_mref = ntfs_inode_lookup_by_name(src_parent, src_uname, src_ulen);
    ntfs_inode_close(src_parent);
    if (src_mref == (u64)-1) { ntfs_close_vol(vol); return -3; }
    if (MREF(src_mref) < FILE_first_user) { ntfs_close_vol(vol); return -5; }

    ntfs_inode *src_ni = ntfs_inode_open(vol, MREF(src_mref));
    if (!src_ni) { ntfs_close_vol(vol); return -3; }
    if (src_ni->mrec && (src_ni->mrec->flags & MFT_RECORD_IS_DIRECTORY)) {
        ntfs_inode_close(src_ni);
        ntfs_close_vol(vol);
        return -5; /* source is a directory */
    }

    ntfs_inode *dst_parent = ntfs_resolve_path(vol, dst_parent_path, false);
    if (!dst_parent) {
        ntfs_inode_close(src_ni);
        ntfs_close_vol(vol);
        return -3;
    }

    u64 existing = ntfs_inode_lookup_by_name(dst_parent, dst_uname, dst_ulen);
    if (existing != (u64)-1) {
        ntfs_inode_close(dst_parent);
        ntfs_inode_close(src_ni);
        ntfs_close_vol(vol);
        return -4; /* destination already exists */
    }

    ntfs_attr *src_na = ntfs_attr_open(src_ni, AT_DATA, AT_UNNAMED, 0);
    if (!src_na) {
        ntfs_inode_close(dst_parent);
        ntfs_inode_close(src_ni);
        ntfs_close_vol(vol);
        return -5;
    }

    ntfs_inode *dst_ni = ntfs_create(dst_parent, 0, dst_uname, (u8)dst_ulen, S_IFREG);
    ntfs_inode_close(dst_parent);
    if (!dst_ni) {
        ntfs_attr_close(src_na);
        ntfs_inode_close(src_ni);
        ntfs_close_vol(vol);
        return -6;
    }

    ntfs_attr *dst_na = ntfs_attr_open(dst_ni, AT_DATA, AT_UNNAMED, 0);
    if (!dst_na) {
        ntfs_inode_close(dst_ni);
        ntfs_attr_close(src_na);
        ntfs_inode_close(src_ni);
        if (!ctx->io_failed) {
            (void)ntfs_delete_rec(ctx, vol, dst_clean, 0);
        }
        ntfs_close_vol(vol);
        return -6;
    }

    uint8_t *buf = (uint8_t *)malloc(RUFUS_FS_STREAM_CHUNK);
    if (!buf) {
        ntfs_attr_close(dst_na);
        ntfs_inode_close(dst_ni);
        ntfs_attr_close(src_na);
        ntfs_inode_close(src_ni);
        if (!ctx->io_failed) {
            (void)ntfs_delete_rec(ctx, vol, dst_clean, 0);
        }
        ntfs_close_vol(vol);
        return -1;
    }

    int rc = 0;
    s64 pos = 0;
    s64 total_size = src_na->data_size;
    while (pos < total_size) {
        if (rufus_block_is_cancelled(ctx)) { rc = -99; break; }
        s64 want = total_size - pos;
        if (want > (s64)RUFUS_FS_STREAM_CHUNK) want = (s64)RUFUS_FS_STREAM_CHUNK;
        s64 got = ntfs_attr_pread(src_na, pos, want, buf);
        if (got <= 0) { rc = rufus_block_is_cancelled(ctx) ? -99 : -7; break; }
        s64 off = 0;
        while (off < got) {
            s64 put = ntfs_attr_pwrite(dst_na, pos + off, got - off, buf + off);
            if (put <= 0) { rc = rufus_block_is_cancelled(ctx) ? -99 : -8; break; }
            off += put;
        }
        if (rc != 0) break;
        pos += got;
        if (prog_cb) prog_cb(user, (uint64_t)pos);
    }

    free(buf);
    ntfs_attr_close(dst_na);
    ntfs_inode_close(dst_ni);
    ntfs_attr_close(src_na);
    ntfs_inode_close(src_ni);

    if (rc != 0 && !ctx->io_failed) {
        bool was_cancelled = ctx->cancelled;
        ctx->cancelled = false;
        (void)ntfs_delete_rec(ctx, vol, dst_clean, 0);
        ctx->cancelled = was_cancelled;
    }
    ntfs_close_vol(vol);
    return rc;
}
