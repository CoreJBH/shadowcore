package com.corejbh.shadowcore.model

/**
 * The engine lifecycle, shared by the native engine (libxmrig.so) and the
 * simulation adapter. `CONNECTING` is a real state of the native engine: the
 * pool TCP connection is up and login has been sent, but no job has arrived
 * yet. The UI must not show a hashrate before `MINING`.
 */
enum class MinerState { IDLE, STARTING, CONNECTING, MINING, STOPPING, STOPPED, ERROR }

enum class StopReason { USER, THERMAL, BATTERY, CHARGER_REMOVED, POWER_SAVE, MEMORY, ERROR }

enum class RandomXMode { LIGHT, FAST }

/**
 * Whether the numbers on screen come from the native XMRig engine or the
 * development adapter. A simulation is always labelled SIM on the MINE screen.
 */
enum class EngineKind { NATIVE, SIMULATED }

/** The badge the JIT probe earns. `execMemMode`: 0 RWX, 1 W^X only, 2 blocked. */
enum class ExecBadge { JIT, INTERPRETER, BLOCKED, UNKNOWN }

/**
 * What the engine itself says about the pool's TLS identity in the current
 * session. The engine verifies the certificate against `tls-fingerprint` before
 * it sends a login, so VERIFIED means a pinned handshake completed; MISMATCH
 * means the presented certificate did not match the pin and the engine dropped
 * the connection. `null` (not OFF) is "the engine did not report this", which
 * is how an older library reads: the UI must then say PIN SET · NOT VERIFIED.
 *
 * OFF       pool is not TLS at all
 * UNVERIFIED TLS is up (or still connecting) with no pin, or the pin is not yet
 *            proven by a completed handshake
 * VERIFIED  pinned handshake completed; the certificate matched
 * MISMATCH  the presented certificate did not match the pin; connection dropped
 * FAILED    the TLS handshake itself failed (no peer certificate, TLS error)
 */
enum class PoolTlsStatus {
    OFF,
    UNVERIFIED,
    VERIFIED,
    MISMATCH,
    FAILED;

    companion object {
        /** Engine contract name, or null for an unknown/missing value. */
        fun parse(raw: String?): PoolTlsStatus? = when (raw?.uppercase()) {
            "OFF" -> OFF
            "UNVERIFIED" -> UNVERIFIED
            "VERIFIED" -> VERIFIED
            "MISMATCH" -> MISMATCH
            "FAILED" -> FAILED
            else -> null
        }
    }
}

data class MinerConfig(
    val poolHost: String = DEFAULT_POOL_HOST,
    val poolPort: Int = DEFAULT_POOL_PORT,
    val poolTls: Boolean = false,
    val walletAddress: String = "",
    val workerId: String = "shadowcore",
    val threads: Int = 1,
    val mode: RandomXMode = RandomXMode.LIGHT,
    val hugePages: Boolean = true,
    val dutyCycle: Double = 1.0,
) {
    val poolUrl: String
        get() = buildString {
            append(if (poolTls) "stratum+ssl://" else "stratum+tcp://")
            append(poolHost)
            append(':')
            append(poolPort)
        }

    companion object {
        // P2Pool's public mini pool answers on 3333 in plaintext; that is why
        // the default posture is LIGHT + no TLS + the ALLOW INSECURE STRATUM
        // consent in Settings.
        const val DEFAULT_POOL_HOST = "p2pool.io"
        const val DEFAULT_POOL_PORT = 3333
        const val MIN_THREADS = 1
        const val MAX_THREADS = 32
        const val MIN_DUTY = 0.2
        const val MAX_DUTY = 1.0

        /** RandomX wants one VM per core, but phones throttle; leave two cores. */
        fun defaultThreads(cores: Int = Runtime.getRuntime().availableProcessors()): Int =
            (cores - 2).coerceAtLeast(1).coerceAtMost(MAX_THREADS)

        fun clampThreads(threads: Int, cores: Int): Int =
            threads.coerceIn(MIN_THREADS, maxOf(MIN_THREADS, cores.coerceAtMost(MAX_THREADS)))
    }
}

