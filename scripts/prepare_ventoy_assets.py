#!/usr/bin/env python3
"""
Download the latest official Ventoy Linux release from GitHub, run Ventoy2Disk.sh
against temporary loopback disks (MBR SB, MBR non-SB, GPT SB), and extract compact,
byte-verified bootloader assets into app/src/main/assets/ventoy/.
"""
import gzip
import json
import lzma
import os
import re
import shutil
import struct
import subprocess
import sys
import tarfile
import urllib.request
import zlib


def run(cmd, cwd=None, input_bytes=None, check=True, capture=False):
    print("+", " ".join(cmd), flush=True)
    return subprocess.run(
        cmd,
        cwd=cwd,
        input=input_bytes,
        check=check,
        stdout=subprocess.PIPE if capture else None,
        stderr=subprocess.STDOUT if capture else None,
    )


def fetch_latest_ventoy_release(cache_dir):
    os.makedirs(cache_dir, exist_ok=True)
    api_url = "https://api.github.com/repos/ventoy/Ventoy/releases/latest"
    headers = {"Accept": "application/vnd.github+json", "User-Agent": "RufusDroid-CI"}
    token = os.environ.get("GITHUB_TOKEN")
    if token:
        headers["Authorization"] = f"Bearer {token}"

    req = urllib.request.Request(api_url, headers=headers)
    with urllib.request.urlopen(req, timeout=30) as resp:
        rel = json.loads(resp.read().decode("utf-8"))

    tag = rel["tag_name"]
    asset = next(
        (a for a in rel.get("assets", []) if re.match(r"^ventoy-.*-linux\.tar\.gz$", a["name"])),
        None,
    )
    if not asset:
        raise RuntimeError(f"Could not find ventoy-*-linux.tar.gz in release {tag}")

    tar_path = os.path.join(cache_dir, asset["name"])
    if not os.path.exists(tar_path):
        print(f"Downloading {asset['name']} ({asset['size']} bytes)...", flush=True)
        dreq = urllib.request.Request(asset["browser_download_url"], headers=headers)
        with urllib.request.urlopen(dreq, timeout=120) as r, open(tar_path, "wb") as f:
            shutil.copyfileobj(r, f)

    extract_dir = os.path.join(cache_dir, "extracted")
    if os.path.exists(extract_dir):
        shutil.rmtree(extract_dir)
    os.makedirs(extract_dir, exist_ok=True)
    with tarfile.open(tar_path, "r:gz") as tf:
        tf.extractall(extract_dir)

    subdirs = [d for d in os.listdir(extract_dir) if os.path.isdir(os.path.join(extract_dir, d))]
    if len(subdirs) != 1:
        raise RuntimeError(f"Unexpected tarball contents: {subdirs}")
    ventoy_dir = os.path.join(extract_dir, subdirs[0])
    with open(os.path.join(ventoy_dir, "ventoy", "version"), "r", encoding="utf-8") as f:
        version = f.read().strip()
    print(f"Prepared Ventoy {version} at {ventoy_dir}", flush=True)
    return version, ventoy_dir


def parse_ventoy_list(output_text):
    info = {}
    for line in output_text.splitlines():
        m = re.search(r"Ventoy Version in Disk\s*:\s*(\S+)", line)
        if m:
            info["version"] = m.group(1)
        m = re.search(r"Disk Partition Style\s*:\s*(\S+)", line)
        if m:
            info["style"] = m.group(1).upper()
        m = re.search(r"Secure Boot Support\s*:\s*(\S+)", line)
        if m:
            info["secure_boot"] = m.group(1).upper() == "YES"
    return info


def run_ventoy_on_image(ventoy_dir, img_path, size_mb, gpt, secure_boot, has_upper_s):
    if os.path.exists(img_path):
        os.remove(img_path)
    run(["truncate", "-s", f"{size_mb}M", img_path])
    loop_dev = run(["sudo", "losetup", "-fP", "--show", img_path], capture=True).stdout.decode().strip()
    try:
        def attempt(sb_flag):
            cmd = ["sudo", "sh", "Ventoy2Disk.sh", "-I"]
            if gpt:
                cmd.append("-g")
            if sb_flag:
                cmd.append(sb_flag)
            cmd.append(loop_dev)
            run(cmd, cwd=ventoy_dir, input_bytes=b"y\ny\ny\n")
            run(["sudo", "sync"])
            out = run(["sudo", "sh", "Ventoy2Disk.sh", "-l", loop_dev], cwd=ventoy_dir, capture=True).stdout.decode(errors="replace")
            print(out, flush=True)
            return parse_ventoy_list(out)

        preferred_flag = "-s" if secure_boot else ("-S" if has_upper_s else None)
        info = attempt(preferred_flag)
        if info.get("secure_boot") != secure_boot:
            alt_flag = None if preferred_flag in ("-s", "-S") else ("-s" if secure_boot else None)
            if alt_flag != preferred_flag:
                print(f"Retrying with alternate SB flag={alt_flag} (got {info})", flush=True)
                info = attempt(alt_flag)

        expected_style = "GPT" if gpt else "MBR"
        assert info.get("style") == expected_style, f"Expected style {expected_style}, got {info}"
        return info
    finally:
        run(["sudo", "losetup", "-d", loop_dev], check=False)


