#!/usr/bin/env python3
"""
Download e2fsprogs 1.47.1, build libext2fs.a + libcom_err.a for Android NDK
and/or Linux host (x86_64), and link the combined host librufusdroid_native.so
(ntfs-3g + e2fsprogs) for JVM unit tests.
"""
import argparse
import glob
import os
import shutil
import subprocess
import tarfile
import urllib.request

E2FS_VERSION = "1.47.1"
TARBALL_URLS = [
    f"https://mirrors.edge.kernel.org/pub/linux/kernel/people/tytso/e2fsprogs/v{E2FS_VERSION}/e2fsprogs-{E2FS_VERSION}.tar.gz",
    f"https://github.com/tytso/e2fsprogs/releases/download/v{E2FS_VERSION}/e2fsprogs-{E2FS_VERSION}.tar.gz",
    f"https://github.com/tytso/e2fsprogs/archive/refs/tags/v{E2FS_VERSION}.tar.gz",
]

CONFIGURE_COMMON_FLAGS = [
    "--disable-elf-shlibs",
    "--disable-bsd-shlibs",
    "--disable-profile",
    "--disable-gcov",
    "--disable-nls",
    "--disable-defrag",
    "--disable-fuse2fs",
    "--disable-e2initrd-helper",
    "--disable-fsck",
    "--disable-uuidd",
    "--disable-rpath",
    "--disable-backtrace",
    "--disable-debugfs",
    "--disable-imager",
    "--disable-resizer",
    "--disable-mmp",
    "--disable-tdb",
    "--disable-bmap-stats",
    "--disable-testio-debug",
    "--disable-jbd-debug",
    "--disable-blkid-debug",
    "--disable-lto",
]

MKNTFS_FILES = ["mkntfs.c", "attrdef.c", "boot.c", "sd.c", "utils.c"]


def run(cmd, cwd=None, env=None, check=True):
    print("+", " ".join(cmd), flush=True)
    return subprocess.run(cmd, cwd=cwd, env=env, check=check)


def run_configure(cmd, cwd, env):
    res = run(cmd, cwd=cwd, env=env, check=False)
    if res.returncode != 0:
        cfg_log = os.path.join(cwd, "config.log")
        if os.path.isfile(cfg_log):
            print(f"--- tail of {cfg_log} ---", flush=True)
            lines = open(cfg_log, "r", encoding="utf-8", errors="replace").read().splitlines()
            print("\n".join(lines[-80:]), flush=True)
            print(f"--- end {cfg_log} ---", flush=True)
        raise subprocess.CalledProcessError(res.returncode, cmd)


def find_ndk():
    for var in ("ANDROID_NDK_HOME", "ANDROID_NDK_ROOT", "ANDROID_NDK_LATEST_HOME"):
        val = os.environ.get(var)
        if val and os.path.isdir(val):
            return val
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if sdk:
        candidates = sorted(glob.glob(os.path.join(sdk, "ndk", "*")))
        if candidates:
            return candidates[-1]
    raise RuntimeError("Android NDK not found. Set ANDROID_NDK_HOME or install NDK via sdkmanager.")


def ensure_source(cache_dir, dst_src_dir):
    if os.path.isfile(os.path.join(dst_src_dir, "configure")) and os.path.isdir(
        os.path.join(dst_src_dir, "lib", "ext2fs")
    ):
        print(f"Reusing cached e2fsprogs source at {dst_src_dir}", flush=True)
        return

    os.makedirs(cache_dir, exist_ok=True)
    tar_path = os.path.join(cache_dir, f"e2fsprogs-{E2FS_VERSION}.tar.gz")
    if not os.path.isfile(tar_path):
        last_err = None
        for url in TARBALL_URLS:
            try:
                print(f"Downloading {url}...", flush=True)
                req = urllib.request.Request(url, headers={"User-Agent": "RufusDroid-CI"})
                with urllib.request.urlopen(req, timeout=60) as r, open(tar_path, "wb") as f:
                    shutil.copyfileobj(r, f)
                last_err = None
                break
            except Exception as e:
                print(f"Download failed from {url}: {e}", flush=True)
                last_err = e
                if os.path.exists(tar_path):
                    os.remove(tar_path)
        if last_err:
            raise last_err

    extract_tmp = os.path.join(cache_dir, "extract_tmp")
    if os.path.exists(extract_tmp):
        shutil.rmtree(extract_tmp)
    os.makedirs(extract_tmp, exist_ok=True)
    with tarfile.open(tar_path, "r:gz") as tf:
        tf.extractall(extract_tmp)

    subdirs = [d for d in os.listdir(extract_tmp) if os.path.isdir(os.path.join(extract_tmp, d))]
    if len(subdirs) != 1:
        raise RuntimeError(f"Unexpected archive layout: {subdirs}")
    extracted = os.path.join(extract_tmp, subdirs[0])

    cfg_script = os.path.join(extracted, "configure")
    assert os.path.isfile(cfg_script), f"Missing configure in {extracted}"
    os.chmod(cfg_script, 0o755)

    if os.path.exists(dst_src_dir):
        shutil.rmtree(dst_src_dir)
    os.makedirs(os.path.dirname(dst_src_dir), exist_ok=True)
    shutil.move(extracted, dst_src_dir)
    shutil.rmtree(extract_tmp, ignore_errors=True)
    print(f"Prepared e2fsprogs source at {dst_src_dir}", flush=True)


