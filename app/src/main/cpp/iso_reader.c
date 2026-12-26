#define _GNU_SOURCE
#include "iso_reader.h"

#include <inttypes.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define ISO_SECTOR_SIZE 2048ULL
#define ISO_CACHE_SIZE  (64U * 1024U)
#define ISO_STREAM_BUF  (256U * 1024U)
#define ISO_MAX_DIR_BYTES (32ULL * 1024ULL * 1024ULL)
#define ISO_MAX_DEPTH   64
#define ISO_MAX_AED_CHAIN 128

static inline uint16_t rd_le16(const uint8_t *p) {
    return (uint16_t)p[0] | ((uint16_t)p[1] << 8);
}

static inline uint32_t rd_le32(const uint8_t *p) {
    return (uint32_t)p[0]
         | ((uint32_t)p[1] << 8)
         | ((uint32_t)p[2] << 16)
         | ((uint32_t)p[3] << 24);
}

static inline uint64_t rd_le64(const uint8_t *p) {
    return (uint64_t)rd_le32(p) | ((uint64_t)rd_le32(p + 4) << 32);
}

typedef struct {
    uint64_t image_size;
    const IsoExtractSink *sink;
    uint8_t *cache;
    uint64_t cache_off;
    size_t cache_len;
    uint8_t *stream_buf;
    uint8_t *zero_buf;

    bool scan_only;
    uint64_t total_files;
    uint64_t total_bytes;
} IsoReader;

static void iso_log(IsoReader *r, const char *msg) {
    if (r->sink && r->sink->log && msg) {
        r->sink->log(r->sink->user, msg);
    }
}

static bool iso_cancelled(IsoReader *r) {
    return r->sink && r->sink->is_cancelled && r->sink->is_cancelled(r->sink->user);
}

static int iso_read_exact(IsoReader *r, uint64_t offset, uint8_t *dst, size_t len) {
    if (len == 0) return 0;
    if (offset > r->image_size || len > r->image_size - offset) return -1;
    if (iso_cancelled(r)) return -99;

    /* Large reads bypass the small metadata cache */
    if (len >= ISO_CACHE_SIZE / 2U) {
        size_t done = 0;
        while (done < len) {
            if (iso_cancelled(r)) return -99;
            int64_t got = r->sink->read_at(r->sink->user, offset + done, dst + done, len - done);
            if (got <= 0) return -1;
            done += (size_t)got;
        }
        return 0;
    }

    /* Check metadata cache hit */
    if (r->cache_len > 0 && offset >= r->cache_off &&
        offset - r->cache_off + len <= r->cache_len) {
        memcpy(dst, r->cache + (offset - r->cache_off), len);
        return 0;
    }

    /* Refill metadata cache aligned to 2 KiB */
    uint64_t aligned = offset & ~(ISO_SECTOR_SIZE - 1ULL);
    size_t want = ISO_CACHE_SIZE;
    if (want > r->image_size - aligned) {
        want = (size_t)(r->image_size - aligned);
    }
    size_t filled = 0;
    while (filled < want) {
        if (iso_cancelled(r)) return -99;
        int64_t got = r->sink->read_at(r->sink->user, aligned + filled, r->cache + filled, want - filled);
        if (got <= 0) break;
        filled += (size_t)got;
    }
    r->cache_off = aligned;
    r->cache_len = filled;
    if (offset < r->cache_off || offset - r->cache_off + len > r->cache_len) {
        return -1;
    }
    memcpy(dst, r->cache + (offset - r->cache_off), len);
    return 0;
}

static size_t append_utf8_cp(char *dst, size_t cap, size_t pos, uint32_t cp) {
    if (cp == 0 || cp > 0x10FFFFU) return pos;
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
    return pos;
}

