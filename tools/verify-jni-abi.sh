#!/usr/bin/env bash
# Checks the frozen JNI symbols of the two native libraries and, for the wallet,
# that the Kotlin declarations, the C shim and the compiled `.so` agree.
#
#   tools/verify-jni-abi.sh                     # both libraries
#   tools/verify-jni-abi.sh libxmrig.so         # the 7 NativeMiner symbols
#   tools/verify-jni-abi.sh libshadowcore_wallet.so   # the 37 NativeWallet calls
#
# Exit 0 with a notice when a library is not present (a fresh checkout before the
# native payload lands).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JNILIBS="${ROOT}/app/src/main/jniLibs/arm64-v8a"
NDK="${NDK:-${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}}"
if [ -z "${NDK}" ] && [ -n "${ANDROID_HOME:-}" ]; then
  NDK="$(ls -d "${ANDROID_HOME}"/ndk/* 2>/dev/null | sort -V | tail -1 || true)"
fi

NM=""
if [ -n "${NDK}" ] && [ -x "${NDK}/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm" ]; then
  NM="${NDK}/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm"
elif command -v llvm-nm >/dev/null 2>&1; then
  NM="$(command -v llvm-nm)"
elif command -v nm >/dev/null 2>&1; then
  NM="$(command -v nm)"
fi

MINER_SYMBOLS=(
  Java_com_corejbh_shadowcore_miner_NativeMiner_nativeVersion
  Java_com_corejbh_shadowcore_miner_NativeMiner_nativeProbeExecMem
  Java_com_corejbh_shadowcore_miner_NativeMiner_nativeStart
  Java_com_corejbh_shadowcore_miner_NativeMiner_nativeStop
  Java_com_corejbh_shadowcore_miner_NativeMiner_nativeIsMining
  Java_com_corejbh_shadowcore_miner_NativeMiner_nativeGetStatsSnapshot
  Java_com_corejbh_shadowcore_miner_NativeMiner_nativeLastError
)

check_symbols() {
  local lib="$1"
  shift
  if [ ! -f "${lib}" ]; then
    echo "verify-jni-abi: ${lib} is not present; nothing to check."
    return 0
  fi
  if [ -z "${NM}" ]; then
    echo "verify-jni-abi: no nm available" >&2
    return 2
  fi
  local exported missing=0
  exported="$("${NM}" -D --defined-only "${lib}")"
  local symbol
  for symbol in "$@"; do
    if ! grep -Eq "(^| )${symbol}$" <<<"${exported}"; then
      echo "verify-jni-abi: MISSING ${symbol} in $(basename "${lib}")" >&2
      missing=1
    fi
  done
  if [ "${missing}" -ne 0 ]; then
    return 1
  fi
  echo "verify-jni-abi: all $# JNI symbols exported by $(basename "${lib}")"
}

# The wallet surface: 37 names, each Kotlin `external fun` matched position for
# position against the C JNI function (a wrong count or type is a crash on the
# device, not a compile error).
check_wallet_surface() {
  python3 - "${ROOT}" <<'PY'
import re
import sys
from pathlib import Path

root = Path(sys.argv[1])
kt_path = root / "app/src/main/java/com/corejbh/shadowcore/wallet/NativeWallet.kt"
c_path = root / "native/wallet/jni/shadowcore_wallet_jni.c"

JNI = {
    "Long": "jlong", "Int": "jint", "String": "jstring",
    "Boolean": "jboolean", "Unit": "void", "ByteArray": "jbyteArray",
}


def kotlin_functions(text):
    found = {}
    for m in re.finditer(r"external fun (\w+)\s*\(([^)]*)\)\s*(?::\s*([\w?<>]+))?", text, re.S):
        name, params, ret = m.group(1), m.group(2), m.group(3) or "Unit"
        types = []
        for param in [p.strip() for p in params.split(",") if p.strip()]:
            types.append(param.split(":")[1].strip().rstrip("?"))
        found[name] = (types, ret.rstrip("?"))
    return found


def c_functions(text):
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    text = re.sub(r"//[^\n]*", "", text)
    pattern = re.compile(
        r"JNIEXPORT\s+(jstring|jlong|jboolean|jint|void|jobject|jbyteArray)\s+JNICALL\s*\n?\s*"
        r"Java_com_corejbh_shadowcore_wallet_NativeWallet_(\w+)\s*\(([^)]*)\)",
        re.S,
    )
    found = {}
    for m in pattern.finditer(text):
        ret, name, params = m.group(1), m.group(2), m.group(3)
        raw = [p.strip() for p in params.replace("\n", " ").split(",") if p.strip()]
        found[name] = ([p.split()[-2].lstrip("*") for p in raw[2:]], ret)
    return found


kotlin = kotlin_functions(kt_path.read_text())
c = c_functions(c_path.read_text())

problems = []
for name, (types, ret) in sorted(kotlin.items()):
    want = ([JNI.get(t, "?" + t) for t in types], JNI.get(ret, "?" + ret))
    if name not in c:
        problems.append(f"no C JNI function for {name}{want}")
    elif c[name] != want:
        problems.append(f"signature drift in {name}: Kotlin {want} vs C {c[name]}")
for name in sorted(set(c) - set(kotlin)):
    problems.append(f"C exports {name} but the Kotlin object does not declare it")

if problems:
    for line in problems:
        print("verify-jni-abi: " + line, file=sys.stderr)
    sys.exit(1)

names = sorted(kotlin)
print(f"verify-jni-abi: {len(names)} NativeWallet calls match the C shim position for position")
print("  " + " ".join("Java_com_corejbh_shadowcore_wallet_NativeWallet_" + n for n in names[:1]) + " ...")
with open(root / "build" / "wallet-jni-symbols.txt", "w") as handle:
    for name in names:
        handle.write("Java_com_corejbh_shadowcore_wallet_NativeWallet_" + name + "\n")
PY
}

target="${1:-}"
status=0

if [ -z "${target}" ] || [ "$(basename "${target}")" = "libshadowcore_wallet.so" ]; then
  wallet_lib="${JNILIBS}/libshadowcore_wallet.so"
  if [ -n "${target}" ] && [ "$(basename "${target}")" = "libshadowcore_wallet.so" ]; then
    wallet_lib="${target}"
  fi
  if [ ! -f "${wallet_lib}" ]; then
    echo "verify-jni-abi: ${wallet_lib} is not present; the wallet surface is unverified."
  else
    check_wallet_surface || status=1
    mkdir -p "${ROOT}/build"
    mapfile -t WALLET_SYMBOLS < "${ROOT}/build/wallet-jni-symbols.txt"
    check_symbols "${wallet_lib}" "${WALLET_SYMBOLS[@]}" || status=1
  fi
fi

if [ -z "${target}" ] || [ "$(basename "${target}")" = "libxmrig.so" ]; then
  miner_lib="${JNILIBS}/libxmrig.so"
  if [ -n "${target}" ] && [ "$(basename "${target}")" = "libxmrig.so" ]; then
    miner_lib="${target}"
  fi
  check_symbols "${miner_lib}" "${MINER_SYMBOLS[@]}" || status=1
fi

exit "${status}"
