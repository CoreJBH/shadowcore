# Native engine JNI interface — v3

Owner of the engine: `@jeonbyeongheon3` (XMRig 6.27.0, `arm64-v8a`, NDK r30).
Consumer: the app, through `com.corejbh.shadowcore.miner.NativeMiner`.

## 1. ABI is the class and the method names

The C symbols are named after the Kotlin class, so neither may move:

```
Java_com_corejbh_shadowcore_miner_NativeMiner_nativeVersion
Java_com_corejbh_shadowcore_miner_NativeMiner_nativeProbeExecMem
Java_com_corejbh_shadowcore_miner_NativeMiner_nativeStart
Java_com_corejbh_shadowcore_miner_NativeMiner_nativeStop
Java_com_corejbh_shadowcore_miner_NativeMiner_nativeIsMining
Java_com_corejbh_shadowcore_miner_NativeMiner_nativeGetStatsSnapshot
Java_com_corejbh_shadowcore_miner_NativeMiner_nativeLastError
```

```kotlin
package com.corejbh.shadowcore.miner

object NativeMiner {
    external fun nativeVersion(): String
    external fun nativeProbeExecMem(): Int          // 0 RWX, 1 W^X only, 2 blocked
    external fun nativeStart(
        poolUrl: String, wallet: String, worker: String,
        threads: Int, lightMode: Boolean, cacheDir: String,
        tlsFingerprintHex: String,               // ABI 3: pool pin, 64 hex or ""
    ): String                                       // "" = success, else error text
    external fun nativeStop(): Boolean
    external fun nativeIsMining(): Boolean
    external fun nativeGetStatsSnapshot(): String   // JSON, non-blocking
    external fun nativeLastError(): String
}
```

`System.loadLibrary("xmrig")` is attempted once and guarded. Without the library the app
runs the simulation adapter and labels it SIM; it never crashes on class load.

## 2. Threading model

Kotlin calls C only. The engine never calls back into the JVM.

```
Kotlin (Default)                    Native
────────────────                    ─────────────────────────────────────────
nativeStart() ─────► start thread: Process → Controller → init() → start()
                     (uv_default_loop created on that thread)
           ◄──── start result (condvar, ≤ 15 s)
                     loop thread: uv_run(NOWAIT) + 20 ms sleep
                     sampler thread: every 1 s reads /2/summary into a POD
                                     snapshot under a seqlock
coroutine 1 Hz ────► nativeGetStatsSnapshot()  (seqlock copy, no mutex, no alloc)
nativeStop() ──────► stop flag → loop join → controller->stop()
```

`publish()` writes the POD under an odd `seq`, puts a `std::atomic_thread_fence(release)`
between the payload copy and the even `seq`, and the reader copies under an acquire fence
before re-checking `seq`. g_snap is a plain struct, so on arm64 those fences — not the
atomic counter alone — are what order the payload against the sequence.

## 3. States

`IDLE → STARTING → CONNECTING → MINING → STOPPING → STOPPED`, `ERROR` on failure.
`CONNECTING` means the pool TCP connection/login is in progress; MINE shows CONNECTING and
does not invent a hashrate before `MINING`.

## 4. Pool address and TLS

`nativeStart()` decides TLS from the address, once, in `native/jni/pool_url.h`:

| Input scheme (case-insensitive) | Sent to XMRig | `tls` in the config |
|---|---|---|
| `stratum+ssl://`, `stratum+tls://`, `ssl://`, `tls://` | `host:port` | `true` |
| `stratum+tcp://`, `stratum://`, `tcp://` | `host:port` | `false` |
| none (`host:port`) | `host:port` | `false` |
| anything else (`https://`, `stratum+udp://`, …) | — | rejected with an error |

The scheme is stripped and the config carries `"url": "host:port"` next to an explicit
`"tls": true|false`, so the URL and the flag cannot disagree. The earlier bridge wrote
`"tls": false` unconditionally and relied on XMRig OR-ing the URL scheme into the flag
(`Pool.cpp`: `m_flags.set(FLAG_TLS, Json::getBool(object, kTls) || m_url.isTLS())`), which
made a TLS pool look like a plaintext one in the config it logged and left nothing that
would fail if XMRig ever stopped reading the scheme.

