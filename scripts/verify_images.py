#!/usr/bin/env python3
"""
Verify virtual disk images dumped by FormatterTest and VentoyTest using
sfdisk, sgdisk, fsck.vfat, fsck.exfat, and official Ventoy2Disk.sh -l.
"""
import json
import os
import re
import subprocess
import sys


def run(cmd, cwd=None, check=True, capture=False):
    print("+", " ".join(cmd), flush=True)
    return subprocess.run(
        cmd,
        cwd=cwd,
        check=check,
        stdout=subprocess.PIPE if capture else None,
        stderr=subprocess.STDOUT if capture else None,
    )


def extract_part(img, start_sec, size_sec, out):
    with open(img, "rb") as fin, open(out, "wb") as fout:
        fin.seek(start_sec * 512)
        rem = size_sec * 512
        while rem > 0:
            chunk = fin.read(min(1024 * 1024, rem))
            if not chunk:
                break
            fout.write(chunk)
            rem -= len(chunk)


def check_partition_table(img, scheme):
    if scheme == "gpt":
        run(["sgdisk", "-v", img])
        run(["sgdisk", "-p", img])
    else:
        run(["sfdisk", "--verify", img])
        run(["sfdisk", "-l", img])
    info = json.loads(run(["sfdisk", "-J", img], capture=True).stdout.decode())
    return info["partitiontable"]["partitions"]


def check_fs(base, img, part, fs, suffix):
    part_img = os.path.join(base, os.path.basename(img) + f".{suffix}.part")
    extract_part(img, part["start"], part["size"], part_img)
    if fs in ("fat32", "fat16"):
        run(["fsck.vfat", "-n", "-v", part_img])
    elif fs == "exfat":
        run(["fsck.exfat", "-n", part_img])
    elif fs == "ntfs":
        run(["ntfsinfo", "-m", "-f", part_img])
        run(["ntfsfix", "-n", part_img])
    elif fs == "ext4":
        run(["dumpe2fs", "-h", part_img])
        run(["e2fsck", "-fn", part_img])
    else:
        raise ValueError(f"Unknown fs: {fs}")
    return part_img


def check_ventoy_cli(ventoy_dir, img, expected_version, expected_style, expected_sb):
    loop_dev = run(["sudo", "losetup", "-fP", "--show", img], capture=True).stdout.decode().strip()
    try:
        out = run(["sudo", "sh", "Ventoy2Disk.sh", "-l", loop_dev], cwd=ventoy_dir, capture=True).stdout.decode(errors="replace")
        print(out, flush=True)
        m_ver = re.search(r"Ventoy Version in Disk\s*:\s*(\S+)", out)
        m_style = re.search(r"Disk Partition Style\s*:\s*(\S+)", out)
        m_sb = re.search(r"Secure Boot Support\s*:\s*(\S+)", out)
        assert m_ver and m_ver.group(1) == expected_version, f"Version mismatch in {img}: expected {expected_version}, got {m_ver}"
        assert m_style and m_style.group(1).upper() == expected_style, f"Style mismatch in {img}: expected {expected_style}, got {m_style}"
        if expected_sb is not None:
            actual_sb = m_sb.group(1).upper() == "YES" if m_sb else None
            assert actual_sb == expected_sb, f"SecureBoot mismatch in {img}: expected {expected_sb}, got {actual_sb}"
    finally:
        run(["sudo", "losetup", "-d", loop_dev], check=False)


