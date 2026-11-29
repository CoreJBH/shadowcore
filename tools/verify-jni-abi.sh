#!/usr/bin/env bash
# Checks the seven frozen JNI symbols of the native engine.
#
# Usage: tools/verify-jni-abi.sh [path/to/libxmrig.so]
# Exit 0 with a notice when the library is not present (M0 ships none).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [ -z "${NDK}" ] && [ -n "${ANDROID_HOME:-}" ]; then
  NDK="$(ls -d "${ANDROID_HOME}"/ndk/* 2>/dev/null | sort -V | tail -1 || true)"
fi

LIB="${1:-${ROOT}/app/src/main/jniLibs/arm64-v8a/libxmrig.so}"
if [ ! -f "${LIB}" ]; then
  echo "verify-jni-abi: ${LIB} is not present; nothing to check yet (M0)."
  exit 0
fi

NM=""
if [ -n "${NDK}" ] && [ -x "${NDK}/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm" ]; then
  NM="${NDK}/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm"
elif command -v llvm-nm >/dev/null 2>&1; then
  NM="$(command -v llvm-nm)"
elif command -v nm >/dev/null 2>&1; then
  NM="$(command -v nm)"
fi
if [ -z "${NM}" ]; then
  echo "verify-jni-abi: no nm available" >&2
  exit 2
fi

SYMBOLS=(
  Java_com_corejbh_shadowcore_miner_NativeMiner_nativeVersion
  Java_com_corejbh_shadowcore_miner_NativeMiner_nativeProbeExecMem
  Java_com_corejbh_shadowcore_miner_NativeMiner_nativeStart
  Java_com_corejbh_shadowcore_miner_NativeMiner_nativeStop
  Java_com_corejbh_shadowcore_miner_NativeMiner_nativeIsMining
  Java_com_corejbh_shadowcore_miner_NativeMiner_nativeGetStatsSnapshot
  Java_com_corejbh_shadowcore_miner_NativeMiner_nativeLastError
)

EXPORTED="$("${NM}" -D --defined-only "${LIB}")"
missing=0
for symbol in "${SYMBOLS[@]}"; do
  if ! grep -Eq "(^| )${symbol}$" <<<"${EXPORTED}"; then
    echo "verify-jni-abi: MISSING ${symbol}" >&2
    missing=1
  fi
done

if [ "${missing}" -ne 0 ]; then
  exit 1
fi
echo "verify-jni-abi: all 7 NativeMiner symbols exported by ${LIB}"
