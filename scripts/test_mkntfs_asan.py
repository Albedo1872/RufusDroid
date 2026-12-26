#!/usr/bin/env python3
"""
Compile embedded mkntfs + libntfs-3g with ASan & UBSan and invoke rufus_mkntfs_main
multiple times in the same process (matching FormatterTest & VentoyTest) to pinpoint
any heap/stack corruption, UAF, double-free, or stale static state before JVM tests run.
"""
import os
import re
import shutil
import subprocess
import sys
import tempfile

LIBNTFS_FILES = [
    "acls.c", "attrib.c", "attrlist.c", "bitmap.c", "bootsect.c", "cache.c",
    "collate.c", "compat.c", "compress.c", "debug.c", "device.c", "dir.c",
    "ea.c", "efs.c", "index.c", "inode.c", "ioctl.c", "lcnalloc.c",
    "logfile.c", "logging.c", "mft.c", "misc.c", "mst.c", "object_id.c",
    "realpath.c", "reparse.c", "runlist.c", "security.c", "unistr.c",
    "volume.c", "xattrs.c", "unix_io.c",
]

MKNTFS_FILES = ["mkntfs.c", "attrdef.c", "boot.c", "sd.c", "utils.c"]

HARNESS_C = r"""#define _GNU_SOURCE
#include "rufus_mkntfs_hooks.h"
#include "rufus_ntfs_compat.h"

#include <errno.h>
#include <fcntl.h>
#include <getopt.h>
#include <inttypes.h>
#include <linux/fs.h>
#include <linux/hdreg.h>
#include <setjmp.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/sysmacros.h>
#include <unistd.h>

#include "config.h"
#include "types.h"
#include "device.h"
#include "device_io.h"
#include "logging.h"

#define VIRTUAL_DEV_PATH "/dev/rufusdroid-ntfs"

typedef struct {
    int fd;
    int32_t block_size;
    int64_t part_start_lba;
    int64_t part_sector_count;
    int64_t part_size_bytes;
    int64_t pos;
} FakeDev;

static FakeDev g_dev = { .fd = -1 };
static jmp_buf g_exit_jmp;
static volatile int g_exit_active = 0;

void rufus_mkntfs_exit(int code) {
    if (g_exit_active) {
        longjmp(g_exit_jmp, code == 0 ? 1000 : code);
    }
    fprintf(stderr, "Unexpected rufus_mkntfs_exit(%d)\n", code);
    abort();
}

static void fill_stat(struct stat *buf) {
    memset(buf, 0, sizeof(*buf));
    buf->st_mode = S_IFBLK | 0660;
    buf->st_nlink = 1;
    buf->st_rdev = makedev(8, 1);
    buf->st_size = g_dev.part_size_bytes;
    buf->st_blksize = g_dev.block_size;
    buf->st_blocks = g_dev.part_size_bytes / 512;
}

int rufus_mkntfs_stat(const char *path, struct stat *buf) {
    if (path && buf && strcmp(path, VIRTUAL_DEV_PATH) == 0) {
        fill_stat(buf);
        return 0;
    }
    return stat(path, buf);
}

int rufus_check_if_mounted(const char *file, unsigned long *mnt_flags) {
    (void)file;
    if (mnt_flags) *mnt_flags = 0;
    return 0;
}

static int io_open(struct ntfs_device *dev, int flags) {
    if (g_dev.fd < 0) { errno = ENODEV; return -1; }
    if (NDevOpen(dev)) { errno = EBUSY; return -1; }
    dev->d_private = &g_dev;
    g_dev.pos = 0;
    NDevSetOpen(dev);
    NDevSetBlock(dev);
    if ((flags & O_ACCMODE) == O_RDONLY) NDevSetReadOnly(dev);
    else NDevClearReadOnly(dev);
    return 0;
}

static int io_close(struct ntfs_device *dev) {
    if (!NDevOpen(dev)) { errno = EBADF; return -1; }
    dev->d_private = NULL;
    NDevClearOpen(dev);
    return 0;
}

static s64 io_seek(struct ntfs_device *dev, s64 offset, int whence) {
    FakeDev *d = (FakeDev *)dev->d_private;
    if (!d) { errno = EBADF; return -1; }
    int64_t next;
    switch (whence) {
        case SEEK_SET: next = offset; break;
        case SEEK_CUR: next = d->pos + offset; break;
        case SEEK_END: next = d->part_size_bytes + offset; break;
        default: errno = EINVAL; return -1;
    }
    if (next < 0) { errno = EINVAL; return -1; }
    d->pos = next;
    return next;
}

static s64 io_pread(struct ntfs_device *dev, void *buf, s64 count, s64 offset) {
    FakeDev *d = (FakeDev *)dev->d_private;
    if (!d || d->fd < 0) { errno = EBADF; return -1; }
    if (count < 0 || offset < 0) { errno = EINVAL; return -1; }
    if (count == 0 || offset >= d->part_size_bytes) return 0;
    int64_t avail = d->part_size_bytes - offset;
    if (count > avail) count = avail;
    ssize_t n = pread(d->fd, buf, (size_t)count, (off_t)offset);
    return (s64)n;
}

static s64 io_pwrite(struct ntfs_device *dev, const void *buf, s64 count, s64 offset) {
    FakeDev *d = (FakeDev *)dev->d_private;
    if (!d || d->fd < 0) { errno = EBADF; return -1; }
    if (count < 0 || offset < 0) { errno = EINVAL; return -1; }
    if (count == 0) return 0;
    if (offset >= d->part_size_bytes) { errno = ENOSPC; return -1; }
    int64_t avail = d->part_size_bytes - offset;
    if (count > avail) count = avail;
    ssize_t n = pwrite(d->fd, buf, (size_t)count, (off_t)offset);
    return (s64)n;
}

static s64 io_read(struct ntfs_device *dev, void *buf, s64 count) {
    FakeDev *d = (FakeDev *)dev->d_private;
    if (!d) { errno = EBADF; return -1; }
    s64 n = io_pread(dev, buf, count, d->pos);
    if (n > 0) d->pos += n;
    return n;
}

static s64 io_write(struct ntfs_device *dev, const void *buf, s64 count) {
    FakeDev *d = (FakeDev *)dev->d_private;
    if (!d) { errno = EBADF; return -1; }
    s64 n = io_pwrite(dev, buf, count, d->pos);
    if (n > 0) d->pos += n;
    return n;
}

static int io_sync(struct ntfs_device *dev) {
    (void)dev;
    return 0;
}

static int io_stat(struct ntfs_device *dev, struct stat *buf) {
    (void)dev;
    if (!buf) { errno = EINVAL; return -1; }
    fill_stat(buf);
    return 0;
}

static int io_ioctl(struct ntfs_device *dev, RUFUS_NTFS_IOCTL_REQ_T request, void *argp) {
    FakeDev *d = (FakeDev *)dev->d_private;
    if (!d) { errno = EBADF; return -1; }
    switch ((uint32_t)request) {
        case (uint32_t)BLKGETSIZE64:
            *(uint64_t *)argp = (uint64_t)d->part_size_bytes;
            return 0;
        case (uint32_t)BLKGETSIZE:
            *(unsigned long *)argp = (unsigned long)(d->part_size_bytes / 512);
            return 0;
        case (uint32_t)BLKSSZGET:
        case (uint32_t)BLKBSZGET:
            *(int *)argp = d->block_size;
            return 0;
        case (uint32_t)BLKBSZSET:
            return 0;
        case (uint32_t)BLKROGET:
            *(int *)argp = 0;
            return 0;
        case (uint32_t)HDIO_GETGEO: {
            struct hd_geometry *geo = (struct hd_geometry *)argp;
            memset(geo, 0, sizeof(*geo));
            geo->heads = 255;
            geo->sectors = 63;
            uint64_t cyl = (uint64_t)d->part_sector_count / (255ULL * 63ULL);
            geo->cylinders = (unsigned short)(cyl > 65535ULL ? 65535ULL : cyl);
            geo->start = (unsigned long)d->part_start_lba;
            return 0;
        }
        default:
            errno = EOPNOTSUPP;
            return -1;
    }
}

struct ntfs_device_operations rufus_ntfs_io_ops = {
    .open   = io_open,
    .close  = io_close,
    .seek   = io_seek,
    .read   = io_read,
    .write  = io_write,
    .pread  = io_pread,
    .pwrite = io_pwrite,
    .sync   = io_sync,
    .stat   = io_stat,
    .ioctl  = io_ioctl,
};

static int log_cb(const char *fn, const char *file, int line, u32 level, void *data, const char *fmt, va_list ap) {
    (void)fn; (void)file; (void)line; (void)data; (void)level;
    fputs("  [mkntfs] ", stdout);
    int n = vfprintf(stdout, fmt, ap);
    if (n > 0 && fmt[strlen(fmt) - 1] != '\n') fputc('\n', stdout);
    fflush(stdout);
    return n;
}

static int run_case(const char *out_path, int64_t start_lba, int64_t sectors, int cluster, const char *label) {
    printf("=== CASE %s: start=%" PRId64 " sectors=%" PRId64 " cluster=%d label='%s' ===\n",
           out_path, start_lba, sectors, cluster, label);
    fflush(stdout);

    int fd = open(out_path, O_RDWR | O_CREAT | O_TRUNC, 0600);
    if (fd < 0) { perror("open"); return -1; }
    if (ftruncate(fd, (off_t)(sectors * 512LL)) != 0) { perror("ftruncate"); close(fd); return -1; }

    g_dev.fd = fd;
    g_dev.block_size = 512;
    g_dev.part_start_lba = start_lba;
    g_dev.part_sector_count = sectors;
    g_dev.part_size_bytes = sectors * 512LL;
    g_dev.pos = 0;

    char start_arg[32], count_arg[32], cluster_arg[32], label_arg[128];
    snprintf(start_arg, sizeof(start_arg), "%" PRId64, start_lba);
    snprintf(count_arg, sizeof(count_arg), "%" PRId64, sectors);
    snprintf(cluster_arg, sizeof(cluster_arg), "%d", cluster);
    snprintf(label_arg, sizeof(label_arg), "%s", label);

    char *argv[] = {
        "mkntfs", "-F", "-Q", "-I",
        "-s", "512",
        "-p", start_arg,
        "-H", "255",
        "-S", "63",
        "-c", cluster_arg,
        "-L", label_arg,
        VIRTUAL_DEV_PATH,
        count_arg,
        NULL
    };
    int argc = 18;

    ntfs_log_set_handler(log_cb);
    ntfs_log_clear_levels(0xFFFFFFFFU);
    ntfs_log_set_levels(NTFS_LOG_LEVEL_QUIET | NTFS_LOG_LEVEL_INFO | NTFS_LOG_LEVEL_WARNING |
                        NTFS_LOG_LEVEL_ERROR | NTFS_LOG_LEVEL_PERROR | NTFS_LOG_LEVEL_CRITICAL);
    ntfs_log_clear_flags(NTFS_LOG_FLAG_ONLYNAME | NTFS_LOG_FLAG_FILENAME | NTFS_LOG_FLAG_LINE | NTFS_LOG_FLAG_FUNCTION);

    rufus_mkntfs_reset_statics();
    opterr = 0;
    optind = 0;

    g_exit_active = 1;
    int jmp_rc = setjmp(g_exit_jmp);
    volatile int rc = -1;
    if (jmp_rc == 0) {
        rc = rufus_mkntfs_main(argc, argv);
    } else {
        rc = (jmp_rc == 1000) ? 0 : jmp_rc;
    }
    g_exit_active = 0;

    ntfs_log_set_handler(ntfs_log_handler_null);
    close(fd);
    g_dev.fd = -1;

    printf("=== RESULT %s: rc=%d jmp_rc=%d ===\n", out_path, (int)rc, jmp_rc);
    fflush(stdout);
    return (int)rc;
}

int main(int argc, char *argv[]) {
    if (argc < 2) {
        fprintf(stderr, "Usage: %s <out_dir>\n", argv[0]);
        return 2;
    }
    char p1[512], p2[512], p3[512];
    snprintf(p1, sizeof(p1), "%s/mbr-ntfs.part", argv[1]);
    snprintf(p2, sizeof(p2), "%s/gpt-ntfs.part", argv[1]);
    snprintf(p3, sizeof(p3), "%s/ventoy-ntfs.part", argv[1]);

    int r1 = run_case(p1, 2048, 79872, 4096, "RufusNTFS");
    if (r1 != 0) return 10;
    int r2 = run_case(p2, 2048, 79832, 32768, "GPT_NTFS_LABEL");
    if (r2 != 0) return 11;
    int r3 = run_case(p3, 2048, 14336, 4096, "Ventoy");
    if (r3 != 0) return 12;

    printf("ALL 3 ASAN/UBSAN MKNTFS CALLS SUCCEEDED!\n");
    return 0;
}
"""