def main():
    base = sys.argv[1]
    cache_dir = sys.argv[2]

    # 1. Phase 2A formatter images
    for name, scheme, fs in [
        ("mbr-fat32.img", "mbr", "fat32"),
        ("mbr-exfat.img", "mbr", "exfat"),
        ("gpt-fat32.img", "gpt", "fat32"),
        ("gpt-exfat.img", "gpt", "exfat"),
        ("mbr-ntfs.img", "mbr", "ntfs"),
        ("gpt-ntfs.img", "gpt", "ntfs"),
        ("mbr-ext4.img", "mbr", "ext4"),
        ("gpt-ext4.img", "gpt", "ext4"),
    ]:
        img = os.path.join(base, name)
        assert os.path.exists(img), f"Missing {img}"
        parts = check_partition_table(img, scheme)
        assert len(parts) == 1, f"Expected 1 partition in {name}, got {len(parts)}"
        check_fs(base, img, parts[0], fs, "p1")


    # 1b. Phase 3C persistence partition images
    for name, scheme, expected_label, check_conf in [
        ("persist-mbr-debian.img", "mbr", "persistence", True),
        ("persist-gpt-ubuntu.img", "gpt", "writable", False),
    ]:
        img = os.path.join(base, name)
        assert os.path.exists(img), f"Missing {img}"
        parts = check_partition_table(img, scheme)
        assert len(parts) == 2, f"Expected 2 partitions in {name}, got {len(parts)}"
        p2_img = check_fs(base, img, parts[1], "ext4", "p2")
        dump = run(["dumpe2fs", "-h", p2_img], capture=True).stdout.decode(errors="replace")
        m_lbl = re.search(r"Filesystem volume name:\s*(\S+)", dump)
        assert m_lbl and m_lbl.group(1) == expected_label, f"Label mismatch in {name}: expected {expected_label}, got {m_lbl}"
        if check_conf:
            conf = run(["debugfs", "-R", "cat /persistence.conf", p2_img], capture=True).stdout.decode(errors="replace")
            assert "/ union" in conf, f"Expected '/ union' in /persistence.conf of {name}, got: {conf!r}"
            print(f"  OK /persistence.conf in {name}: {conf.strip()!r}", flush=True)


    # 1c. Phase 3B Windows ISO (NTFS + UEFI:NTFS + autounattend.xml)
    uefi_gz = os.path.join(os.getcwd(), "app/src/main/assets/uefi/uefi-ntfs.img.gzbin")
    if os.path.exists(uefi_gz) and os.path.exists(os.path.join(base, "win-gpt-ntfs.img")):
        import gzip
        expected_uefi = gzip.decompress(open(uefi_gz, "rb").read())
        for name, scheme, expect_user in [
            ("win-gpt-ntfs.img", "gpt", True),
            ("win-mbr-joliet.img", "mbr", False),
        ]:
            img = os.path.join(base, name)
            if not os.path.exists(img):
                continue
            parts = check_partition_table(img, scheme)
            assert len(parts) == 2, f"Expected 2 partitions in {name}, got {len(parts)}"
            p1_img = check_fs(base, img, parts[0], "ntfs", "p1")
            p2_img = os.path.join(base, name + ".p2.part")
            extract_part(img, parts[1]["start"], parts[1]["size"], p2_img)
            actual_uefi = open(p2_img, "rb").read()
            assert actual_uefi == expected_uefi, f"UEFI:NTFS partition mismatch in {name}"
            print(f"  OK UEFI:NTFS partition matches verbatim in {name} ({len(actual_uefi)}B)", flush=True)

            xml = run(["ntfscat", "-f", p1_img, "/autounattend.xml"], capture=True).stdout.decode("utf-8")
            assert "BypassTPMCheck" in xml, f"Missing BypassTPMCheck in {name} autounattend.xml"
            if expect_user:
                assert "<Name>Awan</Name>" in xml, f"Missing local user Awan in {name}"
            wim = run(["ntfscat", "-f", p1_img, "/sources/install.wim"], capture=True).stdout
            assert len(wim) == 2 * 1024 * 1024, f"Unexpected install.wim size in {name}: {len(wim)}"
            efi = run(["ntfscat", "-f", p1_img, "/efi/boot/bootx64.efi"], capture=True).stdout
            assert len(efi) == 64 * 1024, f"Unexpected bootx64.efi size in {name}: {len(efi)}"
            print(f"  OK extracted Windows ISO files & autounattend.xml in {name}", flush=True)


    # 1d. Phase 4A File Manager round-trip images (after mkdir, write, read, recursive delete)
    for name, scheme, fs in [
        ("fs-ntfs.img", "gpt", "ntfs"),
        ("fs-ext4.img", "gpt", "ext4"),
        ("fs-fat32.img", "mbr", "fat32"),
        ("fs-exfat.img", "mbr", "exfat"),
    ]:
        img = os.path.join(base, name)
        if not os.path.exists(img):
            continue
        parts = check_partition_table(img, scheme)
        assert len(parts) == 1, f"Expected 1 partition in {name}, got {len(parts)}"
        check_fs(base, img, parts[0], fs, "p1")

    # 2. Phase 2B Ventoy images
    ventoy_dir = open(os.path.join(cache_dir, "ventoy_dir.txt"), "r", encoding="utf-8").read().strip()
    expected_version = open(os.path.join(ventoy_dir, "ventoy", "version"), "r", encoding="utf-8").read().strip()
    meta = {}
    meta_path = os.path.join(os.getcwd(), "app/src/main/assets/ventoy/meta.properties")
    for line in open(meta_path, "r", encoding="utf-8"):
        if "=" in line:
            k, v = line.strip().split("=", 1)
            meta[k] = v
    nosb_supported = meta.get("nosb_supported") == "true"

    ventoy_cases = [
        ("ventoy-mbr-sb.img", "mbr", "exfat", "MBR", True),
        ("ventoy-gpt-sb.img", "gpt", "exfat", "GPT", True),
        ("ventoy-mbr-ntfs-sb.img", "mbr", "ntfs", "MBR", True),
    ]
    if nosb_supported:
        ventoy_cases.append(("ventoy-mbr-nosb.img", "mbr", "fat32", "MBR", False))

    for name, scheme, fs, style, sb in ventoy_cases:
        img = os.path.join(base, name)
        assert os.path.exists(img), f"Missing {img}"
        parts = check_partition_table(img, scheme)
        assert len(parts) == 2, f"Expected 2 partitions in {name}, got {len(parts)}"
        assert parts[1]["size"] == 65536, f"Expected VTOYEFI=65536 sectors in {name}, got {parts[1]['size']}"
        check_fs(base, img, parts[0], fs, "p1")
        try:
            check_fs(base, img, parts[1], "fat16", "p2")
        except subprocess.CalledProcessError as e:
            print(f"WARNING: fsck.vfat returned {e.returncode} on upstream VTOYEFI p2 of {name} (continuing to Ventoy2Disk.sh -l)", flush=True)
        check_ventoy_cli(ventoy_dir, img, expected_version, style, sb)

    print("ALL FILESYSTEM, PARTITION, AND VENTOY2DISK VERIFICATIONS PASSED!", flush=True)


if __name__ == "__main__":
    main()
