package com.corejbh.shadowcore.miner

/**
 * Kotlin side of the native XMRig engine, exactly as the engine side fixed it
 * (docs/JNI-INTERFACE.md, 2026-11-29):
 *
 *  - the object and its seven methods are the ABI; JNI symbols are named after
 *    this class and must not move,
 *  - every call happens on a Kotlin dispatcher; the engine never calls back,
 *  - start() returns "" on success or a human-readable error,
 *  - getStatsSnapshot() reads a lock-free native snapshot and is safe to poll
 *    once a second.
 *
 * libxmrig.so (XMRig 6.27.0, RandomX + Argon2, TLS) is packaged in
 * app/src/main/jniLibs/arm64-v8a/ from M0 on, and its GPLv3 source and build
 * scripts live in native/. Loading is still attempted once and guarded: a build
 * without the library runs the simulation adapter (labels SIM) instead of
 * crashing on class load, which keeps the unit-test and emulator builds usable.
 */
object NativeMiner {

    private val loaded: Boolean by lazy {
        try {
            System.loadLibrary("xmrig")
            true
        } catch (missing: UnsatisfiedLinkError) {
            false
        } catch (denied: SecurityException) {
            false
        }
    }

    fun isAvailable(): Boolean = loaded

    external fun nativeVersion(): String

    /** 0 = RWX available, 1 = W^X only, 2 = executable memory blocked. */
    external fun nativeProbeExecMem(): Int

    external fun nativeStart(
        poolUrl: String,
        wallet: String,
        worker: String,
        threads: Int,
        lightMode: Boolean,
        cacheDir: String,
        /**
         * Pool certificate digest (DER SHA-256, 64 lowercase hex) or "" for no
         * pin. ABI 3; the engine reports its verdict as `tls` in every snapshot.
         */
        tlsFingerprintHex: String,
    ): String

    external fun nativeStop(): Boolean

    external fun nativeIsMining(): Boolean

    external fun nativeGetStatsSnapshot(): String

    external fun nativeLastError(): String
}
