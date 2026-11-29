package com.corejbh.shadowcore.data.rpc

import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.model.ChainSnapshot
import com.corejbh.shadowcore.model.MempoolInfo
import com.corejbh.shadowcore.model.NetworkStats
import com.corejbh.shadowcore.model.RpcRoute
import com.corejbh.shadowcore.telemetry.LocalLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class PulseFeedItem(
    val kind: FeedKind,
    val height: Long = 0,
    val txCount: Int = 0,
    val weightBytes: Long = 0,
    val txid: String = "",
    val atEpochMs: Long = 0,
)

enum class FeedKind { Block, Tx }

/**
 * One router for chain reads: the configured node first, the public node as a
 * labelled fallback after repeated failures. The route is a value the screens
 * can show, not a hidden behaviour - when the fallback is in use, PULSE says
 * PUBLIC API and the privacy badge lights up.
 */
class ChainRepository(
    private val daemon: MoneroDaemon,
    private val fallback: XmrChainSource,
    private val settings: () -> AppSettings,
    private val log: LocalLog,
) {
    private val _chain = MutableStateFlow(ChainSnapshot())
    val chain: StateFlow<ChainSnapshot> = _chain.asStateFlow()

    private val _network = MutableStateFlow(NetworkStats())
    val network: StateFlow<NetworkStats> = _network.asStateFlow()

    private val _mempool = MutableStateFlow(MempoolInfo())
    val mempool: StateFlow<MempoolInfo> = _mempool.asStateFlow()

    private val _route = MutableStateFlow(RpcRoute.NODE)
    val route: StateFlow<RpcRoute> = _route.asStateFlow()

    private val _feed = MutableStateFlow<List<PulseFeedItem>>(emptyList())
    val feed: StateFlow<List<PulseFeedItem>> = _feed.asStateFlow()

    private val _hashrateSeries = MutableStateFlow<List<Double>>(emptyList())
    val hashrateSeries: StateFlow<List<Double>> = _hashrateSeries.asStateFlow()

    private val _lastPollAt = MutableStateFlow(0L)
    val lastPollAt: StateFlow<Long> = _lastPollAt.asStateFlow()

    private val mutex = Mutex()
    private var failures = 0
    private var lastHeight = 0L
    private var lastHeightAt = 0L
    private var blockTimeSeconds = 120.0
    private var lastBlockFetchAt = 0L
    private var lastTxCount = 0L
    private var lastTxCountAt = 0L
    private var lastMempoolAt = 0L
    private var lastFeedHeight = 0L

    suspend fun refresh(forceBlock: Boolean = false): Boolean = mutex.withLock {
        val current = settings()
        val info = daemon.getInfo(current)
        val resolved: ChainPoll? = if (info.ok) {
            failures = 0
            _route.value = RpcRoute.NODE
            val chain = info.value!!
            val block = maybeFetchBlock(current, chain, forceBlock)
            val fee = maybeFetchMempool(current)
            ChainPoll(chain, block, fee, info.rttMs)
        } else {
            failures++
            log.warn("chain", "node read failed (${failures}): ${info.error?.message}")
            if (failures >= FALLBACK_AFTER && current.allowPublicFallback) {
                readFallback(current)
            } else {
                null
            }
        }

        if (resolved == null) {
            _chain.update { it.copy(status = if (it.height > 0) "DEGRADED" else "OFFLINE") }
            return@withLock false
        }

        val chain = resolved.chain
        val block = resolved.block
        updateNetwork(chain, block)
        val merged = chain.copy(
            lastBlockTimestamp = block?.timestamp ?: _chain.value.lastBlockTimestamp,
            lastBlockRewardAtomic = block?.rewardAtomic ?: _chain.value.lastBlockRewardAtomic,
            lastBlockWeightBytes = block?.weightBytes ?: _chain.value.lastBlockWeightBytes,
            lastBlockTxCount = block?.txCount?.toLong() ?: _chain.value.lastBlockTxCount,
            lastBlockHash = block?.hash ?: _chain.value.lastBlockHash,
            rttMs = resolved.rttMs,
        )
        _chain.value = merged
        if (block != null) appendFeed(block)
        resolved.fee?.let { fee ->
            if (fee.feePerKbAtomic > 0 || fee.backlogBytes > 0) {
                _mempool.update {
                    it.copy(
                        bytes = maxOf(it.bytes, fee.backlogBytes),
                        medianFeeAtomicPerKb = fee.feePerKbAtomic,
                        backlogBytes = fee.backlogBytes,
                    )
                }
            }
        }
        _mempool.update { it.copy(bytes = if (chain.txPoolSizeBytes > 0) chain.txPoolSizeBytes else it.bytes) }
        _lastPollAt.value = System.currentTimeMillis()
        true
    }

    private suspend fun readFallback(current: AppSettings): ChainPoll? {
        // The spec's public fallback is xmrchain.net, not another monerod:
        // block height, difficulty, mempool and block weight come from its API.
        val poll = fallback.network(current) ?: run {
            log.warn("chain", "public fallback failed")
            return null
        }
        log.info("chain", "reading from the public API (privacy reduced)")
        _route.value = RpcRoute.PUBLIC_API
        val block = poll.chain.height.takeIf { it > 0 }?.let { fallback.block(current, it) }
        return poll.copy(block = block)
    }

    private suspend fun maybeFetchBlock(current: AppSettings, chain: ChainSnapshot, force: Boolean): BlockInfo? {
        val now = System.currentTimeMillis()
        val due = force || chain.height != lastFeedHeight || now - lastBlockFetchAt > HEADER_REFRESH_MS
        if (!due) return null
        lastBlockFetchAt = now
        val newBlock = chain.height != lastFeedHeight
        val result = if (newBlock) {
            daemon.getBlock(current, chain.height, withTransactions = true)
        } else {
            daemon.getLastBlock(current)
        }
        if (!result.ok) {
            // A failed header read is not fatal: get_info already gave the height.
            return null
        }
        lastFeedHeight = chain.height
        return result.value
    }

    private suspend fun maybeFetchMempool(current: AppSettings): FeeEstimate? {
        val now = System.currentTimeMillis()
        if (now - lastMempoolAt < MEMPOOL_REFRESH_MS) return null
        lastMempoolAt = now
        val result = daemon.getFeeAndBacklog(current)
        if (result.ok) {
            val fee = result.value!!
            _mempool.update {
                it.copy(
                    pendingTxs = fee.pendingTxs.toLong(),
                    medianFeeAtomicPerKb = fee.feePerKbAtomic,
                    backlogBytes = fee.backlogBytes,
                    bytes = if (fee.backlogBytes > 0) fee.backlogBytes else it.bytes,
                )
            }
        }
        return result.value
    }

    private fun updateNetwork(chain: ChainSnapshot, block: BlockInfo?) {
        val now = System.currentTimeMillis()
        if (lastHeight > 0 && chain.height > lastHeight) {
            val seconds = (now - lastHeightAt) / 1000.0 / (chain.height - lastHeight)
            if (seconds in 20.0..900.0) {
                blockTimeSeconds = blockTimeSeconds * 0.7 + seconds * 0.3
            }
        }
        if (chain.height != lastHeight) {
            lastHeight = chain.height
            lastHeightAt = now
        }

        val txRate = if (lastTxCount > 0 && chain.txCount >= lastTxCount && now > lastTxCountAt) {
            val seconds = (now - lastTxCountAt) / 1000.0
            if (seconds >= 15.0) (chain.txCount - lastTxCount) / seconds else _network.value.txRate
        } else {
            _network.value.txRate
        }
        if (lastTxCountAt == 0L || now - lastTxCountAt >= 15_000L) {
            lastTxCount = chain.txCount
            lastTxCountAt = now
        }

        val difficulty = chain.difficulty.toDoubleOrNull() ?: 0.0
        val hashrate = if (difficulty > 0 && blockTimeSeconds > 0) difficulty / blockTimeSeconds else 0.0
        _network.value = NetworkStats(
            hashrateHs = hashrate,
            difficulty = chain.difficulty,
            blockTimeSeconds = blockTimeSeconds,
            txRate = txRate,
            hashrateChange24h = null,
            difficultyChange24h = null,
        )
        if (hashrate > 0) {
            val series = (_hashrateSeries.value + hashrate).takeLast(SERIES_POINTS)
            _hashrateSeries.value = series
        }
    }

    private fun appendFeed(block: BlockInfo) {
        if (block.height == 0L) return
        val now = System.currentTimeMillis()
        val items = mutableListOf<PulseFeedItem>()
        items += PulseFeedItem(
            kind = FeedKind.Block,
            height = block.height,
            txCount = block.txCount,
            weightBytes = block.weightBytes,
            atEpochMs = now,
        )
        block.txHashes.take(2).forEach { hash ->
            items += PulseFeedItem(kind = FeedKind.Tx, txid = hash, atEpochMs = now)
        }
        _feed.value = (items + _feed.value).take(6)
    }

    private companion object {
        const val FALLBACK_AFTER = 3
        const val HEADER_REFRESH_MS = 15_000L
        const val MEMPOOL_REFRESH_MS = 30_000L
        const val SERIES_POINTS = 720
        const val PUBLIC_NODE_HOST = "node.moneroworld.com"
        const val PUBLIC_NODE_PORT = 18089
    }
}