/**
 * One second of engine state, read from the native snapshot JSON (contract v2)
 * or produced by the simulation adapter. A field the engine did not report is
 * `null`, and the screen shows a dash instead of a zero nobody measured.
 */
data class MiningSnapshot(
    val state: MinerState = MinerState.IDLE,
    val engine: EngineKind = EngineKind.SIMULATED,
    val uptimeSeconds: Long = 0,
    val hashrate10s: Double? = null,
    val hashrate60s: Double? = null,
    val hashrate15m: Double? = null,
    val peakHashrate: Double? = null,
    val accepted: Long = 0,
    val rejected: Long = 0,
    val totalShares: Long = 0,
    val hashesTotal: Long = 0,
    val difficulty: Long = 0,
    val activeThreads: Int = 0,
    val jitActive: Boolean = false,
    val execMemMode: Int = 2,
    val algo: String = "rx/0",
    val pool: String = "",
    /** Engine's TLS verdict for this session; null when it did not report one. */
    val tls: PoolTlsStatus? = null,
    val lastShareSeconds: Long? = null,
    val lastError: String = "",
    val stopReason: StopReason? = null,
    val power: PowerGateState = PowerGateState(),
    /** When the service wrote this snapshot, epoch ms; 0 when read from nothing. */
    val updatedAtEpochMs: Long = 0,
) {
    val lastShareLabel: String
        get() = lastShareSeconds?.let { DurationText.clock(it) } ?: "\u2014"

    /**
     * JIT (green) only when the engine says the RandomX cache really is
     * compiled; W^X-only ROMs get INTERPRETER; a blocked exec mapping gets
     * BLOCKED. No badge while nothing has run.
     */
    val execBadge: ExecBadge
        get() = when {
            jitActive -> ExecBadge.JIT
            execMemMode == 1 -> ExecBadge.INTERPRETER
            execMemMode == 2 && state != MinerState.IDLE && state != MinerState.STOPPED -> ExecBadge.BLOCKED
            state == MinerState.IDLE || state == MinerState.STOPPED -> ExecBadge.UNKNOWN
            else -> ExecBadge.INTERPRETER
        }

    /** CONNECTING and STARTING are "on" but not yet producing hashes. */
    val active: Boolean
        get() = state == MinerState.MINING || state == MinerState.STARTING || state == MinerState.CONNECTING

    companion object {
        val IDLE = MiningSnapshot()
    }
}

/**
 * The power-gate verdict, derived purely from readings so the rule is testable
 * without a phone. 40 C halves the threads, 43 C pauses; below 20 % pauses only
 * when unplugged (a charging phone at 15 % is fine), and CHARGING ONLY is the
 * default posture.
 */
data class PowerGateState(
    val temperatureC: Double? = null,
    val thermalStatus: ThermalStatus = ThermalStatus.NONE,
    val batteryPercent: Int? = null,
    val charging: Boolean = false,
    val stopBelow20: Boolean = true,
    val chargingOnly: Boolean = true,
    val powerSaveMode: Boolean = false,
) {
    val verdict: GateVerdict
        get() = when {
            thermalStatus >= ThermalStatus.SEVERE -> GateVerdict.PAUSED_THERMAL
            temperatureC != null && temperatureC >= STOP_TEMPERATURE_C -> GateVerdict.PAUSED_THERMAL
            powerSaveMode -> GateVerdict.PAUSED_POWER_SAVE
            chargingOnly && batteryPercent != null && !charging -> GateVerdict.PAUSED_CHARGER
            stopBelow20 && !charging && batteryPercent != null && batteryPercent < LOW_BATTERY_PERCENT ->
                GateVerdict.PAUSED_BATTERY
            thermalStatus >= ThermalStatus.LIGHT ||
                (temperatureC != null && temperatureC >= THROTTLE_TEMPERATURE_C) -> GateVerdict.THROTTLED
            else -> GateVerdict.ALL_OK
        }

    fun effectiveThreads(configured: Int): Int = when (verdict) {
        GateVerdict.THROTTLED -> maxOf(1, configured / 2)
        else -> configured
    }

    companion object {
        const val THROTTLE_TEMPERATURE_C = 40.0
        const val STOP_TEMPERATURE_C = 43.0
        const val LOW_BATTERY_PERCENT = 20
    }
}

