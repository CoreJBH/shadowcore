package com.corejbh.shadowcore.ui.pulse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.corejbh.shadowcore.core.AppGraph
import com.corejbh.shadowcore.data.rpc.FeedKind
import com.corejbh.shadowcore.data.rpc.PulseFeedItem
import com.corejbh.shadowcore.model.ChainSnapshot
import com.corejbh.shadowcore.model.MempoolInfo
import com.corejbh.shadowcore.model.NetworkStats
import com.corejbh.shadowcore.model.PriceQuote
import com.corejbh.shadowcore.model.RpcRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PulseUiState(
    val chain: ChainSnapshot = ChainSnapshot(),
    val network: NetworkStats = NetworkStats(),
    val mempool: MempoolInfo = MempoolInfo(),
    val route: RpcRoute = RpcRoute.NODE,
    val feed: List<PulseFeedItem> = emptyList(),
    val price: PriceQuote? = null,
    val hashrateSeries: List<Double> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val lastPollAt: Long = 0L,
    val priceEnabled: Boolean = true,
    val nodeHost: String = "",
) {
    val available: Boolean get() = chain.height > 0

    val blockAgeSeconds: Long
        get() = if (chain.lastBlockTimestamp <= 0) 0 else {
            (System.currentTimeMillis() / 1000 - chain.lastBlockTimestamp).coerceAtLeast(0)
        }

    val nextBlockProgress: Float
        get() {
            val age = blockAgeSeconds
            if (age <= 0) return 0f
            return ((age + 120.0) % 120.0 / 120.0).toFloat().let { if (it <= 0f) 1f else it }
        }

    val secondsToNextBlock: Long
        get() {
            val age = blockAgeSeconds
            if (age <= 0) return 0
            return (120 - (age % 120)).coerceIn(0, 120)
        }

    val topBlockAgeLabel: String
        get() = if (chain.lastBlockTimestamp <= 0) "\u2014" else com.corejbh.shadowcore.model.DurationText.clock(blockAgeSeconds)
}

class PulseViewModel(private val graph: AppGraph) : ViewModel() {

    private val _state = MutableStateFlow(PulseUiState())
    val state: StateFlow<PulseUiState> = _state.asStateFlow()

    private var pollJob: Job? = null
    private var priceJob: Job? = null

    init {
        viewModelScope.launch { graph.chain.chain.collect { chain -> _state.update { it.copy(chain = chain) } } }
        viewModelScope.launch { graph.chain.network.collect { network -> _state.update { it.copy(network = network) } } }
        viewModelScope.launch { graph.chain.mempool.collect { mempool -> _state.update { it.copy(mempool = mempool) } } }
        viewModelScope.launch { graph.chain.route.collect { route -> _state.update { it.copy(route = route) } } }
        viewModelScope.launch { graph.chain.feed.collect { feed -> _state.update { it.copy(feed = feed) } } }
        viewModelScope.launch {
            graph.chain.hashrateSeries.collect { series -> _state.update { it.copy(hashrateSeries = series) } }
        }
        viewModelScope.launch {
            graph.settings.collect { settings ->
                _state.update { it.copy(priceEnabled = settings.priceEnabled, nodeHost = settings.nodeHost) }
            }
        }
    }

    fun setActive(active: Boolean) {
        if (active) {
            startPolling()
            startPrice()
        } else {
            pollJob?.cancel()
            priceJob?.cancel()
        }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                refresh()
                delay(POLL_MS)
            }
        }
    }

    private fun startPrice() {
        priceJob?.cancel()
        priceJob = viewModelScope.launch {
            while (isActive) {
                val quote = graph.price.quote(graph.settings.value)
                _state.update { it.copy(price = quote) }
                delay(60_000)
            }
        }
    }

    fun refreshNow() {
        viewModelScope.launch { refresh() }
    }

    private suspend fun refresh() {
        if (!_state.value.loading) _state.update { it.copy(loading = true) }
        val ok = graph.chain.refresh(forceBlock = false)
        _state.update {
            it.copy(
                loading = false,
                error = if (ok) null else "Node unreachable",
                lastPollAt = System.currentTimeMillis(),
            )
        }
    }

    /** A new block countdown needs a redraw every second, not a new RPC call. */
    fun tick() {
        _state.update { it.copy(lastPollAt = it.lastPollAt) }
    }

    companion object {
        const val POLL_MS = 5_000L
    }
}

/** Human text for one feed line, shared by the screen and screenshots. */
fun PulseFeedItem.describe(): String = when (kind) {
    FeedKind.Block -> "${com.corejbh.shadowcore.common.Numbers.grouped(height)} \u00B7 $txCount tx \u00B7 ${com.corejbh.shadowcore.common.ByteText.format(weightBytes)} weight"
    FeedKind.Tx -> "${com.corejbh.shadowcore.common.Text.elideMiddle(txid, 6, 4)} \u00B7 transaction"
}
