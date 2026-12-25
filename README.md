# ShadowCore

**Monero mining, network pulse, and remote node workbench for Android.**

ShadowCore is the black twin of [PocketCore](https://github.com/CoreJBH/pocketcore): where
PocketCore verifies Bitcoin, ShadowCore mines, watches and steers Monero — a light RandomX
session, the chain's live pulse, a local wallet, and a remote `monerod` console in one dense,
dark screen.

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="140" alt="ShadowCore icon: a black tesseract with a glowing Monero orange core">
</p>

<p align="center">
  <img alt="Release v1.0.2" src="https://img.shields.io/badge/release-v1.0.2-ff6600?style=flat-square">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square">
  <img alt="ABI arm64-v8a" src="https://img.shields.io/badge/ABI-arm64--v8a-38bdf8?style=flat-square">
  <img alt="RandomX, XMRig 6.27.0" src="https://img.shields.io/badge/RandomX-XMRig%206.27.0-fb8c00?style=flat-square">
  <img alt="Wallet engine monero_c 0.18.4.6" src="https://img.shields.io/badge/wallet-monero__c%200.18.4.6-7c8cf8?style=flat-square">
  <img alt="No Google Play Services" src="https://img.shields.io/badge/Play%20Services-none-07090d?style=flat-square">
  <img alt="GPL-3.0" src="https://img.shields.io/badge/licence-GPL--3.0-ff6600?style=flat-square">
</p>

## Download

`v1.0.2` carries `shadowcore-v1.0.2-arm64-release.apk` — 34,396,843 bytes (32.8 MB),
SHA-256 `ab606fbafc587cd95838268ff58243d822ef1327c79bbc851fdb23e8a72488c4`. The same hash
is in the release's `SHA256SUMS.txt`. Take it from [Releases](../../releases/latest) and
check it before installing:

```sh
sha256sum shadowcore-v1.0.2-arm64-release.apk
# ab606fbafc587cd95838268ff58243d822ef1327c79bbc851fdb23e8a72488c4
sha256sum -c SHA256SUMS.txt --ignore-missing

apksigner verify --print-certs shadowcore-v1.0.2-arm64-release.apk
# Signer #1 certificate SHA-256 digest: 0bcfdef6741d10c6eedf17240f78f8bfad44c0351bd7f96db3196df223cfcaa2
# CN=CoreJBH, OU=ShadowCore, RSA 4096
```

The APK is signed with the release key, never the debug key. `versionCode` is 3 and
`versionName` is `1.0.2`, `minSdk` 26, `targetSdk` 36, `arm64-v8a` only. ShadowCore is not
on Google Play — on-device mining is not a Play policy fit — so the release lives on GitHub
and in [Obtainium](https://github.com/ImranR98/Obtainium), which can follow this repository
and install each new release.

## What is in the app

| Tab | What it does |
|---|---|
| **MINE** | A light RandomX session in an isolated `:miner` process, with a `specialUse` foreground service, 1 Hz atomic snapshots, JIT/interpreter badges, pool details and honest power gates (40 °C throttles, 43 °C pauses, 20 % battery floor while unplugged, charging-only by default). |
| **PULSE** | Block height, next-block ring, reward, network hashrate/difficulty, mempool and fee, a live block feed (`kB` / `weight`, never "gas"), and XMR/USD. |
| **WALLET** | A local Monero wallet: create a 25-word seed (with a backup check), restore from a seed at a month's block height, receive on labelled subaddresses with a locally drawn QR, send with a fee quoted from an unsigned transaction, and a journal of what this device sent. Native `libshadowcore_wallet.so` + `libmonero_wallet2_api_c.so`; a build without them runs a labelled SIM adapter. |
| **NODE** | Remote `monerod` JSON-RPC: MoneroWorld, a LAN node or a Tor `.onion` address, chain sync, peers, block/transaction lookup, and a `PUBLIC API · PRIVACY ↓` badge when the xmrchain fallback is in use. |
| **SETTINGS** | Pool, threads, RandomX mode, power gates, Tor, pinning, the encrypted vault and a local-only diagnostics log. |

The mining engine keeps XMRig's own donation at its minimum of 1 %: about one minute
in a hundred is mined for the XMRig developers, not for your address.

The three work tabs are linked by default and each link can be broken on
purpose: NODE's daemon and Tor setting are what WALLET syncs through, and the
wallet's primary address is what MINE mines to. `USE WALLET ADDRESS` / `FOLLOW
NODE` put a link back; a typed address or a wallet-only node overrides it. See
[`docs/wallet-engine.md`](docs/wallet-engine.md).

All text is English, all money is USD. There is no Korean string and no KRW anywhere:
`tools/verify-english.py` fails the build if one appears.

## Status — v1.0.2

`v1.0.2` makes a TLS pool an authenticated endpoint instead of a merely encrypted one, and
puts every pin in one place:

- **Pool certificate pinning, end to end.** The engine ABI gains its eighth argument
  (`nativeStart(..., tlsFingerprintHex)`, ABI 3) and the bridge writes `tls-fingerprint` into
  the pool config, so XMRig compares the pool certificate's DER SHA-256 itself and drops the
  connection **before login** when it differs. `libxmrig.so` was rebuilt from XMRig 6.27.0
  with the same three patches; its size and SHA-256 are in `native/README.md`.
- **SETTINGS fetches the digest.** `FETCH CERT` does one TLS handshake to the pool, shows the
  DER SHA-256 (hex, what the engine compares) and the SPKI SHA-256 (base64, what the NODE pin
  takes), and saves only after `I checked the pool address before fetching.` A typed 64-hex
  digest works too; a base64 SPKI pin is refused with the reason, not converted.
- **Eight states, one function.** `PoolPinState.of` decides `NO TLS`, `NO TLS · PIN IDLE`,
  `UNPINNED`, `PIN SET · NOT VERIFIED`, `PINNED & VERIFIED`, `PIN MISMATCH — BLOCKED`,
  `PIN SET · OTHER HOST` and `TLS FAILED`; the POOL card, the header chip and the START gate
  all read that one value. A TLS pool does not start without a pin for its host, a pin
  captured for another host is never reused, and `ALLOW INSECURE STRATUM` only ever applies to
  a plaintext pool.
- **The engine reports its verdict.** Every snapshot carries `"tls"` as `OFF`, `UNVERIFIED`,
  `VERIFIED`, `MISMATCH` or `FAILED`; a snapshot without it reads `PIN SET · NOT VERIFIED`
  instead of a verification that did not happen.
- **One source per secret.** 1.0.1 kept the node pin digest in the settings file *and* in the
  vault; the settings copy is migrated into the vault on first launch and deleted, and the
  RPC client reads the digest from the vault per call.

196 unit tests, `:app:lintDebug` with 0 errors and 0 Korean strings pass on the release
commit. A build without the new library reports ABI 3 but says `PIN SET · NOT VERIFIED`:
verification is never assumed.

## Status — v1.0.1

`v1.0.1` is the first-release fix pass, and it fixes what a real phone found:

- **CREATE WALLET closed the app.** Every wallet open called
  `MONERO_Wallet_setupBackgroundSync` with a null cache password. That export in the shipped
  monero_c `0.18.4.6-RC2` ignores the `syncType` argument (it hard-codes
  `BackgroundSync_CustomPassword`) and builds `std::string()` from the pointer without a null
  check, so the null was a `strlen(NULL)` inside `libmonero_wallet2_api_c.so` — a SIGSEGV
  right after the wallet file was created. Opening a wallet no longer calls that export at
  all (wallet2's own default is `BackgroundSync_Off`, which is what the app wants), the shim
  turns a null cache password into `""`, the Kotlin signature no longer accepts null, and
  `native/wallet/verify.sh` step 7 fails the build if a jstring is forwarded as NULL again.
- **The bottom tab bar hid its labels behind the three-button navigation bar.** The inset was
  applied inside a fixed 76 dp row, leaving 28 dp for the indicator, icons and labels. The
  inset is now outside the height, so the bar is 64 dp of real content above whatever inset
  the device uses (gesture or three-button).
- **The launcher icon was 1.5x too large.** The tesseract now covers 49.5 % of every icon
  canvas — the same proportion PocketCore uses — instead of 75.5 %, so the round launcher
  mask no longer clips the outer cube. `tools/make_icons.py` measures that ratio from the
  artwork instead of assuming it.
- **The header mark is the ShadowCore tesseract**, not the old Monero hexagon.

The first published build carries the five screens, the `:miner` process, the power gates,
the RPC layer, the network transport, the encrypted vault, the XMRig engine and the wallet
engine (JNI contract, 38 calls, SIM fallback, vault-backed metadata and send journal) —
173 unit tests, lint and the packaging checks pass on the release commit.

**The mining engine is in the APK from the first build.** XMRig 6.27.0 (`arm64-v8a`, 16 KB
pages, GPLv3) is built into `app/src/main/jniLibs/arm64-v8a/libxmrig.so`; its source,
patches and build scripts are in [`native/`](native/README.md). When the library is present
the service starts the real engine; a build without it (unit tests, a stripped checkout)
falls back to a **simulation adapter**, and only then does the MINE screen show a `SIM`
badge and SETTINGS say `ENGINE SIMULATED ADAPTER`. Simulation numbers are never presented
as measurements.

The wallet engine is monero_c `0.18.4.6-RC2` behind our own JNI shim:
`libmonero_wallet2_api_c.so` (23,480,680 B) and `libshadowcore_wallet.so` (27,976 B), both
16 KB aligned, both in the APK. A build without them cannot crash on class load: WALLET says
`ENGINE PENDING` and runs the simulation, labelled as such.

The JNI surface is frozen in [`docs/jni-interface.md`](docs/jni-interface.md); the Kotlin
object is `com.corejbh.shadowcore.miner.NativeMiner` and its seven `native*` methods must
keep their names because the C symbols are named after them. The repository's checks run
without a device, so the first real session is the smoke test in `docs/build.md` — and
v1.0.1 exists because that smoke test found the wallet crash described above, not because
the build was clean.

## Cryptography

Monero hides the sender, the recipient and the amount; ShadowCore is a workbench
on that chain, not a re-implementation of it. What the wallet reads, consensus
enforces:

| Construction | What it hides | What still holds |
| --- | --- | --- |
| Ring signature (CLSAG) | which member of the ring signed | one signature per output; a key image makes a second spend detectable |
| Stealth / one-time address | the address that was published | only the holder of the view key can recognise the output |
| RingCT (Pedersen commitments + Bulletproofs+) | every amount | commitments balance; the range proof keeps a value non-negative |
| RandomX (memory-hard PoW) | the ASIC advantage | a general-purpose CPU stays competitive, which is why a phone mines at all |

On the device: the wallet scans blocks from its restore height instead of asking a
node for its own outputs, the wallet password, metadata and journal are AES-256-GCM
ciphertext under an Android Keystore key, and `allowBackup=false` keeps them out of
cloud backup and device transfer. A pool's stratum TLS is authenticated by a pinned
certificate digest (ABI 3, `tls-fingerprint`), so the pool cannot be impersonated quietly;
the NODE tab's RPC pin is an optional SPKI pin on top of that.

## Honest numbers

Mining Monero on a phone earns very little. A light RandomX thread is roughly 100 H/s;
against the whole network that is a fraction of a cent per day. ShadowCore exists to learn,
to contribute a few hashes and to watch the chain — not for income. The app says so in
ABOUT, in the README and in the store description.

## Build

```sh
# JDK 17, Android SDK 36, NDK 30 (only needed once libxmrig.so is present)
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The debug APK is signed with the usual `~/.android/debug.keystore`. On a build host whose
`user.home` does not exist (a container without a passwd entry), pass `-Duser.home=$HOME`
or Gradle looks for the keystore under a relative `?/.android`.

`minSdk 26`, `targetSdk 36`, `arm64-v8a` only. `NDK`/`CMake` are pinned in `docs/build.md`.
16 KB ELF page alignment is checked by `tools/verify-16kb.sh`; the JNI contract by
`tools/verify-jni-abi.sh`.

A release build needs `keystore/keystore.properties` (git-ignored) or the
`SHADOWCORE_KEYSTORE_*` environment variables, and is signed with the release key only.

## Install

`shadowcore-v1.0.2-arm64-release.apk` from [Releases](../../releases/latest), or through
[Obtainium](https://github.com/ImranR98/Obtainium) pointed at this repository. Android 8.0
(API 26) or newer, `arm64-v8a` only. ShadowCore is not on Google Play: on-device mining is
not a Play policy fit.

## Privacy

No account, no analytics, no crash reporter, no ad. Settings and secrets stay on the device;
the vault is AES-256-GCM under a key only the Android Keystore can use, and backups are
disabled. Node and price requests can go through Orbot's SOCKS5; the mining connection
itself is made by XMRig (ABI v3 added the pool pin; it still has no proxy parameter). See
[`docs/security.md`](docs/security.md).

## License

ShadowCore is licensed under the **GNU General Public License v3.0** (GPL-3.0), because it
links XMRig, which is GPLv3. See [`LICENSE`](LICENSE).

XMRig is Copyright (c) 2016-2026 xmrig.com and contributors, licensed under GPLv3.
Third-party notices, including the OFL font licenses, are in [`docs/third-party.md`](docs/third-party.md).
Monero is a trademark of the Monero Project; this app is not affiliated with it.
