#!/usr/bin/env python3
"""
Compile all RufusDroid JNI C sources and link the combined host
librufusdroid_native.so (ntfs-3g + e2fsprogs + native UDF/ISO9660 + winiso_jni)
for JVM unit tests, without altering build_ntfs3g.py or build_e2fsprogs.py
so both GitHub Actions caches stay warm.
"""
import argparse
import os
import shutil
import subprocess

OWN_SOURCES = [
    "rufus_block_io.c",
    "ntfs_jni.c",
    "ext4_jni.c",
    "iso_reader.c",
    "winiso_jni.c",
    "fs_fat.c",
    "fs_ntfs.c",
    "fs_ext4.c",
    "fs_jni.c",
]
MKNTFS_FILES = ["mkntfs.c", "attrdef.c", "boot.c", "sd.c", "utils.c"]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", required=True, help="Output directory for librufusdroid_native.so")
    args = parser.parse_args()

    java_home = os.environ.get("JAVA_HOME")
    if not java_home:
        java_bin = shutil.which("java")
        if java_bin:
            java_home = os.path.dirname(os.path.dirname(os.path.realpath(java_bin)))
    if not java_home or not os.path.isfile(os.path.join(java_home, "include", "jni.h")):
        raise RuntimeError(f"Could not locate JNI headers under JAVA_HOME={java_home}")

    repo = os.getcwd()
    cpp_dir = os.path.join(repo, "app", "src", "main", "cpp")
    ntfs_dir = os.path.join(cpp_dir, "prebuilt")
    e2fs_dir = os.path.join(cpp_dir, "prebuilt_e2fs")
    fatfs_dir = os.path.join(cpp_dir, "prebuilt_fatfs")
    ntfs_host = os.path.join(ntfs_dir, "host-x86_64")
    e2fs_host = os.path.join(e2fs_dir, "host-x86_64")
    patched_dir = os.path.join(ntfs_dir, "patched_ntfsprogs")

    libs = [
        os.path.join(ntfs_host, "libntfs-3g.a"),
        os.path.join(e2fs_host, "libext2fs.a"),
        os.path.join(e2fs_host, "libcom_err.a"),
    ]
    for p in libs:
        assert os.path.isfile(p), f"Missing host static library: {p}"

    includes = [
        f"-I{cpp_dir}",
        f"-I{os.path.join(ntfs_host, 'include')}",
        f"-I{os.path.join(ntfs_dir, 'src', 'ntfs-3g', 'include', 'ntfs-3g')}",
        f"-I{patched_dir}",
        f"-I{os.path.join(e2fs_host, 'include')}",
        f"-I{fatfs_dir}",
        f"-I{os.path.join(java_home, 'include')}",
        f"-I{os.path.join(java_home, 'include', 'linux')}",
    ]
    sources = (
        [os.path.join(cpp_dir, s) for s in OWN_SOURCES]
        + [os.path.join(fatfs_dir, 'ff.c'), os.path.join(fatfs_dir, 'ffunicode.c')]
        + [os.path.join(patched_dir, f) for f in MKNTFS_FILES]
    )

    out_dir = os.path.abspath(args.out)
    os.makedirs(out_dir, exist_ok=True)
    so_path = os.path.join(out_dir, "librufusdroid_native.so")

    cmd = (
        [
            "gcc", "-shared", "-fPIC", "-g", "-O1", "-fno-omit-frame-pointer", "-std=gnu11",
            "-DHAVE_CONFIG_H", "-D_FILE_OFFSET_BITS=64",
            "-Wno-pointer-sign", "-Wno-sign-compare", "-Wno-deprecated-declarations", "-Wno-format-security",
            "-Wno-address-of-packed-member", "-Wno-discarded-qualifiers",
            "-Wno-error=incompatible-pointer-types", "-Wno-error=implicit-function-declaration", "-Wno-error=int-conversion",
            "-Wl,--no-undefined",
        ]
        + includes
        + sources
        + libs
        + ["-lpthread", "-ldl", "-o", so_path]
    )
    print("+", " ".join(cmd), flush=True)
    subprocess.run(cmd, check=True)
    print(f"Built combined host JNI library: {so_path} ({os.path.getsize(so_path)} bytes)", flush=True)


if __name__ == "__main__":
    main()
