# Native engine — XMRig / RandomX source for the shipped `libxmrig.so`

The APK ships `app/src/main/jniLibs/arm64-v8a/libxmrig.so`. That file is a build of
**XMRig 6.27.0** (GPL-3.0) plus the three patches and the JNI bridge below, so this
directory is the corresponding source and the scripts that control its compilation — the
GPLv3 obligation that comes with linking XMRig into ShadowCore.

| Item | Value |
|---|---|
| Shipped library | `app/src/main/jniLibs/arm64-v8a/libxmrig.so` |
| Size / SHA-256 | 8,302,832 B / `f8eb87f7bbe2e82640585d13fe5e49773af8873af717a8e6e295ae32868b15c4` |
| Build variant | `05-slim.sh`: RandomX + Argon2 only, TLS on, 16 KB pages |
| XMRig | v6.27.0 (`be97bc8`) + 3 patches = `4c5e285` |
| ABI | 3 — `nativeStart` carries `tlsFingerprintHex` (pool cert pin) |
| libuv | v1.44.2 (static) |
| OpenSSL | 3.5.4 (static, no-shared) |
| NDK / API / ABI | r30 (`30.0.16248370`) / android-26 / `arm64-v8a` |
| ELF | `ELF64`, `AArch64`, `DYN`, every `LOAD` at `0x4000`, `NEEDED` = `libdl, liblog, libm, libc` |

## The wallet payload

`native/wallet/` is the second native side (Phase 2): the JNI shim
`libshadowcore_wallet.so` and the monero_c C API it compiles against, with the
16 KB / ABI verification for both wallet libraries. See
[`native/wallet/README.md`](wallet/README.md); the shipping hashes and rebuild
commands are also in [`docs/build.md`](../docs/build.md).

## What is here

```
env.sh                               shared environment (PRJ = this directory)
cmake/android-api26-toolchain.cmake  NDK toolchain wrapper (find_root_path BOTH)
jni/xmrig_jni.cpp                    JNI bridge: the seven NativeMiner functions (ABI 3)
jni/pool_url.h                       pool scheme -> host:port + tls (header-only)
patches/0001-android-link-bionic-system-libs-and-build-a-libxmrig.patch
patches/0002-core-make-the-2-summary-request-handlers-public.patch
patches/0003-rx-runtime-JIT-gate-for-kernels-without-executable-m.patch
01-libuv.sh                           libuv 1.44.2 → deps/arm64-v8a
02-openssl.sh                         OpenSSL 3.5.4 → deps/arm64-v8a (fixed prefix)
03-xmrig.sh                           full engine: CLI + libxmrig.so → out/arm64-v8a
05-slim.sh                            Monero-only libxmrig.so → out/arm64-v8a-slim
07-verify.sh                          ELF/JNI/dependency/path-leak checks
test/pool_url_test.cpp                host test of the pool URL/TLS rules
test/run.sh                           builds and runs it (clang++/g++/zig)
docs/JNI-INTERFACE.md                 pointer to the ABI contract the app implements
```

Patches: (1) bionic link line — NDK r30 has no `-lpthread`/`-lrt` stubs, and `main()` is
left out of the shared library, which is linked `-fvisibility=hidden`
`-Wl,-Bsymbolic` for the RandomX aarch64 JIT templates; (2) `Miner::onRequest` /
`Network::onRequest` made public so the bridge can read `/2/summary` in-process instead of
over a loopback HTTP port; (3) `RxCache::setJitAllowed()` so the engine runs the portable
interpreter instead of crashing when a kernel refuses executable anonymous memory.

## Rebuild

```sh
# 1. sources, side by side
git clone --depth 1 --branch v6.27.0 https://github.com/xmrig/xmrig.git src/xmrig
git -C src/xmrig am "$PWD"/patches/000*.patch
git clone --depth 1 --branch v1.44.2 https://github.com/libuv/libuv.git src/libuv
curl -LO https://github.com/openssl/openssl/releases/download/openssl-3.5.4/openssl-3.5.4.tar.gz
tar -xzf openssl-3.5.4.tar.gz -C src

# 2. toolchain
export ANDROID_SDK_ROOT=/path/to/android-sdk          # needs ndk;30.0.16248370, cmake 3.22.1
export ANDROID_NDK_ROOT=$ANDROID_SDK_ROOT/ndk/30.0.16248370

# 3. build and verify
sh 01-libuv.sh && sh 02-openssl.sh && sh 03-xmrig.sh && sh 05-slim.sh && sh 07-verify.sh
sh test/run.sh                        # pool URL/TLS rules, on the build host

# 4. ship it
cp out/arm64-v8a-slim/libxmrig.so ../app/src/main/jniLibs/arm64-v8a/libxmrig.so
cd .. && tools/verify-jni-abi.sh && tools/verify-16kb.sh
```

`07-verify.sh` prints every artifact's machine, type, `LOAD` alignment, `NEEDED` list, JNI
symbol count, host-path leftovers and `TEXTREL` count. A correct `libxmrig.so` has three
`LOAD` segments, all `0x4000`, seven `Java_com_corejbh_shadowcore_miner_NativeMiner_*`
symbols and no `/workspace` string.

## Engine TLS, as built

`WITH_TLS=ON` links OpenSSL statically. XMRig's stratum client does **not** verify the
certificate chain: `Client::Tls::verify()` compares the server certificate's DER SHA-256
with the pool's `tls-fingerprint` key, and accepts any certificate when that key is absent.
ABI 3 (v1.0.2) adds the eighth `nativeStart` argument for that key: the bridge validates
64 hex characters, refuses a pin on a plaintext pool, and writes `"tls-fingerprint"` into
the generated config, so a pinned `stratum+ssl://` pool is authenticated as well as
encrypted. The snapshot reports `"tls"` as `OFF`, `UNVERIFIED`, `VERIFIED`, `MISMATCH` or
`FAILED`; a mismatch is detected from the engine's own "Failed to verify server certificate
fingerprint" line through a small `ILogBackend`. Setting `SSL_CERT_FILE` still changes
nothing — no OpenSSL default verify path is ever loaded, and the pin is the trust anchor.

## License

XMRig is GPL-3.0; ShadowCore is GPL-3.0 because it links this library. The patches and the
JNI bridge are distributed under the same terms. If you received the APK without this
source, the corresponding source is this directory at the same commit.
