#!/usr/bin/env python3
"""
Verify that all Ventoy assets are packaged verbatim inside the built APK
(not stripped/renamed by AAPT2), stored uncompressed (no double compression),
and decompress cleanly with gzip to the expected byte lengths.
"""
import gzip
import os
import sys
import zipfile


def main():
    if len(sys.argv) < 2:
        print("Usage: verify_apk_assets.py <path/to/app.apk>", file=sys.stderr)
        sys.exit(2)

    apk_path = sys.argv[1]
    assert os.path.exists(apk_path), f"APK not found: {apk_path}"

    with zipfile.ZipFile(apk_path, "r") as zf:
        ventoy_entries = sorted(n for n in zf.namelist() if n.startswith("assets/ventoy/"))
        print("APK assets/ventoy/ entries:", flush=True)
        for name in ventoy_entries:
            info = zf.getinfo(name)
            method = "STORED" if info.compress_type == zipfile.ZIP_STORED else f"DEFLATED({info.compress_type})"
            print(f"  - {name}: {info.compress_size}B ({method})", flush=True)

        assert not any(n.endswith(".gz") for n in ventoy_entries), (
            "Found raw .gz asset inside APK; AAPT2 can strip .gz extensions!"
        )

        meta_raw = zf.read("assets/ventoy/meta.properties").decode("utf-8")
        meta = {}
        for line in meta_raw.splitlines():
            if "=" in line:
                k, v = line.strip().split("=", 1)
                meta[k.strip()] = v.strip()

        required_raw = {
            "assets/ventoy/meta.properties": None,
            "assets/ventoy/boot_mbr.bin": 512,
            "assets/ventoy/boot_gpt.bin": 512,
        }
        for name, expected_len in required_raw.items():
            assert name in ventoy_entries, f"Missing required APK asset: {name}"
            data = zf.read(name)
            if expected_len is not None:
                assert len(data) == expected_len, f"{name}: expected {expected_len}B, got {len(data)}B"

        required_gz = {
            "assets/ventoy/core_mbr.img.gzbin": int(meta["core_mbr_sectors"]) * 512,
            "assets/ventoy/core_gpt.img.gzbin": int(meta["core_gpt_sectors"]) * 512,
            "assets/ventoy/vtoyefi_sb.img.gzbin": int(meta["part2_sectors"]) * 512,
        }
        if meta.get("nosb_supported") == "true":
            required_gz["assets/ventoy/vtoyefi_nosb_patch.gzbin"] = int(meta["nosb_patch_sectors"]) * (4 + 512)

        for name, expected_len in required_gz.items():
            assert name in ventoy_entries, f"Missing required gzipped APK asset: {name}"
            info = zf.getinfo(name)
            assert info.compress_type == zipfile.ZIP_STORED, f"{name} should be ZIP_STORED (noCompress), got {info.compress_type}"
            raw = zf.read(name)
            assert raw[:2] == b"\x1f\x8b", f"{name} does not start with gzip magic header (1f 8b)"
            decompressed = gzip.decompress(raw)
            assert len(decompressed) == expected_len, (
                f"{name}: decompressed {len(decompressed)}B != expected {expected_len}B"
            )
            print(f"  OK gzip: {name} ({len(raw)}B -> {len(decompressed)}B)", flush=True)

        # Verify UEFI:NTFS assets (Phase 3B)
        import hashlib
        uefi_meta_entry = "assets/uefi/meta.properties"
        uefi_gz_entry = "assets/uefi/uefi-ntfs.img.gzbin"
        assert uefi_meta_entry in zf.namelist(), f"Missing {uefi_meta_entry}"
        assert uefi_gz_entry in zf.namelist(), f"Missing {uefi_gz_entry}"
        umeta = dict(line.strip().split("=", 1) for line in zf.read(uefi_meta_entry).decode().splitlines() if "=" in line)
        uinfo = zf.getinfo(uefi_gz_entry)
        assert uinfo.compress_type == zipfile.ZIP_STORED, f"{uefi_gz_entry} should be ZIP_STORED"
        udec = gzip.decompress(zf.read(uefi_gz_entry))
        assert len(udec) == int(umeta["size_bytes"]), f"UEFI:NTFS size mismatch"
        assert hashlib.sha256(udec).hexdigest() == umeta["sha256"], "UEFI:NTFS sha256 mismatch"
        print(f"  OK gzip: {uefi_gz_entry} ({uinfo.file_size}B -> {len(udec)}B)", flush=True)

        # Verify native JNI library for arm64-v8a
        so_entry = "lib/arm64-v8a/librufusdroid_native.so"
        assert so_entry in zf.namelist(), f"Missing native library inside APK: {so_entry}"
        so_head = zf.read(so_entry)[:20]
        assert so_head[:4] == b"\x7fELF", f"{so_entry} is not an ELF binary"
        assert so_head[4] == 2, f"{so_entry} is not 64-bit ELF"
        e_machine = int.from_bytes(so_head[18:20], "little")
        assert e_machine == 183, f"{so_entry} e_machine={e_machine}, expected 183 (AArch64)"
        print(f"  OK native: {so_entry} ({zf.getinfo(so_entry).file_size}B, ELF64 AArch64)", flush=True)

    print(f"ALL APK ASSETS & NATIVE LIBS VERIFIED! APK size: {os.path.getsize(apk_path)} bytes", flush=True)


if __name__ == "__main__":
    main()
