#!/bin/sh
# 07 - Verify the produced artifacts: ABI, 16 KB page alignment, JNI exports,
#      dynamic dependencies, reproducible-build paths.
set -e
. "$(dirname "$0")/env.sh"

TC=$SYSROOT_TC/bin
OUT=$PRJ/out

for f in "$OUT/arm64-v8a/xmrig" "$OUT/arm64-v8a/libxmrig.so" \
         "$OUT/arm64-v8a-slim/libxmrig.so" "$OUT/arm64-v8a-notls/libxmrig.so"; do
  [ -f "$f" ] || continue

  echo "=================================================================="
  echo "$f"
  echo "  size:    $(wc -c < "$f") bytes"
  echo "  machine: $($TC/llvm-readelf -h "$f" | sed -n 's/.*Machine: *//p')"
  echo "  type:    $($TC/llvm-readelf -h "$f" | sed -n 's/.*Type: *//p')"
  echo "  LOAD align:"
  $TC/llvm-readelf -lW "$f" | sed -n 's/^  LOAD.*\(0x[0-9a-f]*\)$/    \1/p' | sort -u
  echo "  NEEDED:"
  $TC/llvm-readelf -dW "$f" | sed -n 's/.*Shared library: \[\(.*\)\]/    \1/p'
  if $TC/llvm-nm -D --defined-only "$f" >/dev/null 2>&1; then
    echo "  JNI symbols: $($TC/llvm-nm -D --defined-only "$f" | grep -c 'Java_com_corejbh_shadowcore')"
  fi
  echo "  host path leftovers: $($TC/llvm-strings -a "$f" | grep -c '/workspace' || true)"
  echo "  TEXTREL: $($TC/llvm-readelf -dW "$f" | grep -c TEXTREL || true)"
done

echo "=================================================================="
echo "done"
