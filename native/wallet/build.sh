#!/bin/sh
# ShadowCore — build the wallet JNI shim (`libshadowcore_wallet.so`) and lay the
# whole native payload into `app/src/main/jniLibs/arm64-v8a/`.
#
#   sh native/wallet/build.sh                    # strip engine copy + compile shim + verify
#   NDK=/path/to/ndk sh native/wallet/build.sh   # another NDK (r28+ for 16 KB pages)
#   ENGINE=/path/to/libmonero_wallet2_api_c.so sh native/wallet/build.sh
#
# Inputs
#   native/wallet/engine/libwallet2_api_c_0416.so
#       the monero_c v0.18.4.6-RC2 release binary (aarch64-linux-android), kept
#       out of git because it is 38 MB unstripped. The stripped copy that ships
#       IS in git (app/src/main/jniLibs/...); this script only needs the
#       unstripped original when you re-create it. See README.md.
#   native/wallet/monero-api/                 the C API the shim compiles against
#   native/wallet/jni/shadowcore_wallet_jni.c our shim
#
# Outputs
#   app/src/main/jniLibs/arm64-v8a/libmonero_wallet2_api_c.so   stripped engine
#   app/src/main/jniLibs/arm64-v8a/libshadowcore_wallet.so      our shim
set -eu

PRJ=$(cd "$(dirname "$0")/../.." && pwd)
NDK=${NDK:-${ANDROID_NDK_ROOT:-${ANDROID_HOME:-/workspace/tmp/toolchain/sdk}/ndk/30.0.16248370}}
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64
API=26
ABI_DIR=$PRJ/app/src/main/jniLibs/arm64-v8a
API_DIR=$PRJ/native/wallet/monero-api
ENGINE_SRC=${ENGINE:-$PRJ/native/wallet/engine/libwallet2_api_c_0416.so}

if [ ! -x "$TC/bin/aarch64-linux-android${API}-clang" ]; then
    echo "error: NDK not found at $NDK (need aarch64-linux-android${API}-clang)" >&2
    exit 1
fi

mkdir -p "$ABI_DIR"

if [ -f "$ENGINE_SRC" ]; then
    echo "== 1/3 strip engine"
    cp "$ENGINE_SRC" "$ABI_DIR/libmonero_wallet2_api_c.so"
    "$TC/bin/llvm-strip" --strip-unneeded "$ABI_DIR/libmonero_wallet2_api_c.so"
elif [ -f "$ABI_DIR/libmonero_wallet2_api_c.so" ]; then
    echo "== 1/3 engine already in jniLibs (no unstripped original to re-strip)"
else
    echo "error: no engine library found" >&2
    echo "  download: https://github.com/MrCyjaneK/monero_c/releases/download/v0.18.4.6-RC2/release-bundle.zip" >&2
    echo "  put v0.18.4.6-RC2/aarch64-linux-android/libmonero_wallet2_api_c.so at" >&2
    echo "  native/wallet/engine/libwallet2_api_c_0416.so, then run this script again." >&2
    exit 1
fi

echo "== 2/3 compile JNI shim (aarch64-linux-android${API}, 16 KB pages)"
"$TC/bin/aarch64-linux-android${API}-clang" \
    -shared -fPIC -O2 -Wall -Wextra -fvisibility=hidden \
    -D_FORTIFY_SOURCE=2 \
    -I"$API_DIR" \
    "$PRJ/native/wallet/jni/shadowcore_wallet_jni.c" \
    -o "$ABI_DIR/libshadowcore_wallet.so" \
    -L"$ABI_DIR" -lmonero_wallet2_api_c -llog \
    -Wl,-soname,libshadowcore_wallet.so \
    -Wl,-z,max-page-size=16384 -Wl,-z,relro -Wl,-z,now -Wl,--build-id=sha1 \
    -Wl,--no-undefined

echo "== 3/3 verify"
NDK="$NDK" bash "$PRJ/native/wallet/verify.sh"
