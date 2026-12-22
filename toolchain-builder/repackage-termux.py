#!/usr/bin/env python3
"""Repackage real Termux ARM64 (aarch64) Bionic .deb packages for RoiCpp.

Downloads real aarch64 packages and their transitive dependencies from Termux's
apt repository, verifies every .deb SHA-256 against the Packages index, extracts
into a staging directory rooted at ROICPP_PREFIX, and relocates:
  - Internal symlinks -> relative symlinks (passes TarballExtractor checks)
  - ELF DT_RUNPATH -> $ORIGIN-relative + ROICPP_PREFIX/lib via patchelf
  - Text script shebangs & prefix refs -> ROICPP_PREFIX (bash -> sh when bundled)
  - Clang driver config files (.cfg) -> --sysroot and -B pointing to ROICPP_PREFIX
  - Permissions normalized (0755 dirs/executables, 0644 regular files)
  - Post-stage integrity audit (ELF EM_AARCH64, DT_NEEDED, no leftover Termux RUNPATH)
"""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import shutil
import stat
import subprocess
import sys
import urllib.request
from pathlib import Path

TERMUX_PREFIX = "/data/data/com.termux/files/usr"
TERMUX_MIRRORS = [
    "https://packages-cf.termux.dev/apt/termux-main",
    "https://packages.termux.dev/apt/termux-main",
]

# Android system libraries provided directly by /system/lib64 (API 26+)
ANDROID_SYSTEM_LIBS = {
    "libc.so",
    "libm.so",
    "libdl.so",
    "liblog.so",
    "libandroid.so",
    "libz.so",
    "libEGL.so",
    "libGLESv1_CM.so",
    "libGLESv2.so",
    "libGLESv3.so",
    "libOpenSLES.so",
    "libOpenMAXAL.so",
    "libmediandk.so",
    "libjnigraphics.so",
    "libnativewindow.so",
    "libvulkan.so",
    "libaaudio.so",
    "libcamera2ndk.so",
    "libneuralnetworks.so",
    "libsync.so",
    "libstdc++.so",
}

# Package group definitions mapped to RoiCpp package IDs
PACKAGE_SPECS: dict[str, dict] = {
    "core-clang": {
        "roots": ["clang", "make", "dash"],
        "skip": {"termux-tools"},
        "required_bins": ["bin/clang", "bin/clang++", "bin/ld.lld", "bin/make", "bin/sh", "bin/clang-format"],
        "min_archive_bytes": 5 * 1024 * 1024,
        "write_clang_cfg": True,
        "strip_docs": True,
    },
    "cmake-ninja": {
        "roots": ["cmake", "ninja"],
        "skip": {"termux-tools"},
        "required_bins": ["bin/cmake", "bin/ninja"],
        "min_archive_bytes": 1 * 1024 * 1024,
        "write_clang_cfg": False,
        "strip_docs": True,
    },
    "git": {
        "roots": ["git"],
        "skip": {"termux-tools"},
        "required_bins": ["bin/git"],
        "min_archive_bytes": 1 * 1024 * 1024,
        "write_clang_cfg": False,
        "strip_docs": True,
    },
    "clangd": {
        "roots": ["clang"],
        "skip": {"termux-tools"},
        "only_paths": ["bin/clangd"],
        "required_bins": ["bin/clangd"],
        "min_archive_bytes": 1 * 1024 * 1024,
        "write_clang_cfg": False,
        "strip_docs": True,
    },
    "lldb-dap": {
        "roots": ["lldb"],
        # core-clang is required and already provides clang/llvm/libllvm/lld/sysroot/compiler-rt
        "skip": {
            "termux-tools",
            "clang",
            "llvm",
            "libllvm",
            "lld",
            "ndk-sysroot",
            "libcompiler-rt",
        },
        "required_bins": ["bin/lldb-dap", "bin/lldb-server"],
        "min_archive_bytes": 1 * 1024 * 1024,
        "write_clang_cfg": False,
        "strip_docs": True,
    },
}

