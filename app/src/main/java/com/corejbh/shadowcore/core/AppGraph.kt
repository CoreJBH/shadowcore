package com.corejbh.shadowcore.core

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.corejbh.shadowcore.data.price.PriceSource
import com.corejbh.shadowcore.data.rpc.ChainRepository
import com.corejbh.shadowcore.data.rpc.MoneroDaemon
import com.corejbh.shadowcore.data.rpc.XmrChainSource
import com.corejbh.shadowcore.data.settings.SettingsRepository
import com.corejbh.shadowcore.data.vault.KeyVault
import com.corejbh.shadowcore.data.vault.TinkKeyVault
import com.corejbh.shadowcore.miner.MinerClient
import com.corejbh.shadowcore.security.NetworkTransport
import com.corejbh.shadowcore.security.OkHttpTransport
import com.corejbh.shadowcore.telemetry.LocalLog
import com.corejbh.shadowcore.ui.mine.MineViewModel
import com.corejbh.shadowcore.ui.node.NodeViewModel
import com.corejbh.shadowcore.ui.pulse.PulseViewModel
import com.corejbh.shadowcore.ui.settings.SettingsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Manual dependency graph. Phase 1 has four consumers and no generated code, so
 * a service locator with one construction site is clearer than an annotation
 * processor, and it keeps the build free of kapt/ksp.
 */
class AppGraph(context: Context) {

    private val appContext = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val log = LocalLog()
    val settingsRepository = SettingsRepository(appContext, scope)
    val vault: KeyVault = TinkKeyVault(appContext)

    private val transport: NetworkTransport = OkHttpTransport { settingsRepository.state.value }
    private val daemon = MoneroDaemon(transport, log)

    private val fallbackSource = XmrChainSource(transport, log)
    val chain = ChainRepository(daemon, fallbackSource, { settingsRepository.state.value }, log)
    val price = PriceSource(transport, log)
    val miner = MinerClient(appContext, vault, settingsRepository.state, log)
    val power = PowerReader(appContext, scope)

    val settings get() = settingsRepository.state

    /** The NODE screen's own pings share the one configured client. */
    fun daemonForUi(): MoneroDaemon = daemon

    fun cores(): Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

    /** Default worker posture for this device: cores - 2, never below 1. */
    fun defaultThreads(): Int = com.corejbh.shadowcore.model.MinerConfig.defaultThreads(cores())

    suspend fun nodeReachable(): Boolean =
        transport.torReachable(settingsRepository.state.value)

    /** Records that a settings edit happened, at the level a user can see. */
    fun note(message: String) {
        scope.launch { log.info("settings", message) }
    }

    val viewModelFactory: ViewModelProvider.Factory = viewModelFactory {
        initializer { MineViewModel(this@AppGraph) }
        initializer { PulseViewModel(this@AppGraph) }
        initializer { NodeViewModel(this@AppGraph) }
        initializer { SettingsViewModel(this@AppGraph) }
    }
}