static void decode_utf16be(const uint8_t *src, size_t src_len, char *dst, size_t cap) {
    size_t pos = 0;
    size_t i = 0;
    while (i + 1 < src_len) {
        uint16_t u1 = (uint16_t)(((uint16_t)src[i] << 8) | src[i + 1]);
        i += 2;
        if (u1 == 0) break;
        if (u1 >= 0xD800U && u1 <= 0xDBFFU && i + 1 < src_len) {
            uint16_t u2 = (uint16_t)(((uint16_t)src[i] << 8) | src[i + 1]);
            if (u2 >= 0xDC00U && u2 <= 0xDFFFU) {
                i += 2;
                uint32_t cp = 0x10000U + (((uint32_t)(u1 - 0xD800U) << 10) | (uint32_t)(u2 - 0xDC00U));
                pos = append_utf8_cp(dst, cap, pos, cp);
                continue;
            }
        }
        pos = append_utf8_cp(dst, cap, pos, u1);
    }
    if (cap > 0) dst[pos] = '\0';
}

static void decode_osta_cs0(const uint8_t *src, size_t src_len, char *dst, size_t cap) {
    if (cap == 0) return;
    dst[0] = '\0';
    if (src_len < 2) return;
    uint8_t comp_id = src[0];
    if (comp_id == 8) {
        size_t pos = 0;
        for (size_t i = 1; i < src_len; i++) {
            pos = append_utf8_cp(dst, cap, pos, src[i]);
        }
        dst[pos] = '\0';
    } else if (comp_id == 16) {
        decode_utf16be(src + 1, src_len - 1, dst, cap);
    }
}

static bool is_valid_entry_name(const char *name) {
    if (!name || name[0] == '\0') return false;
    if (strcmp(name, ".") == 0 || strcmp(name, "..") == 0) return false;
    if (strchr(name, '/') != NULL || strchr(name, '\\') != NULL) return false;
    return true;
}

static int join_path(const char *base, const char *name, char *out, size_t cap) {
    int n;
    if (!base || base[0] == '\0') {
        n = snprintf(out, cap, "%s", name);
    } else {
        n = snprintf(out, cap, "%s/%s", base, name);
    }
    return (n > 0 && (size_t)n < cap) ? 0 : -1;
}

static int stream_disk_range(IsoReader *r, void *file_ctx, uint64_t offset, uint64_t len) {
    uint64_t rem = len;
    uint64_t cur = offset;
    while (rem > 0) {
        if (iso_cancelled(r)) return -99;
        size_t chunk = rem > ISO_STREAM_BUF ? ISO_STREAM_BUF : (size_t)rem;
        int rc = iso_read_exact(r, cur, r->stream_buf, chunk);
        if (rc != 0) return rc;
        rc = r->sink->on_file_write(r->sink->user, file_ctx, r->stream_buf, chunk);
        if (rc != 0) return rc;
        cur += chunk;
        rem -= chunk;
    }
    return 0;
}

static int stream_zero_range(IsoReader *r, void *file_ctx, uint64_t len) {
    uint64_t rem = len;
    while (rem > 0) {
        if (iso_cancelled(r)) return -99;
        size_t chunk = rem > ISO_STREAM_BUF ? ISO_STREAM_BUF : (size_t)rem;
        int rc = r->sink->on_file_write(r->sink->user, file_ctx, r->zero_buf, chunk);
        if (rc != 0) return rc;
        rem -= chunk;
    }
    return 0;
}

/* ==========================================================================
 * UDF 1.02 (ECMA-167) Reader
 * ========================================================================== */

#define UDF_MAX_PARTS 4

typedef struct {
    uint32_t block_size;
    int part_count;
    uint16_t part_num[UDF_MAX_PARTS];
    uint32_t part_start[UDF_MAX_PARTS];
    uint32_t part_len[UDF_MAX_PARTS];
    uint32_t fsd_lb;
    uint16_t fsd_part;
    uint32_t root_lb;
    uint16_t root_part;
    char label[64];
} UdfVol;

static int udf_part_index(const UdfVol *u, uint16_t pnum) {
    for (int i = 0; i < u->part_count; i++) {
        if (u->part_num[i] == pnum) return i;
    }
    return (u->part_count > 0) ? 0 : -1;
}