enum class ThermalStatus { NONE, LIGHT, MODERATE, SEVERE, CRITICAL, EMERGENCY, SHUTDOWN }

enum class GateVerdict { ALL_OK, THROTTLED, PAUSED_THERMAL, PAUSED_BATTERY, PAUSED_CHARGER, PAUSED_POWER_SAVE }

/** The chain facts `PULSE` and `NODE` draw, taken from monerod's own RPC. */
data class ChainSnapshot(
    val height: Long = 0,
    val targetHeight: Long = 0,
    val difficulty: String = "0",
    val txCount: Long = 0,
    val txPoolSizeBytes: Long = 0,
    /** Null when a restricted node omits the counts rather than reporting 0. */
    val outgoingConnections: Int? = null,
    val incomingConnections: Int? = null,
    val status: String = "OFFLINE",
    val version: String = "",
    val nettype: String = "mainnet",
    val lastBlockTimestamp: Long = 0,
    val lastBlockRewardAtomic: Long = 0,
    val lastBlockWeightBytes: Long = 0,
    val lastBlockTxCount: Long = 0,
    val lastBlockHash: String = "",
    val rttMs: Long = 0,
) {
    val synced: Boolean
        get() = targetHeight <= 0 || height >= targetHeight

    val syncPercent: Int
        get() = if (targetHeight <= 0) 0 else ((height * 100) / targetHeight).coerceIn(0, 100).toInt()

    /** "32 out · 11 in", or the honest restricted-RPC fallback the spec asks for. */
    val peersLabel: String
        get() {
            val out = outgoingConnections
            val incoming = incomingConnections
            // A restricted monerod may omit the counts, and some builds report
            // 0/0 instead of refusing the field. Both mean "not available".
            return if (out == null && incoming == null || (out ?: 0) + (incoming ?: 0) == 0) {
                "N/A (restricted)"
            } else {
                "${out ?: 0} out \u00B7 ${incoming ?: 0} in"
            }
        }
}

data class NetworkStats(
    val hashrateHs: Double = 0.0,
    val difficulty: String = "0",
    val blockTimeSeconds: Double = 120.0,
    val txRate: Double = 0.0,
    val hashrateChange24h: Double? = null,
    val difficultyChange24h: Double? = null,
)

data class MempoolInfo(
    val bytes: Long = 0,
    val pendingTxs: Long = 0,
    val medianFeeAtomicPerKb: Long = 0,
    val backlogBytes: Long = 0,
) {
    companion object {
        const val SOFT_LIMIT_BYTES = 60L * 1_000_000L
    }
}

data class PriceQuote(
    val usd: Double = 0.0,
    val change24hPercent: Double? = null,
    val volumeUsd: Double? = null,
    val marketCapUsd: Double? = null,
    val series: List<Double> = emptyList(),
    val fetchedAtEpochMs: Long = 0L,
    val stale: Boolean = false,
) {
    companion object {
        val EMPTY = PriceQuote()
    }
}

enum class TransportKind { DIRECT, TOR }

enum class NodeKind { MONEROWORLD, LAN, ONION, CUSTOM }

/** A remote monerod address the NODE tab can select. Secrets are not kept here. */
data class NodePreset(
    val id: String,
    val label: String,
    val host: String,
    val port: Int,
    val kind: NodeKind,
    val tls: Boolean,
    val note: String = "",
) {
    val transport: TransportKind
        get() = if (kind == NodeKind.ONION) TransportKind.TOR else TransportKind.DIRECT
}

enum class RpcRoute { NODE, PUBLIC_API }