def install_headers(src_dir, bdir, out_inc_dir):
    for sub in ("ext2fs", "et"):
        dst = os.path.join(out_inc_dir, sub)
        os.makedirs(dst, exist_ok=True)
        for root in (os.path.join(src_dir, "lib", sub), os.path.join(bdir, "lib", sub)):
            if not os.path.isdir(root):
                continue
            for entry in os.listdir(root):
                if entry.endswith(".h"):
                    shutil.copy2(os.path.join(root, entry), os.path.join(dst, entry))


def build_target_libs(src_dir, bdir, out_dir, env, extra_cfg_flags):
    out_ext2 = os.path.join(out_dir, "libext2fs.a")
    out_et = os.path.join(out_dir, "libcom_err.a")
    out_hdr = os.path.join(out_dir, "include", "ext2fs", "ext2_err.h")
    if os.path.isfile(out_ext2) and os.path.isfile(out_et) and os.path.isfile(out_hdr):
        print(f"Reusing cached e2fsprogs libs in {out_dir}", flush=True)
        return

    if os.path.exists(bdir):
        shutil.rmtree(bdir)
    os.makedirs(bdir, exist_ok=True)

    run_configure(
        [os.path.join(src_dir, "configure")] + extra_cfg_flags + CONFIGURE_COMMON_FLAGS,
        cwd=bdir,
        env=env,
    )
    jobs = str(os.cpu_count() or 2)
    run(["make", "-C", "util", "subst"], cwd=bdir, env=env)
    run(["make", "subs"], cwd=bdir, env=env)
    run(["make", "-C", "lib/et", "compile_et"], cwd=bdir, env=env)
    run(["make", "-C", "lib/et", f"-j{jobs}", "libcom_err.a"], cwd=bdir, env=env)
    run(["make", "-C", "lib/ext2fs", "ext2_err.h", "ext2_types.h", "crc32c_table.h"], cwd=bdir, env=env)
    run(["make", "-C", "lib/ext2fs", f"-j{jobs}", "libext2fs.a"], cwd=bdir, env=env)

    built_ext2 = os.path.join(bdir, "lib", "ext2fs", "libext2fs.a")
    built_et = os.path.join(bdir, "lib", "et", "libcom_err.a")
    assert os.path.isfile(built_ext2), f"Missing {built_ext2}"
    assert os.path.isfile(built_et), f"Missing {built_et}"

    os.makedirs(out_dir, exist_ok=True)
    shutil.copy2(built_ext2, out_ext2)
    shutil.copy2(built_et, out_et)
    install_headers(src_dir, bdir, os.path.join(out_dir, "include"))
    print(
        f"Built e2fsprogs in {out_dir}: libext2fs.a={os.path.getsize(out_ext2)}B, "
        f"libcom_err.a={os.path.getsize(out_et)}B",
        flush=True,
    )


def build_android_abi(src_dir, build_root, out_abi_dir, abi, api_level=26):
    abi_map = {
        "arm64-v8a": ("aarch64-linux-android", f"aarch64-linux-android{api_level}-clang"),
        "armeabi-v7a": ("arm-linux-androideabi", f"armv7a-linux-androideabi{api_level}-clang"),
        "x86_64": ("x86_64-linux-android", f"x86_64-linux-android{api_level}-clang"),
    }
    if abi not in abi_map:
        raise ValueError(f"Unsupported ABI: {abi}")
    host_triple, clang_name = abi_map[abi]

    ndk = find_ndk()
    toolchain_bin = os.path.join(ndk, "toolchains", "llvm", "prebuilt", "linux-x86_64", "bin")
    cc = os.path.join(toolchain_bin, clang_name)
    ar = os.path.join(toolchain_bin, "llvm-ar")
    ranlib = os.path.join(toolchain_bin, "llvm-ranlib")
    strip = os.path.join(toolchain_bin, "llvm-strip")
    assert os.path.isfile(cc), f"Missing NDK compiler: {cc}"

    env = os.environ.copy()
    env.update({
        "CC": cc,
        "AR": ar,
        "RANLIB": ranlib,
        "STRIP": strip,
        "PKG_CONFIG": "false",
        "BUILD_CC": "gcc",
        "BUILD_CFLAGS": "-O2",
        "BUILD_LDFLAGS": "",
        "CFLAGS": "-fPIC -O2 -D_FILE_OFFSET_BITS=64 -Wno-error=incompatible-function-pointer-types -Wno-error=implicit-function-declaration -Wno-error=int-conversion",
        "ac_cv_func_malloc_0_nonnull": "yes",
        "ac_cv_func_realloc_0_nonnull": "yes",
    })
    build_target_libs(
        src_dir,
        os.path.join(build_root, f"build-android-{abi}"),
        out_abi_dir,
        env,
        [f"--host={host_triple}"],
    )


