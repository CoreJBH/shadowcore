#!/bin/sh
# 02 - OpenSSL 3.5.4 static libraries for Android arm64-v8a (API 26).
#
# Built with a fixed, non-host prefix (/opt/shadowcore/deps) so the strings
# OpenSSL bakes into libcrypto.a (OPENSSLDIR, engines dir) are identical on any
# build machine; the real install goes through DESTDIR into deps/arm64-v8a.
set -e
. "$(dirname "$0")/env.sh"

SRC=$PRJ/src/openssl-3.5.4
if [ ! -d "$SRC" ]; then
  tar -xzf "$PRJ/src/openssl.tar.gz" -C "$PRJ/src"
fi

STAGE=$PRJ/build/openssl-stage
FAKE_PREFIX=/opt/shadowcore/deps

cd "$SRC"
export ANDROID_NDK_ROOT="$NDK"
export PATH="$SYSROOT_TC/bin:$NDK/prebuilt/linux-x86_64/bin:$PATH"

rm -rf "$STAGE"
mkdir -p "$STAGE"

perl ./Configure android-arm64 \
  -D__ANDROID_API__=$API \
  --prefix="$FAKE_PREFIX" \
  --openssldir="$FAKE_PREFIX/ssl" \
  no-shared no-tests no-apps no-docs no-legacy \
  -fPIC \
  > "$PRJ/logs/02-openssl-configure.log" 2>&1

make -j$JOBS >> "$PRJ/logs/02-openssl-make.log" 2>&1
make install_sw DESTDIR="$STAGE" >> "$PRJ/logs/02-openssl-make.log" 2>&1

# merge into the shared dependency tree
mkdir -p "$DEPS"
cp -R "$STAGE$FAKE_PREFIX/include/"* "$DEPS/include/"
cp -R "$STAGE$FAKE_PREFIX/lib/"*     "$DEPS/lib/"

ls -l "$DEPS/lib/libssl.a" "$DEPS/lib/libcrypto.a"
