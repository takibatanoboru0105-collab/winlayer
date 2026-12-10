#!/bin/bash
# Cross-build Mesa freedreno (Turnip) with KGSL KMD for aarch64 glibc,
# to run inside the WinLayer guest rootfs against /dev/kgsl-3d0.
set -e
cd "$(dirname "$0")"
BASE="$(cd .. && pwd)"
SYSROOT="$BASE/build/sysroot"
TC="$BASE/components/cache/toolchain/bin"
export PATH="$HOME/.local/bin:$TC:$BASE/build/glslang/usr/bin:$BASE/build/hosttools/usr/bin:$PATH"
export PYTHONPATH="$HOME/.local/lib/python3.12/site-packages"
export BISON_PKGDATADIR="$BASE/build/hosttools/usr/share/bison"
export M4="$BASE/build/hosttools/usr/bin/m4"

cat > cross-aarch64.txt <<EOF
[binaries]
c = '$TC/aarch64-none-linux-gnu-gcc'
cpp = '$TC/aarch64-none-linux-gnu-g++'
ar = '$TC/aarch64-none-linux-gnu-ar'
strip = '$TC/aarch64-none-linux-gnu-strip'
pkg-config = 'pkg-config'

[built-in options]
c_args = ['-I$SYSROOT/usr/include', '-I$SYSROOT/usr/include/aarch64-linux-gnu']
cpp_args = ['-I$SYSROOT/usr/include', '-I$SYSROOT/usr/include/aarch64-linux-gnu']
c_link_args = ['-L$SYSROOT/usr/lib/aarch64-linux-gnu', '-L$SYSROOT/lib/aarch64-linux-gnu', '-Wl,-rpath-link,$SYSROOT/usr/lib/aarch64-linux-gnu:$SYSROOT/lib/aarch64-linux-gnu']
cpp_link_args = ['-L$SYSROOT/usr/lib/aarch64-linux-gnu', '-L$SYSROOT/lib/aarch64-linux-gnu', '-Wl,-rpath-link,$SYSROOT/usr/lib/aarch64-linux-gnu:$SYSROOT/lib/aarch64-linux-gnu']

[properties]
sys_root = '$SYSROOT'
pkg_config_libdir = '$SYSROOT/usr/lib/aarch64-linux-gnu/pkgconfig:$SYSROOT/usr/share/pkgconfig:$SYSROOT/usr/lib/pkgconfig'

[host_machine]
system = 'linux'
cpu_family = 'aarch64'
cpu = 'aarch64'
endian = 'little'
EOF

export PKG_CONFIG_SYSROOT_DIR="$SYSROOT"
export PKG_CONFIG_LIBDIR="$SYSROOT/usr/lib/aarch64-linux-gnu/pkgconfig:$SYSROOT/usr/share/pkgconfig:$SYSROOT/usr/lib/pkgconfig"
export PKG_CONFIG_PATH=""

rm -rf mesa-build
meson setup mesa-build mesa-25.2.6 \
  --cross-file cross-aarch64.txt \
  --prefix=/usr \
  --libdir=lib/aarch64-linux-gnu \
  -Dbuildtype=release \
  -Dplatforms=x11 \
  -Dvulkan-drivers=freedreno \
  -Dfreedreno-kmds=kgsl \
  -Dgallium-drivers= \
  -Dllvm=disabled \
  -Degl=disabled \
  -Dgbm=disabled \
  -Dglx=disabled \
  -Dopengl=false \
  -Dshared-glapi=disabled \
  -Dvalgrind=disabled \
  -Dlibunwind=disabled \
  -Dlmsensors=disabled \
  -Dbuild-tests=false \
  -Dvulkan-layers= \
  -Dtools= \
  -Dperfetto=false \
  -Dmicrosoft-clc=disabled \
  -Dvideo-codecs= \
  -Dteflon=false
ninja -C mesa-build
echo MESA_BUILD_OK
ls -la mesa-build/src/freedreno/vulkan/libvulkan_freedreno.so
