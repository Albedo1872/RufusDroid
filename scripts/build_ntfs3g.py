#!/usr/bin/env python3
"""
Download ntfs-3g 2022.10.3, build libntfs-3g.a for Android NDK (arm64-v8a, etc.)
and/or Linux host (x86_64), generate patched embedded mkntfs sources, and compile
the host librufusdroid_native.so for JVM unit tests.
"""
import argparse
import glob
import os
import re
import shutil
import subprocess
import sys
import tarfile
import urllib.request

NTFS3G_VERSION = "2022.10.3"
TARBALL_URLS = [
    f"https://tuxera.com/opensource/ntfs-3g_ntfsprogs-{NTFS3G_VERSION}.tgz",
    f"https://github.com/tuxera/ntfs-3g/archive/refs/tags/{NTFS3G_VERSION}.tar.gz",
]

MKNTFS_FILES = ["mkntfs.c", "attrdef.c", "boot.c", "sd.c", "utils.c"]

CONFIGURE_COMMON_FLAGS = [
    "--enable-static",
    "--disable-shared",
    "--enable-library",
    "--disable-ntfs-3g",
    "--disable-ntfsprogs",
    "--disable-crypto",
    "--disable-quarantined",
    "--disable-extras",
    "--disable-posix-acls",
    "--disable-xattr-mappings",
    "--disable-nfconv",
    "--disable-ldconfig",
    "--disable-mtab",
    "--with-fuse=internal",
    "--without-uuid",
    "--without-hd",
]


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
    if os.path.isfile(os.path.join(dst_src_dir, "configure")) and os.path.isfile(
        os.path.join(dst_src_dir, "ntfsprogs", "mkntfs.c")
    ):
        print(f"Reusing cached ntfs-3g source at {dst_src_dir}", flush=True)
        return

    os.makedirs(cache_dir, exist_ok=True)
    tar_path = os.path.join(cache_dir, f"ntfs-3g-{NTFS3G_VERSION}.tar.gz")
    if not os.path.isfile(tar_path):
        last_err = None
        for url in TARBALL_URLS:
            try:
                print(f"Downloading {url}...", flush=True)
                req = urllib.request.Request(url, headers={"User-Agent": "RufusDroid-CI"})
                with urllib.request.urlopen(req, timeout=45) as r, open(tar_path, "wb") as f:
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
    if not os.path.isfile(cfg_script):
        run(["sh", "autogen.sh"], cwd=extracted)
    if os.path.isfile(cfg_script):
        os.chmod(cfg_script, 0o755)

    if os.path.exists(dst_src_dir):
        shutil.rmtree(dst_src_dir)
    os.makedirs(os.path.dirname(dst_src_dir), exist_ok=True)
    shutil.move(extracted, dst_src_dir)
    shutil.rmtree(extract_tmp, ignore_errors=True)
    print(f"Prepared ntfs-3g source at {dst_src_dir}", flush=True)


def generate_compat_header(src_dir, out_include_dir):
    dio_path = os.path.join(src_dir, "include", "ntfs-3g", "device_io.h")
    text = open(dio_path, "r", encoding="utf-8", errors="replace").read()
    m = re.search(
        r"int\s*\(\s*\*\s*ioctl\s*\)\s*\(\s*struct\s+ntfs_device\s*\*\w*\s*,\s*(unsigned\s+long|unsigned\s+int|long|int)\b",
        text,
    )
    req_t = m.group(1) if m else "unsigned long"
    print(f"Detected ntfs_device_operations.ioctl request type: {req_t}", flush=True)
    os.makedirs(out_include_dir, exist_ok=True)
    out_path = os.path.join(out_include_dir, "rufus_ntfs_compat.h")
    with open(out_path, "w", encoding="utf-8") as f:
        f.write("#ifndef RUFUS_NTFS_COMPAT_H\n#define RUFUS_NTFS_COMPAT_H\n")
        f.write(f"#define RUFUS_NTFS_IOCTL_REQ_T {req_t}\n")
        f.write("#endif\n")


