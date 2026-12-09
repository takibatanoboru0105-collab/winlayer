#!/usr/bin/env bash
# Cross-build Box64 v0.4.4 for aarch64 (Snapdragon 8 Gen 3 target).
# v0.4.4 has no SD8G3 cmake profile; SD8G2 sets -march=armv9-a+i8mm+sm4+sha3+rcpc
# +crypto+nosve+nosve2, which is a valid subset for SM8650 (ARMv9.2). See COMPONENTS.md.
set -euo pipefail
cd "$(dirname "$0")/.."
CACHE="$PWD/components/cache"
TC="$CACHE/toolchain/bin"
cmake -S "$CACHE/box64-src" -B "$CACHE/box64-build" \
  -DCMAKE_C_COMPILER="$TC/aarch64-none-linux-gnu-gcc" \
  -DCMAKE_CXX_COMPILER="$TC/aarch64-none-linux-gnu-g++" \
  -DSD8G2=1 -DCMAKE_BUILD_TYPE=RelWithDebInfo
make -C "$CACHE/box64-build" -j"$(nproc)"
file "$CACHE/box64-build/box64"
