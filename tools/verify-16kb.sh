#!/usr/bin/env bash
# Checks that every shipped native library is linked for 16 KB pages and that an
# APK is zipaligned at 16 KB boundaries.
#
# Usage: tools/verify-16kb.sh [path/to/app.apk]
# Exits 0 with a notice when no .so is bundled (kept so the script works on a fresh
# checkout before the engine library lands).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [ -z "${NDK}" ] && [ -n "${ANDROID_HOME:-}" ]; then
  NDK="$(ls -d "${ANDROID_HOME}"/ndk/* 2>/dev/null | sort -V | tail -1 || true)"
fi

READELF=""
if [ -n "${NDK}" ] && [ -x "${NDK}/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf" ]; then
  READELF="${NDK}/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
elif command -v llvm-readelf >/dev/null 2>&1; then
  READELF="$(command -v llvm-readelf)"
elif command -v readelf >/dev/null 2>&1; then
  READELF="$(command -v readelf)"
fi

python3 - "${ROOT}" "${READELF}" <<'PY'
import pathlib
import re
import subprocess
import sys

root = pathlib.Path(sys.argv[1])
readelf = sys.argv[2]
candidates = list((root / "app/src/main/jniLibs/arm64-v8a").glob("*.so"))
candidates += list(root.glob("app/build/intermediates/stripped_native_libs/*/*/out/lib/arm64-v8a/*.so"))
found = False
for lib in candidates:
    found = True
    if not readelf:
        sys.stderr.write(f"verify-16kb: no readelf available, cannot check {lib}\n")
        sys.exit(2)
    output = subprocess.run([readelf, "-lW", str(lib)], capture_output=True, text=True, check=True).stdout
    aligns = set()
    for line in output.splitlines():
        fields = line.split()
        if fields and fields[0] == "LOAD":
            aligns.add(fields[-1])
    print(f"{lib}: LOAD alignments {', '.join(sorted(aligns))}")
    bad = [a for a in aligns if a.lower() != "0x4000"]
    if bad:
        sys.stderr.write(f"verify-16kb: FAIL - {lib} has non-16KB LOAD alignment: {', '.join(bad)}\n")
        sys.exit(1)
if not found:
    print("verify-16kb: no native library bundled yet (M0). The engine .so will be checked here.")
PY

APK="${1:-}"
if [ -n "${APK}" ]; then
  if [ ! -f "${APK}" ]; then
    echo "verify-16kb: APK not found: ${APK}" >&2
    exit 2
  fi
  ZIPALIGN=""
  if [ -n "${ANDROID_HOME:-}" ]; then
    ZIPALIGN="$(ls "${ANDROID_HOME}"/build-tools/*/zipalign 2>/dev/null | sort -V | tail -1 || true)"
  fi
  if [ -z "${ZIPALIGN}" ]; then
    ZIPALIGN="$(command -v zipalign || true)"
  fi
  if [ -z "${ZIPALIGN}" ]; then
    echo "verify-16kb: zipalign not found; skipping APK alignment check" >&2
  else
    "${ZIPALIGN}" -c -P 16 -v 4 "${APK}" >/dev/null
    echo "verify-16kb: ${APK} passes zipalign -P 16"
  fi
fi
