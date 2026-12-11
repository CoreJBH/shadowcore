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
import com.corejbh.shadowcore.data.vault.VaultMigration
import com.corejbh.shadowcore.miner.MinerClient
import com.corejbh.shadowcore.model.VaultKey
import com.corejbh.shadowcore.security.NetworkTransport
import com.corejbh.shadowcore.security.OkHttpTransport
import com.corejbh.shadowcore.telemetry.LocalLog
import com.corejbh.shadowcore.ui.mine.MineViewModel
import com.corejbh.shadowcore.ui.node.NodeViewModel
import com.corejbh.shadowcore.ui.pulse.PulseViewModel
import com.corejbh.shadowcore.ui.settings.SettingsViewModel
import com.corejbh.shadowcore.ui.wallet.WalletViewModel
import com.corejbh.shadowcore.wallet.NativeWallet
import com.corejbh.shadowcore.wallet.NativeWalletBackend
import com.corejbh.shadowcore.wallet.SimulatedWalletBackend
import com.corejbh.shadowcore.wallet.WalletBackend
import com.corejbh.shadowcore.wallet.WalletDaemon
import com.corejbh.shadowcore.wallet.WalletEngine
import com.corejbh.shadowcore.wallet.WalletLinker
import com.corejbh.shadowcore.wallet.WalletRepository
import com.corejbh.shadowcore.wallet.WalletStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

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
    private val daemon = MoneroDaemon(
        transport,
        log,
        credentials = { current ->
            WalletDaemon.rpcUser(current) to WalletDaemon.rpcPassword(vault, current)
        },
        nodePinSha256 = { current ->
            if (current.pinEnabled) vault.getText(VaultKey.NODE_TLS_PIN).orEmpty() else ""
        },
    )

    private val fallbackSource = XmrChainSource(transport, log)
    val chain = ChainRepository(daemon, fallbackSource, { settingsRepository.state.value }, log)
    val price = PriceSource(transport, log)
    val miner = MinerClient(appContext, vault, settingsRepository.state, log)
    val power = PowerReader(appContext, scope)

    /**
     * The wallet engine. On a build without libshadowcore_wallet.so the SIM
     * adapter stands in, and the WALLET tab says so: no key material and no
     * funds exist in that mode.
     */
    private val walletBackend: WalletBackend =
        if (NativeWallet.available) NativeWalletBackend() else SimulatedWalletBackend()

    val walletEngine = WalletEngine(
        layout = WalletEngine.WalletLayout(
            walletDir = File(appContext.filesDir, "wallet"),
            backgroundCacheDir = File(appContext.cacheDir, "wallet-bg"),
        ),
        io = scope,
        backend = walletBackend,
    )

    val wallet = WalletRepository(
        engine = walletEngine,
        store = WalletStore(vault),
        vault = vault,
        settings = settingsRepository.state,
        log = log,
        scope = scope,
        onWalletAddress = { address -> settingsRepository.linkPoolWallet(address) },
    )

    /** WALLET -> MINE: keeps the pool payout on the wallet while the mode is AUTO. */
    private val walletLinker = WalletLinker(
        settings = settingsRepository.state,
        wallet = wallet.state,
        writePoolWallet = { address -> settingsRepository.linkPoolWallet(address) },
        scope = scope,
    )

    init {
        walletLinker.start()
        // 1.0.1 left the node pin digest in two places; the vault wins and the
        // settings copy is deleted once the vault has it.
        scope.launch { VaultMigration.moveLegacyNodePin(settingsRepository, vault, log) }
    }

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
        initializer { WalletViewModel(this@AppGraph) }
    }
}
