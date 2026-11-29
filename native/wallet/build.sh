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
#       monero_wallet2_api_c.h                    monero_c's C surface, with one local
#                                                 addition: MONERO_Wallet_disposeTransaction
#       monero_wallet2_api_c_dispose.cpp          that wrapper's implementation (C++)
#       wallet2_api.h                             the pinned C++ header it includes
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

echo "== 2/3 compile JNI shim + the dispose wrapper (aarch64-linux-android${API}, 16 KB pages)"
OBJ=${OBJ:-$PRJ/build/native-wallet}
mkdir -p "$OBJ"
CFLAGS="-fPIC -O2 -Wall -Wextra -fvisibility=hidden -D_FORTIFY_SOURCE=2 -I$API_DIR"
# The shim itself is plain C. monero_wallet2_api_c_dispose.cpp is the one C++
# translation unit (MONERO_Wallet_disposeTransaction, which the engine does not
# export); it is compiled with -fno-rtti and linked against the static libc++, so
# the payload still has no libc++_shared.so dependency. (Exceptions stay enabled
# only because wallet2_api.h has an inline virtual that throws; nothing here
# throws, and an exception from the engine aborts inside monero_c regardless.)
"$TC/bin/aarch64-linux-android${API}-clang" $CFLAGS \
    -c "$PRJ/native/wallet/jni/shadowcore_wallet_jni.c" -o "$OBJ/shadowcore_wallet_jni.o"
"$TC/bin/aarch64-linux-android${API}-clang++" $CFLAGS -std=c++17 -fno-rtti \
    -c "$API_DIR/monero_wallet2_api_c_dispose.cpp" -o "$OBJ/monero_wallet2_api_c_dispose.o"
"$TC/bin/aarch64-linux-android${API}-clang++" \
    -shared -static-libstdc++ -Wl,--no-undefined \
    "$OBJ/shadowcore_wallet_jni.o" "$OBJ/monero_wallet2_api_c_dispose.o" \
    -o "$ABI_DIR/libshadowcore_wallet.so" \
    -L"$ABI_DIR" -lmonero_wallet2_api_c -llog \
    -Wl,-soname,libshadowcore_wallet.so \
    -Wl,-z,max-page-size=16384 -Wl,-z,relro -Wl,-z,now -Wl,--build-id=sha1

echo "== 3/3 verify"
NDK="$NDK" bash "$PRJ/native/wallet/verify.sh"