def inject_hooks_include(code):
    """Insert #include "rufus_mkntfs_hooks.h" right after the #ifdef HAVE_CONFIG_H block."""
    m = re.search(r"#ifdef\s+HAVE_CONFIG_H\s*\n\s*#include\s+\"config\.h\"\s*\n\s*#endif", code)
    if m:
        pos = m.end()
        return code[:pos] + '\n#include "rufus_mkntfs_hooks.h"\n' + code[pos:]
    return '#include "rufus_mkntfs_hooks.h"\n' + code


def _strip_inline_comments(s):
    """Strip single-line /* ... */ and // ... comments outside quotes."""
    out = []
    i = 0
    in_str = False
    in_chr = False
    while i < len(s):
        ch = s[i]
        nxt = s[i + 1] if i + 1 < len(s) else ""
        if in_str:
            out.append(ch)
            if ch == "\\" and i + 1 < len(s):
                out.append(nxt)
                i += 2
                continue
            if ch == '"':
                in_str = False
        elif in_chr:
            out.append(ch)
            if ch == "\\" and i + 1 < len(s):
                out.append(nxt)
                i += 2
                continue
            if ch == "'":
                in_chr = False
        else:
            if ch == "/" and nxt == "/":
                break
            if ch == "/" and nxt == "*":
                end = s.find("*/", i + 2)
                if end < 0:
                    break
                i = end + 2
                continue
            if ch == '"':
                in_str = True
            elif ch == "'":
                in_chr = True
            out.append(ch)
        i += 1
    return "".join(out)


def build_reset_statics_fn(mkntfs_code):
    """
    Scan file-scope non-const static variables in mkntfs.c and emit a helper
    function that resets them between embedded mkntfs calls.
    """
    resets = []
    seen = set()
    skipped = []
    brace_depth = 0
    pp_depth = 0
    in_block_comment = False

    scalar_re = re.compile(r"^(NULL|0|FALSE|TRUE|-?\d+U?L?L?)$")
    name_re = re.compile(r"[\s\*]([A-Za-z_][A-Za-z0-9_]*)\s*$")
    static_re = re.compile(r"^static[\s]+(?!const\b)(?!inline\b)")

    for lineno, line in enumerate(mkntfs_code.splitlines(), 1):
        s = line
        if in_block_comment:
            end_idx = s.find("*/")
            if end_idx >= 0:
                in_block_comment = False
                s = s[end_idx + 2 :]
            else:
                continue

        stripped_pp = s.lstrip()
        if stripped_pp.startswith("#"):
            if re.match(r"^#\s*(if|ifdef|ifndef)\b", stripped_pp):
                pp_depth += 1
            elif re.match(r"^#\s*endif\b", stripped_pp):
                pp_depth = max(0, pp_depth - 1)
            continue

        if brace_depth == 0 and pp_depth == 0:
            decl = _strip_inline_comments(s).strip()
            if (
                static_re.match(decl)
                and decl.endswith(";")
                and "{" not in decl
                and "}" not in decl
            ):
                body = decl[:-1].strip()
                if "=" in body:
                    lhs, rhs = body.split("=", 1)
                    rhs = rhs.strip()
                else:
                    lhs, rhs = body, None
                lhs = lhs.strip()
                if "(" not in lhs and "," not in lhs and "[" not in lhs:
                    m_name = name_re.search(lhs)
                    if m_name:
                        name = m_name.group(1)
                        if name not in seen and (name == "opts" or name.startswith("g_")):
                            seen.add(name)
                            if rhs is not None and scalar_re.match(rhs):
                                resets.append(f"    {name} = {rhs};")
                            else:
                                resets.append(f"    memset(&{name}, 0, sizeof({name}));")
                        elif name not in seen:
                            skipped.append(f"{lineno}:{name}")
                else:
                    skipped.append(f"{lineno}:<complex:{lhs[:40]}>")

        # Update brace depth ignoring simple string literals and comments
        i = 0
        in_str = False
        in_chr = False
        while i < len(s):
            ch = s[i]
            nxt = s[i + 1] if i + 1 < len(s) else ""
            if in_block_comment:
                if ch == "*" and nxt == "/":
                    in_block_comment = False
                    i += 2
                    continue
            elif in_str:
                if ch == "\\":
                    i += 2
                    continue
                if ch == '"':
                    in_str = False
            elif in_chr:
                if ch == "\\":
                    i += 2
                    continue
                if ch == "'":
                    in_chr = False
            else:
                if ch == "/" and nxt == "*":
                    in_block_comment = True
                    i += 2
                    continue
                if ch == "/" and nxt == "/":
                    break
                if ch == '"':
                    in_str = True
                elif ch == "'":
                    in_chr = True
                elif ch == "{":
                    brace_depth += 1
                elif ch == "}":
                    brace_depth = max(0, brace_depth - 1)
            i += 1

    # Always reset `opts` (declared as `static struct mkntfs_options { ... } opts;`)
    if "opts" not in seen and re.search(r"\bopts\b", mkntfs_code):
        seen.add("opts")
        resets.insert(0, "    memset(&opts, 0, sizeof(opts));")

    required_globals = {
        "opts",
        "g_buf",
        "g_upcaseinfo",
        "g_allocation",
        "g_vol",
        "g_mft_lcn",
        "g_mftmirr_lcn",
        "g_logfile_lcn",
        "g_mft_zone_end",
        "g_num_bad_blocks",
        "g_bad_blocks",
    }
    missing = sorted(required_globals - seen)
    assert not missing, f"Failed to detect required mkntfs globals: {missing} (found: {sorted(seen)})"
    bogus = sorted(n for n in seen if len(n) <= 2)
    assert not bogus, f"Suspicious short static names detected: {bogus}"

    print(f"mkntfs reset statics ({len(resets)}): {', '.join(sorted(seen))}", flush=True)
    if skipped:
        print(f"mkntfs skipped non-global statics ({len(skipped)}): {', '.join(skipped)}", flush=True)
    fn_body = "\n".join(resets)
    return f"\nvoid rufus_mkntfs_reset_statics(void) {{\n{fn_body}\n}}\n"

