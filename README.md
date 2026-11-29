# ShadowCore

**Monero mining, network pulse, and remote node workbench for Android.**

ShadowCore is the black twin of [PocketCore](https://github.com/CoreJBH/pocketcore): where
PocketCore verifies Bitcoin, ShadowCore mines, watches and steers Monero — a light RandomX
session, the chain's live pulse, and a remote `monerod` console in one dense, dark screen.

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="140" alt="ShadowCore icon">
</p>

## What is in the app

| Tab | What it does |
|---|---|
| **MINE** | A light RandomX session in an isolated `:miner` process, with a `specialUse` foreground service, 1 Hz atomic snapshots, JIT/interpreter badges, pool details and honest power gates (40 °C throttles, 43 °C pauses, 20 % battery floor while unplugged, charging-only by default). |
| **PULSE** | Block height, next-block ring, reward, network hashrate/difficulty, mempool and fee, a live block feed (`kB` / `weight`, never "gas"), and XMR/USD. |
| **WALLET** | A local Monero wallet: create a 25-word seed (with a backup check), restore from a seed at a month's block height, receive on labelled subaddresses with a locally drawn QR, send with a fee quoted from an unsigned transaction, and a journal of what this device sent. Native `libshadowcore_wallet.so` + `libmonero_wallet2_api_c.so`; a build without them runs a labelled SIM adapter. |
| **NODE** | Remote `monerod` JSON-RPC: MoneroWorld, a LAN node or a Tor `.onion` address, chain sync, peers, block/transaction lookup, and a `PUBLIC API · PRIVACY ↓` badge when the xmrchain fallback is in use. |
| **SETTINGS** | Pool, threads, RandomX mode, power gates, Tor, pinning, the encrypted vault and a local-only diagnostics log. |

The three work tabs are linked by default and each link can be broken on
purpose: NODE's daemon and Tor setting are what WALLET syncs through, and the
wallet's primary address is what MINE mines to. `USE WALLET ADDRESS` / `FOLLOW
NODE` put a link back; a typed address or a wallet-only node overrides it. See
[`docs/wallet-engine.md`](docs/wallet-engine.md).

All text is English, all money is USD. There is no Korean string and no KRW anywhere:
`tools/verify-english.py` fails the build if one appears.

## Status — M0

The app skeleton, the five screens, the `:miner` process, the power gates, the RPC layer,
the network transport, the encrypted vault and the wallet engine (JNI contract, 37 calls,
SIM fallback, vault-backed metadata and send journal) are implemented and tested.

**The mining engine is in this repository from M0.** XMRig 6.27.0 (`arm64-v8a`, 16 KB
pages, GPLv3) is built into `app/src/main/jniLibs/arm64-v8a/libxmrig.so`; its source,
patches and build scripts are in [`native/`](native/README.md). When the library is present
the service starts the real engine; a build without it (unit tests, a stripped checkout)
falls back to a **simulation adapter**, and only then does the MINE screen show a `SIM`
badge and SETTINGS say `ENGINE SIMULATED ADAPTER`. Simulation numbers are never presented
as measurements.

The JNI surface is frozen in [`docs/jni-interface.md`](docs/jni-interface.md); the Kotlin
object is `com.corejbh.shadowcore.miner.NativeMiner` and its seven `native*` methods must
keep their names because the C symbols are named after them. The shipped engine has not
yet been run on a device in this repository's checks (no device attached during the build);
the first real session is the smoke test in `docs/build.md`.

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

## Install

GitHub Releases + [Obtainium](https://github.com/ImranR98/Obtainium). ShadowCore is not on
Google Play: on-device mining is not a Play policy fit.

## Privacy

No account, no analytics, no crash reporter, no ad. Settings and secrets stay on the device;
the vault is AES-256-GCM under a key only the Android Keystore can use, and backups are
disabled. Node and price requests can go through Orbot's SOCKS5; the mining connection
itself is made by XMRig (ABI v2 has no proxy parameter). See
[`docs/security.md`](docs/security.md).

## License

ShadowCore is licensed under the **GNU General Public License v3.0** (GPL-3.0), because it
links XMRig, which is GPLv3. See [`LICENSE`](LICENSE).

XMRig is Copyright (c) 2016-2026 xmrig.com and contributors, licensed under GPLv3.
Third-party notices, including the OFL font licenses, are in [`docs/third-party.md`](docs/third-party.md).
Monero is a trademark of the Monero Project; this app is not affiliated with it.
