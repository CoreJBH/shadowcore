#!/bin/sh
# Shared environment for the XMRig / RandomX Android arm64-v8a cross-build.
# Sourced by the numbered build scripts (01, 02, 03, 05, 07).
#
# Layout expected here (see README.md):
#   native/env.sh                          this file
#   native/cmake/android-api26-toolchain.cmake
#   native/jni/xmrig_jni.cpp               JNI bridge (the app's NativeMiner ABI)
#   native/patches/000{1,2,3}-*.patch      applied to the XMRig tree with `git am`
#   native/src/xmrig                       XMRig v6.27.0 + the three patches
#   native/src/libuv                       libuv v1.44.2
#   native/src/openssl-3.5.4               OpenSSL 3.5.4
#   native/deps/arm64-v8a                  {include,lib}: libuv.a, libssl.a, libcrypto.a
#   native/build, native/out, native/logs  generated
set -e

# $0 is the calling script (POSIX shell keeps it while sourcing), so PRJ is the
# directory these scripts live in.
PRJ=${PRJ:-$(cd "$(dirname "$0")" && pwd)}
export PRJ

# Android SDK / NDK. Override with ANDROID_SDK_ROOT or ANDROID_NDK_ROOT.
SDK=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/workspace/tmp/toolchain/sdk}}
export SDK
export NDK=${ANDROID_NDK_ROOT:-$SDK/ndk/30.0.16248370}
export CMAKE=${CMAKE:-$SDK/cmake/3.22.1/bin/cmake}
export CMAKE_BIN=$(dirname "$CMAKE")
export PATH=$CMAKE_BIN:$PATH
# ccache is not required; the NDK's clang launcher handles everything.
export TOOLCHAIN=$NDK/build/cmake/android.toolchain.cmake
export SYSROOT_TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64
export ABI=arm64-v8a
export API=26
export DEPS=$PRJ/deps/arm64-v8a
export JOBS=${JOBS:-2}

mkdir -p "$DEPS" "$PRJ/out" "$PRJ/logs"