def prepare_patched_ntfsprogs(src_dir, out_dir):
    ntfsprogs_src = os.path.join(src_dir, "ntfsprogs")
    if os.path.exists(out_dir):
        shutil.rmtree(out_dir)
    os.makedirs(out_dir, exist_ok=True)

    # Copy all headers and required C sources
    for entry in os.listdir(ntfsprogs_src):
        if entry.endswith(".h") or entry in MKNTFS_FILES:
            shutil.copy2(os.path.join(ntfsprogs_src, entry), os.path.join(out_dir, entry))

    # Patch mkntfs.c
    mk_path = os.path.join(out_dir, "mkntfs.c")
    mk = open(mk_path, "r", encoding="utf-8", errors="replace").read()

    mk, n_main = re.subn(
        r"\bint\s+main\s*\(\s*int\s+argc\s*,\s*char\s*\*\s*argv\s*\[\s*\]\s*\)",
        "int rufus_mkntfs_main(int argc, char *argv[])",
        mk,
    )
    if n_main == 0:
        mk, n_main = re.subn(
            r"\bint\s+main\s*\(\s*int\s+argc\s*,\s*char\s*\*\*\s*argv\s*\)",
            "int rufus_mkntfs_main(int argc, char *argv[])",
            mk,
        )
    assert n_main == 1, f"Expected 1 main() in mkntfs.c, patched {n_main}"

    mk, n_ops = re.subn(r"\bntfs_device_default_io_ops\b", "rufus_ntfs_io_ops", mk)
    assert n_ops >= 1, "Expected ntfs_device_default_io_ops reference in mkntfs.c"

    mk = re.sub(r"(?<!\.)(?<!->)\bstat\s*\(", "rufus_mkntfs_stat(", mk)
    mk = re.sub(r"\bntfs_check_if_mounted\s*\(", "rufus_check_if_mounted(", mk)
    mk = re.sub(r"\bexit\s*\(", "rufus_mkntfs_exit(", mk)
    mk = re.sub(r"\bntfs_log_set_handler\s*\(", "rufus_noop_log_set_handler(", mk)

    reset_fn = build_reset_statics_fn(mk)
    mk = inject_hooks_include(mk) + reset_fn
    open(mk_path, "w", encoding="utf-8").write(mk)

    # Patch utils.c
    ut_path = os.path.join(out_dir, "utils.c")
    ut = open(ut_path, "r", encoding="utf-8", errors="replace").read()
    ut = re.sub(r"\bntfs_device_default_io_ops\b", "rufus_ntfs_io_ops", ut)
    ut = re.sub(r"(?<!\.)(?<!->)\bstat\s*\(", "rufus_mkntfs_stat(", ut)
    ut = re.sub(r"\bntfs_check_if_mounted\s*\(", "rufus_check_if_mounted(", ut)
    ut = re.sub(r"\bexit\s*\(", "rufus_mkntfs_exit(", ut)
    ut = re.sub(r"\bntfs_log_set_handler\s*\(", "rufus_noop_log_set_handler(", ut)
    ut = inject_hooks_include(ut)
    open(ut_path, "w", encoding="utf-8").write(ut)
    print(f"Patched mkntfs.c & utils.c in {out_dir}", flush=True)


