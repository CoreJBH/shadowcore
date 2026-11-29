package com.corejbh.shadowcore.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.corejbh.shadowcore.model.PowerGateState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Battery, charger and power-save state for the UI process. The `:miner`
 * process reports the same readings (plus its thermal listener) inside each
 * snapshot; this reader keeps the gates card populated before a session starts,
 * and while a session runs the snapshot wins.
 */
class PowerReader(context: Context, private val scope: CoroutineScope) {

    private val app = context.applicationContext
    private val _state = MutableStateFlow(PowerGateState())
    val state: StateFlow<PowerGateState> = _state.asStateFlow()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val tenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            _state.value = _state.value.copy(
                batteryPercent = if (level >= 0) level * 100 / scale else _state.value.batteryPercent,
                charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL,
                temperatureC = if (tenths != Int.MIN_VALUE) tenths / 10.0 else _state.value.temperatureC,
                powerSaveMode = app.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true,
            )
        }
    }

    init {
        runCatching {
            ContextCompat.registerReceiver(
                app,
                receiver,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        scope.launch(Dispatchers.IO) {
            while (true) {
                val save = runCatching {
                    app.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
                }.getOrDefault(false)
                if (save != _state.value.powerSaveMode) {
                    _state.value = _state.value.copy(powerSaveMode = save)
                }
                kotlinx.coroutines.delay(30_000)
            }
        }
    }
}