static int udf_read_block(IsoReader *r, const UdfVol *u, uint16_t pnum, uint32_t lb, uint8_t *dst) {
    int pi = udf_part_index(u, pnum);
    if (pi < 0 || lb >= u->part_len[pi]) return -1;
    uint64_t abs_off = ((uint64_t)u->part_start[pi] + (uint64_t)lb) * (uint64_t)u->block_size;
    return iso_read_exact(r, abs_off, dst, u->block_size);
}

static bool udf_check_tag(const uint8_t *buf, size_t len, uint16_t expected_id) {
    if (len < 16) return false;
    uint16_t id = rd_le16(buf);
    if (id != expected_id) return false;
    uint8_t sum = 0;
    for (int i = 0; i < 16; i++) {
        if (i != 4) sum = (uint8_t)(sum + buf[i]);
    }
    return sum == buf[4];
}

static bool udf_probe(IsoReader *r, UdfVol *u) {
    memset(u, 0, sizeof(*u));
    u->block_size = 2048;

    uint64_t total_sec = r->image_size / ISO_SECTOR_SIZE;
    if (total_sec < 260) return false;

    uint64_t avdp_candidates[3] = {
        256,
        total_sec - 257,
        total_sec - 1
    };

    uint8_t sec[2048];
    bool found_avdp = false;
    for (int i = 0; i < 3; i++) {
        if (iso_read_exact(r, avdp_candidates[i] * ISO_SECTOR_SIZE, sec, 2048) == 0 &&
            udf_check_tag(sec, 2048, 2)) {
            found_avdp = true;
            break;
        }
    }
    if (!found_avdp) return false;

    uint32_t vds_len = rd_le32(sec + 16);
    uint32_t vds_loc = rd_le32(sec + 20);
    if (vds_len < 2048 || vds_len > 1024U * 1024U) return false;
    uint32_t vds_secs = vds_len / 2048U;

    bool have_lvd = false;
    for (uint32_t i = 0; i < vds_secs; i++) {
        if (iso_read_exact(r, ((uint64_t)vds_loc + i) * ISO_SECTOR_SIZE, sec, 2048) != 0) break;
        uint16_t tag = rd_le16(sec);
        if (tag == 8 && udf_check_tag(sec, 2048, 8)) break;
        if (tag == 1 && udf_check_tag(sec, 2048, 1)) {
            /* VolumeIdentifier dstring (32 bytes at offset 24) */
            uint8_t dlen = sec[24 + 31];
            if (dlen > 0 && dlen <= 31) {
                decode_osta_cs0(sec + 24, dlen, u->label, sizeof(u->label));
            }
        } else if (tag == 5 && udf_check_tag(sec, 2048, 5)) {
            if (u->part_count < UDF_MAX_PARTS) {
                u->part_num[u->part_count] = rd_le16(sec + 22);
                u->part_start[u->part_count] = rd_le32(sec + 188);
                u->part_len[u->part_count] = rd_le32(sec + 192);
                u->part_count++;
            }
        } else if (tag == 6 && udf_check_tag(sec, 2048, 6)) {
            uint32_t bs = rd_le32(sec + 212);
            if (bs == 2048 || bs == 512 || bs == 4096) {
                u->block_size = bs;
            }
            u->fsd_lb = rd_le32(sec + 252);
            u->fsd_part = rd_le16(sec + 256);
            have_lvd = true;
        }
    }

    if (!have_lvd || u->part_count == 0) return false;

    uint8_t *blk = (uint8_t *)malloc(u->block_size);
    if (!blk) return false;
    bool ok = false;
    if (udf_read_block(r, u, u->fsd_part, u->fsd_lb, blk) == 0 &&
        udf_check_tag(blk, u->block_size, 256)) {
        u->root_lb = rd_le32(blk + 404);
        u->root_part = rd_le16(blk + 408);
        ok = true;
    }
    free(blk);
    return ok;
}

typedef int (*UdfExtentCb)(IsoReader *r, void *cb_ctx, const uint8_t *inline_data,
                           uint64_t disk_offset, uint64_t len, bool is_zero);

