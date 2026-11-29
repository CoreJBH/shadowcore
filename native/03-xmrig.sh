#!/bin/sh
# 03 - XMRig v6.27.0 for Android arm64-v8a (API 26):
#      CLI executable `xmrig` + JNI shared library `libxmrig.so`.
set -e
. "$(dirname "$0")/env.sh"

cd "$PRJ/src/xmrig"

export ANDROID_NDK_ROOT="$NDK"
TOOLCHAIN="$PRJ/cmake/android-api26-toolchain.cmake"

BUILD=$PRJ/build/xmrig-arm64

# Reproducible-build friendly flags:
#  - every absolute path is folded into a stable prefix (/build, /ndk)
#  - --build-id=sha1 is deterministic given identical inputs
CFLAGS="-O2 -fPIC -ffile-prefix-map=$PRJ=/build -fdebug-prefix-map=$PRJ=/build \
-ffile-prefix-map=$NDK=/ndk -fdebug-prefix-map=$NDK=/ndk -fmacro-prefix-map=$PRJ=/build"
LDFLAGS="-Wl,-z,max-page-size=16384 -static-libstdc++ -Wl,--build-id=sha1"

$CMAKE -S . -B "$BUILD" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN" \
  -DANDROID_ABI=$ABI -DANDROID_PLATFORM=android-$API \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
  -DCMAKE_BUILD_TYPE=Release \
  -DXMRIG_DEPS="$DEPS" \
  -DWITH_ANDROID_JNI=ON -DXMRIG_JNI_SOURCE="$PRJ/jni/xmrig_jni.cpp" \
  -DWITH_HWLOC=OFF \
  -DWITH_OPENCL=OFF -DWITH_OPENCL_VERSION=120 \
  -DWITH_CUDA=OFF -DWITH_NVML=OFF -DWITH_ADL=OFF \
  -DWITH_MSR=OFF -DWITH_VAES=OFF -DWITH_SSE4_1=OFF -DWITH_AVX2=OFF \
  -DWITH_DMI=OFF \
  -DWITH_TLS=ON -DWITH_HTTP=ON \
  -DWITH_EMBEDDED_CONFIG=OFF \
  -DBUILD_STATIC=OFF \
  -DCMAKE_C_FLAGS="$CFLAGS" \
  -DCMAKE_CXX_FLAGS="$CFLAGS" \
  -DCMAKE_EXE_LINKER_FLAGS="$LDFLAGS" \
  -DCMAKE_SHARED_LINKER_FLAGS="$LDFLAGS" \
  > "$PRJ/logs/03-xmrig-configure.log" 2>&1

$CMAKE --build "$BUILD" -j $JOBS > "$PRJ/logs/03-xmrig-build.log" 2>&1

mkdir -p "$PRJ/out/arm64-v8a"
cp "$BUILD/xmrig" "$PRJ/out/arm64-v8a/xmrig"
cp "$BUILD/libxmrig.so" "$PRJ/out/arm64-v8a/libxmrig.so"
ls -l "$PRJ/out/arm64-v8a/"
