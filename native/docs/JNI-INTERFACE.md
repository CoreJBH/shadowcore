# ShadowCore — native engine (XMRig / RandomX) JNI interface

The contract lives in the repository's `docs/jni-interface.md`; this file is the
engine-side pointer so a build of `native/` alone still says where the ABI is defined.
It replaces the Korean PoC draft that this directory shipped with (its sizes, its
"default to the notls build" advice and its snapshot JSON predate ABI v2).

What matters when touching `native/`:

- **Symbols** — seven `Java_com_corejbh_shadowcore_miner_NativeMiner_*` functions, named
  after the Kotlin object; neither the package/class nor the method names may move.
- **Pool address** — `jni/pool_url.h` turns `stratum+ssl://host:port`,
  `stratum+tcp://host:port`, `tls://…`, `ssl://…` or a bare `host:port` into
  `host:port` plus an explicit `tls` boolean, and rejects anything else with an English
  message that `nativeStart()` returns unchanged. Run `sh native/test/run.sh` after
  changing it; the Kotlin mirror is `miner-jni/.../jni/PoolUrl.kt`.
- **Snapshot JSON** — carries `ts` (epoch ms of the sample) besides the counters; the app
  writes it into the 4 KB snapshot file with a CRC32 header (see
  `docs/jni-interface.md` §5–6).
- **Seqlock** — `publish()` keeps the release fence between the payload copy and the even
  `seq`; the reader's acquire fence and the file CRC32 are the matching guarantees.
- **Build** — `01-libuv.sh` → `02-openssl.sh` → `03-xmrig.sh` → `05-slim.sh` →
  `07-verify.sh`, with `native/README.md` pinning versions and the shipped hash.

The shipped binary is `app/src/main/jniLibs/arm64-v8a/libxmrig.so`
(8,302,832 B, SHA-256 `f8eb87f7bbe2e82640585d13fe5e49773af8873af717a8e6e295ae32868b15c4`).
