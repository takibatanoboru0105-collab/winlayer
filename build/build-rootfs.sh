#!/usr/bin/env bash
# WinLayer rootfs build pipeline (M1 skeleton)
# Base: Ubuntu 24.04 LTS arm64 (ubuntu-base tarball, pinned + sha256 verified)
# Output: out/rootfs/ (tree) and out/rootfs.txz (packed) + out/manifest.json
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT="$PWD"
CACHE="$ROOT/components/cache"
OUT="$ROOT/out"
mkdir -p "$CACHE" "$OUT"

UBUNTU_VER="24.04.5"
UBUNTU_FILE="ubuntu-base-${UBUNTU_VER}-base-arm64.tar.gz"
UBUNTU_URL="https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/${UBUNTU_FILE}"
UBUNTU_SHA256="a91d5a93010193712d346d761372b7c9db6dfcf093893161c64ca107f05914f2"

echo "== [1/4] fetch base =="
if [ ! -f "$CACHE/$UBUNTU_FILE" ]; then
  curl -L -o "$CACHE/$UBUNTU_FILE" "$UBUNTU_URL"
fi
echo "$UBUNTU_SHA256  $CACHE/$UBUNTU_FILE" | sha256sum -c -

echo "== [2/4] extract base =="
rm -rf "$OUT/rootfs"
mkdir -p "$OUT/rootfs"
tar -xzf "$CACHE/$UBUNTU_FILE" -C "$OUT/rootfs"

echo "== [3/4] install components =="
# TODO(M1): fill in from INSPECTION.md adaptation requirements:
#  - runners:  components/xow64/*.tar.xz      -> /opt/runners/xow64
#              components/proton-wine/*.wcp   -> /opt/runners/proton
#  - driver:   components/turnip/*.adpkg.zip  -> host-side (app assets, NOT rootfs)
#  - DXVK 3.2 dlls -> /opt/dxvk
#  - env/locale/prefix skeleton, ICD config for host-loaded Turnip
echo "  (stages pending INSPECTION.md)"

echo "== [4/4] pack =="
tar -C "$OUT" -cJf "$OUT/rootfs.txz" rootfs
cat > "$OUT/manifest.json" <<JSON
{
  "base": "ubuntu-base ${UBUNTU_VER} arm64",
  "base_sha256": "$UBUNTU_SHA256",
  "built_utc": "$(date -u +%Y-%m-%dT%H:%M:%SZ)"
}
JSON
echo "done: $OUT/rootfs.txz"