data class RpcLookupResult(
    val query: String,
    val kind: LookupKind,
    val height: Long = 0,
    val hash: String = "",
    val weightBytes: Long = 0,
    val txCount: Int = 0,
    val feeAtomic: Long = 0,
    val verified: Boolean = false,
    val error: String = "",
)

enum class LookupKind { BLOCK, TX }

/** Keys the vault can hold. Adding one never changes the vault format. */
enum class VaultKey {
    NODE_URL,
    NODE_TLS_PIN,
    POOL_URL,
    POOL_PASSWORD,
    WORKER_ID,
    WALLET_SEED_REF,

    /**
     * The pool's pinned certificate digest: the DER SHA-256 of the pool
     * certificate as 64 lowercase hex characters, which is exactly what the
     * engine's `tls-fingerprint` compares. The host it was captured for lives in
     * the settings (`poolPinHost`) because it is not a secret; the digest is.
     */
    POOL_TLS_PIN,

    /** Phase 2: the wallet file password, AES-256-GCM sealed by the Keystore. */
    WALLET_PASSWORD,

    /** Phase 2: [com.corejbh.shadowcore.wallet.WalletMeta] as JSON — no seed. */
    WALLET_META,

    /** Phase 2: the local transaction journal as JSON (sends this device signed). */
    WALLET_JOURNAL,

    /**
     * The daemon's `--rpc-login` password. A secret, so it lives here and not in
     * the settings file: only the user name is a setting.
     */
    NODE_RPC_PASSWORD,

    /** The same, for the wallet's own node when it overrides the NODE tab. */
    WALLET_NODE_RPC_PASSWORD,
}

/**
 * The session state machine the `:miner` service runs, separated from the
 * coroutine that serialises it so the rules are testable without Android.
 * The engine's own CONNECTING state is carried inside [MiningSnapshot]; this
 * table only guards start/stop.
 */
object MinerTransitions {
    fun startRequested(current: MinerState): MinerState? =
        if (current == MinerState.IDLE || current == MinerState.STOPPED || current == MinerState.ERROR) {
            MinerState.STARTING
        } else {
            null
        }

    fun startSucceeded(current: MinerState): MinerState? =
        if (current == MinerState.STARTING) MinerState.MINING else null

    fun startFailed(current: MinerState): MinerState? =
        if (current == MinerState.STARTING) MinerState.ERROR else null

    fun stopRequested(current: MinerState): MinerState? =
        if (current == MinerState.MINING || current == MinerState.STARTING) MinerState.STOPPING else null

    fun stopFinished(current: MinerState): MinerState? =
        if (current == MinerState.STOPPING) MinerState.STOPPED else null

    fun timedOut(current: MinerState): MinerState? =
        if (current == MinerState.STARTING || current == MinerState.STOPPING) MinerState.ERROR else null
}

/** Host comparisons for pinning: a pin belongs to a host, not to a string. */
object PoolHost {

    /** `stratum+ssl://Pool.Example:3333` -> `pool.example`. */
    fun normalize(raw: String): String = raw.trim()
        .removePrefix("stratum+ssl://")
        .removePrefix("stratum+tcp://")
        .removePrefix("https://")
        .removePrefix("http://")
        .substringBefore('/')
        .substringBefore(':')
        .lowercase()

    /** True only when both name the same non-empty host. */
    fun same(left: String, right: String): Boolean {
        val host = normalize(left)
        return host.isNotEmpty() && host == normalize(right)
    }
}

/** Formatting that must read the same in the engine process and the UI. */
object DurationText {
    fun clock(totalSeconds: Long): String {
        val seconds = totalSeconds.coerceAtLeast(0)
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) "%02d:%02d:%02d".format(java.util.Locale.US, h, m, s)
        else "%02d:%02d".format(java.util.Locale.US, m, s)
    }

    fun compact(totalSeconds: Long): String {
        val seconds = totalSeconds.coerceAtLeast(0)
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        return when {
            h > 0 -> "${h}h ${m}m"
            m > 0 -> "${m}m ${seconds % 60}s"
            else -> "${seconds}s"
        }
    }
}
