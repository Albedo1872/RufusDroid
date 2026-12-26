#!/usr/bin/env python3
"""
Download FatFs (R0.15+) sources (ff.c, ff.h, ffunicode.c, diskio.h, ffconf.h)
into app/src/main/cpp/prebuilt_fatfs/ and patch ffconf.h for UTF-8 LFN (heap),
exFAT, LBA64, and 512-byte sectors.
"""
import os
import re
import shutil
import tarfile
import tempfile
import urllib.request
import zipfile

SOURCES = [
    ("zip", "https://elm-chan.org/fsw/ff/arc/ff15.zip"),
    ("zip", "https://elm-chan.org/fsw/ff/arc/ff15a.zip"),
    ("tgz", "https://github.com/abbrev/fatfs/archive/refs/tags/R0.15.tar.gz"),
    ("tgz", "https://github.com/abbrev/fatfs/archive/refs/heads/master.tar.gz"),
    ("tgz", "https://github.com/zephyrproject-rtos/fatfs/archive/refs/heads/main.tar.gz"),
]

REQUIRED_FILES = ["ff.c", "ff.h", "ffconf.h", "ffunicode.c", "diskio.h"]

FFCONF_OVERRIDES = {
    "FF_FS_READONLY": "0",
    "FF_FS_MINIMIZE": "0",
    "FF_USE_FIND": "0",
    "FF_USE_MKFS": "0",
    "FF_USE_FASTSEEK": "0",
    "FF_USE_EXPAND": "0",
    "FF_USE_CHMOD": "0",
    "FF_USE_LABEL": "1",
    "FF_USE_FORWARD": "0",
    "FF_USE_STRFUNC": "0",
    "FF_CODE_PAGE": "437",
    "FF_USE_LFN": "3",
    "FF_MAX_LFN": "255",
    "FF_LFN_UNICODE": "2",
    "FF_LFN_BUF": "255",
    "FF_SFN_BUF": "12",
    "FF_FS_RPATH": "0",
    "FF_VOLUMES": "1",
    "FF_STR_VOLUME_ID": "0",
    "FF_MULTI_PARTITION": "0",
    "FF_MIN_SS": "512",
    "FF_MAX_SS": "512",
    "FF_LBA64": "1",
    "FF_MIN_GPT": "0x10000000",
    "FF_USE_TRIM": "0",
    "FF_FS_TINY": "0",
    "FF_FS_EXFAT": "1",
    "FF_FS_NORTC": "0",
    "FF_FS_NOFSINFO": "0",
    "FF_FS_LOCK": "0",
    "FF_FS_REENTRANT": "0",
}


def find_file(root, name):
    for dirpath, _, filenames in os.walk(root):
        if name in filenames:
            return os.path.join(dirpath, name)
    return None


def main():
    out_dir = os.path.join(os.getcwd(), "app", "src", "main", "cpp", "prebuilt_fatfs")
    if all(os.path.isfile(os.path.join(out_dir, f)) for f in REQUIRED_FILES):
        print(f"Reusing cached FatFs sources in {out_dir}", flush=True)
        return

    with tempfile.TemporaryDirectory(prefix="fatfs-fetch-") as tmp:
        extracted = os.path.join(tmp, "src")
        last_err = None
        for kind, url in SOURCES:
            arc = os.path.join(tmp, f"fatfs.{kind}")
            if os.path.exists(extracted):
                shutil.rmtree(extracted)
            os.makedirs(extracted, exist_ok=True)
            try:
                print(f"Downloading {url}...", flush=True)
                req = urllib.request.Request(
                    url,
                    headers={
                        "User-Agent": "Mozilla/5.0 (X11; Linux x86_64) RufusDroid-CI",
                        "Referer": "https://elm-chan.org/fsw/ff/00index_e.html",
                    },
                )
                with urllib.request.urlopen(req, timeout=45) as r, open(arc, "wb") as f:
                    shutil.copyfileobj(r, f)
                if kind == "zip":
                    with zipfile.ZipFile(arc, "r") as zf:
                        zf.extractall(extracted)
                else:
                    with tarfile.open(arc, "r:gz") as tf:
                        tf.extractall(extracted)
                found = {name: find_file(extracted, name) for name in REQUIRED_FILES}
                if all(found.values()):
                    last_err = None
                    break
                missing = [k for k, v in found.items() if not v]
                raise RuntimeError(f"Archive from {url} missing: {missing}")
            except Exception as e:
                print(f"Failed from {url}: {e}", flush=True)
                last_err = e
        if last_err:
            raise last_err

        os.makedirs(out_dir, exist_ok=True)
        for name, src_path in found.items():
            shutil.copy2(src_path, os.path.join(out_dir, name))

        # Patch ffconf.h overrides
        ff_h = open(os.path.join(out_dir, "ff.h"), "r", encoding="utf-8", errors="replace").read()
        m_def = re.search(r"#define\s+FF_DEFINED\s+(\S+)", ff_h)
        ff_defined = m_def.group(1) if m_def else None

        conf_path = os.path.join(out_dir, "ffconf.h")
        conf = open(conf_path, "r", encoding="utf-8", errors="replace").read()
        if ff_defined:
            conf, _ = re.subn(r"(#define\s+FFCONF_DEF\s+)\S+", rf"\g<1>{ff_defined}", conf)
        for key, val in FFCONF_OVERRIDES.items():
            conf, n = re.subn(rf"(?m)^(\s*#define\s+{key}\s+)\S+", rf"\g<1>{val}", conf)
            if n == 0:
                conf += f"\n#define {key} {val}\n"
        open(conf_path, "w", encoding="utf-8").write(conf)
        print(f"Prepared FatFs in {out_dir} (FF_DEFINED={ff_defined})", flush=True)


if __name__ == "__main__":
    main()