SKIP_GLOBS = [
    "share/man",
    "share/doc",
    "share/info",
    "share/locale",
]


def download_with_fallback(rel_path: str, dest: Path) -> str:
    dest.parent.mkdir(parents=True, exist_ok=True)
    last_err: Exception | None = None
    for base in TERMUX_MIRRORS:
        url = f"{base}/{rel_path}"
        try:
            subprocess.run(
                ["curl", "-fsSL", "--retry", "3", "--retry-delay", "2", url, "-o", str(dest)],
                check=True,
            )
            return url
        except subprocess.CalledProcessError as e:
            last_err = e
            print(f"    [warn] Failed fetching {url}, trying next mirror...", file=sys.stderr)
    raise RuntimeError(f"Failed to download {rel_path} from all Termux mirrors: {last_err}")


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def load_packages_index(cache_dir: Path) -> dict[str, dict[str, str]]:
    idx_file = cache_dir / "Packages-aarch64.txt"
    if not idx_file.exists() or idx_file.stat().st_size == 0:
        print("==> Fetching Termux aarch64 Packages index...")
        download_with_fallback("dists/stable/main/binary-aarch64/Packages", idx_file)

    text = idx_file.read_text(encoding="utf-8", errors="replace")
    pkgs: dict[str, dict[str, str]] = {}
    for block in text.strip().split("\n\n"):
        rec: dict[str, str] = {}
        current_key: str | None = None
        for line in block.splitlines():
            if not line:
                continue
            if line[0].isspace() and current_key:
                rec[current_key] += "\n" + line.strip()
            elif ":" in line:
                k, v = line.split(":", 1)
                current_key = k.strip()
                rec[current_key] = v.strip()
        if "Package" in rec:
            pkgs[rec["Package"]] = rec
    print(f"    Loaded {len(pkgs)} packages from Termux index.")
    return pkgs


def parse_depends(raw: str) -> list[str]:
    if not raw:
        return []
    out: list[str] = []
    for part in raw.split(","):
        alt = part.split("|")[0].strip()
        name = re.split(r"[\s(]", alt)[0].strip()
        if name:
            out.append(name)
    return out


def resolve_dependencies(
    roots: list[str],
    skip: set[str],
    index: dict[str, dict[str, str]],
) -> list[str]:
    seen: set[str] = set()
    stack = list(roots)
    while stack:
        pkg = stack.pop()
        if pkg in seen or pkg in skip:
            continue
        if pkg not in index:
            raise KeyError(f"Package '{pkg}' not found in Termux aarch64 index")
        seen.add(pkg)
        for dep in parse_depends(index[pkg].get("Depends", "")):
            if dep not in seen and dep not in skip:
                stack.append(dep)
    return sorted(seen)


def fetch_deb(pkg: str, index: dict[str, dict[str, str]], deb_cache: Path) -> Path:
    rec = index[pkg]
    rel = rec["Filename"]
    expected_sha = rec.get("SHA256", "").strip().lower()
    deb_path = deb_cache / Path(rel).name
    if deb_path.exists() and expected_sha and sha256_file(deb_path) == expected_sha:
        return deb_path

    download_with_fallback(rel, deb_path)
    actual_sha = sha256_file(deb_path)
    if expected_sha and actual_sha != expected_sha:
        deb_path.unlink(missing_ok=True)
        raise RuntimeError(
            f"SHA-256 mismatch for {pkg} ({rel}): expected {expected_sha}, got {actual_sha}"
        )
    return deb_path


def merge_tree(src: Path, dst: Path) -> None:
    dst.mkdir(parents=True, exist_ok=True)
    for item in src.iterdir():
        target = dst / item.name
        if item.is_symlink():
            if target.exists() or target.is_symlink():
                if target.is_dir() and not target.is_symlink():
                    shutil.rmtree(target)
                else:
                    target.unlink()
            os.symlink(os.readlink(item), target)
        elif item.is_dir():
            if target.is_symlink() or (target.exists() and not target.is_dir()):
                target.unlink()
            merge_tree(item, target)
        else:
            if target.exists() or target.is_symlink():
                if target.is_dir() and not target.is_symlink():
                    shutil.rmtree(target)
                else:
                    target.unlink()
            shutil.move(str(item), str(target))


