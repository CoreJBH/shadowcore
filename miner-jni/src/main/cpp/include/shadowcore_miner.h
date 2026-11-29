/*
 * ShadowCore native engine ABI - v2 (XMRig 6.27.0, arm64-v8a).
 *
 * The symbols below are implemented by the engine side (libxmrig.so) and are
 * bound to com.corejbh.shadowcore.miner.NativeMiner. The Java class and the
 * method names are part of the ABI: renaming either breaks the link at runtime,
 * so they are frozen here.
 *
 *   Java_com_corejbh_shadowcore_miner_NativeMiner_nativeVersion
 *   Java_com_corejbh_shadowcore_miner_NativeMiner_nativeProbeExecMem
 *   Java_com_corejbh_shadowcore_miner_NativeMiner_nativeStart
 *   Java_com_corejbh_shadowcore_miner_NativeMiner_nativeStop
 *   Java_com_corejbh_shadowcore_miner_NativeMiner_nativeIsMining
 *   Java_com_corejbh_shadowcore_miner_NativeMiner_nativeGetStatsSnapshot
 *   Java_com_corejbh_shadowcore_miner_NativeMiner_nativeLastError
 *
 * Call direction is Kotlin -> C only. No callback, no libuv thread entering the
 * JVM. nativeGetStatsSnapshot() reads a seqlock-protected POD copy and returns
 * a JSON string; Kotlin polls it once a second.
 *
 * nativeProbeExecMem: 0 = RWX available, 1 = W^X only (interpreter fallback),
 *                     2 = executable memory blocked.
 * nativeStart: "" on success, otherwise a human-readable error.
 */
#ifndef SHADOWCORE_MINER_ABI_H
#define SHADOWCORE_MINER_ABI_H

#define SC_ENGINE_ABI 2
#define SC_SNAPSHOT_KEYS \
    "state,hashrateHs,hashrateHs60,hashrateHs15m,accepted,rejected," \
    "totalShares,hashesTotal,difficulty,activeThreads,jitActive," \
    "execMemMode,algo,pool,uptimeSec"

#endif /* SHADOWCORE_MINER_ABI_H */
