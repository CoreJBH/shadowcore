# Build

## Toolchain

| Item | Value |
|---|---|
| JDK | 17 |
| Gradle | 8.13 (wrapper) |
| AGP | 8.11.1 |
| Kotlin | 2.0.21 |
| compileSdk / targetSdk | 36 |
| minSdk | 26 (Android 8.0) |
| ABI | `arm64-v8a` only |
| NDK (engine side) | `30.0.16248370` |
| CMake | `3.22.1` |

`local.properties` must point at the Android SDK (`sdk.dir=...`); it is git-ignored.

minSdk is 26. The only API 28 call in the app is `Application.getProcessName()`, used to
recognise the `:miner` process; `ShadowCoreApplication` guards it with
`Build.VERSION.SDK_INT >= P` and reads `/proc/self/cmdline` on 26/27. The two theme
attributes that arrived in API 27 (`windowLightNavigationBar`,
`windowLayoutInDisplayCutoutMode`) live in `res/values-v27/themes.xml`, so lint's `NewApi`
check stays at 0 errors with minSdk 26.

## Debug build and checks

```sh
./gradlew :app:testDebugUnitTest     # unit tests
./gradlew :app:lintDebug             # lint: 0 errors
./gradlew :app:assembleDebug         # app/build/outputs/apk/debug/app-debug.apk
```

The debug APK needs the standard `~/.android/debug.keystore`. On a container without a
passwd entry for the build user, the JVM's `user.home` is not a directory and Gradle
resolves the keystore to a relative `?/.android/debug.keystore`; pass `-Duser.home=$HOME`
to `./gradlew` there.

`minifyEnabled` is off for debug; release shrinking keeps OkHttp and Tink. A release build
needs `keystore/keystore.properties` (git-ignored) or `SHADOWCORE_KEYSTORE_*` environment
variables; it is never signed with the debug key.

## 16 KB ELF pages

Android 15+ can run 16 KB pages. The engine side links with:

```
-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384
```

`miner-jni/src/main/cpp/CMakeLists.txt` carries the same flags for the wrapper, and
`tools/verify-16kb.sh` checks:

```sh
llvm-readelf -lW app/src/main/jniLibs/arm64-v8a/libxmrig.so | awk '$1=="LOAD"{print $NF}'
zipalign -c -P 16 -v 4 app-debug.apk
```

Every LOAD segment must print `0x4000`. The APK ships the engine library
(`app/src/main/jniLibs/arm64-v8a/libxmrig.so`, 8,301,880 B), so both checks run for real
instead of reporting "nothing to check". `jniLibs.useLegacyPackaging` is `false`, which
keeps the entry uncompressed and lets `zipalign -P 16` verify it.

## Native engine source

`native/` holds the GPLv3 corresponding source of `libxmrig.so`: the JNI bridge
(`jni/xmrig_jni.cpp`), its pool-URL rules (`jni/pool_url.h`) with their host test
(`test/run.sh`), the three XMRig patches, the build scripts, and the toolchain wrapper.
`native/README.md` records the exact XMRig/libuv/OpenSSL versions, the shipped library's
SHA-256, and the rebuild commands. Never change `jni/xmrig_jni.cpp` or `jni/pool_url.h`
without rebuilding the library: the binary and those sources must stay one pair.

## Wallet engine payload

Phase 2 ships two more libraries, both `arm64-v8a`, both 16 KB aligned:

| File | Size | SHA-256 |
|---|---|---|
| `app/src/main/jniLibs/arm64-v8a/libmonero_wallet2_api_c.so` | 23,480,680 B | `f0503068f2a8258d3b5af5a6d37a10c0bdb02315615dc09232116b84e07c6c54` |
| `app/src/main/jniLibs/arm64-v8a/libshadowcore_wallet.so` | 27,976 B | `f3c5dc52828d08e37c1fa328dff935f58b134e68b51dbd300dbfa1f29f9efb63` |

The first is the monero_c v0.18.4.6-RC2 release binary (LGPL-3.0, stripped); the
second is the JNI shim compiled from `native/wallet/jni/shadowcore_wallet_jni.c` plus
`native/wallet/monero-api/monero_wallet2_api_c_dispose.cpp` (the `PendingTransaction`
wrapper the engine does not export). The
shim's `DT_NEEDED` names the engine, and Android resolves that by SONAME, so neither
file may be renamed. `native/wallet/README.md` records provenance; `native/wallet/build.sh`
strips the engine, compiles the shim and verifies the pair:

```sh
sh native/wallet/build.sh
sh native/wallet/verify.sh              # ELF/16 KB, SONAME, ABI, dispose vtable, JNI surface, path leak
tools/verify-jni-abi.sh                 # both NativeMiner (7) and NativeWallet (38)
```

`libc++_shared.so` is deliberately **not** shipped: neither library needs it (the
engine static-links the C++ runtime, and the shim's one C++ unit links the static
libc++ with `-static-libstdc++`), so the `DT_NEEDED` list of
the payload is `libc/libm/libdl/liblog` plus the engine for the shim. If a future engine
build starts to need it, a 16 KB `libc++_shared.so` has to be placed in `jniLibs/` and
`system/loadLibrary` order adjusted; `native/wallet/verify.sh` fails when that happens.

## Reproducibility

- `android.experimental.enableSourceSetPathsMap=true` (already in `gradle.properties`)
- `dependenciesInfo { includeInApk = false }` is not needed for debug; add it for a release
  build if F-Droid asks.
- The engine side records the XMRig tag and patch hashes in its own repository; this
  repository pins the ABI instead (`docs/jni-interface.md`).
- `BuildConfig.GIT_COMMIT` is read from `git rev-parse` and becomes `dev` outside a
  git checkout; it is shown in SETTINGS → ABOUT.

## CI

`docs/ci/build.yml` is the GitHub Actions workflow (tests, lint, assemble, 16 KB and
JNI checks, APK artifact). The GitHub App used to push this repository has no
`workflows` permission, so the file lives here instead of `.github/workflows/`; copy it
there from the web UI or a locally authenticated push to enable CI.

## Engine drop-in and device smoke test

The library is already in place (`app/src/main/jniLibs/arm64-v8a/libxmrig.so`, source in
`native/`). Replacing it is the same three steps:

```sh
cp native/out/arm64-v8a-slim/libxmrig.so app/src/main/jniLibs/arm64-v8a/
./gradlew :app:assembleDebug
tools/verify-jni-abi.sh && tools/verify-16kb.sh app/build/outputs/apk/debug/app-debug.apk
```

No Kotlin change is needed: `NativeMiner.isAvailable()` flips to true, the SIM badge
disappears, and the service starts the real engine.

What a host build cannot prove, and a device must: install the debug APK on an
`arm64-v8a` phone, set a wallet and a pool, press start, and check that the state leaves
CONNECTING within ~30 s, `accepted` grows, `jitActive`/`execMemMode` are reported, and the
`:miner` process stays alive with the screen off. `adb shell dumpsys activity processes |
 grep shadowcore` shows both processes; `adb logcat -s XmrigJNI` shows the engine's own
lines (`miner started (jit=.., execmem=..)`). That session was not run for this commit —
no device was attached to the build host.
