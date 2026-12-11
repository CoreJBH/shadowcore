package com.corejbh.shadowcore.miner.jni

import com.corejbh.shadowcore.model.EngineKind
import com.corejbh.shadowcore.model.MinerState
import com.corejbh.shadowcore.model.MiningSnapshot
import com.corejbh.shadowcore.model.PoolTlsStatus
import com.corejbh.shadowcore.model.PowerGateState
import com.corejbh.shadowcore.model.StopReason
import com.corejbh.shadowcore.model.ThermalStatus
import org.json.JSONObject

/**
 * The native engine's one-second snapshot, exactly as `nativeGetStatsSnapshot()`
 * returns it (contract v2):
 *
 * {"state":"MINING","hashrateHs":412.3,"hashrateHs60":398.1,"hashrateHs15m":0.0,
 *  "accepted":3,"rejected":0,"totalShares":3,"hashesTotal":1048576,
 *  "difficulty":60000,"activeThreads":6,"jitActive":true,"execMemMode":0,
 *  "algo":"rx/0","pool":"pool.supportxmr.com:3333","uptimeSec":128}
 *
 * Reading it never throws: a malformed line keeps the previous value, because a
 * broken snapshot must not stop a mining session.
 */
data class EngineStats(
    val state: MinerState = MinerState.IDLE,
    val hashrateHs: Double? = null,
    val hashrateHs60: Double? = null,
    val hashrateHs15m: Double? = null,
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
    /** Engine's TLS verdict (contract v3). Null when the engine did not report. */
    val tls: PoolTlsStatus? = null,
    val uptimeSec: Long = 0,
    val lastError: String = "",
    val engine: EngineKind = EngineKind.NATIVE,
)

object EngineJson {

    fun parse(json: String, lastError: String = "", previous: EngineStats = EngineStats()): EngineStats {
        if (json.isBlank()) return previous.copy(lastError = lastError)
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return previous.copy(lastError = lastError)

        val state = root.optString("state").toMinerState() ?: previous.state
        val engine = when (root.optString("engine").lowercase()) {
            "simulated" -> EngineKind.SIMULATED
            "native" -> EngineKind.NATIVE
            else -> previous.engine
        }
        return EngineStats(
            state = state,
            hashrateHs = root.positiveOrNull("hashrateHs") ?: previous.hashrateHs,
            hashrateHs60 = root.positiveOrNull("hashrateHs60") ?: previous.hashrateHs60,
            hashrateHs15m = root.positiveOrNull("hashrateHs15m") ?: previous.hashrateHs15m,
            accepted = root.optLong("accepted", previous.accepted).coerceAtLeast(0),
            rejected = root.optLong("rejected", previous.rejected).coerceAtLeast(0),
            totalShares = root.optLong("totalShares", previous.totalShares).coerceAtLeast(0),
            hashesTotal = root.optLong("hashesTotal", previous.hashesTotal).coerceAtLeast(0),
            difficulty = root.optLong("difficulty", previous.difficulty).coerceAtLeast(0),
            activeThreads = root.optInt("activeThreads", previous.activeThreads).coerceAtLeast(0),
            jitActive = root.optBoolean("jitActive", previous.jitActive),
            execMemMode = root.optInt("execMemMode", previous.execMemMode).coerceIn(0, 2),
            algo = root.optString("algo", previous.algo),
            pool = root.optString("pool", previous.pool),
            tls = PoolTlsStatus.parse(root.optString("tls").ifBlank { null }) ?: previous.tls,
            uptimeSec = root.optLong("uptimeSec", previous.uptimeSec).coerceAtLeast(0),
            lastError = lastError,
            engine = engine,
        )
    }

    /**
     * Adds the things the engine does not know: which adapter produced this,
     * the power-gate readings, why a session stopped, and the peak the UI has
     * seen. The extra keys are ignored by the engine and by older parsers.
     */
    fun toSnapshot(
        json: String,
        previous: MiningSnapshot = MiningSnapshot.IDLE,
        lastError: String = "",
        engine: EngineKind = EngineKind.NATIVE,
        power: PowerGateState = PowerGateState(),
        stopReason: StopReason? = null,
        peakHashrate: Double? = null,
        lastShareSeconds: Long? = null,
        updatedAtEpochMs: Long? = null,
    ): MiningSnapshot {
        val stats = parse(json, lastError).copy(engine = engine)
        return MiningSnapshot(
            state = stats.state,
            engine = engine,
            uptimeSeconds = stats.uptimeSec,
            hashrate10s = stats.hashrateHs,
            hashrate60s = stats.hashrateHs60,
            hashrate15m = stats.hashrateHs15m,
            peakHashrate = peakHashrate ?: previous.peakHashrate,
            accepted = stats.accepted,
            rejected = stats.rejected,
            totalShares = stats.totalShares,
            hashesTotal = stats.hashesTotal,
            difficulty = stats.difficulty,
            activeThreads = stats.activeThreads,
            jitActive = stats.jitActive,
            execMemMode = stats.execMemMode,
            algo = stats.algo,
            pool = stats.pool,
            tls = stats.tls ?: previous.tls,
            lastShareSeconds = lastShareSeconds ?: previous.lastShareSeconds,
            lastError = stats.lastError,
            updatedAtEpochMs = updatedAtEpochMs ?: previous.updatedAtEpochMs,
            stopReason = stopReason,
            power = power,
        )
    }

