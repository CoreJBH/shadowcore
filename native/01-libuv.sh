#!/bin/sh
# 01 - libuv static library for Android arm64-v8a (API 26), 16KB page aligned.
set -e
. "$(dirname "$0")/env.sh"

cd "$PRJ/src/libuv"
# libuv >= 1.45 uses posix_spawn(), which bionic exposes only from API 28.
# minSdk is 26 and NDK r30 links with BIND_NOW, so an API-28 symbol would make
# dlopen fail on Android 8.0/8.1. Pin 1.44.2 (fork/exec spawn path, no posix_spawn).
git checkout -q v1.44.2

rm -rf build/android-arm64
$CMAKE -S . -B build/android-arm64 -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN" \
  -DANDROID_ABI=$ABI -DANDROID_PLATFORM=android-$API \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
  -DCMAKE_BUILD_TYPE=Release \
  -DBUILD_SHARED_LIBS=OFF \
  -DLIBUV_BUILD_TESTS=OFF \
  -DLIBUV_BUILD_BENCH=OFF \
  -DCMAKE_C_FLAGS="-fPIC -O2 -ffunction-sections -fdata-sections" \
  -DCMAKE_INSTALL_PREFIX="$DEPS" \
  -DCMAKE_INSTALL_LIBDIR=lib \
  > "$PRJ/logs/01-libuv-configure.log" 2>&1

$CMAKE --build build/android-arm64 -j $JOBS >> "$PRJ/logs/01-libuv-configure.log" 2>&1
$CMAKE --install build/android-arm64 >> "$PRJ/logs/01-libuv-configure.log" 2>&1

# libuv 1.44 names the static archive libuv_a.a; xmrig's FindUV looks for libuv.a
cp -f "$DEPS/lib/libuv_a.a" "$DEPS/lib/libuv.a"
rm -f "$DEPS/lib/libuv.so"

ls -l "$DEPS/lib/libuv.a" "$DEPS/include/uv.h"