static int udf_walk_fe_data(
    IsoReader *r,
    const UdfVol *u,
    const uint8_t *fe,
    uint16_t fe_part,
    uint64_t info_len,
    uint8_t ad_type,
    uint32_t ad_off,
    uint32_t ad_len,
    UdfExtentCb cb,
    void *cb_ctx
) {
    if (ad_off > u->block_size || ad_len > u->block_size - ad_off) return -1;
    if (ad_type == 3) {
        uint64_t take = info_len < ad_len ? info_len : ad_len;
        if (take > 0) {
            return cb(r, cb_ctx, fe + ad_off, 0, take, false);
        }
        return 0;
    }
    if (ad_type != 0 && ad_type != 1) return -1;

    size_t entry_sz = (ad_type == 0) ? 8U : 16U;
    uint8_t *aed_buf = NULL;
    const uint8_t *cur_ad = fe + ad_off;
    uint32_t cur_len = ad_len;
    uint16_t cur_part = fe_part;
    uint64_t rem_file = info_len;
    int chain = 0;
    int rc = 0;

    while (rem_file > 0 && chain < ISO_MAX_AED_CHAIN) {
        bool jumped = false;
        uint32_t pos = 0;
        while (pos + entry_sz <= cur_len && rem_file > 0) {
            uint32_t raw_len = rd_le32(cur_ad + pos);
            uint32_t ext_type = (raw_len >> 30) & 3U;
            uint32_t ext_len = raw_len & 0x3FFFFFFFU;
            uint32_t ext_lb = rd_le32(cur_ad + pos + 4);
            uint16_t ext_part = (ad_type == 1) ? rd_le16(cur_ad + pos + 8) : cur_part;
            pos += (uint32_t)entry_sz;

            if (ext_type == 3) {
                /* Continuation: Allocation Extent Descriptor (tag 258) */
                if (!aed_buf) {
                    aed_buf = (uint8_t *)malloc(u->block_size);
                    if (!aed_buf) { rc = -1; goto done; }
                }
                if (ext_len == 0 || udf_read_block(r, u, ext_part, ext_lb, aed_buf) != 0 ||
                    !udf_check_tag(aed_buf, u->block_size, 258)) {
                    rc = -1;
                    goto done;
                }
                uint32_t next_len = rd_le32(aed_buf + 20);
                if (next_len > u->block_size - 24U) {
                    rc = -1;
                    goto done;
                }
                cur_ad = aed_buf + 24;
                cur_len = next_len;
                cur_part = ext_part;
                chain++;
                jumped = true;
                break;
            }

            if (ext_len == 0) continue;
            uint64_t take = (uint64_t)ext_len < rem_file ? (uint64_t)ext_len : rem_file;
            if (ext_type == 0) {
                int pi = udf_part_index(u, ext_part);
                if (pi < 0 || ext_lb >= u->part_len[pi]) { rc = -1; goto done; }
                uint64_t disk_off = ((uint64_t)u->part_start[pi] + (uint64_t)ext_lb) * (uint64_t)u->block_size;
                rc = cb(r, cb_ctx, NULL, disk_off, take, false);
            } else {
                rc = cb(r, cb_ctx, NULL, 0, take, true);
            }
            if (rc != 0) goto done;
            rem_file -= take;
        }
        if (!jumped) break;
    }

    if (rem_file > 0) {
        rc = cb(r, cb_ctx, NULL, 0, rem_file, true);
    }

done:
    free(aed_buf);
    return rc;
}

typedef struct {
    uint8_t *buf;
    size_t cap;
    size_t pos;
} MemSink;

static int mem_sink_cb(IsoReader *r, void *cb_ctx, const uint8_t *inline_data,
                       uint64_t disk_offset, uint64_t len, bool is_zero) {
    MemSink *m = (MemSink *)cb_ctx;
    if (len > m->cap - m->pos) return -1;
    if (inline_data) {
        memcpy(m->buf + m->pos, inline_data, (size_t)len);
    } else if (is_zero) {
        memset(m->buf + m->pos, 0, (size_t)len);
    } else {
        int rc = iso_read_exact(r, disk_offset, m->buf + m->pos, (size_t)len);
        if (rc != 0) return rc;
    }
    m->pos += (size_t)len;
    return 0;
}