def link_combined_host_so(cpp_dir, ntfs_prebuilt_dir, e2fs_host_dir, host_out_dir):
    java_home = os.environ.get("JAVA_HOME")
    if not java_home:
        java_bin = shutil.which("java")
        if java_bin:
            java_home = os.path.dirname(os.path.dirname(os.path.realpath(java_bin)))
    if not java_home or not os.path.isfile(os.path.join(java_home, "include", "jni.h")):
        raise RuntimeError(f"Could not locate JNI headers under JAVA_HOME={java_home}")

    ntfs_host_dir = os.path.join(ntfs_prebuilt_dir, "host-x86_64")
    ntfs_src_dir = os.path.join(ntfs_prebuilt_dir, "src", "ntfs-3g")
    patched_dir = os.path.join(ntfs_prebuilt_dir, "patched_ntfsprogs")
    ntfs_lib = os.path.join(ntfs_host_dir, "libntfs-3g.a")
    ext2_lib = os.path.join(e2fs_host_dir, "libext2fs.a")
    et_lib = os.path.join(e2fs_host_dir, "libcom_err.a")

    for p in (ntfs_lib, ext2_lib, et_lib):
        assert os.path.isfile(p), f"Missing host static lib: {p}"

    os.makedirs(host_out_dir, exist_ok=True)
    so_path = os.path.join(host_out_dir, "librufusdroid_native.so")
    includes = [
        f"-I{cpp_dir}",
        f"-I{os.path.join(ntfs_host_dir, 'include')}",
        f"-I{os.path.join(ntfs_src_dir, 'include', 'ntfs-3g')}",
        f"-I{patched_dir}",
        f"-I{os.path.join(e2fs_host_dir, 'include')}",
        f"-I{os.path.join(java_home, 'include')}",
        f"-I{os.path.join(java_home, 'include', 'linux')}",
    ]
    sources = [
        os.path.join(cpp_dir, "rufus_block_io.c"),
        os.path.join(cpp_dir, "ntfs_jni.c"),
        os.path.join(cpp_dir, "ext4_jni.c"),
    ] + [os.path.join(patched_dir, f) for f in MKNTFS_FILES]

    cmd = (
        ["gcc", "-shared", "-fPIC", "-g", "-O1", "-fno-omit-frame-pointer", "-std=gnu11",
         "-DHAVE_CONFIG_H", "-D_FILE_OFFSET_BITS=64",
         "-Wno-pointer-sign", "-Wno-sign-compare", "-Wno-deprecated-declarations", "-Wno-format-security",
         "-Wno-address-of-packed-member", "-Wno-discarded-qualifiers",
         "-Wno-error=incompatible-pointer-types", "-Wno-error=implicit-function-declaration", "-Wno-error=int-conversion",
         "-Wl,--no-undefined"]
        + includes
        + sources
        + [ntfs_lib, ext2_lib, et_lib, "-lpthread", "-ldl", "-o", so_path]
    )
    run(cmd)
    print(f"Built combined host JNI library: {so_path} ({os.path.getsize(so_path)} bytes)", flush=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--android-abi", action="append", default=[], help="Android ABI(s) to build, e.g. arm64-v8a")
    parser.add_argument("--host-out", default="", help="Output directory for combined host librufusdroid_native.so")
    parser.add_argument("--api-level", type=int, default=26)
    args = parser.parse_args()

    repo_root = os.getcwd()
    cpp_dir = os.path.join(repo_root, "app", "src", "main", "cpp")
    ntfs_prebuilt_dir = os.path.join(cpp_dir, "prebuilt")
    e2fs_prebuilt_dir = os.path.join(cpp_dir, "prebuilt_e2fs")
    src_dir = os.path.join(e2fs_prebuilt_dir, "src", "e2fsprogs")
    cache_dir = os.environ.get("E2FS_CACHE_DIR", os.path.expanduser("~/.cache/rufusdroid-e2fs"))
    build_root = os.environ.get("E2FS_BUILD_DIR", "/tmp/e2fs-build")

    ensure_source(cache_dir, src_dir)

    for abi in args.android_abi:
        build_android_abi(src_dir, build_root, os.path.join(e2fs_prebuilt_dir, abi), abi, api_level=args.api_level)

    if args.host_out:
        host_dir = os.path.join(e2fs_prebuilt_dir, "host-x86_64")
        env = os.environ.copy()
        env.update({
            "CFLAGS": "-fPIC -O2 -std=gnu11 -D_FILE_OFFSET_BITS=64 -Wno-error=incompatible-pointer-types -Wno-error=implicit-function-declaration -Wno-error=int-conversion",
        })
        build_target_libs(src_dir, os.path.join(build_root, "build-host"), host_dir, env, [])
        link_combined_host_so(cpp_dir, ntfs_prebuilt_dir, host_dir, os.path.abspath(args.host_out))


if __name__ == "__main__":
    main()
