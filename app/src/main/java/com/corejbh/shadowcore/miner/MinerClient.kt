package com.corejbh.shadowcore.miner

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.corejbh.shadowcore.common.MoneroAddress
import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.data.vault.KeyVault
import com.corejbh.shadowcore.miner.jni.EngineJson
import com.corejbh.shadowcore.miner.jni.PoolUrl
import com.corejbh.shadowcore.miner.jni.PoolUrlResult
import com.corejbh.shadowcore.model.MinerState
import com.corejbh.shadowcore.model.MiningSnapshot
import com.corejbh.shadowcore.model.PoolHost
import com.corejbh.shadowcore.model.VaultKey
import com.corejbh.shadowcore.telemetry.LocalLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import java.io.File

/** One read of the snapshot file, with the freshness the UI needs to be honest. */
data class MinerFrame(
    val snapshot: MiningSnapshot,
    val fresh: Boolean,
    val ageMillis: Long?,
)

/**
 * The UI side of the miner. Commands go out as explicit intents to the `:miner`
 * process; the only thing coming back is the snapshot file, read once a second.
 * There is no binder callback and no shared mutable state between the processes,
 * which is what makes an LMK kill survivable.
 */
class MinerClient(
    context: Context,
    private val vault: KeyVault,
    private val settings: StateFlow<AppSettings>,
    private val log: LocalLog,
) {
    private val app = context.applicationContext
    private val snapshotFile = File(app.filesDir, MiningService.SNAPSHOT_PATH)

    /**
     * [payoutOverride] is the WALLET link's resolved address (AUTO mode). When it
     * is blank the stored address is used, which is what a manual entry sets.
     */
    suspend fun start(payoutOverride: String? = null): Result<Unit> {
        val current = settings.value
        val payout = payoutOverride?.trim()?.takeIf { it.isNotEmpty() } ?: current.walletAddress.trim()
        // Checked here as well as in the engine so the user sees the reason in
        // the app instead of a failed session in the :miner process.
        val pool = PoolUrl.parse(current.poolUrl)
        if (pool is PoolUrlResult.Invalid) {
            return Result.failure(IllegalStateException(pool.message))
        }
        if (NativeMiner.isAvailable() && !MoneroAddress.isPlausible(payout)) {
            return Result.failure(IllegalStateException("Set a Monero wallet address before starting the engine."))
        }
        if (!current.poolTls && !current.allowInsecureStratum) {
            return Result.failure(
                IllegalStateException(
                    "Plaintext stratum is off. Use a TLS pool, or enable ALLOW INSECURE STRATUM in SETTINGS " +
                        "to mine against ${current.poolHost}:${current.poolPort} without TLS.",
                ),
            )
        }
        if (current.threads < 1) {
            return Result.failure(IllegalStateException("Thread count must be at least 1."))
        }
        // A TLS pool is only started with a pin captured for that host. The same
        // rule is drawn on the MINE screen; enforcing it here too means an old
        // screen state or a direct call cannot slip an unpinned TLS session past
        // the user.
        val tlsPin = if (current.poolTls) {
            val stored = if (current.poolPinEnabled) vault.getText(VaultKey.POOL_TLS_PIN).orEmpty().trim() else ""
            if (stored.isBlank()) {
                return Result.failure(
                    IllegalStateException(
                        "This TLS pool has no pinned certificate. Fetch the pool certificate in SETTINGS " +
                            "and save its SHA-256 before starting.",
                    ),
                )
            }
            if (!PoolHost.same(current.poolPinHost, current.poolHost)) {
                return Result.failure(
                    IllegalStateException(
                        "The stored pin belongs to ${current.poolPinHost.ifBlank { "another host" }}. " +
                            "Fetch the certificate for ${current.poolHost} and save that.",
                    ),
                )
            }
            stored
        } else {
            ""
        }
        val worker = (vault.getText(VaultKey.WORKER_ID) ?: current.workerId).ifBlank { "shadowcore" }
        val intent = Intent(app, MiningService::class.java)
            .setAction(MiningService.ACTION_START)
            .putExtra(MiningService.EXTRA_POOL_URL, current.poolUrl)
            .putExtra(MiningService.EXTRA_WALLET, payout)
            .putExtra(MiningService.EXTRA_WORKER, worker)
            .putExtra(MiningService.EXTRA_TLS_PIN, tlsPin)
            .putExtra(MiningService.EXTRA_THREADS, current.threads)
            .putExtra(MiningService.EXTRA_LIGHT_MODE, current.mode == com.corejbh.shadowcore.model.RandomXMode.LIGHT)
            .putExtra(MiningService.EXTRA_STOP_BELOW_20, current.stopBelow20)
            .putExtra(MiningService.EXTRA_CHARGING_ONLY, current.chargingOnly)
        return runCatching {
            ContextCompat.startForegroundService(app, intent)
            log.info(
                "miner",
                "start requested: ${current.poolUrl} threads=${current.threads} " +
                    (if (tlsPin.isNotBlank()) "tls=pin" else "tls=none"),
            )
        }
    }

    fun stop() {
        app.startService(Intent(app, MiningService::class.java).setAction(MiningService.ACTION_STOP))
        log.info("miner", "stop requested")
    }

    fun setThreads(threads: Int) {
        app.startService(
            Intent(app, MiningService::class.java)
                .setAction(MiningService.ACTION_THREADS)
                .putExtra(MiningService.EXTRA_THREADS, threads),
        )
    }

    fun updateGates(stopBelow20: Boolean, chargingOnly: Boolean) {
        app.startService(
            Intent(app, MiningService::class.java)
                .setAction(MiningService.ACTION_GATES)
                .putExtra(MiningService.EXTRA_STOP_BELOW_20, stopBelow20)
                .putExtra(MiningService.EXTRA_CHARGING_ONLY, chargingOnly),
        )
    }

    fun readFrame(): MinerFrame {
        val json = SnapshotReader.read(snapshotFile)
        // The age comes from the same copy that was parsed: reading the file
        // twice could pair a payload with a different sample's timestamp.
        val age = json?.let { SnapshotReader.ageMillis(it) }
        val snapshot = json?.let { text ->
            runCatching { EngineJson.fromFile(text) }.getOrNull()
        } ?: MiningSnapshot.IDLE
        val fresh = json != null && (
            (snapshot.updatedAtEpochMs > 0 && System.currentTimeMillis() - snapshot.updatedAtEpochMs < STALE_AFTER_MS) ||
                (age != null && age < STALE_AFTER_MS)
            )
        return MinerFrame(
            snapshot = if (fresh) snapshot else snapshot.copy(state = MinerState.IDLE),
            fresh = fresh,
            ageMillis = age,
        )
    }

    /** 1 Hz pull. The flow never throws: a missing file is simply "no session". */
    fun frames(): Flow<MinerFrame> = flow {
        while (true) {
            emit(readFrame())
            delay(1000)
        }
    }

    fun rawSnapshot(): String = SnapshotReader.read(snapshotFile) ?: ""

    fun isEngineAvailable(): Boolean = NativeMiner.isAvailable()

    private companion object {
        const val STALE_AFTER_MS = 3_500L
    }
}