static int file_sink_cb(IsoReader *r, void *cb_ctx, const uint8_t *inline_data,
                        uint64_t disk_offset, uint64_t len, bool is_zero) {
    if (inline_data) {
        return r->sink->on_file_write(r->sink->user, cb_ctx, inline_data, (size_t)len);
    }
    if (is_zero) {
        return stream_zero_range(r, cb_ctx, len);
    }
    return stream_disk_range(r, cb_ctx, disk_offset, len);
}

static int udf_parse_fe(const uint8_t *fe, uint32_t bs, uint8_t *file_type,
                        uint8_t *ad_type, uint64_t *info_len,
                        uint32_t *ad_off, uint32_t *ad_len) {
    uint16_t tag = rd_le16(fe);
    if (tag == 261 && udf_check_tag(fe, bs, 261)) {
        if (bs < 176) return -1;
        *file_type = fe[27];
        *ad_type = (uint8_t)(rd_le16(fe + 34) & 7U);
        *info_len = rd_le64(fe + 56);
        uint32_t l_ea = rd_le32(fe + 168);
        *ad_len = rd_le32(fe + 172);
        if (l_ea > bs - 176U) return -1;
        *ad_off = 176U + l_ea;
        return 0;
    }
    if (tag == 266 && udf_check_tag(fe, bs, 266)) {
        if (bs < 216) return -1;
        *file_type = fe[27];
        *ad_type = (uint8_t)(rd_le16(fe + 34) & 7U);
        *info_len = rd_le64(fe + 56);
        uint32_t l_ea = rd_le32(fe + 208);
        *ad_len = rd_le32(fe + 212);
        if (l_ea > bs - 216U) return -1;
        *ad_off = 216U + l_ea;
        return 0;
    }
    return -1;
}