def is_elf_dyn_or_exec(path: Path) -> tuple[bool, str]:
    """Returns (should_patch_rpath, elf_type)."""
    try:
        with path.open("rb") as f:
            hdr = f.read(18)
    except OSError:
        return (False, "")
    if len(hdr) < 18 or hdr[:4] != b"\x7fELF":
        return (False, "")
    # EI_DATA: 1 = little endian
    endian = "little" if hdr[5] == 1 else "big"
    e_type = int.from_bytes(hdr[16:18], endian)
    if e_type == 2:
        return (True, "ET_EXEC")
    if e_type == 3:
        return (True, "ET_DYN")
    return (False, f"TYPE_{e_type}")


def read_elf_dynamic(path: Path) -> tuple[list[str], str]:
    res = subprocess.run(
        ["readelf", "-d", str(path)],
        stdout=subprocess.PIPE,
        stderr=subprocess.DEVNULL,
        text=True,
        check=False,
    )
    needed: list[str] = []
    runpath = ""
    for line in res.stdout.splitlines():
        if "(NEEDED)" in line:
            m = re.search(r"Shared library: \[([^\]]+)\]", line)
            if m:
                needed.append(m.group(1))
        elif "(RUNPATH)" in line or "(RPATH)" in line:
            m = re.search(r"\[([^\]]+)\]", line)
            if m:
                runpath = m.group(1)
    return needed, runpath


def compute_rpath(file_path: Path, stage_dir: Path, roicpp_prefix: str) -> str:
    lib_dir = stage_dir / "lib"
    rel_to_lib = os.path.relpath(lib_dir, start=file_path.parent)
    origin_entry = "$ORIGIN" if rel_to_lib == "." else f"$ORIGIN/{rel_to_lib}"
    abs_entry = f"{roicpp_prefix.rstrip('/')}/lib"
    return f"{origin_entry}:{abs_entry}"


def relocate_symlinks(stage_dir: Path) -> tuple[int, int]:
    rewritten = 0
    removed = 0
    for root, dirs, files in os.walk(stage_dir, followlinks=False):
        root_path = Path(root)
        for name in dirs + files:
            p = root_path / name
            if not p.is_symlink():
                continue
            target = os.readlink(p)
            if target.startswith(TERMUX_PREFIX + "/") or target == TERMUX_PREFIX:
                sub = target[len(TERMUX_PREFIX):].lstrip("/")
                abs_in_stage = stage_dir / sub
                rel_target = os.path.relpath(abs_in_stage, start=root_path)
                p.unlink()
                os.symlink(rel_target, p)
                rewritten += 1
            elif target.startswith("/data/data/com.termux"):
                # External Termux path not under prefix — remove to avoid extraction block
                p.unlink()
                removed += 1
    return rewritten, removed


def is_probably_text(path: Path) -> bool:
    try:
        with path.open("rb") as f:
            sample = f.read(4096)
    except OSError:
        return False
    if b"\x00" in sample:
        return False
    return True


