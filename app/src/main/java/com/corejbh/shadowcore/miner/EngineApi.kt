package com.corejbh.shadowcore.miner

import com.corejbh.shadowcore.miner.jni.SimulatedEngine
import com.corejbh.shadowcore.model.EngineKind

/**
 * The seven calls of the native engine, with one Kotlin implementation that
 * delegates to libxmrig and one that runs the simulation. The service only sees
 * this surface, so the engine can be swapped without touching the state machine
 * or the snapshot writer.
 */
interface EngineApi {
    val kind: EngineKind
    fun version(): String
    fun probeExecMem(): Int
    fun start(poolUrl: String, wallet: String, worker: String, threads: Int, lightMode: Boolean, cacheDir: String): String
    fun stop(): Boolean
    fun isMining(): Boolean
    fun stats(): String
    fun lastError(): String
}

class NativeEngineApi : EngineApi {
    override val kind = EngineKind.NATIVE
    override fun version(): String = NativeMiner.nativeVersion()
    override fun probeExecMem(): Int = NativeMiner.nativeProbeExecMem()
    override fun start(
        poolUrl: String,
        wallet: String,
        worker: String,
        threads: Int,
        lightMode: Boolean,
        cacheDir: String,
    ): String = NativeMiner.nativeStart(poolUrl, wallet, worker, threads, lightMode, cacheDir)
    override fun stop(): Boolean = NativeMiner.nativeStop()
    override fun isMining(): Boolean = NativeMiner.nativeIsMining()
    override fun stats(): String = NativeMiner.nativeGetStatsSnapshot()
    override fun lastError(): String = NativeMiner.nativeLastError()
}

class SimulationEngineApi(private val engine: SimulatedEngine = SimulatedEngine()) : EngineApi {
    override val kind = EngineKind.SIMULATED
    override fun version(): String = engine.version()
    override fun probeExecMem(): Int = engine.probeExecMem()
    override fun start(
        poolUrl: String,
        wallet: String,
        worker: String,
        threads: Int,
        lightMode: Boolean,
        cacheDir: String,
    ): String = engine.start(poolUrl, wallet, worker, threads, lightMode, cacheDir)
    override fun stop(): Boolean = engine.stop()
    override fun isMining(): Boolean = engine.isMining()
    override fun stats(): String = engine.stats()
    override fun lastError(): String = engine.lastError()
}

object EngineFactory {
    /**
     * Picks libxmrig when the APK actually ships it, otherwise the simulation.
     * The choice is reported in every snapshot and drawn as SIM on the screen.
     */
    fun create(): EngineApi = if (NativeMiner.isAvailable()) NativeEngineApi() else SimulationEngineApi()
}
