#!/usr/bin/env python3
"""Prepare an aarch64 sysroot for cross-building Mesa (freedreno/Turnip):
copy runtime libs from the WinLayer rootfs, then resolve + extract the
-dev debs (and their Depends closure) from Ubuntu noble arm64 indices.
"""
import gzip
import os
import re
import shutil
import subprocess
import sys
import urllib.request

BASE = os.path.expanduser("~/workspace/winlayer")
SYSROOT = os.path.join(BASE, "build", "sysroot")
ROOTFS = os.path.join(BASE, "out", "rootfs")
CACHE = os.path.join(BASE, "components", "cache", "debs-dev")
PORTS = "https://ports.ubuntu.com/ubuntu-ports/"

WANT = [
    "libdrm-dev", "libexpat1-dev", "libxcb1-dev", "libxcb-dri3-dev",
    "libxcb-present-dev", "libxcb-randr0-dev", "libxcb-shm0-dev",
    "libxcb-sync-dev", "libxcb-xfixes0-dev", "libxcb-xinput-dev",
    "libx11-dev", "libx11-xcb-dev", "libxext-dev", "libxfixes-dev",
    "libxshmfence-dev", "libzstd-dev", "libxml2-dev", "libxrandr-dev",
    "libxxf86vm-dev", "zlib1g-dev", "libelf-dev", "libudev-dev",
    "libwayland-dev", "libffi-dev", "libncurses-dev", "libatomic1",
]

def load_index():
    pkgs = {}
    for comp in ("main", "universe"):
        cache = os.path.join(CACHE, f"noble-{comp}.gz")
        if not os.path.exists(cache):
            os.makedirs(CACHE, exist_ok=True)
            urllib.request.urlretrieve(
                PORTS + f"dists/noble/{comp}/binary-arm64/Packages.gz", cache)
        txt = gzip.open(cache, "rt", encoding="utf-8", errors="ignore").read()
        for para in txt.split("\n\n"):
            m = re.search(r"^Package: (\S+)$", para, re.M)
            if not m:
                continue
            fn = re.search(r"^Filename: (.+)$", para, re.M)
            dep = re.search(r"^Depends: (.+)$", para, re.M)
            pkgs[m.group(1)] = (fn.group(1) if fn else None,
                                dep.group(1) if dep else "")
    return pkgs

def resolve(pkgs, want):
    seen, queue = set(), list(want)
    while queue:
        name = queue.pop()
        if name in seen:
            continue
        seen.add(name)
        if name not in pkgs:
            print("  !! not in index:", name)
            continue
        for part in pkgs[name][1].split(","):
            dep = part.strip().split("|")[0].strip()
            dep = re.sub(r"\s*\(.*\)$", "", dep).strip()
            dep = dep.replace(":any", "").replace(":native", "")
            if dep and dep not in seen:
                queue.append(dep)
    return seen

def main():
    os.makedirs(CACHE, exist_ok=True)
    if os.path.exists(SYSROOT):
        shutil.rmtree(SYSROOT)
    # Runtime libs from the rootfs (headers come from -dev debs).
    for sub in ("usr/lib/aarch64-linux-gnu", "lib/aarch64-linux-gnu",
                "usr/lib/gcc/aarch64-linux-gnu", "usr/share/pkgconfig"):
        src = os.path.join(ROOTFS, sub)
        if os.path.isdir(src):
            shutil.copytree(src, os.path.join(SYSROOT, sub), symlinks=True)
    os.makedirs(os.path.join(SYSROOT, "usr/include"), exist_ok=True)
    print("sysroot runtime libs copied")

    pkgs = load_index()
    names = resolve(pkgs, WANT)
    print(f"resolved {len(names)} packages")
    got = 0
    for name in sorted(names):
        fn = pkgs.get(name, (None,))[0]
        if not fn:
            continue
        local = os.path.join(CACHE, os.path.basename(fn))
        if not os.path.exists(local):
            try:
                urllib.request.urlretrieve(PORTS + fn, local)
            except Exception as e:
                print("  download failed", name, e)
                continue
        # Extract data.tar.* into sysroot (skip maintainer scripts).
        subprocess.run(["dpkg-deb", "-x", local, SYSROOT],
                       capture_output=True)
        got += 1
    print(f"extracted {got} debs into {SYSROOT}")
    # libatomic dev symlink (meson find_library)
    la = os.path.join(SYSROOT, "usr/lib/aarch64-linux-gnu/libatomic.so")
    if not os.path.exists(la):
        os.symlink("libatomic.so.1", la)
    # ld-linux at the path libc.so script expects
    ld = os.path.join(SYSROOT, "lib/ld-linux-aarch64.so.1")
    if not os.path.exists(ld):
        os.makedirs(os.path.dirname(ld), exist_ok=True)
        os.symlink("../usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1", ld)
    # Rewrite absolute paths in linker scripts (ASCII .so files only)
    import glob
    for f in glob.glob(os.path.join(SYSROOT, "usr/lib/aarch64-linux-gnu/*.so")):
        try:
            txt = open(f, encoding="ascii").read()
        except (UnicodeDecodeError, IsADirectoryError):
            continue
        if "GROUP" in txt or "INPUT" in txt:
            txt = txt.replace("/usr/lib/aarch64-linux-gnu/",
                              SYSROOT + "/usr/lib/aarch64-linux-gnu/")
            txt = txt.replace(" /lib/aarch64-linux-gnu/",
                              " " + SYSROOT + "/lib/aarch64-linux-gnu/")
            txt = txt.replace("(/lib/aarch64-linux-gnu/",
                              "(" + SYSROOT + "/lib/aarch64-linux-gnu/")
            txt = txt.replace("/lib/ld-linux-aarch64.so.1",
                              SYSROOT + "/lib/ld-linux-aarch64.so.1")
            open(f, "w").write(txt)
            print("  linker script fixed:", os.path.basename(f))

if __name__ == "__main__":
    main()
