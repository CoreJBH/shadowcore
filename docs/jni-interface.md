# Native engine JNI interface — v2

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

## 3. States

`IDLE → STARTING → CONNECTING → MINING → STOPPING → STOPPED`, `ERROR` on failure.
`CONNECTING` means the pool TCP connection/login is in progress; MINE shows CONNECTING and
does not invent a hashrate before `MINING`.

## 4. Snapshot JSON (v2)

```json
{"state":"MINING","hashrateHs":412.3,"hashrateHs60":398.1,"hashrateHs15m":0.0,
 "accepted":3,"rejected":0,"totalShares":3,"hashesTotal":1048576,
 "difficulty":60000,"activeThreads":6,"jitActive":true,"execMemMode":0,
 "algo":"rx/0","pool":"pool.supportxmr.com:3333","uptimeSec":128}
```

| Key | Meaning |
|---|---|
| `hashrateHs`, `hashrateHs60`, `hashrateHs15m` | 10 s / 60 s / 15 min averages (`Hashrate::calc`) |
| `accepted`, `rejected`, `totalShares` | share counters |
| `difficulty` | current job difficulty, raw pool value |
| `activeThreads` | RandomX VM threads |
| `jitActive` | RandomX is running JIT-compiled code |
| `execMemMode` | probe result: 0 RWX, 1 W^X only, 2 blocked |
| `pool`, `uptimeSec`, `algo` | as reported by the engine |

The service adds keys the engine does not know when it writes the 1 Hz snapshot file:
`engine` (`native`/`simulated`), `peak`, `last_share_s`, `ts`, `stop`, `power`.

A missing number is shown as `—`, never as a measured zero. A malformed line keeps the
previous snapshot.

## 5. JIT probe and interpreter fallback

`nativeStart` probes before creating RandomX:

1. `mmap(RWX)` → write `ret` → execute → 0
2. `mmap(RW)` → `mprotect(RX)` → execute → 1
3. both fail → 2

Anything but 0 sets `RxCache::setJitAllowed(false)`; the VM runs the portable interpreter
and the app shows `INTERPRETER` (mode 1) or `BLOCKED` (mode 2) instead of `JIT`.

## 6. Memory and threads

- `lightMode = true` → cache 256 MiB + 2 MiB per thread.
- `lightMode = false` → `randomx.mode=auto`; XMRig falls back to light below
  `2080 + 256 MiB` of RAM.
- Fixed by the wrapper: `randomx.1gb-pages=false`, `rdmsr=false`, `wrmsr=false`,
  `numa=false`, `cpu.huge-pages=true`, `donate-level=1`.
- Default threads: `availableProcessors() - 2`, minimum 1.
- **ABI v2 has no runtime thread control.** The app stores a new thread count and applies it
  on the next start; `THROTTLED` at 40 °C is a badge, and 43 °C still stops the session.

## 7. Packaging

Two engine builds exist and cannot coexist in one APK (different ABI):

| Build | Size | Use |
|---|---|---|
| `libxmrig.so` notls | ~2.0 MiB | plaintext stratum (the default posture) |
| `libxmrig.so` with TLS | ~8.7 MiB | `stratum+ssl` pools |

Place the chosen file at `app/src/main/jniLibs/arm64-v8a/libxmrig.so`. The app passes
`stratum+tcp://` or `stratum+ssl://` according to SETTINGS; a notls build with an ssl URL
will refuse to connect with a clear error. A future build variant will ship both.

## 8. Verification

`tools/verify-jni-abi.sh` checks the seven exported symbols, `tools/verify-16kb.sh`
checks every LOAD segment is `0x4000`-aligned and that the APK is zipaligned with `-P 16`.
