#!/bin/sh
# Builds and runs the host-side tests of the JNI bridge's pure logic.
#
# The Android cross-build cannot run its output on this machine, so anything in
# native/jni/ that is free of JNI/Android types is tested here with a host
# compiler. Today that is pool_url.h (pool scheme -> host:port + tls).
#
# The compiler is CXX when set, otherwise clang++/g++, otherwise the zig that
# ships in the workspace toolchain (`zig c++` carries its own libc/libc++).
#
# Usage: sh native/test/run.sh
set -e

PRJ=$(cd "$(dirname "$0")/.." && pwd)
OUT=${OUT:-$PRJ/build/host-test}
ZIG=${ZIG:-/workspace/tmp/toolchain/zigdl/zig-linux-x86_64-0.13.0/zig}

mkdir -p "$OUT"

if [ -n "${CXX:-}" ]; then
  run_cxx() { "$CXX" "$@"; }
elif command -v clang++ >/dev/null 2>&1; then
  run_cxx() { clang++ "$@"; }
elif command -v g++ >/dev/null 2>&1; then
  run_cxx() { g++ "$@"; }
elif [ -x "$ZIG" ]; then
  run_cxx() { "$ZIG" c++ "$@"; }
else
  echo "pool url test: no host C++ compiler (set CXX, or install clang++/g++)" >&2
  exit 2
fi

run_cxx -std=c++17 -O1 -Wall -Wextra -Werror \
  -o "$OUT/pool_url_test" "$PRJ/test/pool_url_test.cpp"

"$OUT/pool_url_test"