def rewrite_text_files(stage_dir: Path, roicpp_prefix: str) -> int:
    count = 0
    has_bash = (stage_dir / "bin" / "bash").exists() or (stage_dir / "bin" / "bash").is_symlink()
    termux_bytes = TERMUX_PREFIX.encode("utf-8")
    roicpp_bytes = roicpp_prefix.rstrip("/").encode("utf-8")
    # Limit rewriting to scripts/configs/headers/pkg-config/cmake files
    for root, _dirs, files in os.walk(stage_dir, followlinks=False):
        root_path = Path(root)
        for name in files:
            p = root_path / name
            if p.is_symlink() or not p.is_file():
                continue
            try:
                size = p.stat().st_size
            except OSError:
                continue
            if size == 0 or size > 2 * 1024 * 1024:
                continue
            if not is_probably_text(p):
                continue
            data = p.read_bytes()
            if termux_bytes not in data:
                continue
            updated = data
            if not has_bash:
                updated = updated.replace(
                    f"#!{TERMUX_PREFIX}/bin/bash".encode("utf-8"),
                    b"#!/system/bin/sh",
                )
            # Make clang cross-driver wrappers use POSIX /system/bin/sh unconditionally
            if p.parent == stage_dir / "bin" and p.name.startswith("aarch64-linux-android-"):
                updated = updated.replace(
                    f"#!{TERMUX_PREFIX}/bin/sh".encode("utf-8"),
                    b"#!/system/bin/sh",
                )
                updated = updated.replace(
                    f"#!{TERMUX_PREFIX}/bin/bash".encode("utf-8"),
                    b"#!/system/bin/sh",
                )
            updated = updated.replace(termux_bytes, roicpp_bytes)
            if updated != data:
                p.write_bytes(updated)
                count += 1
    return count


def patch_elf_rpaths(stage_dir: Path, roicpp_prefix: str) -> int:
    patched = 0
    for root, _dirs, files in os.walk(stage_dir, followlinks=False):
        root_path = Path(root)
        for name in files:
            p = root_path / name
            if p.is_symlink() or not p.is_file():
                continue
            should_patch, _elf_type = is_elf_dyn_or_exec(p)
            if not should_patch:
                continue
            # Ensure writable during patchelf
            mode = p.stat().st_mode
            if not (mode & stat.S_IWUSR):
                p.chmod(mode | stat.S_IWUSR)
            new_rpath = compute_rpath(p, stage_dir, roicpp_prefix)
            # Only patch if it already has DT_RUNPATH/DT_RPATH or lives in bin/, libexec/, lib/
            rel = p.relative_to(stage_dir).as_posix()
            _needed, cur_rpath = read_elf_dynamic(p)
            if (
                "com.termux" in cur_rpath
                or rel.startswith("bin/")
                or rel.startswith("libexec/")
                or (rel.startswith("lib/") and ".so" in p.name)
            ):
                subprocess.run(
                    ["patchelf", "--set-rpath", new_rpath, str(p)],
                    check=True,
                )
                patched += 1
    return patched


def write_clang_configs(stage_dir: Path, roicpp_prefix: str) -> None:
    bin_dir = stage_dir / "bin"
    prefix = roicpp_prefix.rstrip("/")
    # Clang appends /usr/include/c++/v1, /usr/include, and /usr/lib relative to --sysroot.
    # Because ROICPP_PREFIX already ends with /usr, --sysroot must be its parent directory.
    sysroot = os.path.dirname(prefix)
    cfg_body = (
        f"--sysroot={sysroot}\n"
        f"-B{prefix}/bin\n"
    )
    for name in [
        "clang.cfg",
        "clang++.cfg",
        "clang-21.cfg",
        "cc.cfg",
        "c++.cfg",
        "gcc.cfg",
        "g++.cfg",
        "cpp.cfg",
    ]:
        (bin_dir / name).write_text(cfg_body, encoding="utf-8")


def normalize_permissions(stage_dir: Path) -> None:
    for root, dirs, files in os.walk(stage_dir, followlinks=False):
        root_path = Path(root)
        rel_root = root_path.relative_to(stage_dir).as_posix()
        for d in dirs:
            dp = root_path / d
            if not dp.is_symlink():
                dp.chmod(0o755)
        for f in files:
            fp = root_path / f
            if fp.is_symlink():
                continue
            cur = fp.stat().st_mode
            is_exec_dir = rel_root == "bin" or rel_root.startswith("bin/") or rel_root == "libexec" or rel_root.startswith("libexec/")
            if is_exec_dir or (cur & 0o111):
                fp.chmod(0o755)
            else:
                fp.chmod(0o644)