def build_android_abi(src_dir, build_root, out_abi_dir, abi, api_level=26):
    out_lib = os.path.join(out_abi_dir, "libntfs-3g.a")
    out_cfg = os.path.join(out_abi_dir, "include", "config.h")
    if os.path.isfile(out_lib) and os.path.isfile(out_cfg):
        print(f"Reusing cached Android {abi} libntfs-3g.a", flush=True)
        return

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

    bdir = os.path.join(build_root, f"build-android-{abi}")
    if os.path.exists(bdir):
        shutil.rmtree(bdir)
    os.makedirs(bdir, exist_ok=True)

    env = os.environ.copy()
    env.update({
        "CC": cc,
        "AR": ar,
        "RANLIB": ranlib,
        "STRIP": strip,
        "CFLAGS": "-fPIC -O2 -D_FILE_OFFSET_BITS=64 -Wno-error=incompatible-function-pointer-types",
        "ac_cv_func_malloc_0_nonnull": "yes",
        "ac_cv_func_realloc_0_nonnull": "yes",
    })

    run_configure(
        [os.path.join(src_dir, "configure"), f"--host={host_triple}"] + CONFIGURE_COMMON_FLAGS,
        cwd=bdir,
        env=env,
    )
    run(["make", "-C", "libntfs-3g", f"-j{os.cpu_count() or 2}"], cwd=bdir, env=env)

    built_lib = os.path.join(bdir, "libntfs-3g", ".libs", "libntfs-3g.a")
    assert os.path.isfile(built_lib), f"Expected {built_lib}"
    os.makedirs(os.path.join(out_abi_dir, "include"), exist_ok=True)
    shutil.copy2(built_lib, out_lib)
    shutil.copy2(os.path.join(bdir, "config.h"), out_cfg)
    generate_compat_header(src_dir, os.path.join(out_abi_dir, "include"))
    print(f"Built Android {abi}: {out_lib} ({os.path.getsize(out_lib)} bytes)", flush=True)


