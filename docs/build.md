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
