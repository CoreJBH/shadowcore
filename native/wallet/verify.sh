#!/usr/bin/env bash
# ShadowCore — verify the arm64-v8a wallet payload that ships in jniLibs.
#   sh native/wallet/verify.sh
# Checks:
#   1. ELF class/machine, 16 KB PT_LOAD alignment + congruence (independent Python parser)
#   2. DT_NEEDED set (no libc++_shared, no surprise deps) and the SONAME the
#      loader resolves DT_NEEDED by
#   3. every MONERO_* the shim imports is exported by the engine (ABI compatibility)
#   4. the 38 JNI exports of NativeWallet, signature-checked against the Kotlin
#      declarations by tools/verify-jni-abi.sh
#   5. no build path from this machine leaked into either library
set -eu

PRJ=$(cd "$(dirname "$0")/../.." && pwd)
NDK=${NDK:-${ANDROID_NDK_ROOT:-${ANDROID_HOME:-/workspace/tmp/toolchain/sdk}/ndk/30.0.16248370}}
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
ABI_DIR=$PRJ/app/src/main/jniLibs/arm64-v8a
SHIM=$ABI_DIR/libshadowcore_wallet.so
ENGINE=$ABI_DIR/libmonero_wallet2_api_c.so
TMP=${TMPDIR:-$PRJ/build}
mkdir -p "$TMP"

fail=0

echo "### 1) ELF / 16 KB page check"
python3 "$PRJ/native/wallet/tools/elfcheck.py" "$SHIM" "$ENGINE" || fail=1

echo
echo "### 2) SONAME + DT_NEEDED"
for lib in "$SHIM" "$ENGINE"; do
    printf '%s\n' "$("$TC/llvm-readelf" -dW "$lib" | grep -E 'SONAME|NEEDED' | sed 's/^ *//')"
    if "$TC/llvm-readelf" -dW "$lib" | grep -q 'libc++_shared'; then
        echo "FAIL: $lib needs libc++_shared.so (the 16 KB copy would have to ship too)"
        fail=1
    fi
done
if ! "$TC/llvm-readelf" -dW "$SHIM" | grep -q 'libmonero_wallet2_api_c.so'; then
    echo "FAIL: the shim does not name the engine in DT_NEEDED"
    fail=1
fi
if ! "$TC/llvm-readelf" -dW "$ENGINE" | grep -q 'SONAME.*libmonero_wallet2_api_c.so'; then
    echo "FAIL: the engine SONAME is not libmonero_wallet2_api_c.so (Android resolves DT_NEEDED by it)"
    fail=1
fi

echo
echo "### 3) ABI cross-check: shim imports vs engine exports"
"$TC/llvm-nm" -D --undefined-only "$SHIM" | grep -o 'MONERO_[A-Za-z0-9_]*' | sort -u > "$TMP/shim-imports.txt"
"$TC/llvm-nm" -D --defined-only "$ENGINE" | grep -o 'MONERO_[A-Za-z0-9_]*' | sort -u > "$TMP/engine-exports.txt"
missing=$(comm -23 "$TMP/shim-imports.txt" "$TMP/engine-exports.txt" | tr '\n' ' ')
imports=$(wc -l < "$TMP/shim-imports.txt" | tr -d ' ')
exports=$(wc -l < "$TMP/engine-exports.txt" | tr -d ' ')
echo "shim imports : $imports monero symbols"
echo "engine exports: $exports monero symbols (functions + exported constants)"
if [ -n "$missing" ]; then
    echo "MISSING IN ENGINE: $missing"
    fail=1
else
    echo "all shim imports resolved by the engine -> OK"
fi

echo
echo "### 4) JNI surface (38 calls, Kotlin signature vs C signature vs .so symbol)"
NDK="$NDK" bash "$PRJ/tools/verify-jni-abi.sh" "$SHIM" || fail=1

echo
echo "### 4b) PendingTransaction dispose: vtable slot vs the engine's own wrappers"
python3 "$PRJ/native/wallet/tools/verify-tx-dispose.py" "$SHIM" "$ENGINE" "$TC" "$PRJ" || fail=1

echo
echo "### 5) build-path leak"
for lib in "$SHIM" "$ENGINE"; do
    hits=$(grep -ac "$PRJ\|/workspace" "$lib" || true)
    echo "$lib: $hits path hit(s)"
    if [ "${hits:-0}" -ne 0 ]; then
        echo "FAIL: $lib carries a build path"
        fail=1
    fi
done

echo
echo "### 6) payload"
for lib in "$SHIM" "$ENGINE"; do
    printf '%s  %s bytes  sha256 %s\n' "$(basename "$lib")" "$(stat -c %s "$lib")" \
        "$(sha256sum "$lib" | cut -d' ' -f1)"
done

echo
echo "### 7) null safety: no jstring reaches the engine as NULL"
# The engine's C wrappers build std::string() straight from these pointers, so a
# NULL is strlen(NULL) inside libmonero_wallet2_api_c.so: it kills the process
# (that is what v1.0.0 did on CREATE WALLET, through setupBackgroundSync). Every
# jstring the shim forwards must go through safe() or an explicit "".
JNI_SRC="$PRJ/native/wallet/jni/shadowcore_wallet_jni.c"
if grep -qE ':[[:space:]]*NULL\)' "$JNI_SRC"; then
    echo "FAIL: a jstring from Kotlin is forwarded to the engine as NULL:"
    grep -nE ':[[:space:]]*NULL\)' "$JNI_SRC"
    fail=1
else
    echo "no jstring is forwarded as NULL -> OK"
fi
if ! grep -q 'safe(pw), safe(cache)' "$JNI_SRC"; then
    echo "FAIL: nativeSetupBackgroundSync must pass safe(cache); the engine does not check it"
    fail=1
fi

echo
if [ "$fail" -eq 0 ]; then
    echo "RESULT: PASS"
else
    echo "RESULT: FAIL"
    exit 1
fi