Rejected input never reaches XMRig: `nativeStart()` returns the message as its error
string, e.g. `pool url scheme must be stratum+tcp://, stratum+ssl://, tls:// or host:port`,
`pool url must include a port (host:port)`, `pool url IPv6 address must be [addr]:port`.

The Kotlin mirror (`miner-jni/.../jni/PoolUrl.kt`) applies the same rules for the settings
check, the notification label and the pre-start error, and must be changed with the header.
Both sides are tested:

- C++: `sh native/test/run.sh` (host compiler, 32 cases)
- Kotlin: `miner-jni/src/test/.../PoolUrlTest.kt` (same cases)

## 5. Snapshot JSON (v2)

```json
{"state":"MINING","ts":1795940400123,"hashrateHs":412.3,"hashrateHs60":398.1,"hashrateHs15m":0.0,
 "accepted":3,"rejected":0,"totalShares":3,"hashesTotal":1048576,
 "difficulty":60000,"activeThreads":6,"jitActive":true,"execMemMode":0,
 "algo":"rx/0","pool":"pool.supportxmr.com:3333","uptimeSec":128}
```

| Key | Meaning |
|---|---|
| `ts` | when the sampler produced this snapshot, epoch ms (wall clock) |
| `hashrateHs`, `hashrateHs60`, `hashrateHs15m` | 10 s / 60 s / 15 min averages (`Hashrate::calc`) |
| `accepted`, `rejected`, `totalShares` | share counters |
| `difficulty` | current job difficulty, raw pool value |
| `activeThreads` | RandomX VM threads |
| `jitActive` | RandomX is running JIT-compiled code |
| `execMemMode` | probe result: 0 RWX, 1 W^X only, 2 blocked |
| `pool`, `uptimeSec`, `algo` | as reported by the engine |

The service adds keys the engine does not know when it writes the 1 Hz snapshot file:
`engine` (`native`/`simulated`), `peak`, `last_share_s`, `ts`, `stop`, `power`. It writes
its own `ts` (the moment the file content was produced), which the reader treats as the
sample's time. `pool` is the bare `host:port` the bridge sent, never a scheme.

A missing number is shown as `—`, never as a measured zero. A malformed line keeps the
previous snapshot.

## 6. Snapshot file (`:miner` → UI)

One 4 KB page, little endian:

```
magic(4) "SCS1" | version(2)=2 | seq(4) | len(2) | crc32(4) | json[2048] | padding
offset 0          4              6         10       12         16
```

Writer (`SnapshotWriter`): `seq` odd → payload → `len` → `crc32` → `seq` even. Reader
(`SnapshotReader`) accepts a copy only when `seq` was even before and after the copy **and**
the CRC32 over the payload matches the header. Both nets matter on arm64: a mapped
`put*`/`get*` pair has no release/acquire ordering between the two processes, so a reader
can see a half-written payload next to the new length; the checksum rejects that copy and
the reader retries (8 attempts, then `null` for that second and the UI keeps its last
value).

`CRC32` is `java.util.zip.CRC32` over exactly `len` bytes of UTF-8. A JSON longer than 2048
bytes is cut on a UTF-8 character boundary rather than mid-character. Version 1 (no CRC,
12-byte header) is ignored, so an old file reads as "no session".

Freshness is the JSON's `ts`, not the file's mtime: an mmap write does not reliably bump
`lastModified()`. `SnapshotReader.ageMillis()` returns `null` for a missing file, unreadable
JSON, or `ts <= 0`, and `0` when the device clock stepped backwards (never a negative age).
The UI treats `null` as unknown and only "fresh" when `ts` is within 3.5 s.

## 7. JIT probe and interpreter fallback

`nativeStart` probes before creating RandomX:

1. `mmap(RWX)` → write `ret` → execute → 0
2. `mmap(RW)` → `mprotect(RX)` → execute → 1
3. both fail → 2

