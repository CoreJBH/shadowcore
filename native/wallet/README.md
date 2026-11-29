# Wallet engine — native payload (`libshadowcore_wallet.so` + monero_c)

Phase 2's `WALLET` tab talks to Monero through two shared libraries:

```
app/src/main/jniLibs/arm64-v8a/libmonero_wallet2_api_c.so   monero_c v0.18.4.6-RC2, stripped
app/src/main/jniLibs/arm64-v8a/libshadowcore_wallet.so      our JNI shim (28 KB)
```

`NativeWallet` (`app/src/main/java/com/corejbh/shadowcore/wallet/NativeWallet.kt`)
loads the engine first and then the shim, because the shim's `DT_NEEDED` names the
engine. Android resolves `DT_NEEDED` by **SONAME**, and the monero_c release binary
is built as `libmonero_wallet2_api_c.so`, so the file name in `jniLibs/` is not a
choice: rename it and `System.loadLibrary("shadowcore_wallet")` fails with
`UnsatisfiedLinkError`.

## Provenance

| Item | Value |
|---|---|
| Engine | `MrCyjaneK/monero_c` `v0.18.4.6-RC2`, `aarch64-linux-android` release binary (Monero 0.18.4.6 sources) |
| Engine build metadata | NDK r28c, `android:minSdkVersion` 21, built 2026, id 13676358 |
| `libmonero_wallet2_api_c.so` | 23,480,680 B, sha256 `f0503068f2a8258d3b5af5a6d37a10c0bdb02315615dc09232116b84e07c6c54` |
| `libshadowcore_wallet.so` | built from `jni/shadowcore_wallet_jni.c` + `monero-api/monero_wallet2_api_c_dispose.cpp` in this directory, NDK 30.0.16248370, `aarch64-linux-android26` |
| License | monero_c: LGPL-3.0 (`licenses/LGPL-3.0-monero_c.txt`); Monero inside it: BSD-3-Clause; the shim: GPL-3.0 (this project) |

The unstripped engine original (38 MB) is not in git. To rebuild from scratch:

```bash
curl -LO https://github.com/MrCyjaneK/monero_c/releases/download/v0.18.4.6-RC2/release-bundle.zip
unzip -j release-bundle.zip 'v0.18.4.6-RC2/aarch64-linux-android/libmonero_wallet2_api_c.so' \
      -d native/wallet/engine && mv native/wallet/engine/libmonero_wallet2_api_c.so \
      native/wallet/engine/libwallet2_api_c_0416.so
sh native/wallet/build.sh      # strip engine -> compile shim -> verify
```

`build.sh` needs only the NDK: `native/wallet/monero-api/` holds the monero_c C API
sources (`monero_wallet2_api_c.h/.cpp`, helpers, checksum) the shim compiles against,
so the ABI is auditable from this repository alone. Building the *engine* itself
needs the full Monero dependency tree and is not part of this project's build; the
matching binary is taken from the release above.

## What is where

| Path | Content |
|---|---|
| `jni/shadowcore_wallet_jni.c` | the 38 JNI functions; plain C, no state, strings freed with `MONERO_free` |
| `monero-api/` | the monero_c C API (header + implementation) this shim is compiled and verified against |
| `monero-api/monero_wallet2_api_c_dispose.cpp` | the one C++ translation unit: `MONERO_Wallet_disposeTransaction`, the export monero_c 0.18.4.6 never wrote |
| `monero-api/wallet2_api.h` | the pinned Monero C++ header that unit needs (`monero-api/VENDORED.md` records its provenance) |
| `tools/verify-tx-dispose.py` | proves the compiled dispose call uses the engine's own vtable slot |
| `build.sh` | strip the engine, compile the shim with 16 KB alignment, run `verify.sh` |
| `verify.sh` | ELF/16 KB, SONAME/`DT_NEEDED`, shim-imports-vs-engine-exports, JNI surface, build-path leak, sizes and hashes |
| `tools/elfcheck.py` | an independent ELF64 parser used by `verify.sh` (not `readelf`) |
| `docs/JNI-INTERFACE.md` | the 38-call contract, threading rules, error model |
| `docs/SECURITY-CHECKLIST.md` | the key/mnemonic and network checklist the implementation answers |

## Runtime rules the native side depends on

- **One call at a time.** wallet2 is not thread safe. `WalletEngine` serialises every
  native call with one `Mutex`, including `Wallet_startRefresh` and the 1 s snapshot
  poll. `WalletEngineTest.startingTheScanIsSerialisedWithEveryOtherNativeCall` is the
  regression test for that rule.
- **`PendingTransaction` is not a GC object.** Every path that creates one disposes it
  (`prepareSend` failure, `commit` success/failure/expiry, `discard`, `close`), with
  `MONERO_Wallet_disposeTransaction(wallet, pending)` — never with `MONERO_free`,
  which skips the C++ destructor and frees a `new`-allocated object through `free()`.
- **Strings.** Every `const char*` the C API returns comes from `strdup`, so
  `MONERO_free` (which is `free`) is the matching release. The shim copies each one
  into a Java string immediately.
- **Exceptions do not cross.** monero_c wraps each export in `DEBUG_START()`/`DEBUG_END()`, and `DEBUG_END()` catches C++ exceptions and calls `std::abort()`: an exception inside the engine ends the process instead of surfacing as an error code. wallet2 itself reports bad input through `status`/`errorString` rather than exceptions (wrong password, unaffordable amount, unknown address all come back as a failed handle), but the abort path is the reason `NativeWalletBackend` validates what it can in Kotlin (password rules, address shape, amount range, non-zero handle) before the first native call.
