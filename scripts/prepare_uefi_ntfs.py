#!/usr/bin/env python3
"""
Download the official UEFI:NTFS bootloader image from the Rufus repository
and package it as a gzip-compressed .gzbin asset (so AAPT2 never strips .gz).
"""
import gzip
import hashlib
import os
import sys
import urllib.request

URLS = [
    "https://raw.githubusercontent.com/pbatard/rufus/master/res/uefi/uefi-ntfs.img",
    "https://github.com/pbatard/rufus/raw/master/res/uefi/uefi-ntfs.img",
]


def main():
    if len(sys.argv) < 2:
        print("Usage: prepare_uefi_ntfs.py <out_dir>", file=sys.stderr)
        sys.exit(2)

    out_dir = sys.argv[1]
    os.makedirs(out_dir, exist_ok=True)
    gz_path = os.path.join(out_dir, "uefi-ntfs.img.gzbin")
    meta_path = os.path.join(out_dir, "meta.properties")

    if os.path.isfile(gz_path) and os.path.isfile(meta_path):
        print(f"Reusing existing UEFI:NTFS assets in {out_dir}", flush=True)
        return

    data = None
    last_err = None
    for url in URLS:
        try:
            print(f"Downloading {url}...", flush=True)
            req = urllib.request.Request(url, headers={"User-Agent": "RufusDroid-CI"})
            with urllib.request.urlopen(req, timeout=60) as r:
                data = r.read()
            break
        except Exception as e:
            print(f"Failed from {url}: {e}", flush=True)
            last_err = e
    if data is None:
        raise last_err

    assert len(data) >= 512 * 1024 and len(data) % 512 == 0, f"Unexpected uefi-ntfs.img size: {len(data)}"
    assert data[510] == 0x55 and data[511] == 0xAA, "uefi-ntfs.img missing FAT boot signature 0x55AA"

    sha256 = hashlib.sha256(data).hexdigest()
    compressed = gzip.compress(data, compresslevel=9)
    with open(gz_path, "wb") as f:
        f.write(compressed)
    with open(meta_path, "w", encoding="utf-8") as f:
        f.write(f"size_bytes={len(data)}\n")
        f.write(f"sectors={len(data) // 512}\n")
        f.write(f"sha256={sha256}\n")

    print(
        f"Prepared UEFI:NTFS: raw={len(data)}B ({len(data)//512} sectors), "
        f"gzbin={len(compressed)}B, sha256={sha256[:16]}...",
        flush=True,
    )


if __name__ == "__main__":
    main()
