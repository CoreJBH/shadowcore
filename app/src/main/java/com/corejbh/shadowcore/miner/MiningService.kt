package com.corejbh.shadowcore.miner

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.corejbh.shadowcore.MainActivity
import com.corejbh.shadowcore.R
import com.corejbh.shadowcore.common.Hashrate
import com.corejbh.shadowcore.miner.jni.PoolUrl
import com.corejbh.shadowcore.model.EngineKind
import com.corejbh.shadowcore.model.GateVerdict
import com.corejbh.shadowcore.model.MinerState
import com.corejbh.shadowcore.model.PowerGateState
import com.corejbh.shadowcore.model.StopReason
import com.corejbh.shadowcore.model.ThermalStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * The mining session, in its own process.
 *
 * The UI never calls the engine: it sends an intent and then reads the 1 Hz file
 * snapshot. The service owns start/stop, the wake lock, the power gates and the
 * notification, and it never resumes a session a gate stopped.
 */
class MiningService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val handler = Handler(Looper.getMainLooper())

    private var writer: SnapshotWriter? = null
    @Volatile private var engine: EngineApi? = null
    @Volatile private var engineKind: EngineKind = EngineKind.SIMULATED
    /** Host of the pool this session was started against, for the notification. */
    @Volatile private var poolLabel = "Pool"

    @Volatile private var state: MinerState = MinerState.IDLE
    @Volatile private var stopReason: StopReason? = null
    @Volatile private var lastError = ""

    private var configuredThreads = 4
    private var lightMode = true
    private var stopBelow20 = true
    private var chargingOnly = true
    private var gate = PowerGateState()
    private var ticker: Job? = null
    private var notificationTick = 0
    private var peakHashrate = 0.0
    private var lastAccepted = 0L
    private var lastShareAt = 0L
    private var wakeLock: PowerManager.WakeLock? = null
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null

    private val wakeLockRefresher = object : Runnable {
        override fun run() {
            if (state == MinerState.MINING) {
                acquireWakeLock()
                handler.postDelayed(this, WAKE_REFRESH_MS)
            }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val tenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            gate = gate.copy(
                batteryPercent = if (level >= 0) (level * 100 / scale) else gate.batteryPercent,
                charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL,
                // API 29+ reports temperature through the thermal listener;
                // below that the sticky battery broadcast is the only source.
                // The battery sensor is the only temperature every API level
                // exposes; the thermal listener above it reports a status, not
                // degrees. It is a battery reading, not a CPU die reading.
                temperatureC = if (tenths != Int.MIN_VALUE) tenths / 10.0 else gate.temperatureC,
            )
        }
    }

    override fun onCreate() {
        super.onCreate()
        writer = SnapshotWriter(File(filesDir, SNAPSHOT_PATH))
        createChannel()
        registerBattery()
        registerThermal()
        publish(idleJson(MinerState.IDLE))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                startInForeground(buildNotification(null, null))
                val poolUrl = intent.getStringExtra(EXTRA_POOL_URL).orEmpty()
                val wallet = intent.getStringExtra(EXTRA_WALLET).orEmpty()
                val worker = intent.getStringExtra(EXTRA_WORKER).orEmpty()
                val tlsPin = intent.getStringExtra(EXTRA_TLS_PIN).orEmpty().trim()
                if (poolUrl.isBlank()) {
                    scope.launch { failStart("missing pool URL") }
                } else if (poolUrl.startsWith("stratum+ssl://") && tlsPin.isBlank()) {
                    // Defense in depth: the screen and MinerClient already refuse
                    // this, but a TLS session must never start unpinned even from
                    // a stray intent, because an unpinned pool can impersonate
                    // the one the user thinks they are mining to.
                    scope.launch { failStart("a TLS pool needs a pinned certificate") }
                } else {
                    poolLabel = PoolUrl.endpointOrNull(poolUrl)?.host ?: "Pool"
                    configuredThreads = intent.getIntExtra(EXTRA_THREADS, configuredThreads)
                    lightMode = intent.getBooleanExtra(EXTRA_LIGHT_MODE, lightMode)
                    stopBelow20 = intent.getBooleanExtra(EXTRA_STOP_BELOW_20, stopBelow20)
                    chargingOnly = intent.getBooleanExtra(EXTRA_CHARGING_ONLY, chargingOnly)
                    gate = gate.copy(stopBelow20 = stopBelow20, chargingOnly = chargingOnly)
                    scope.launch { startMining(poolUrl, wallet, worker, tlsPin) }
                }
            }
            ACTION_STOP -> scope.launch { stopMining(StopReason.USER) }
            ACTION_THREADS -> {
                // The v2 engine has no runtime thread control: the new count is
                // stored and takes effect on the next start.
                configuredThreads = intent.getIntExtra(EXTRA_THREADS, configuredThreads).coerceIn(1, 32)
            }
            ACTION_GATES -> {
                stopBelow20 = intent.getBooleanExtra(EXTRA_STOP_BELOW_20, stopBelow20)
                chargingOnly = intent.getBooleanExtra(EXTRA_CHARGING_ONLY, chargingOnly)
                gate = gate.copy(stopBelow20 = stopBelow20, chargingOnly = chargingOnly)
            }
            else -> Unit
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(batteryReceiver) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            thermalListener?.let { listener ->
                runCatching { getSystemService(PowerManager::class.java)?.removeThermalStatusListener(listener) }
            }
        }
        releaseWakeLock()
        val current = engine
        engine = null
        if (current != null) {
            val stopper = Thread { runCatching { current.stop() } }
            stopper.start()
            runCatching { stopper.join(1500) }
        }
        writer?.close()
        writer = null
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun startMining(poolUrl: String, wallet: String, worker: String, tlsPin: String) {
        mutex.withLock {
            if (state == MinerState.MINING || state == MinerState.STARTING) return
            state = MinerState.STARTING
            stopReason = null
            lastError = ""
            peakHashrate = 0.0
            lastAccepted = 0
            lastShareAt = 0
            publish(idleJson(MinerState.STARTING))

            try {
                val miner = EngineFactory.create()
                engineKind = miner.kind
                val cacheDir = File(filesDir, ENGINE_CACHE_DIR).apply { mkdirs() }.absolutePath
                val usedThreads = configuredThreads.coerceIn(1, Runtime.getRuntime().availableProcessors())
                val error = miner.start(
                    poolUrl = poolUrl,
                    wallet = wallet,
                    worker = worker,
                    threads = usedThreads,
                    lightMode = lightMode,
                    cacheDir = cacheDir,
                    tlsFingerprintHex = tlsPin,
                )
                if (error.isNotEmpty()) {
                    state = MinerState.ERROR
                    lastError = error
                    engine = null
                    publish(idleJson(MinerState.ERROR))
                    stopInForeground()
                    stopSelf()
                    return
                }
                engine = miner
                state = MinerState.MINING
                acquireWakeLock()
                handler.postDelayed(wakeLockRefresher, WAKE_REFRESH_MS)
                startTicker()
                // The engine is up; the first tick adds its real numbers a second
                // later. Publishing STARTING here left the file (and therefore the
                // notification and the MINE screen) saying "starting" for a second
                // after the process had already moved to MINING.
                publish(idleJson(MinerState.MINING))
            } catch (error: Throwable) {
                state = MinerState.ERROR
                lastError = error.message ?: "engine start failed"
                engine = null
                publish(idleJson(MinerState.ERROR))
                stopInForeground()
                stopSelf()
            }
        }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                delay(1000)
                tick()
            }
        }
    }

    private fun tick() {
        val miner = engine ?: return
        val statsJson = runCatching { miner.stats() }.getOrDefault("")
        val stats = runCatching { JSONObject(statsJson) }.getOrNull()
        if (stats == null) return

        val hps = stats.optDouble("hashrateHs", 0.0).takeIf { it > 0 }
        if (hps != null && hps > peakHashrate) peakHashrate = hps
        val accepted = stats.optLong("accepted", 0)
        if (accepted > lastAccepted) {
            lastAccepted = accepted
            lastShareAt = System.currentTimeMillis()
        }

        gate = gate.copy(powerSaveMode = getSystemService(PowerManager::class.java)?.isPowerSaveMode == true)
        when (gate.verdict) {
            GateVerdict.PAUSED_THERMAL,
            GateVerdict.PAUSED_BATTERY,
            GateVerdict.PAUSED_CHARGER,
            GateVerdict.PAUSED_POWER_SAVE -> {
                val reason = when (gate.verdict) {
                    GateVerdict.PAUSED_THERMAL -> StopReason.THERMAL
                    GateVerdict.PAUSED_BATTERY -> StopReason.BATTERY
                    GateVerdict.PAUSED_CHARGER -> StopReason.CHARGER_REMOVED
                    else -> StopReason.POWER_SAVE
                }
                scope.launch { stopMining(reason) }
                return
            }
            GateVerdict.THROTTLED -> {
                // The v2 engine has no runtime thread scaling. The badge says
                // THROTTLED and the temperature is on screen; 43 C still stops.
                Unit
            }
            GateVerdict.ALL_OK -> Unit
        }

        publish(withExtras(stats, state = null))

        notificationTick++
        if (notificationTick == 1 || notificationTick % NOTIFICATION_EVERY_TICKS == 0) {
            getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, buildNotification(stats, gate))
        }
    }

    private suspend fun stopMining(reason: StopReason) {
        mutex.withLock {
            if (state != MinerState.MINING && state != MinerState.STARTING) {
                if (state == MinerState.IDLE || state == MinerState.STOPPED) {
                    stopInForeground()
                    stopSelf()
                }
                return
            }
            state = MinerState.STOPPING
            ticker?.cancel()
            ticker = null
            val miner = engine
            engine = null
            if (miner != null) {
                withContext(Dispatchers.Default) { runCatching { miner.stop() } }
            }
            releaseWakeLock()
            state = MinerState.STOPPED
            stopReason = reason
            publish(idleJson(MinerState.STOPPED))
            getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, buildNotification(null, gate, reason))
            stopInForeground()
            stopSelf()
        }
    }

    private fun failStart(message: String) {
        state = MinerState.ERROR
        lastError = message
        publish(idleJson(MinerState.ERROR))
        stopInForeground()
        stopSelf()
    }

    private fun publish(json: JSONObject) {
        runCatching { writer?.write(json.toString()) }
    }

    /** Engine JSON plus what the engine cannot know: adapter, gates, stop reason. */
    private fun withExtras(stats: JSONObject, state: MinerState?): JSONObject = stats.apply {
        put("engine", engineKind.name.lowercase())
        if (state != null) put("state", state.name)
        put("peak", if (peakHashrate > 0) peakHashrate else JSONObject.NULL)
        put(
            "last_share_s",
            if (lastShareAt > 0) (System.currentTimeMillis() - lastShareAt) / 1000 else JSONObject.NULL,
        )
        put("lastError", lastError)
        put("ts", System.currentTimeMillis())
        put("stop", stopReason?.name ?: JSONObject.NULL)
        put("power", powerJson())
    }

    private fun idleJson(state: MinerState): JSONObject = JSONObject().apply {
        put("state", state.name)
        put("engine", engineKind.name.lowercase())
        put("hashrateHs", 0.0)
        put("hashrateHs60", 0.0)
        put("hashrateHs15m", 0.0)
        put("accepted", 0)
        put("rejected", 0)
        put("totalShares", 0)
        put("hashesTotal", 0)
        put("difficulty", 0)
        put("activeThreads", 0)
        put("jitActive", false)
        put("execMemMode", 2)
        put("algo", "rx/0")
        put("pool", "")
        put("uptimeSec", 0)
        put("lastError", lastError)
        put("ts", System.currentTimeMillis())
        put("stop", stopReason?.name ?: JSONObject.NULL)
        put("power", powerJson())
    }

    private fun powerJson(): JSONObject = JSONObject().apply {
        put("temp_c", gate.temperatureC ?: JSONObject.NULL)
        put("thermal", gate.thermalStatus.name)
        put("batt", gate.batteryPercent ?: JSONObject.NULL)
        put("charging", gate.charging)
        put("stop_below20", gate.stopBelow20)
        put("charging_only", gate.chargingOnly)
        put("power_save", gate.powerSaveMode)
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_MINING,
            getString(R.string.notification_channel_mining),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_mining_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(json: JSONObject?, power: PowerGateState?, reason: StopReason? = null): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, MiningService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val hps = json?.optDouble("hashrateHs", 0.0)?.takeIf { it > 0 }
        val accepted = json?.optLong("accepted", 0) ?: 0
        val temp = power?.temperatureC
        val engineState = json?.optString("state")?.let { runCatching { MinerState.valueOf(it) }.getOrNull() }
        val title = when {
            reason != null -> getString(pausedText(reason))
            engineState == MinerState.MINING -> "Mining \u00B7 ${Hashrate.format(hps)}"
            engineState == MinerState.CONNECTING -> "Connecting to pool"
            engineState == MinerState.STARTING || state == MinerState.STARTING -> "Starting engine"
            state == MinerState.STOPPING -> "Stopping engine"
            state == MinerState.ERROR -> "Engine error"
            else -> "Mining session"
        }
        val text = buildString {
            append(poolLabel).append(" \u00B7 $accepted shares")
            if (temp != null) append(" \u00B7 ").append(String.format(java.util.Locale.US, "%.1f \u00B0C", temp))
            if (engineKind == EngineKind.SIMULATED) append(" \u00B7 SIM")
        }
        return NotificationCompat.Builder(this, CHANNEL_MINING)
            .setSmallIcon(R.drawable.ic_stat_miner)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(state == MinerState.MINING || state == MinerState.STARTING)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, getString(R.string.notification_stop), stop)
            .build()
    }

    private fun pausedText(reason: StopReason): Int = when (reason) {
        StopReason.THERMAL -> R.string.notification_paused_thermal
        StopReason.BATTERY -> R.string.notification_paused_battery
        StopReason.CHARGER_REMOVED -> R.string.notification_paused_charger
        StopReason.POWER_SAVE -> R.string.notification_paused_power_save
        else -> R.string.notification_channel_mining
    }

    private fun startInForeground(notification: Notification) {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            },
        )
    }

    private fun stopInForeground() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun registerBattery() {
        ContextCompat.registerReceiver(
            this,
            batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    private fun registerThermal() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        val listener = PowerManager.OnThermalStatusChangedListener { status ->
            gate = gate.copy(thermalStatus = ThermalStatus.entries.getOrElse(status) { ThermalStatus.NONE })
        }
        thermalListener = listener
        runCatching { powerManager.addThermalStatusListener(ContextCompat.getMainExecutor(this), listener) }
    }

    private fun acquireWakeLock() {
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        val lock = wakeLock ?: powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "ShadowCore::mining",
        ).apply {
            setReferenceCounted(false)
            wakeLock = this
        }
        if (!lock.isHeld) lock.acquire(WAKE_TIMEOUT_MS)
    }

    private fun releaseWakeLock() {
        handler.removeCallbacks(wakeLockRefresher)
        wakeLock?.let { if (it.isHeld) runCatching { it.release() } }
        wakeLock = null
    }

    companion object {
        const val ACTION_START = "com.corejbh.shadowcore.action.START"
        const val ACTION_STOP = "com.corejbh.shadowcore.action.STOP"
        const val ACTION_THREADS = "com.corejbh.shadowcore.action.THREADS"
        const val ACTION_GATES = "com.corejbh.shadowcore.action.GATES"

        const val EXTRA_POOL_URL = "pool_url"
        const val EXTRA_WALLET = "wallet"
        const val EXTRA_WORKER = "worker"
        const val EXTRA_TLS_PIN = "tls_pin"
        const val EXTRA_THREADS = "threads"
        const val EXTRA_LIGHT_MODE = "light_mode"
        const val EXTRA_STOP_BELOW_20 = "stop_below_20"
        const val EXTRA_CHARGING_ONLY = "charging_only"

        const val CHANNEL_MINING = "mining"
        const val NOTIFICATION_ID = 0x5C01
        const val SNAPSHOT_PATH = "miner/snapshot.bin"

        /** XMRig writes its config and dataset cache here (spec: filesDir/miner). */
        const val ENGINE_CACHE_DIR = "miner"

        private const val WAKE_TIMEOUT_MS = 10L * 60L * 1000L
        private const val WAKE_REFRESH_MS = 9L * 60L * 1000L
        private const val NOTIFICATION_EVERY_TICKS = 5
    }
}