Anything but 0 sets `RxCache::setJitAllowed(false)`; the VM runs the portable interpreter
and the app shows `INTERPRETER` (mode 1) or `BLOCKED` (mode 2) instead of `JIT`.

## 8. Memory and threads

- `lightMode = true` → cache 256 MiB + 2 MiB per thread.
- `lightMode = false` → `randomx.mode=auto`; XMRig falls back to light below
  `2080 + 256 MiB` of RAM.
- Fixed by the wrapper: `randomx.1gb-pages=false`, `rdmsr=false`, `wrmsr=false`,
  `numa=false`, `cpu.huge-pages=true`, `donate-level=1`.
- Default threads: `availableProcessors() - 2`, minimum 1.
- **ABI v2 has no runtime thread control.** The app stores a new thread count and applies it
  on the next start; `THROTTLED` at 40 °C is a badge, and 43 °C still stops the session.

## 9. Packaging

The APK ships one engine library: `app/src/main/jniLibs/arm64-v8a/libxmrig.so`
(8,301,880 B, SHA-256 `0b79f4f0cf55497c5fa4f8ff5c54d3c4f850ad73fb975cbf98e0a581f970cfec`,
RandomX + Argon2 with OpenSSL TLS, three `LOAD` segments at 16 KB, no `libc++_shared`). Its
source, patches and build scripts are in `native/` (GPLv3 — see `native/README.md`).

`app/build.gradle.kts` pins `ndk { abiFilters += "arm64-v8a" }` and
`packaging { jniLibs { useLegacyPackaging = false } }`: the library stays uncompressed in
the APK, so a 16 KB-page device maps it straight from the zip and
`zipalign -c -P 16 4` can verify the entry.

A `06-notls.sh` variant (2.1 MiB) exists for size. XMRig built without TLS ignores the
`stratum+ssl://` scheme and sends the login in plaintext to that port, so a notls build
fails at the pool instead of refusing locally: ship it only together with a build flag
that also removes the TLS switch from SETTINGS.

## 10. Pool TLS authentication

`WITH_TLS=ON` buys encryption; authentication comes from the pin. XMRig's stratum client
does not verify the certificate chain, so `Client::Tls::verify()` is the whole trust
decision: it compares the server certificate's SHA-256 (DER, 64 hex) with the pool's
`tls-fingerprint` key, and with that key present it closes the connection **before login**
when the digest differs.

ABI 3 is the channel for that key. The eighth argument of `nativeStart` is the pin: 64 hex
characters or empty. The bridge lowercases and validates it (anything else is refused as
"tls fingerprint must be 64 hex characters"), refuses a pin on a non-TLS pool ("a TLS
fingerprint needs a TLS pool"), and writes `"tls-fingerprint"` into the generated pool
object next to `"tls": true`. The Kotlin side (`security/PoolCertificate.kt`) fetches the
same digest from a one-shot TLS handshake so the user never has to compute it.

The app refuses to start a TLS pool without a pin for that host, and `ALLOW INSECURE
STRATUM` only ever applies to a plaintext pool: it neither downgrades TLS nor bypasses a
pin. A pin typed as an SPKI base64 digest is rejected rather than converted, because the
engine hashes the certificate, not the public key.

Every snapshot carries the engine's verdict as `"tls"`:
`OFF` (plaintext pool), `UNVERIFIED` (TLS up or connecting with no pin, or a pin the
handshake has not proven yet), `VERIFIED` (a pinned handshake completed — the engine only
reaches login after the digest matched), `MISMATCH` (the certificate differed and the
connection was dropped; the reason comes from the engine's own "Failed to verify server
certificate fingerprint" line through a log backend), `FAILED` (the handshake failed with
no peer certificate). A snapshot without the key reads as "the engine did not report", and
the UI then says PIN SET · NOT VERIFIED instead of claiming a verification that never
happened — the same shape the simulated adapter produces.

## 11. Verification

`tools/verify-jni-abi.sh` checks the seven exported symbols, `tools/verify-16kb.sh`
checks every LOAD segment is `0x4000`-aligned and that the APK is zipaligned with `-P 16`,
and `native/test/run.sh` runs the pool-URL rules on the build host.
