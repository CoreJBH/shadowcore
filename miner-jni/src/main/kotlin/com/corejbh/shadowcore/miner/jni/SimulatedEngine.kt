package com.corejbh.shadowcore.miner.jni

import com.corejbh.shadowcore.model.MinerState
import org.json.JSONObject
import kotlin.math.max
import kotlin.random.Random

/**
 * Development adapter with the same seven calls as the native object:
 * version, probe, start, stop, isMining, stats, lastError.
 *
 * It exists so the app, the `:miner` process, the snapshot file and every screen
 * can be exercised before libxmrig.so is packaged. Its JSON carries
 * `"engine":"simulated"`, MINE shows a SIM chip while it runs, and Settings says
 * the engine is the simulated adapter, so none of its numbers can be mistaken
 * for XMRig's.
 */
class SimulatedEngine {

    private val lock = Any()
    private val random = Random(0x53484) // "SH"

    @Volatile private var state: MinerState = MinerState.IDLE
    @Volatile private var running = false
    private var workerThread: Thread? = null
    private var lastError = ""

    private var threads = 4
    private var lightMode = true
    private var pool = ""
    private var tlsEnabled = false
    private var tlsPin = ""
    private var startedAt = 0L
    private var hashes = 0L
    private var accepted = 0L
    private var rejected = 0L
    private var difficulty = 60_000L
    private var smoothed = 0.0
    private var peak = 0.0
    private var lastShareAt = 0L
    private var nextShareIn = 48L
    private var previousAverage = 0.0

    fun version(): String = "simulated-engine / xmrig-6.27.0-abi2"

    /** 0 = RWX available. The simulator claims the best case and labels itself SIM. */
    fun probeExecMem(): Int = 0

    fun start(
        poolUrl: String,
        wallet: String,
        workerId: String,
        threads: Int,
        lightMode: Boolean,
        cacheDir: String,
        tlsFingerprintHex: String,
    ): String {
        synchronized(lock) {
            if (running) return "engine already running"
            if (!poolUrl.startsWith("stratum+tcp://") && !poolUrl.startsWith("stratum+ssl://")) {
                lastError = "pool URL must be stratum+tcp:// or stratum+ssl://"
                return lastError
            }
            val pin = tlsFingerprintHex.trim()
            if (!poolUrl.startsWith("stratum+ssl://") && pin.isNotEmpty()) {
                lastError = "a TLS fingerprint needs a TLS pool"
                return lastError
            }
            if (pin.isNotEmpty() && (pin.length != 64 || !pin.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' })) {
                lastError = "tls fingerprint must be 64 hex characters"
                return lastError
            }
            this.threads = threads.coerceIn(1, 32)
            this.lightMode = lightMode
            tlsEnabled = poolUrl.startsWith("stratum+ssl://")
            tlsPin = pin.lowercase()
            pool = poolUrl.substringAfter("://")
            hashes = 0
            accepted = 0
            rejected = 0
            difficulty = 60_000L
            smoothed = 0.0
            previousAverage = 0.0
            peak = 0.0
            lastShareAt = 0
            nextShareIn = random.nextLong(38, 75)
            startedAt = System.nanoTime()
            lastError = ""
            state = MinerState.STARTING
            running = true
            workerThread = Thread({ loop() }, "sc-sim-engine").apply {
                isDaemon = true
                start()
            }
        }
        return ""
    }

    fun stop(): Boolean {
        val current: Thread?
        synchronized(lock) {
            if (!running && (state == MinerState.IDLE || state == MinerState.STOPPED)) return false
            state = MinerState.STOPPING
            running = false
            current = workerThread
            workerThread = null
        }
        current?.interrupt()
        current?.join(3_000)
        synchronized(lock) {
            state = MinerState.STOPPED
            smoothed = 0.0
        }
        return true
    }

    fun isMining(): Boolean = state == MinerState.MINING

    fun lastError(): String = lastError

    fun stats(): String = synchronized(lock) { buildJson() }

    private fun loop() {
        while (running) {
            try {
                Thread.sleep(TICK_MS)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
            tick()
        }
    }

    private fun tick() {
        synchronized(lock) {
            if (!running) return
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
            when {
                state == MinerState.STARTING && elapsedMs >= START_DELAY_MS -> state = MinerState.CONNECTING
                state == MinerState.CONNECTING && elapsedMs >= CONNECT_DELAY_MS -> state = MinerState.MINING
            }
            if (state != MinerState.MINING) return

            val uptime = elapsedMs / 1000
            val perThread = if (lightMode) PER_THREAD_LIGHT else PER_THREAD_FAST
            val base = threads * perThread
            val drift = 1.0 + 0.04 * kotlin.math.sin(uptime / 19.0)
            val noise = 1.0 + (random.nextDouble() - 0.5) * 0.07
            val instantaneous = max(0.0, base * drift * noise)
            smoothed = if (smoothed == 0.0) instantaneous else smoothed * 0.74 + instantaneous * 0.26
            previousAverage = previousAverage * 0.995 + smoothed * 0.005
            if (smoothed > peak) peak = smoothed
            hashes += smoothed.toLong()

            if (uptime - lastShareAt >= nextShareIn) {
                lastShareAt = uptime
                nextShareIn = random.nextLong(38, 75)
                accepted++
                if (random.nextInt(22) == 0) rejected++
            }
        }
    }

    private fun buildJson(): String {
        val elapsedMs = if (startedAt == 0L) 0 else (System.nanoTime() - startedAt) / 1_000_000
        val uptime = when (state) {
            MinerState.MINING, MinerState.CONNECTING -> elapsedMs / 1000
            else -> 0
        }
        return JSONObject().apply {
            put("state", state.name)
            put("engine", "simulated")
            put("hashrateHs", if (state == MinerState.MINING) smoothed else 0.0)
            put("hashrateHs60", if (state == MinerState.MINING) previousAverage else 0.0)
            put("hashrateHs15m", if (state == MinerState.MINING) previousAverage * 0.98 else 0.0)
            put("accepted", accepted)
            put("rejected", rejected)
            put("totalShares", accepted + rejected)
            put("hashesTotal", hashes)
            put("difficulty", difficulty)
            put("activeThreads", if (state == MinerState.MINING) threads else 0)
            put("jitActive", state == MinerState.MINING)
            put("execMemMode", 0)
            put("algo", "rx/0")
            put("pool", pool)
            put("tls", tlsStatusName())
            put("uptimeSec", uptime)
            put("lastError", lastError)
        }.toString()
    }

    /**
     * The simulator cannot verify a certificate, and it says so: a TLS session
     * here is always UNVERIFIED, never VERIFIED. A pinned pool therefore reads
     * PIN SET · NOT VERIFIED in this mode, which is the truth.
     */
    private fun tlsStatusName(): String = if (tlsEnabled) "UNVERIFIED" else "OFF"

    private companion object {
        const val TICK_MS = 1000L
        const val START_DELAY_MS = 400L
        const val CONNECT_DELAY_MS = 1100L
        const val PER_THREAD_LIGHT = 98.0
        const val PER_THREAD_FAST = 165.0
    }
}
