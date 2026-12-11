package com.corejbh.shadowcore.ui.mine

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.corejbh.shadowcore.common.MoneroAddress
import com.corejbh.shadowcore.core.AppGraph
import com.corejbh.shadowcore.model.MiningSnapshot
import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.model.MinerState
import com.corejbh.shadowcore.model.NetworkStats
import com.corejbh.shadowcore.model.PowerGateState
import com.corejbh.shadowcore.model.PoolHost
import com.corejbh.shadowcore.model.PriceQuote
import com.corejbh.shadowcore.model.VaultKey
import com.corejbh.shadowcore.wallet.WalletLinks
import com.corejbh.shadowcore.ui.components.ChipTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class ChartRange(val label: String, val points: Int) {
    OneMinute("1M", 60),
    FiveMinutes("5M", 300),
    Fifteen("15M", 900),
    Hour("1H", 3600),
}

data class MineUiState(
    val snapshot: MiningSnapshot = MiningSnapshot.IDLE,
    val fresh: Boolean = false,
    val history: List<Double> = emptyList(),
    val range: ChartRange = ChartRange.FiveMinutes,
    val settings: AppSettings = AppSettings(),
    val network: NetworkStats = NetworkStats(),
    val price: PriceQuote? = null,
    val power: PowerGateState = PowerGateState(),
    val cores: Int = 8,
    val notice: String? = null,
    /** The open wallet's primary address, empty when none is open. */
    val walletPrimary: String = "",
    /** A pool pin digest really is in the vault (never the value itself). */
    val poolPinStored: Boolean = false,
) {
    val chart: List<Double> get() = history.takeLast(range.points)

    val currentHashrate: Double?
        get() = if (snapshot.state == MinerState.MINING) snapshot.hashrate10s else null

    val peakHashrate: Double?
        get() = snapshot.peakHashrate ?: chart.maxOrNull()

    val average: Double?
        get() = chart.takeIf { it.size > 1 }?.average()

    /** Change against the first sample of the visible window, not a fake 24h. */
    val deltaPercent: Double?
        get() {
            if (snapshot.state != MinerState.MINING) return null
            val values = chart
            if (values.size < 2) return null
            val first = values.first()
            if (first <= 0) return null
            return (values.last() - first) / first * 100.0
        }

    val running: Boolean get() = snapshot.active

    val statusLabel: String
        get() = when (snapshot.state) {
            MinerState.MINING -> if (fresh) "MINING" else "ENGINE OFFLINE"
            MinerState.CONNECTING -> "CONNECTING"
            MinerState.STARTING -> "STARTING"
            MinerState.STOPPING -> "STOPPING"
            MinerState.ERROR -> "ERROR"
            MinerState.IDLE, MinerState.STOPPED -> snapshot.stopReason?.let { "PAUSED \u2014 ${it.name}" } ?: "IDLE"
        }

    /** XMR/day at the current rate: hashrate / network hashrate * reward * 720. */
    val payoutXmrPerDay: Double?
        get() {
            val hps = currentHashrate ?: return null
            val networkHashrate = network.hashrateHs
            if (networkHashrate <= 0) return null
            return hps / networkHashrate * BLOCK_REWARD_XMR * BLOCKS_PER_DAY
        }

    val payoutUsdPerDay: Double?
        get() {
            val xmr = payoutXmrPerDay ?: return null
            val usd = price?.usd ?: return null
            return xmr * usd
        }

    /** The address a share is credited to: the wallet's, or a typed override. */
    val payoutWallet: String get() = WalletLinks.poolWallet(settings, walletPrimary)

    val payoutMode: String get() = WalletLinks.poolWalletMode(settings, walletPrimary)

    val addressPlausible: Boolean get() = MoneroAddress.isPlausible(payoutWallet)

    /** Plaintext stratum needs a TLS step or the explicit consent switch. */
    val plaintextBlocked: Boolean get() = !settings.poolTls && !settings.allowInsecureStratum

    /** The one badge the POOL card, the header chip and the START gate share. */
    val pinState: PoolPinState
        get() = PoolPinState.of(
            poolTls = settings.poolTls,
            pinEnabled = settings.poolPinEnabled,
            pinStored = poolPinStored,
            pinHost = settings.poolPinHost,
            poolHost = settings.poolHost,
            engineTls = snapshot.tls,
        )

    /** The engine saw a different certificate: START stays off. */
    val pinBlocked: Boolean get() = pinState == PoolPinState.PinMismatch

    /** A TLS pool with no pin for this host is refused before it connects. */
    val pinMissing: Boolean
        get() = pinState == PoolPinState.Unpinned || pinState == PoolPinState.PinOtherHost

    val startBlocked: Boolean get() = pinBlocked || pinMissing || plaintextBlocked

    /** The header's second chip: the one thing the session's identity is doing. */
    val headerPinChip: Pair<String, ChipTone>?
        get() = when (pinState) {
            PoolPinState.PinnedVerified -> "PINNED" to ChipTone.Green
            PoolPinState.Unpinned -> "UNPINNED" to ChipTone.Amber
            PoolPinState.PinMismatch -> "MISMATCH" to ChipTone.Danger
            PoolPinState.PinOtherHost,
            PoolPinState.PinSetNotVerified,
            PoolPinState.TlsFailed,
            -> "UNVERIFIED" to ChipTone.Dim
            PoolPinState.NoTls, PoolPinState.NoTlsPinIdle -> null
        }

    /** The POOL card's certificate row: state first, host only when it matters. */
    val poolCertLabel: String
        get() = when (pinState) {
            PoolPinState.NoTls -> "\u2014"
            PoolPinState.NoTlsPinIdle -> "PIN IDLE \u00B7 TLS OFF"
            PoolPinState.Unpinned -> "NO PIN FOR THIS HOST"
            PoolPinState.PinSetNotVerified -> "SHA-256 PIN \u00B7 NOT PROVEN"
            PoolPinState.PinnedVerified -> "SHA-256 PIN \u00B7 VERIFIED"
            PoolPinState.PinMismatch -> "ENGINE BLOCKED THE POOL"
            PoolPinState.PinOtherHost -> "PIN FOR " + PoolHost.normalize(settings.poolPinHost).uppercase()
            PoolPinState.TlsFailed -> "HANDSHAKE FAILED"
        }

    private companion object {
        const val BLOCK_REWARD_XMR = 0.6
        const val BLOCKS_PER_DAY = 720.0
    }
}

