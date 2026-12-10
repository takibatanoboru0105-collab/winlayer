#!/usr/bin/env bash
# WinLayer rootfs build pipeline
# Base: Ubuntu 24.04 LTS arm64 (ubuntu-base tarball, pinned + sha256 verified)
# Runner A: xow64 Wine 10.12 (x86_64) under Box64 v0.4.4 (SD8G2-profile cross build)
# Output: out/rootfs/ (tree) and out/rootfs.txz (packed) + out/manifest.json
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT="$PWD"
COMP="$ROOT/components"
CACHE="$COMP/cache"
OUT="$ROOT/out"
TAR="tar --no-same-owner"
mkdir -p "$CACHE" "$OUT"

UBUNTU_VER="24.04.5"
UBUNTU_FILE="ubuntu-base-${UBUNTU_VER}-base-arm64.tar.gz"
UBUNTU_URL="https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/${UBUNTU_FILE}"
UBUNTU_SHA256="a91d5a93010193712d346d761372b7c9db6dfcf093893161c64ca107f05914f2"

echo "== [1/7] fetch base =="
if [ ! -f "$CACHE/$UBUNTU_FILE" ]; then
  curl -L -o "$CACHE/$UBUNTU_FILE" "$UBUNTU_URL"
fi
echo "$UBUNTU_SHA256  $CACHE/$UBUNTU_FILE" | sha256sum -c -

echo "== [2/7] extract base =="
rm -rf "$OUT/rootfs"
mkdir -p "$OUT/rootfs"
$TAR -xzf "$CACHE/$UBUNTU_FILE" -C "$OUT/rootfs"

echo "== [3/7] box64 + x86 userland =="
# Box64 binary (cross-built, see build/build-box64.sh)
install -m755 "$CACHE/box64-build/box64" "$OUT/rootfs/usr/local/bin/box64"
# Official Box64 x86_64/i386 library bundles (extract at rootfs root)
$TAR -xzf "$CACHE/box64-bundle-x86-libs-v0.4.4.tar.gz" -C "$OUT/rootfs"
$TAR -xzf "$CACHE/box64-bundle-x86-pkgs-v0.4.4.tar.gz" -C "$OUT/rootfs"

echo "== [4/7] wine (runner A) + dxvk =="
mkdir -p "$OUT/rootfs/opt/wine"
$TAR -xJf "$COMP/xow64/xow64-wine-10.12-staging.tar.xz" -C "$OUT/rootfs/opt/wine" --strip-components=2
# xow64_wine_patch overlay is applied to the prefix at first run, not baked here.
mkdir -p "$OUT/rootfs/opt/dxvk"
# DXVK 2.7.1, not 3.2: 3.2 requires VK_KHR_load_store_op_none, which the
# Ubuntu noble Mesa 24.0.5 Lavapipe used for the M1 proof does not expose
# (verified on device 2026-12-10; PUKEY reached its language-select screen
# with 2.7.1). Revisit 3.2 once the Turnip (newer Mesa) ICD is in place.
$TAR -xzf "$COMP/dxvk-2.7.1.tar.gz" -C "$OUT/rootfs/opt/dxvk" --strip-components=1

echo "== [5/7] x86_64 graphics pack (Alma 9 RPMs: X11/Mesa/Vulkan loader/Lavapipe) =="
python3 "$ROOT/build/fetch-gfx-x86_64.py" "$OUT/rootfs"

echo "== [6/7] aarch64 X stack (Xvfb + Mesa llvmpipe debs) =="
bash "$ROOT/build/fetch-x-arm64.sh" "$OUT/rootfs"
# xow64 wineserver has the Termux tmp path compiled in; it must exist in the guest.
mkdir -p "$OUT/rootfs/data/data/com.termux/files/usr/tmp"

echo "== [7/7] winlayer config + pack =="
mkdir -p "$OUT/rootfs/opt/winlayer"
cat > "$OUT/rootfs/opt/winlayer/env.sh" <<'EOS'
# WinLayer guest environment (Runner A)
export WINEARCH=win64
export WINEPREFIX=${WINEPREFIX:-/root/.wine}
export BOX64_LD_LIBRARY_PATH=/usr/lib/box64-x86_64-linux-gnu:/usr/lib64:/opt/wine/lib
export BOX64_DYNAREC=1
export PATH=/opt/wine/bin:/usr/local/bin:$PATH
# Vulkan ICD is injected host-side (AdrenoTools / Purple Turnip T-30);
# the harness app sets VK_ICD_FILENAMES at launch.
EOS
cat > "$OUT/rootfs/opt/winlayer/smoke.sh" <<'EOS'
#!/bin/sh
# M1 smoke test: wine version via box64
. /opt/winlayer/env.sh
echo "box64: $(box64 --version 2>&1 | head -1)"
echo "wine:  $(box64 /opt/wine/bin/wine --version 2>&1 | head -1)"
EOS
chmod +x "$OUT/rootfs/opt/winlayer/smoke.sh"

$TAR -C "$OUT" -cJf "$OUT/rootfs.txz" rootfs
cat > "$OUT/manifest.json" <<JSON
{
  "base": "ubuntu-base ${UBUNTU_VER} arm64",
  "base_sha256": "$UBUNTU_SHA256",
  "box64": "v0.4.4 (SD8G2 profile cross build)",
  "wine_runner_a": "xow64 wine 10.12-staging (x86_64)",
  "dxvk": "3.2",
  "built_utc": "$(date -u +%Y-%m-%dT%H:%M:%SZ)"
}
JSON
echo "done: $OUT/rootfs.txz ($(du -h "$OUT/rootfs.txz" | cut -f1))"
