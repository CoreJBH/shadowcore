# Build

## Toolchain

| Item | Value |
|---|---|
| JDK | 17 |
| Gradle | 8.13 (wrapper) |
| AGP | 8.11.1 |
| Kotlin | 2.0.21 |
| compileSdk / targetSdk | 36 |
| minSdk | 28 (Android 9) |
| ABI | `arm64-v8a` only |
| NDK (engine side) | `30.0.16248370` |
| CMake | `3.22.1` |

`local.properties` must point at the Android SDK (`sdk.dir=...`); it is git-ignored.

## Debug build and checks

```sh
./gradlew :app:testDebugUnitTest     # unit tests
./gradlew :app:lintDebug             # lint: 0 errors
./gradlew :app:assembleDebug         # app/build/outputs/apk/debug/app-debug.apk
```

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

Every LOAD segment must print `0x4000`. The M0 APK ships no native library, so the script
reports "no bundled .so" and exits 0.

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

## Engine drop-in

```sh
cp libxmrig.so app/src/main/jniLibs/arm64-v8a/
./gradlew :app:assembleDebug
tools/verify-jni-abi.sh
```

No Kotlin change is needed: `NativeMiner.isAvailable()` flips to true, the SIM badge
disappears, and the service starts the real engine.