class MineViewModel(private val graph: AppGraph) : ViewModel() {

    private val _state = MutableStateFlow(MineUiState(cores = graph.cores()))
    val state: StateFlow<MineUiState> = _state.asStateFlow()

    private var frameJob: Job? = null
    private var priceJob: Job? = null

    init {
        viewModelScope.launch {
            graph.settings.collect { settings ->
                val previous = _state.value.settings
                _state.update { current ->
                    current.copy(
                        settings = settings,
                        power = current.power.copy(
                            stopBelow20 = settings.stopBelow20,
                            chargingOnly = settings.chargingOnly,
                        ),
                    )
                }
                // The digest lives in the vault, so a settings change can move the
                // pin state without changing any value this flow carries.
                if (previous.poolHost != settings.poolHost ||
                    previous.poolPinHost != settings.poolPinHost ||
                    previous.poolPinEnabled != settings.poolPinEnabled
                ) {
                    refreshPin()
                }
            }
        }
        viewModelScope.launch {
            graph.chain.network.collect { network -> _state.update { it.copy(network = network) } }
        }
        viewModelScope.launch {
            graph.wallet.state.collect { model ->
                val primary = model.addresses[0] ?: model.meta?.address.orEmpty()
                _state.update { it.copy(walletPrimary = primary) }
            }
        }
        viewModelScope.launch {
            graph.power.state.collect { reader ->
                _state.update { current ->
                    if (current.fresh) current else current.copy(power = reader)
                }
            }
        }
        priceJob = viewModelScope.launch {
            while (isActive) {
                val quote = graph.price.quote(graph.settings.value)
                _state.update { it.copy(price = quote) }
                delay(60_000)
            }
        }
        startFrames()
    }