static int udf_walk_dir(IsoReader *r, const UdfVol *u, uint16_t dir_part,
                        uint32_t dir_lb, const char *base_path, int depth) {
    if (depth > ISO_MAX_DEPTH) return -1;
    if (iso_cancelled(r)) return -99;

    uint8_t *fe = (uint8_t *)malloc(u->block_size);
    if (!fe) return -1;
    int rc = udf_read_block(r, u, dir_part, dir_lb, fe);
    if (rc != 0) { free(fe); return rc; }

    uint8_t ftype = 0, ad_type = 0;
    uint64_t info_len = 0;
    uint32_t ad_off = 0, ad_len = 0;
    if (udf_parse_fe(fe, u->block_size, &ftype, &ad_type, &info_len, &ad_off, &ad_len) != 0 ||
        ftype != 4) {
        free(fe);
        return -1;
    }
    if (info_len == 0) { free(fe); return 0; }
    if (info_len > ISO_MAX_DIR_BYTES) { free(fe); return -1; }

    uint8_t *dir_data = (uint8_t *)malloc((size_t)info_len);
    if (!dir_data) { free(fe); return -1; }
    MemSink ms = { .buf = dir_data, .cap = (size_t)info_len, .pos = 0 };
    rc = udf_walk_fe_data(r, u, fe, dir_part, info_len, ad_type, ad_off, ad_len, mem_sink_cb, &ms);
    free(fe);
    if (rc != 0) { free(dir_data); return rc; }

    size_t pos = 0;
    char name[512];
    char child_path[2048];

    while (pos + 38 <= ms.pos) {
        if (iso_cancelled(r)) { rc = -99; break; }
        const uint8_t *fid = dir_data + pos;
        if (!udf_check_tag(fid, ms.pos - pos, 257)) break;

        uint8_t fc = fid[18];
        uint8_t l_fi = fid[19];
        uint32_t icb_lb = rd_le32(fid + 24);
        uint16_t icb_part = rd_le16(fid + 28);
        uint16_t l_iu = rd_le16(fid + 36);
        size_t fid_raw = 38U + (size_t)l_iu + (size_t)l_fi;
        size_t fid_pad = (fid_raw + 3U) & ~3U;
        if (pos + fid_pad > ms.pos) break;
        pos += fid_pad;

        if ((fc & 0x04U) || (fc & 0x08U) || l_fi == 0) continue;
        decode_osta_cs0(fid + 38U + l_iu, l_fi, name, sizeof(name));
        if (!is_valid_entry_name(name)) continue;
        if (join_path(base_path, name, child_path, sizeof(child_path)) != 0) {
            rc = -1;
            break;
        }

        if (fc & 0x02U) {
            if (!r->scan_only) {
                rc = r->sink->on_dir(r->sink->user, child_path);
                if (rc != 0) break;
            }
            rc = udf_walk_dir(r, u, icb_part, icb_lb, child_path, depth + 1);
            if (rc != 0) break;
        } else {
            uint8_t *ffe = (uint8_t *)malloc(u->block_size);
            if (!ffe) { rc = -1; break; }
            rc = udf_read_block(r, u, icb_part, icb_lb, ffe);
            if (rc != 0) { free(ffe); break; }

            uint8_t c_ft = 0, c_adt = 0;
            uint64_t c_len = 0;
            uint32_t c_ado = 0, c_adl = 0;
            if (udf_parse_fe(ffe, u->block_size, &c_ft, &c_adt, &c_len, &c_ado, &c_adl) == 0 &&
                c_ft == 5) {
                if (r->scan_only) {
                    r->total_files++;
                    r->total_bytes += c_len;
                } else {
                    void *fctx = NULL;
                    rc = r->sink->on_file_begin(r->sink->user, child_path, c_len, &fctx);
                    if (rc == 0) {
                        rc = udf_walk_fe_data(r, u, ffe, icb_part, c_len, c_adt, c_ado, c_adl, file_sink_cb, fctx);
                        int erc = r->sink->on_file_end(r->sink->user, fctx, rc == 0);
                        if (rc == 0) rc = erc;
                    }
                }
            }
            free(ffe);
            if (rc != 0) break;
        }
    }

    free(dir_data);
    return rc;
}

/* ==========================================================================
 * ISO9660 / Joliet Fallback Reader
 * ========================================================================== */

typedef struct {
    bool is_joliet;
    uint32_t root_lba;
    uint32_t root_len;
    char label[64];
} Iso9660Vol;

static bool iso9660_probe(IsoReader *r, Iso9660Vol *v) {
    memset(v, 0, sizeof(*v));
    uint8_t sec[2048];
    bool found_pvd = false;
    bool found_joliet = false;

    for (uint32_t lba = 16; lba < 48; lba++) {
        if (iso_read_exact(r, (uint64_t)lba * ISO_SECTOR_SIZE, sec, 2048) != 0) break;
        if (memcmp(sec + 1, "CD001", 5) != 0) break;
        uint8_t type = sec[0];
        if (type == 255) break;
        if (type == 1 && !found_joliet) {
            v->is_joliet = false;
            v->root_lba = rd_le32(sec + 156 + 2);
            v->root_len = rd_le32(sec + 156 + 10);
            memcpy(v->label, sec + 40, 32);
            v->label[32] = '\0';
            found_pvd = true;
        } else if (type == 2 && sec[88] == 0x25 && sec[89] == 0x2F &&
                   (sec[90] == 0x40 || sec[90] == 0x43 || sec[90] == 0x45)) {
            v->is_joliet = true;
            v->root_lba = rd_le32(sec + 156 + 2);
            v->root_len = rd_le32(sec + 156 + 10);
            decode_utf16be(sec + 40, 32, v->label, sizeof(v->label));
            found_joliet = true;
            break;
        }
    }
    size_t ll = strlen(v->label);
    while (ll > 0 && v->label[ll - 1] == ' ') v->label[--ll] = '\0';
    return found_joliet || found_pvd;
}