def build_host(src_dir, build_root, prebuilt_host_dir, patched_dir, cpp_dir, host_out_dir):
    out_lib = os.path.join(prebuilt_host_dir, "libntfs-3g.a")
    out_cfg = os.path.join(prebuilt_host_dir, "include", "config.h")

    if not (os.path.isfile(out_lib) and os.path.isfile(out_cfg)):
        bdir = os.path.join(build_root, "build-host")
        if os.path.exists(bdir):
            shutil.rmtree(bdir)
        os.makedirs(bdir, exist_ok=True)
        env = os.environ.copy()
        env.update({"CFLAGS": "-fPIC -O2 -std=gnu11 -D_FILE_OFFSET_BITS=64 -Wno-error=incompatible-pointer-types"})
        run_configure([os.path.join(src_dir, "configure")] + CONFIGURE_COMMON_FLAGS, cwd=bdir, env=env)
        run(["make", "-C", "libntfs-3g", f"-j{os.cpu_count() or 2}"], cwd=bdir, env=env)
        built_lib = os.path.join(bdir, "libntfs-3g", ".libs", "libntfs-3g.a")
        os.makedirs(os.path.join(prebuilt_host_dir, "include"), exist_ok=True)
        shutil.copy2(built_lib, out_lib)
        shutil.copy2(os.path.join(bdir, "config.h"), out_cfg)
        generate_compat_header(src_dir, os.path.join(prebuilt_host_dir, "include"))
        print(f"Built host libntfs-3g.a ({os.path.getsize(out_lib)} bytes)", flush=True)
    else:
        print(f"Reusing cached host libntfs-3g.a", flush=True)
        generate_compat_header(src_dir, os.path.join(prebuilt_host_dir, "include"))

    # Always compile librufusdroid_native.so so edits to cpp/*.c take effect immediately
    java_home = os.environ.get("JAVA_HOME")
    if not java_home:
        java_bin = shutil.which("java")
        if java_bin:
            java_home = os.path.dirname(os.path.dirname(os.path.realpath(java_bin)))
    if not java_home or not os.path.isfile(os.path.join(java_home, "include", "jni.h")):
        raise RuntimeError(f"Could not locate JNI headers under JAVA_HOME={java_home}")

    os.makedirs(host_out_dir, exist_ok=True)
    so_path = os.path.join(host_out_dir, "librufusdroid_native.so")
    includes = [
        f"-I{cpp_dir}",
        f"-I{os.path.join(prebuilt_host_dir, 'include')}",
        f"-I{os.path.join(src_dir, 'include', 'ntfs-3g')}",
        f"-I{patched_dir}",
        f"-I{os.path.join(java_home, 'include')}",
        f"-I{os.path.join(java_home, 'include', 'linux')}",
    ]
    sources = [
        os.path.join(cpp_dir, "rufus_block_io.c"),
        os.path.join(cpp_dir, "ntfs_jni.c"),
    ] + [os.path.join(patched_dir, f) for f in MKNTFS_FILES]

    cmd = (
        ["gcc", "-shared", "-fPIC", "-g", "-O1", "-fno-omit-frame-pointer", "-std=gnu11", "-DHAVE_CONFIG_H", "-D_FILE_OFFSET_BITS=64",
         "-Wno-pointer-sign", "-Wno-sign-compare", "-Wno-deprecated-declarations", "-Wno-format-security",
         "-Wno-address-of-packed-member", "-Wno-discarded-qualifiers",
         "-Wno-error=incompatible-pointer-types", "-Wno-error=implicit-function-declaration", "-Wno-error=int-conversion",
         "-Wl,--no-undefined"]
        + includes
        + sources
        + [out_lib, "-lpthread", "-o", so_path]
    )
    run(cmd)
    print(f"Built host JNI library: {so_path} ({os.path.getsize(so_path)} bytes)", flush=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--android-abi", action="append", default=[], help="Android ABI(s) to build, e.g. arm64-v8a")
    parser.add_argument("--host-out", default="", help="Output directory for host librufusdroid_native.so")
    parser.add_argument("--api-level", type=int, default=26)
    args = parser.parse_args()

    repo_root = os.getcwd()
    cpp_dir = os.path.join(repo_root, "app", "src", "main", "cpp")
    prebuilt_dir = os.path.join(cpp_dir, "prebuilt")
    src_dir = os.path.join(prebuilt_dir, "src", "ntfs-3g")
    patched_dir = os.path.join(prebuilt_dir, "patched_ntfsprogs")
    cache_dir = os.environ.get("NTFS3G_CACHE_DIR", os.path.expanduser("~/.cache/rufusdroid-native"))
    build_root = os.environ.get("NTFS3G_BUILD_DIR", "/tmp/ntfs3g-build")

    ensure_source(cache_dir, src_dir)
    prepare_patched_ntfsprogs(src_dir, patched_dir)

    for abi in args.android_abi:
        build_android_abi(src_dir, build_root, os.path.join(prebuilt_dir, abi), abi, api_level=args.api_level)

    if args.host_out:
        build_host(
            src_dir,
            build_root,
            os.path.join(prebuilt_dir, "host-x86_64"),
            patched_dir,
            cpp_dir,
            os.path.abspath(args.host_out),
        )


if __name__ == "__main__":
    main()