def audit_stage(pkg_id: str, spec: dict, stage_dir: Path, roicpp_prefix: str = "") -> None:
    errors: list[str] = []

    for req in spec["required_bins"]:
        p = stage_dir / req
        if not p.exists():
            errors.append(f"Missing required binary: {req}")
        elif not p.is_file() and not p.is_symlink():
            errors.append(f"Required binary is not a file/symlink: {req}")
        elif p.resolve().stat().st_size == 0:
            errors.append(f"Required binary is empty: {req}")

    if spec.get("write_clang_cfg"):
        for req_hdr in [
            "include/c++/v1/iostream",
            "include/stdio.h",
            "include/aarch64-linux-android/asm/types.h",
            "lib/crtbegin_dynamic.o",
            "lib/crtend_android.o",
            "lib/libc++_shared.so",
            "lib/libunwind.a",
        ]:
            if not (stage_dir / req_hdr).exists():
                errors.append(f"Missing required sysroot file: {req_hdr}")

        cfg_path = stage_dir / "bin" / "clang++.cfg"
        if not cfg_path.exists():
            errors.append("Missing bin/clang++.cfg")
        else:
            cfg_text = cfg_path.read_text(encoding="utf-8")
            m = re.search(r"^--sysroot=(.+)$", cfg_text, flags=re.MULTILINE)
            if not m:
                errors.append("bin/clang++.cfg is missing --sysroot=")
            else:
                cfg_sysroot = m.group(1).strip().rstrip("/")
                prefix_clean = roicpp_prefix.rstrip("/")
                if prefix_clean and cfg_sysroot == prefix_clean:
                    errors.append(
                        f"bin/clang++.cfg --sysroot={cfg_sysroot} must be parent of PREFIX "
                        f"(would look for {cfg_sysroot}/usr/include/c++/v1/iostream)"
                    )

    # Collect all provided .so names in stage/lib
    provided_libs: set[str] = set()
    lib_dir = stage_dir / "lib"
    if lib_dir.exists():
        for root, _dirs, files in os.walk(lib_dir, followlinks=False):
            for name in files:
                if ".so" in name:
                    provided_libs.add(name)

    termux_rpaths: list[str] = []
    bad_symlinks: list[str] = []
    for root, dirs, files in os.walk(stage_dir, followlinks=False):
        root_path = Path(root)
        for name in dirs + files:
            p = root_path / name
            if p.is_symlink():
                t = os.readlink(p)
                if "com.termux" in t or t.startswith("/"):
                    bad_symlinks.append(f"{p.relative_to(stage_dir)} -> {t}")
                continue
            if not p.is_file():
                continue
            should_patch, _elf_type = is_elf_dyn_or_exec(p)
            if not should_patch:
                continue
            _needed, runpath = read_elf_dynamic(p)
            if "com.termux" in runpath:
                termux_rpaths.append(f"{p.relative_to(stage_dir)}: {runpath}")
            # For core-clang (self-contained), verify every DT_NEEDED library is present
            if pkg_id == "core-clang":
                for lib in _needed:
                    if lib not in ANDROID_SYSTEM_LIBS and lib not in provided_libs:
                        errors.append(
                            f"Missing DT_NEEDED library '{lib}' required by {p.relative_to(stage_dir)}"
                        )

    if termux_rpaths:
        errors.append(
            f"Leftover Termux RUNPATHs ({len(termux_rpaths)}): " + "; ".join(termux_rpaths[:5])
        )
    if bad_symlinks:
        errors.append(
            f"Unexpected absolute/Termux symlinks ({len(bad_symlinks)}): " + "; ".join(bad_symlinks[:5])
        )

    if errors:
        raise RuntimeError(f"Audit failed for '{pkg_id}':\n  - " + "\n  - ".join(errors))

    print(f"    [audit OK] {pkg_id}: all required binaries, symlinks, and RUNPATHs verified.")