static void decode_iso9660_name(const Iso9660Vol *v, const uint8_t *id, uint8_t id_len,
                                bool is_dir, char *dst, size_t cap) {
    if (v->is_joliet) {
        decode_utf16be(id, id_len, dst, cap);
    } else {
        size_t pos = 0;
        for (uint8_t i = 0; i < id_len; i++) {
            pos = append_utf8_cp(dst, cap, pos, id[i]);
        }
        if (cap > 0) dst[pos] = '\0';
    }
    /* Strip ISO9660 version suffix ";1" */
    char *semi = strrchr(dst, ';');
    if (semi) *semi = '\0';
    if (!is_dir && !v->is_joliet) {
        size_t n = strlen(dst);
        if (n > 0 && dst[n - 1] == '.') dst[n - 1] = '\0';
    }
}

typedef struct {
    uint32_t lba;
    uint32_t len;
} IsoExt;

static int iso9660_walk_dir(IsoReader *r, const Iso9660Vol *v, uint32_t dir_lba,
                            uint32_t dir_len, const char *base_path, int depth) {
    if (depth > ISO_MAX_DEPTH) return -1;
    if (dir_len == 0) return 0;
    if (dir_len > ISO_MAX_DIR_BYTES) return -1;

    uint8_t *buf = (uint8_t *)malloc(dir_len);
    if (!buf) return -1;
    int rc = iso_read_exact(r, (uint64_t)dir_lba * ISO_SECTOR_SIZE, buf, dir_len);
    if (rc != 0) { free(buf); return rc; }

    size_t pos = 0;
    char name[512];
    char child_path[2048];
    IsoExt *exts = NULL;
    size_t ext_cap = 0;

    while (pos < dir_len) {
        if (iso_cancelled(r)) { rc = -99; break; }
        uint8_t rec_len = buf[pos];
        if (rec_len == 0) {
            pos = (pos + ISO_SECTOR_SIZE) & ~(ISO_SECTOR_SIZE - 1U);
            continue;
        }
        if (rec_len < 33 || pos + rec_len > dir_len) break;
        const uint8_t *rec = buf + pos;
        uint32_t ext_lba = rd_le32(rec + 2);
        uint32_t data_len = rd_le32(rec + 10);
        uint8_t flags = rec[25];
        uint8_t id_len = rec[32];
        pos += rec_len;
        if (33U + id_len > rec_len || id_len == 0) continue;
        if (id_len == 1 && (rec[33] == 0x00 || rec[33] == 0x01)) continue;

        bool is_dir = (flags & 0x02U) != 0;
        decode_iso9660_name(v, rec + 33, id_len, is_dir, name, sizeof(name));
        if (!is_valid_entry_name(name)) continue;
        if (join_path(base_path, name, child_path, sizeof(child_path)) != 0) {
            rc = -1;
            break;
        }

        if (is_dir) {
            if (!r->scan_only) {
                rc = r->sink->on_dir(r->sink->user, child_path);
                if (rc != 0) break;
            }
            rc = iso9660_walk_dir(r, v, ext_lba, data_len, child_path, depth + 1);
            if (rc != 0) break;
        } else {
            size_t ext_cnt = 0;
            uint64_t total_len = 0;
            uint32_t cur_lba = ext_lba;
            uint32_t cur_len = data_len;
            bool multi = (flags & 0x80U) != 0;

            for (;;) {
                if (ext_cnt == ext_cap) {
                    size_t ncap = ext_cap == 0 ? 8 : ext_cap * 2;
                    IsoExt *ne = (IsoExt *)realloc(exts, ncap * sizeof(IsoExt));
                    if (!ne) { rc = -1; break; }
                    exts = ne;
                    ext_cap = ncap;
                }
                exts[ext_cnt].lba = cur_lba;
                exts[ext_cnt].len = cur_len;
                ext_cnt++;
                total_len += cur_len;
                if (!multi) break;

                /* Read next record for multi-extent file */
                while (pos < dir_len && buf[pos] == 0) {
                    pos = (pos + ISO_SECTOR_SIZE) & ~(ISO_SECTOR_SIZE - 1U);
                }
                if (pos >= dir_len || buf[pos] < 33 || pos + buf[pos] > dir_len) break;
                const uint8_t *nr = buf + pos;
                cur_lba = rd_le32(nr + 2);
                cur_len = rd_le32(nr + 10);
                multi = (nr[25] & 0x80U) != 0;
                pos += nr[0];
            }
            if (rc != 0) break;

            if (r->scan_only) {
                r->total_files++;
                r->total_bytes += total_len;
            } else {
                void *fctx = NULL;
                rc = r->sink->on_file_begin(r->sink->user, child_path, total_len, &fctx);
                if (rc == 0) {
                    for (size_t e = 0; e < ext_cnt; e++) {
                        rc = stream_disk_range(r, fctx, (uint64_t)exts[e].lba * ISO_SECTOR_SIZE, exts[e].len);
                        if (rc != 0) break;
                    }
                    int erc = r->sink->on_file_end(r->sink->user, fctx, rc == 0);
                    if (rc == 0) rc = erc;
                }
            }
            if (rc != 0) break;
        }
    }

    free(exts);
    free(buf);
    return rc;
}

