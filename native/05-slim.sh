#!/bin/sh
# 05 - Optional "Monero only" build: RandomX + Argon2 only, no CryptoNight /
#      KawPow / GhostRider. Smaller libxmrig.so for the ShadowCore APK.
set -e
. "$(dirname "$0")/env.sh"

cd "$PRJ/src/xmrig"

export ANDROID_NDK_ROOT="$NDK"
TOOLCHAIN="$PRJ/cmake/android-api26-toolchain.cmake"
BUILD=$PRJ/build/xmrig-arm64-slim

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
  -DWITH_OPENCL=OFF -DWITH_CUDA=OFF -DWITH_NVML=OFF -DWITH_ADL=OFF \
  -DWITH_CN_LITE=OFF -DWITH_CN_HEAVY=OFF -DWITH_CN_PICO=OFF -DWITH_CN_FEMTO=OFF \
  -DWITH_KAWPOW=OFF -DWITH_GHOSTRIDER=OFF -DWITH_BENCHMARK=OFF \
  -DWITH_MSR=OFF -DWITH_VAES=OFF -DWITH_SSE4_1=OFF -DWITH_AVX2=OFF -DWITH_DMI=OFF \
  -DWITH_TLS=ON -DWITH_HTTP=ON -DBUILD_STATIC=OFF \
  -DCMAKE_C_FLAGS="$CFLAGS" -DCMAKE_CXX_FLAGS="$CFLAGS" \
  -DCMAKE_EXE_LINKER_FLAGS="$LDFLAGS" \
  -DCMAKE_SHARED_LINKER_FLAGS="$LDFLAGS" \
  > "$PRJ/logs/05-slim-configure.log" 2>&1

$CMAKE --build "$BUILD" -j $JOBS > "$PRJ/logs/05-slim-build.log" 2>&1

mkdir -p "$PRJ/out/arm64-v8a-slim"
cp "$BUILD/libxmrig.so" "$PRJ/out/arm64-v8a-slim/libxmrig.so"
ls -l "$PRJ/out/arm64-v8a-slim/libxmrig.so"