    /** The screen calls this so the 1 Hz read stops when MINE is not visible. */
    fun setActive(active: Boolean) {
        if (active) {
            startFrames()
            refreshPin()
        } else {
            frameJob?.cancel()
        }
    }

    /** Reads only whether a digest exists; the value never reaches the UI state. */
    private fun refreshPin() {
        viewModelScope.launch(Dispatchers.IO) {
            val stored = runCatching { graph.vault.getText(VaultKey.POOL_TLS_PIN) }
                .getOrNull()?.isNotBlank() == true
            _state.update { it.copy(poolPinStored = stored) }
        }
    }

    private fun startFrames() {
        frameJob?.cancel()
        frameJob = viewModelScope.launch {
            graph.miner.frames().collect { frame ->
                _state.update { current ->
                    val fresh = frame.fresh
                    val snapshot = if (fresh) frame.snapshot else frame.snapshot.copy(state = MinerState.IDLE)
                    val hps = snapshot.hashrate10s
                    val history = if (fresh && snapshot.state == MinerState.MINING && hps != null) {
                        (current.history + hps).takeLast(ChartRange.Hour.points)
                    } else {
                        current.history
                    }
                    current.copy(
                        snapshot = snapshot,
                        fresh = fresh,
                        history = history,
                        power = if (fresh) snapshot.power.copy(
                            stopBelow20 = current.settings.stopBelow20,
                            chargingOnly = current.settings.chargingOnly,
                        ) else current.power,
                    )
                }
            }
        }
    }

    fun start() {
        val payout = _state.value.payoutWallet
        viewModelScope.launch(Dispatchers.IO) {
            graph.miner.start(payout).onFailure { error ->
                _state.update { it.copy(notice = error.message) }
            }
        }
    }

    /** MINE's "USE WALLET ADDRESS": back to AUTO and adopt the wallet's address. */
    fun useWalletAddress() {
        viewModelScope.launch(Dispatchers.IO) {
            graph.settingsRepository.setPoolWalletAuto(true)
            val primary = _state.value.walletPrimary
            if (primary.isNotBlank()) graph.settingsRepository.linkPoolWallet(primary)
        }
    }

    /** Typing an address in SETTINGS keeps it: that is the manual override. */
    fun useManualAddress(address: String) {
        viewModelScope.launch(Dispatchers.IO) { graph.settingsRepository.setWalletAddress(address) }
    }

    fun stop() = graph.miner.stop()

    fun selectRange(range: ChartRange) = _state.update { it.copy(range = range) }

    fun setThreads(threads: Int) {
        val clamped = threads.coerceIn(1, graph.cores())
        viewModelScope.launch(Dispatchers.IO) {
            graph.settingsRepository.setThreads(clamped)
            graph.miner.setThreads(clamped)
        }
    }

    fun setStopBelow20(enabled: Boolean) {
        val current = _state.value
        _state.update { it.copy(power = it.power.copy(stopBelow20 = enabled)) }
        viewModelScope.launch(Dispatchers.IO) {
            graph.settingsRepository.setStopBelow20(enabled)
            graph.miner.updateGates(enabled, current.settings.chargingOnly)
        }
    }

    fun setChargingOnly(enabled: Boolean) {
        val current = _state.value
        _state.update { it.copy(power = it.power.copy(chargingOnly = enabled)) }
        viewModelScope.launch(Dispatchers.IO) {
            graph.settingsRepository.setChargingOnly(enabled)
            graph.miner.updateGates(current.settings.stopBelow20, enabled)
        }
    }

    fun clearNotice() = _state.update { it.copy(notice = null) }
}
