#!/usr/bin/env python3
"""Fetch AlmaLinux 9 x86_64 graphics RPMs and install them into the rootfs.

The Box64 bundles ship core system libs only; Wine's X11/Vulkan/GL unix
drivers need x86_64 libX11, Mesa, the Vulkan loader and Lavapipe. Alma 9
matches the bundle's el9 glibc 2.34. Pure-python RPM extraction (no rpm2cpio
on this VM): parse lead + headers, decompress the cpio payload.
"""
import gzip
import io
import lzma
import os
import re
import struct
import sys
import urllib.request
import xml.etree.ElementTree as ET

import zstandard

BASE = "https://repo.almalinux.org/almalinux/9"
REPOS = ["BaseOS", "AppStream"]
CACHE = os.path.expanduser("~/workspace/winlayer/components/cache/rpms")
WANT = [
    "libX11", "libxcb", "libXau", "libXext", "libXrender", "libXrandr",
    "libXi", "libXcursor", "libXfixes", "libXxf86vm", "libXdamage",
    "libxshmfence", "freetype", "mesa-libGL", "mesa-libEGL", "mesa-libgbm",
    "mesa-dri-drivers", "mesa-vulkan-drivers", "libglvnd", "libglvnd-glx",
    "libglvnd-egl", "vulkan-loader", "libdrm", "llvm-libs", "libedit", "libelf",
    "libpciaccess", "libwayland-client", "libwayland-server", "libffi",
    "expat", "libxml2", "zlib", "libstdc++", "libgcc", "libzstd", "xz-libs",
    "spirv-tools-libs", "libX11-xcb", "bzip2-libs", "systemd-libs", "libcap",
    "elfutils-libelf",
]


def fetch(url, dest=None):
    req = urllib.request.Request(url, headers={"User-Agent": "winlayer-build"})
    with urllib.request.urlopen(req) as r:
        data = r.read()
    if dest:
        with open(dest, "wb") as f:
            f.write(data)
    return data


def repo_primary(repo):
    md = fetch(f"{BASE}/{repo}/x86_64/os/repodata/repomd.xml").decode()
    m = re.search(r'type="primary"[^>]*>.*?href="([^"]+)"', md, re.S)
    raw = fetch(f"{BASE}/{repo}/x86_64/os/{m.group(1)}")
    return gzip.decompress(raw)


def parse_primary(xml_bytes):
    ns = {"m": "http://linux.duke.edu/metadata/common"}
    root = ET.fromstring(xml_bytes)
    out = {}
    for pkg in root.findall("m:package", ns):
        name = pkg.findtext("m:name", namespaces=ns)
        if pkg.findtext("m:arch", namespaces=ns) not in ("x86_64", "noarch"):
            continue
        ver = pkg.find("m:version", ns)
        epoch = ver.get("epoch") or "0"
        key = (int(epoch), ver.get("ver"), ver.get("rel"))
        loc = pkg.find("m:location", ns).get("href")
        if name not in out or key > out[name][0]:
            out[name] = (key, loc)
    return out


def rpm_payload(data):
    assert data[:4] == b"\xed\xab\xee\xdb", "not an rpm"
    off = 96  # lead

    def header(off):
        assert data[off:off + 3] == b"\x8e\xad\xe8", f"bad header at {off}"
        nindex, hsize = struct.unpack(">II", data[off + 8:off + 16])
        return off + 16 + nindex * 16 + hsize

    off = header(off)
    off = (off + 7) & ~7  # signature header is 8-byte aligned
    off = header(off)
    payload = data[off:]
    if payload[:6] == b"\xfd7zXZ\x00":
        return lzma.decompress(payload)
    if payload[:4] == b"\x28\xb5\x2f\xfd":
        return zstandard.ZstdDecompressor().decompress(payload, max_output_size=1 << 31)
    if payload[:2] == b"\x1f\x8b":
        return gzip.decompress(payload)
    return payload  # uncompressed cpio


def extract_cpio(data, dest):
    pos = 0
    files = 0
    while pos < len(data):
        if data[pos:pos + 6] != b"070701":
            break
        hdr = data[pos:pos + 110]
        fields = [int(hdr[6 + i * 8:14 + i * 8], 16) for i in range(13)]
        mode, filesize, namesize = fields[1], fields[6], fields[11]
        name = data[pos + 110:pos + 110 + namesize - 1].decode()
        pos += (110 + namesize + 3) & ~3
        payload = data[pos:pos + filesize]
        pos += (filesize + 3) & ~3
        if name in ("TRAILER!!!", "."):
            break
        target = os.path.join(dest, name.lstrip("/"))
        kind = mode & 0o170000
        if kind == 0o040000:
            os.makedirs(target, exist_ok=True)
        elif kind == 0o120000:
            os.makedirs(os.path.dirname(target), exist_ok=True)
            if os.path.lexists(target):
                os.unlink(target)
            os.symlink(payload.decode(), target)
            files += 1
        elif kind == 0o100000:
            os.makedirs(os.path.dirname(target), exist_ok=True)
            with open(target, "wb") as f:
                f.write(payload)
            os.chmod(target, mode & 0o7777)
            files += 1
    return files


def main():
    rootfs = sys.argv[1]
    os.makedirs(CACHE, exist_ok=True)
    index = {}
    for repo in REPOS:
        print(f"indexing {repo} ...")
        index.update(parse_primary(repo_primary(repo)))
    total = 0
    for name in WANT:
        if name not in index:
            print(f"  MISSING in repos: {name}")
            continue
        href = index[name][1]
        fn = os.path.join(CACHE, os.path.basename(href))
        if not os.path.exists(fn):
            fetch(f"{BASE}/{href.split('/')[0]}/x86_64/os/{href}" if False else
                  f"{BASE}/{REPOS[0]}/x86_64/os/{href}", fn) if False else None
            # href is relative to the repo dir; try both repos
            for repo in REPOS:
                try:
                    fetch(f"{BASE}/{repo}/x86_64/os/{href}", fn)
                    break
                except Exception:
                    continue
        with open(fn, "rb") as f:
            data = f.read()
        n = extract_cpio(rpm_payload(data), rootfs)
        total += n
        print(f"  {name}: {n} files")
    print(f"installed {total} files into {rootfs}")


if __name__ == "__main__":
    main()
