#!/usr/bin/env bash
# Fetch the pinned Ubuntu noble arm64 .deb set for the X stack (Xvfb + Mesa
# llvmpipe) and extract it into the rootfs. Versions pinned 2026-12-10.
set -euo pipefail
ROOTFS="${1:?usage: fetch-x-arm64.sh <rootfs>}"
POOL=http://ports.ubuntu.com/ubuntu-ports/pool
CACHE="$(dirname "$0")/../components/cache/debs"
mkdir -p "$CACHE"
DEBS="
universe/x/xorg-server/xvfb_21.1.12-1ubuntu1_arm64.deb
main/x/xorg-server/xserver-common_21.1.12-1ubuntu1_all.deb
main/libx/libxfont/libxfont2_2.0.6-1build1_arm64.deb
main/libf/libfontenc/libfontenc1_1.1.8-1build1_arm64.deb
main/p/pixman/libpixman-1-0_0.42.2-1build1_arm64.deb
main/libx/libxau/libxau6_1.0.9-1build6_arm64.deb
main/libx/libxdmcp/libxdmcp6_1.1.3-0ubuntu6_arm64.deb
main/libb/libbsd/libbsd0_0.12.1-1build1_arm64.deb
main/f/freetype/libfreetype6_2.13.2+dfsg-1build3_arm64.deb
main/x/x11-xkb-utils/x11-xkb-utils_7.7+8build2_arm64.deb
main/libx/libxkbfile/libxkbfile1_1.1.0-1build4_arm64.deb
main/x/xkeyboard-config/xkb-data_2.41-2ubuntu1_all.deb
main/libd/libdrm/libdrm2_2.4.120-2build1_arm64.deb
main/libd/libdrm/libdrm-amdgpu1_2.4.120-2build1_arm64.deb
main/libd/libdrm/libdrm-nouveau2_2.4.120-2build1_arm64.deb
main/libd/libdrm/libdrm-radeon1_2.4.120-2build1_arm64.deb
main/m/mesa/libegl-mesa0_24.0.5-1ubuntu1_arm64.deb
main/m/mesa/libgbm1_24.0.5-1ubuntu1_arm64.deb
main/m/mesa/libgl1-mesa-dri_24.0.5-1ubuntu1_arm64.deb
main/m/mesa/libglapi-mesa_24.0.5-1ubuntu1_arm64.deb
main/m/mesa/libglx-mesa0_24.0.5-1ubuntu1_arm64.deb
main/libg/libglvnd/libglvnd0_1.7.0-1build1_arm64.deb
main/libg/libglvnd/libegl1_1.7.0-1build1_arm64.deb
main/h/harfbuzz/libharfbuzz0b_8.3.0-2build2_arm64.deb
main/g/glib2.0/libglib2.0-0t64_2.80.0-6ubuntu1_arm64.deb
main/b/brotli/libbrotli1_1.1.0-2build2_arm64.deb
main/d/dbus/libdbus-1-3_1.14.10-4ubuntu4_arm64.deb
main/libx/libx11/libx11-6_1.8.7-1build1_arm64.deb
main/libx/libx11/libx11-xcb1_1.8.7-1build1_arm64.deb
main/libx/libxcb/libxcb-dri2-0_1.15-1ubuntu2_arm64.deb
main/libx/libxext/libxext6_1.3.4-1build2_arm64.deb
main/x/xfonts-base/xfonts-base_1.0.5+nmu1_all.deb
main/x/xfonts-encodings/xfonts-encodings_1.0.5-0ubuntu2_all.deb
main/x/xfonts-utils/xfonts-utils_7.7+6build3_arm64.deb
main/libp/libpng1.6/libpng16-16t64_1.6.43-5build1_arm64.deb
main/v/vulkan-loader/libvulkan1_1.3.275.0-1build1_arm64.deb
main/m/mesa/mesa-vulkan-drivers_24.0.5-1ubuntu1_arm64.deb
main/libe/libedit/libedit2_3.1-20230828-1build1_arm64.deb
main/w/wayland/libwayland-client0_1.22.0-2.1build1_arm64.deb
main/libx/libxml2/libxml2_2.9.14+dfsg-1.3ubuntu3_arm64.deb
main/libx/libxshmfence/libxshmfence1_1.3-1build5_arm64.deb
main/i/icu/libicu74_74.2-1ubuntu3_arm64.deb
main/libg/libglvnd/libgl1_1.7.0-1build1_arm64.deb
main/libg/libglvnd/libglx0_1.7.0-1build1_arm64.deb
main/e/expat/libexpat1_2.6.1-2build1_arm64.deb
main/libu/libunwind/libunwind8_1.6.2-3build1_arm64.deb
main/libx/libxcb/libxcb1_1.15-1ubuntu2_arm64.deb
main/libx/libxcb/libxcb-dri3-0_1.15-1ubuntu2_arm64.deb
main/libx/libxcb/libxcb-glx0_1.15-1ubuntu2_arm64.deb
main/libx/libxcb/libxcb-present0_1.15-1ubuntu2_arm64.deb
main/libx/libxcb/libxcb-randr0_1.15-1ubuntu2_arm64.deb
main/libx/libxcb/libxcb-shm0_1.15-1ubuntu2_arm64.deb
main/libx/libxcb/libxcb-sync1_1.15-1ubuntu2_arm64.deb
main/libx/libxcb/libxcb-xfixes0_1.15-1ubuntu2_arm64.deb
main/l/lm-sensors/libsensors5_3.6.0-9build1_arm64.deb
main/e/elfutils/libelf1t64_0.190-1.1build4_arm64.deb
main/l/llvm-toolchain-17/libllvm17t64_17.0.6-9ubuntu1_arm64.deb
"
for rel in $DEBS; do
  f="$CACHE/$(basename "$rel")"
  [ -f "$f" ] || curl -s -o "$f" "$POOL/$rel"
  dpkg-deb -x "$f" "$ROOTFS"
done
echo "x-arm64 stack installed into $ROOTFS"

# usrmerge guard: some .deb tar entries replace the /lib symlink with a real
# directory, which breaks the guest loader path (/lib/ld-linux-aarch64.so.1).
for d in lib bin sbin; do
  if [ -d "$ROOTFS/$d" ] && [ ! -L "$ROOTFS/$d" ]; then
    cp -a "$ROOTFS/$d/." "$ROOTFS/usr/$d/" 2>/dev/null || true
    rm -rf "$ROOTFS/$d"
    ln -s "usr/$d" "$ROOTFS/$d"
    echo "usrmerge guard: restored /$d symlink"
  fi
done

# Box64's wrapped-lib loader looks up unversioned native sonames
# (e.g. libfreetype.so) that runtime-only .deb packages do not ship.
for pair in "libfreetype.so.6 libfreetype.so" "libharfbuzz.so.0 libharfbuzz.so"; do
  set -- $pair
  if [ -e "$ROOTFS/usr/lib/aarch64-linux-gnu/$1" ] && [ ! -e "$ROOTFS/usr/lib/aarch64-linux-gnu/$2" ]; then
    ln -s "$1" "$ROOTFS/usr/lib/aarch64-linux-gnu/$2"
  fi
done