def dump_non_const_statics(patched_dir):
    print("\n=== Non-const static declarations in patched_ntfsprogs ===", flush=True)
    for fname in MKNTFS_FILES:
        path = os.path.join(patched_dir, fname)
        if not os.path.isfile(path):
            continue
        lines = open(path, "r", encoding="utf-8", errors="replace").read().splitlines()
        hits = []
        for i, line in enumerate(lines, 1):
            s = line.strip()
            if not s.startswith("static ") or s.startswith("static const ") or s.startswith("static inline "):
                continue
            head = s.split("=")[0]
            if "(" in head:
                continue
            hits.append(f"  {fname}:{i}: {line}")
        if hits:
            print(f"[{fname}] ({len(hits)}):", flush=True)
            for h in hits[:100]:
                print(h, flush=True)


def main():
    repo_root = os.getcwd()
    cpp_dir = os.path.join(repo_root, "app", "src", "main", "cpp")
    prebuilt_dir = os.path.join(cpp_dir, "prebuilt")
    src_dir = os.path.join(prebuilt_dir, "src", "ntfs-3g")
    lib_dir = os.path.join(src_dir, "libntfs-3g")
    patched_dir = os.path.join(prebuilt_dir, "patched_ntfsprogs")
    host_inc = os.path.join(prebuilt_dir, "host-x86_64", "include")

    assert os.path.isfile(os.path.join(host_inc, "config.h")), f"Missing {host_inc}/config.h"
    assert os.path.isfile(os.path.join(patched_dir, "mkntfs.c")), f"Missing {patched_dir}/mkntfs.c"

    with tempfile.TemporaryDirectory(prefix="mkntfs-asan-") as tmp:
        harness_path = os.path.join(tmp, "test_mkntfs_asan.c")
        bin_path = os.path.join(tmp, "test_mkntfs_asan")
        out_dir = os.path.join(tmp, "imgs")
        os.makedirs(out_dir)
        open(harness_path, "w", encoding="utf-8").write(HARNESS_C)

        sources = [harness_path]
        sources += [os.path.join(patched_dir, f) for f in MKNTFS_FILES]
        for f in LIBNTFS_FILES:
            p = os.path.join(lib_dir, f)
            if os.path.isfile(p):
                sources.append(p)

        cmd = [
            "gcc", "-g", "-O1", "-fno-omit-frame-pointer", "-std=gnu11",
            "-fsanitize=address,undefined", "-fno-sanitize=alignment",
            "-DHAVE_CONFIG_H", "-D_FILE_OFFSET_BITS=64",
            "-w",
            "-Wno-error=incompatible-pointer-types",
            "-Wno-error=implicit-function-declaration",
            "-Wno-error=int-conversion",
            f"-I{cpp_dir}",
            f"-I{host_inc}",
            f"-I{os.path.join(src_dir, 'include', 'ntfs-3g')}",
            f"-I{patched_dir}",
            f"-I{lib_dir}",
        ] + sources + ["-o", bin_path]

        print(f"Compiling ASan+UBSan mkntfs harness ({len(sources)} C files)...", flush=True)
        subprocess.run(cmd, check=True)

        env = os.environ.copy()
        env["ASAN_OPTIONS"] = "detect_leaks=0:halt_on_error=1:print_stacktrace=1:symbolize=1"
        env["UBSAN_OPTIONS"] = "print_stacktrace=1:halt_on_error=0"
        sym = shutil.which("llvm-symbolizer") or shutil.which("addr2line")
        if sym:
            env["ASAN_SYMBOLIZER_PATH"] = sym

        print(f"Running {bin_path}...", flush=True)
        res = subprocess.run([bin_path, out_dir], env=env)
        if res.returncode != 0:
            print(f"ASan/UBSan smoke test FAILED with exit code {res.returncode}", flush=True)
            dump_non_const_statics(patched_dir)
            sys.exit(res.returncode)

        for name in ("mbr-ntfs.part", "gpt-ntfs.part", "ventoy-ntfs.part"):
            img = os.path.join(out_dir, name)
            print(f"--- ntfsfix -n {name} ---", flush=True)
            subprocess.run(["ntfsfix", "-n", img], check=True)

        print("ASan/UBSan smoke test & ntfsfix PASSED!", flush=True)


if __name__ == "__main__":
    main()