/* ==========================================================================
 * Public entry point
 * ========================================================================== */

int rufus_iso_extract_all(uint64_t image_size, const IsoExtractSink *sink) {
    if (!sink || !sink->read_at || !sink->on_dir ||
        !sink->on_file_begin || !sink->on_file_write || !sink->on_file_end) {
        return -1;
    }

    IsoReader r;
    memset(&r, 0, sizeof(r));
    r.image_size = image_size;
    r.sink = sink;
    r.cache = (uint8_t *)malloc(ISO_CACHE_SIZE);
    r.stream_buf = (uint8_t *)malloc(ISO_STREAM_BUF);
    r.zero_buf = (uint8_t *)calloc(1, ISO_STREAM_BUF);
    if (!r.cache || !r.stream_buf || !r.zero_buf) {
        free(r.cache);
        free(r.stream_buf);
        free(r.zero_buf);
        return -2;
    }

    int rc = 0;
    UdfVol udf;
    Iso9660Vol iso;

    if (udf_probe(&r, &udf)) {
        char msg[192];
        snprintf(msg, sizeof(msg), "WINISO: Terdeteksi filesystem UDF (label='%s', blok=%uB).",
                 udf.label[0] ? udf.label : "(tanpa label)", udf.block_size);
        iso_log(&r, msg);

        r.scan_only = true;
        rc = udf_walk_dir(&r, &udf, udf.root_part, udf.root_lb, "", 0);
        if (rc == 0) {
            if (sink->on_scan_done) {
                sink->on_scan_done(sink->user, r.total_files, r.total_bytes, "UDF");
            }
            r.scan_only = false;
            rc = udf_walk_dir(&r, &udf, udf.root_part, udf.root_lb, "", 0);
        }
    } else if (iso9660_probe(&r, &iso)) {
        const char *kind = iso.is_joliet ? "ISO9660/Joliet" : "ISO9660";
        char msg[192];
        snprintf(msg, sizeof(msg), "WINISO: Terdeteksi filesystem %s (label='%s').",
                 kind, iso.label[0] ? iso.label : "(tanpa label)");
        iso_log(&r, msg);

        r.scan_only = true;
        rc = iso9660_walk_dir(&r, &iso, iso.root_lba, iso.root_len, "", 0);
        if (rc == 0) {
            if (sink->on_scan_done) {
                sink->on_scan_done(sink->user, r.total_files, r.total_bytes, kind);
            }
            r.scan_only = false;
            rc = iso9660_walk_dir(&r, &iso, iso.root_lba, iso.root_len, "", 0);
        }
    } else {
        iso_log(&r, "WINISO ERR: File tidak dikenali sebagai image UDF atau ISO9660/Joliet.");
        rc = -3;
    }

    free(r.cache);
    free(r.stream_buf);
    free(r.zero_buf);
    return rc;
}