    /**
     * Reads the snapshot file the `:miner` service writes: the engine JSON plus
     * the service's extras (`engine`, `peak`, `last_share_s`, `power`, `stop`).
     */
    fun fromFile(json: String): MiningSnapshot {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return MiningSnapshot.IDLE
        val powerJson = root.optJSONObject("power")
        val engine = when (root.optString("engine").lowercase()) {
            "native" -> EngineKind.NATIVE
            "simulated" -> EngineKind.SIMULATED
            else -> EngineKind.SIMULATED
        }
        return toSnapshot(
            json = json,
            previous = MiningSnapshot.IDLE,
            lastError = root.optString("lastError", ""),
            engine = engine,
            power = PowerGateState(
                temperatureC = powerJson.optDoubleOrNull("temp_c"),
                thermalStatus = powerJson?.optString("thermal").orEmpty().toThermalStatus(),
                batteryPercent = powerJson.optIntOrNull("batt"),
                charging = powerJson?.optBoolean("charging", false) ?: false,
                stopBelow20 = powerJson?.optBoolean("stop_below20", true) ?: true,
                chargingOnly = powerJson?.optBoolean("charging_only", true) ?: true,
                powerSaveMode = powerJson?.optBoolean("power_save", false) ?: false,
            ),
            stopReason = root.optString("stop", "").stopReasonOrNull(),
            peakHashrate = root.optDoubleOrNull("peak"),
            lastShareSeconds = root.optLongOrNull("last_share_s"),
            updatedAtEpochMs = root.optLongOrNull("ts"),
        )
    }

    private fun JSONObject?.optDoubleOrNull(key: String): Double? {
        if (this == null || !has(key) || isNull(key)) return null
        val value = optDouble(key, Double.NaN)
        return if (value.isFinite()) value else null
    }

    private fun JSONObject?.optIntOrNull(key: String): Int? {
        if (this == null || !has(key) || isNull(key)) return null
        return optInt(key, -1).takeIf { it >= 0 }
    }

    private fun JSONObject?.optLongOrNull(key: String): Long? {
        if (this == null || !has(key) || isNull(key)) return null
        return optLong(key, -1).takeIf { it >= 0 }
    }

    private fun String.toThermalStatus(): ThermalStatus = when (uppercase()) {
        "LIGHT" -> ThermalStatus.LIGHT
        "MODERATE" -> ThermalStatus.MODERATE
        "SEVERE" -> ThermalStatus.SEVERE
        "CRITICAL" -> ThermalStatus.CRITICAL
        "EMERGENCY" -> ThermalStatus.EMERGENCY
        "SHUTDOWN" -> ThermalStatus.SHUTDOWN
        else -> ThermalStatus.NONE
    }

    private fun JSONObject.positiveOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val value = optDouble(key, 0.0)
        return if (value.isFinite() && value > 0.0) value else null
    }

    private fun String.toMinerState(): MinerState? = when (uppercase()) {
        "IDLE" -> MinerState.IDLE
        "STARTING" -> MinerState.STARTING
        "CONNECTING" -> MinerState.CONNECTING
        "MINING" -> MinerState.MINING
        "STOPPING" -> MinerState.STOPPING
        "STOPPED" -> MinerState.STOPPED
        "ERROR" -> MinerState.ERROR
        else -> null
    }
}

/** Stop reasons travel outside the native JSON; read them back here. */
fun String.stopReasonOrNull(): StopReason? = when (uppercase()) {
    "USER" -> StopReason.USER
    "THERMAL" -> StopReason.THERMAL
    "BATTERY" -> StopReason.BATTERY
    "CHARGER_REMOVED" -> StopReason.CHARGER_REMOVED
    "POWER_SAVE" -> StopReason.POWER_SAVE
    "MEMORY" -> StopReason.MEMORY
    "ERROR" -> StopReason.ERROR
    else -> null
}

/** Thermal status names, so the power block can be written without Android. */
fun ThermalStatus.contractName(): String = name