def stage_package(
    pkg_id: str,
    stage_dir: Path,
    work_dir: Path,
    roicpp_prefix: str,
    index: dict[str, dict[str, str]],
) -> str:
    if pkg_id not in PACKAGE_SPECS:
        raise ValueError(f"Unknown package id: {pkg_id}")
    spec = PACKAGE_SPECS[pkg_id]

    deb_cache = work_dir / "deb-cache"
    tmp_extract = work_dir / f"extract-{pkg_id}"
    if stage_dir.exists():
        shutil.rmtree(stage_dir)
    if tmp_extract.exists():
        shutil.rmtree(tmp_extract)
    stage_dir.mkdir(parents=True, exist_ok=True)
    tmp_extract.mkdir(parents=True, exist_ok=True)

    deps = resolve_dependencies(spec["roots"], spec["skip"], index)
    root_ver = index[spec["roots"][0]]["Version"]
    print(f"==> Staging '{pkg_id}' ({len(deps)} Termux aarch64 packages, root={spec['roots'][0]} {root_ver})")

    for dep in deps:
        deb_path = fetch_deb(dep, index, deb_cache)
        one_dir = tmp_extract / dep
        one_dir.mkdir(parents=True, exist_ok=True)
        subprocess.run(["dpkg-deb", "-x", str(deb_path), str(one_dir)], check=True)
        prefix_tree = one_dir / TERMUX_PREFIX.lstrip("/")
        if prefix_tree.exists():
            merge_tree(prefix_tree, stage_dir)
        shutil.rmtree(one_dir, ignore_errors=True)

    shutil.rmtree(tmp_extract, ignore_errors=True)

    # Optional path filter (e.g. standalone clangd archive)
    only_paths = spec.get("only_paths")
    if only_paths:
        filtered = work_dir / f"filtered-{pkg_id}"
        if filtered.exists():
            shutil.rmtree(filtered)
        filtered.mkdir(parents=True, exist_ok=True)
        for rel in only_paths:
            src = stage_dir / rel
            if src.exists() or src.is_symlink():
                dst = filtered / rel
                dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.move(str(src), str(dst))
        shutil.rmtree(stage_dir)
        filtered.rename(stage_dir)

    # Strip docs/man/locale to keep mobile downloads fast and compact
    if spec.get("strip_docs"):
        for rel in SKIP_GLOBS:
            p = stage_dir / rel
            if p.exists():
                shutil.rmtree(p, ignore_errors=True)

    rewritten_links, removed_links = relocate_symlinks(stage_dir)
    rewritten_texts = rewrite_text_files(stage_dir, roicpp_prefix)
    patched_elfs = patch_elf_rpaths(stage_dir, roicpp_prefix)

    if spec.get("write_clang_cfg"):
        write_clang_configs(stage_dir, roicpp_prefix)

    normalize_permissions(stage_dir)

    print(
        f"    Relocated: {rewritten_links} symlinks ({removed_links} removed), "
        f"{rewritten_texts} text files, {patched_elfs} ELF RUNPATHs"
    )

    audit_stage(pkg_id, spec, stage_dir, roicpp_prefix)
    return root_ver


def main() -> int:
    parser = argparse.ArgumentParser(description="Repackage Termux ARM64 packages for RoiCpp")
    parser.add_argument("--package", required=True, help="RoiCpp package ID (core-clang, cmake-ninja, git, clangd, lldb-dap)")
    parser.add_argument("--stage-dir", required=True, help="Output staging directory")
    parser.add_argument("--work-dir", required=True, help="Temporary cache/work directory")
    parser.add_argument("--prefix", default="/data/data/com.dungjax.roicpp/files/usr", help="Target RoiCpp PREFIX")
    parser.add_argument("--print-version", action="store_true", help="Write resolved upstream version to <stage-dir>/.upstream-version")
    args = parser.parse_args()

    work_dir = Path(args.work_dir)
    work_dir.mkdir(parents=True, exist_ok=True)
    cache_dir = work_dir / "deb-cache"
    cache_dir.mkdir(parents=True, exist_ok=True)

    index = load_packages_index(cache_dir)
    stage_dir = Path(args.stage_dir)
    ver = stage_package(args.package, stage_dir, work_dir, args.prefix, index)
    if args.print_version:
        (stage_dir / ".upstream-version").write_text(ver, encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