def mdir_list(efi_img_path, fat_path):
    res = run(["mdir", "-b", "-i", efi_img_path, fat_path], check=False, capture=True)
    if res.returncode != 0:
        return []
    return [line.strip() for line in res.stdout.decode(errors="replace").splitlines() if line.strip()]


def mcopy_bytes(efi_img_path, fat_path):
    res = run(["mcopy", "-i", efi_img_path, fat_path, "-"], check=False, capture=True)
    if res.returncode != 0:
        return None
    return res.stdout


def write_gz(path, data):
    with gzip.open(path, "wb", compresslevel=6) as f:
        f.write(data)
    print(f"Wrote {path} ({len(data)} -> {os.path.getsize(path)} bytes)", flush=True)


def find_guid_range(a, b):
    diffs = [i for i in range(440) if a[i] != b[i]]
    if not diffs:
        return 0, 0
    lo, hi = min(diffs), max(diffs)
    if 384 <= lo and hi <= 399:
        return 384, 16
    if 400 <= lo and hi <= 415:
        return 400, 16
    return lo, hi - lo + 1


def main():
    if len(sys.argv) < 2:
        print("Usage: prepare_ventoy_assets.py <out_assets_dir>", file=sys.stderr)
        sys.exit(2)

    out_dir = os.path.abspath(sys.argv[1])
    cache_dir = os.environ.get("VENTOY_CACHE_DIR", "/tmp/ventoy-cache")
    version, ventoy_dir = fetch_latest_ventoy_release(cache_dir)

    script_text = open(os.path.join(ventoy_dir, "Ventoy2Disk.sh"), "r", encoding="utf-8", errors="replace").read()
    worker_text = open(os.path.join(ventoy_dir, "tool", "VentoyWorker.sh"), "r", encoding="utf-8", errors="replace").read()
    has_upper_s = ("-S" in script_text) or ("-S" in worker_text)
    print(f"Ventoy2Disk supports -S: {has_upper_s}", flush=True)

    work_dir = os.path.join(cache_dir, "ref_images")
    os.makedirs(work_dir, exist_ok=True)

    mbr_sb_path = os.path.join(work_dir, "ref_mbr_sb.img")
    mbr_nosb_path = os.path.join(work_dir, "ref_mbr_nosb.img")
    gpt_sb_path = os.path.join(work_dir, "ref_gpt_sb.img")

    with open(os.path.join(cache_dir, "ventoy_dir.txt"), "w", encoding="utf-8") as f:
        f.write(ventoy_dir)

    info_mbr_sb = run_ventoy_on_image(ventoy_dir, mbr_sb_path, 256, gpt=False, secure_boot=True, has_upper_s=has_upper_s)
    info_mbr_nosb = run_ventoy_on_image(ventoy_dir, mbr_nosb_path, 256, gpt=False, secure_boot=False, has_upper_s=has_upper_s)
    info_gpt_sb = run_ventoy_on_image(ventoy_dir, gpt_sb_path, 256, gpt=True, secure_boot=True, has_upper_s=has_upper_s)

    assert info_mbr_sb.get("secure_boot") is True, f"Failed to produce SB-enabled reference: {info_mbr_sb}"
    assert info_gpt_sb.get("secure_boot") is True, f"Failed to produce GPT SB-enabled reference: {info_gpt_sb}"

    mbr_sb = open(mbr_sb_path, "rb").read()
    mbr_nosb = open(mbr_nosb_path, "rb").read()
    gpt_sb = open(gpt_sb_path, "rb").read()
    raw_boot = open(os.path.join(ventoy_dir, "boot", "boot.img"), "rb").read()
    raw_core = lzma.decompress(open(os.path.join(ventoy_dir, "boot", "core.img.xz"), "rb").read())

    # 1. Boot sectors & random GUID range
    boot_mbr = mbr_sb[:512]
    boot_gpt = gpt_sb[:512]
    mbr_guid_off, mbr_guid_len = find_guid_range(boot_mbr, mbr_nosb[:512])
    if mbr_guid_len > 0 and boot_gpt[mbr_guid_off:mbr_guid_off + mbr_guid_len] != raw_boot[mbr_guid_off:mbr_guid_off + mbr_guid_len]:
        gpt_guid_off, gpt_guid_len = mbr_guid_off, mbr_guid_len
    else:
        gpt_guid_off, gpt_guid_len = 0, 0

    mbr_p1_boot = boot_mbr[446]
    mbr_p2_boot = boot_mbr[462]
    mbr_p2_type = boot_mbr[466]
    p2_start = struct.unpack_from("<I", boot_mbr, 470)[0]
    p2_count = struct.unpack_from("<I", boot_mbr, 474)[0]

    p2n_start = struct.unpack_from("<I", mbr_nosb, 470)[0]
    p2n_count = struct.unpack_from("<I", mbr_nosb, 474)[0]
    assert p2_count == p2n_count == 65536, f"Unexpected VTOYEFI sector count: {p2_count} / {p2n_count}"

    # 2. core.img for MBR (LBA 1..2047) and GPT (LBA 34..2047)
    mbr_p1_start = struct.unpack_from("<I", boot_mbr, 454)[0]
    gpt_p1_start = struct.unpack_from("<Q", gpt_sb, 1024 + 32)[0]
    assert mbr_p1_start == 2048, f"Unexpected MBR Partition 1 start: {mbr_p1_start}"
    assert gpt_p1_start == 2048, f"Unexpected GPT Partition 1 start: {gpt_p1_start}"

    core_mbr_start_lba = 1
    core_mbr_sectors = mbr_p1_start - core_mbr_start_lba
    core_mbr = mbr_sb[core_mbr_start_lba * 512 : mbr_p1_start * 512]
    if core_mbr[:16] != raw_core[:16]:
        print("WARNING: core_mbr[0:16] differs from raw core.img; using mbr_sb slice anyway.", flush=True)

    core_gpt_start_lba = 34
    if not any(gpt_sb[34 * 512 : 35 * 512]):
        found = next((lba for lba in range(34, gpt_p1_start) if any(gpt_sb[lba * 512 : (lba + 1) * 512])), None)
        if found is None:
            raise RuntimeError("Could not locate core.img inside GPT reference image!")
        core_gpt_start_lba = found
    core_gpt_sectors = gpt_p1_start - core_gpt_start_lba
    core_gpt = gpt_sb[core_gpt_start_lba * 512 : gpt_p1_start * 512]

    last_nz_mbr = max((s for s in range(core_mbr_sectors) if any(core_mbr[s * 512 : (s + 1) * 512])), default=-1) + 1
    last_nz_gpt = max((s for s in range(core_gpt_sectors) if any(core_gpt[s * 512 : (s + 1) * 512])), default=-1) + 1
    print(f"core_mbr: {core_mbr_sectors} sectors (last non-zero={last_nz_mbr}), core_gpt: {core_gpt_sectors} sectors (last non-zero={last_nz_gpt})", flush=True)

    # 3. GPT partition metadata
    gpt_pmbr_boot = boot_gpt[446]
    gpt_p1_type_guid = gpt_sb[1024 : 1040].hex()
    gpt_p1_attrs = struct.unpack_from("<Q", gpt_sb, 1024 + 48)[0]
    gpt_p2_type_guid = gpt_sb[1152 : 1168].hex()
    gpt_p2_attrs = struct.unpack_from("<Q", gpt_sb, 1152 + 48)[0]
    gpt_p2_start = struct.unpack_from("<Q", gpt_sb, 1152 + 32)[0]
    gpt_p2_end = struct.unpack_from("<Q", gpt_sb, 1152 + 40)[0]
    assert gpt_p2_end - gpt_p2_start + 1 == 65536, f"Unexpected GPT VTOYEFI size: {gpt_p2_end - gpt_p2_start + 1}"

    # 4. VTOYEFI image & compact sector-level Secure Boot OFF patch
    efi_sb = mbr_sb[p2_start * 512 : (p2_start + p2_count) * 512]
    efi_nosb = mbr_nosb[p2n_start * 512 : (p2n_start + p2n_count) * 512]

    patch_chunks = []
    changed_sectors = 0
    for s in range(p2_count):
        a = efi_sb[s * 512 : (s + 1) * 512]
        b = efi_nosb[s * 512 : (s + 1) * 512]
        if a != b:
            patch_chunks.append(struct.pack("<I", s))
            patch_chunks.append(b)
            changed_sectors += 1
    patch_bytes = b"".join(patch_chunks)
    nosb_supported = info_mbr_nosb.get("secure_boot") is False and changed_sectors > 0
    print(f"VTOYEFI SB->noSB changed sectors: {changed_sectors}/{p2_count} (nosb_supported={nosb_supported})", flush=True)

    efi_sb_file = os.path.join(work_dir, "efi_sb.img")
    efi_nosb_file = os.path.join(work_dir, "efi_nosb.img")
    open(efi_sb_file, "wb").write(efi_sb)
    open(efi_nosb_file, "wb").write(efi_nosb)

    print("VTOYEFI root (SB):", mdir_list(efi_sb_file, "::/"), flush=True)
    print("VTOYEFI EFI/BOOT (SB):", mdir_list(efi_sb_file, "::/EFI/BOOT"), flush=True)
    print("VTOYEFI root (noSB):", mdir_list(efi_nosb_file, "::/"), flush=True)
    print("VTOYEFI EFI/BOOT (noSB):", mdir_list(efi_nosb_file, "::/EFI/BOOT"), flush=True)

    bootx64_sb = mcopy_bytes(efi_sb_file, "::/EFI/BOOT/BOOTX64.EFI") or mcopy_bytes(efi_sb_file, "::/efi/boot/bootx64.efi")
    bootx64_nosb = mcopy_bytes(efi_nosb_file, "::/EFI/BOOT/BOOTX64.EFI") or mcopy_bytes(efi_nosb_file, "::/efi/boot/bootx64.efi")
    sb_crc = (zlib.crc32(bootx64_sb) & 0xFFFFFFFF) if bootx64_sb else 0
    nosb_crc = (zlib.crc32(bootx64_nosb) & 0xFFFFFFFF) if bootx64_nosb else 0

    sb_files = set(f.replace("::", "") for f in mdir_list(efi_sb_file, "::/") + mdir_list(efi_sb_file, "::/EFI/BOOT"))
    nosb_files = set(f.replace("::", "") for f in mdir_list(efi_nosb_file, "::/") + mdir_list(efi_nosb_file, "::/EFI/BOOT"))
    print("SB-only files:", sorted(sb_files - nosb_files), flush=True)
    print("VTOYEFI /ventoy:", mdir_list(efi_sb_file, "::/ventoy"), flush=True)
    grub_cfg = mcopy_bytes(efi_sb_file, "::/grub/grub.cfg")
    if grub_cfg:
        mv = re.search(rb"VENTOY_VERSION\s*=[^\r\n]*", grub_cfg)
        print(f"VTOYEFI /grub/grub.cfg: {len(grub_cfg)} bytes, match={mv.group(0) if mv else None} at offset={mv.start() if mv else -1}", flush=True)
    else:
        print("VTOYEFI /grub/grub.cfg: NOT FOUND", flush=True)

    # 5. Write output assets
    if os.path.exists(out_dir):
        shutil.rmtree(out_dir)
    os.makedirs(out_dir, exist_ok=True)

    open(os.path.join(out_dir, "boot_mbr.bin"), "wb").write(boot_mbr)
    open(os.path.join(out_dir, "boot_gpt.bin"), "wb").write(boot_gpt)
    write_gz(os.path.join(out_dir, "core_mbr.img.gzbin"), core_mbr)
    write_gz(os.path.join(out_dir, "core_gpt.img.gzbin"), core_gpt)
    write_gz(os.path.join(out_dir, "vtoyefi_sb.img.gzbin"), efi_sb)
    if nosb_supported:
        write_gz(os.path.join(out_dir, "vtoyefi_nosb_patch.gzbin"), patch_bytes)

    meta_lines = [
        f"version={version}",
        f"part2_sectors={p2_count}",
        f"core_mbr_sectors={core_mbr_sectors}",
        f"core_gpt_sectors={core_gpt_sectors}",
        f"core_mbr_start_lba={core_mbr_start_lba}",
        f"core_gpt_start_lba={core_gpt_start_lba}",
        f"mbr_guid_offset={mbr_guid_off}",
        f"mbr_guid_len={mbr_guid_len}",
        f"gpt_guid_offset={gpt_guid_off}",
        f"gpt_guid_len={gpt_guid_len}",
        f"mbr_part1_bootflag={mbr_p1_boot}",
        f"mbr_part2_bootflag={mbr_p2_boot}",
        f"mbr_part2_type={mbr_p2_type}",
        f"gpt_pmbr_bootflag={gpt_pmbr_boot}",
        f"gpt_part1_type_guid={gpt_p1_type_guid}",
        f"gpt_part1_attrs={gpt_p1_attrs}",
        f"gpt_part2_type_guid={gpt_p2_type_guid}",
        f"gpt_part2_attrs={gpt_p2_attrs}",
        f"nosb_supported={'true' if nosb_supported else 'false'}",
        f"nosb_patch_sectors={changed_sectors}",
        f"sb_bootx64_crc32={sb_crc}",
        f"nosb_bootx64_crc32={nosb_crc}",
    ]
    meta_text = "\n".join(meta_lines) + "\n"
    open(os.path.join(out_dir, "meta.properties"), "w", encoding="utf-8").write(meta_text)
    print("\n--- meta.properties ---\n" + meta_text, flush=True)


if __name__ == "__main__":
    main()
