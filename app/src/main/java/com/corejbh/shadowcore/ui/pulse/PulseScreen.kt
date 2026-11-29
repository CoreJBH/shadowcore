package com.corejbh.shadowcore.ui.pulse

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.corejbh.shadowcore.common.ByteText
import com.corejbh.shadowcore.common.Difficulty
import com.corejbh.shadowcore.model.DurationText
import com.corejbh.shadowcore.common.Hashrate
import com.corejbh.shadowcore.common.Numbers
import com.corejbh.shadowcore.common.Percent
import com.corejbh.shadowcore.common.Usd
import com.corejbh.shadowcore.common.Xmr
import com.corejbh.shadowcore.core.AppGraph
import com.corejbh.shadowcore.data.rpc.FeedKind
import com.corejbh.shadowcore.model.RpcRoute
import com.corejbh.shadowcore.ui.components.AppHeader
import com.corejbh.shadowcore.ui.components.ChainRing
import com.corejbh.shadowcore.ui.components.Chip
import com.corejbh.shadowcore.ui.components.ChipTone
import com.corejbh.shadowcore.ui.components.Divider
import com.corejbh.shadowcore.ui.components.FeedRow
import com.corejbh.shadowcore.ui.components.HeaderAction
import com.corejbh.shadowcore.ui.components.KeyValueRow
import com.corejbh.shadowcore.ui.components.LabelText
import com.corejbh.shadowcore.ui.components.MonoText
import com.corejbh.shadowcore.ui.components.NoticeBand
import com.corejbh.shadowcore.ui.components.RingLabel
import com.corejbh.shadowcore.ui.components.ScBar
import com.corejbh.shadowcore.ui.components.ScCard
import com.corejbh.shadowcore.ui.components.ScreenColumn
import com.corejbh.shadowcore.ui.components.SectionHeader
import com.corejbh.shadowcore.ui.components.Sparkline
import com.corejbh.shadowcore.ui.components.TinyText
import com.corejbh.shadowcore.ui.components.ValueWithUnit
import com.corejbh.shadowcore.ui.theme.Amber
import com.corejbh.shadowcore.ui.theme.Dim
import com.corejbh.shadowcore.ui.theme.GreenSoft
import com.corejbh.shadowcore.ui.theme.GreenText
import com.corejbh.shadowcore.ui.theme.Label
import com.corejbh.shadowcore.ui.theme.LabelHi
import com.corejbh.shadowcore.ui.theme.OrangeText
import com.corejbh.shadowcore.ui.theme.ScType
import com.corejbh.shadowcore.ui.theme.TextSoft
import kotlinx.coroutines.delay

@Composable
fun PulseScreen(graph: AppGraph, onOpenSettings: () -> Unit) {
    val viewModel: PulseViewModel = viewModel(factory = graph.viewModelFactory)
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.setActive(true) }
    DisposableEffect(Unit) { onDispose { viewModel.setActive(false) } }

    // The ring counts down locally; RPC polls stay at 5 s.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }

    Column(Modifier.fillMaxWidth()) {
        AppHeader(
            chipText = when {
                !state.available -> "OFFLINE"
                state.chain.nettype.equals("mainnet", true) -> "MAINNET"
                state.chain.nettype.equals("stagenet", true) -> "STAGENET"
                state.chain.nettype.equals("testnet", true) -> "TESTNET"
                else -> state.chain.nettype.uppercase()
            },
            chipTone = if (state.available) ChipTone.Green else ChipTone.Dim,
            action = HeaderAction.Refresh,
            onAction = { viewModel.refreshNow() },
        )
        ScreenColumn {
            if (state.error != null && !state.available) {
                NoticeBand(
                    "Node unreachable. ${if (state.route == RpcRoute.PUBLIC_API) "Reading a public API - your IP is visible to it." else "Check the node in SETTINGS."}",
                    tone = if (state.route == RpcRoute.PUBLIC_API) ChipTone.Amber else ChipTone.Danger,
                )
            }
            ChainHero(state, now)
            NetworkCard(state)
            HashrateSessionCard(state)
            MempoolCard(state)
            LivePulseCard(state, now)
            state.price?.let { PriceCard(it) }
            if (!state.priceEnabled) {
                TinyText("Market price is off in PRIVACY \u00B7 no price request is made.", color = Dim)
            }
        }
    }
}

@Composable
private fun ChainHero(state: PulseUiState, now: Long) {
    val ageSeconds = if (state.chain.lastBlockTimestamp <= 0) {
        0L
    } else {
        (now / 1000 - state.chain.lastBlockTimestamp).coerceAtLeast(0)
    }
    val secondsToNext = if (ageSeconds <= 0) 0L else (120 - (ageSeconds % 120)).coerceIn(0, 120)
    val progress = if (ageSeconds <= 0) 0f else ((120 - secondsToNext).toFloat() / 120f).coerceIn(0f, 1f)
    val reward = state.chain.lastBlockRewardAtomic.takeIf { it > 0 } ?: 600_000_000_000L

    ScCard(hero = true, padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChainRing(progress = progress) {
                RingLabel(
                    value = if (ageSeconds <= 0) "--:--" else DurationText.clock(secondsToNext),
                    caption = "NEXT BLOCK",
                )
            }
            Column(Modifier.weight(1f)) {
                LabelText("BLOCK HEIGHT", color = LabelHi)
                Text(
                    if (state.chain.height > 0) Numbers.grouped(state.chain.height) else "\u2014",
                    style = ScType.mono(25f, Color.White, FontWeight.Bold).copy(letterSpacing = (-0.7).sp),
                    modifier = Modifier.padding(top = 6.dp),
                )
                Row(Modifier.padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Chip(
                        "LAST ${if (ageSeconds <= 0) "--:--" else DurationText.clock(ageSeconds)}",
                        tone = ChipTone.Dim,
                        height = 17.dp,
                        fontSize = 7f,
                    )
                    Chip(
                        "${Xmr.formatAtomic(reward, minDecimals = 4, maxDecimals = 4)} XMR",
                        tone = ChipTone.Orange,
                        height = 17.dp,
                        fontSize = 7f,
                    )
                }
                TinyText("REWARD + FEES \u00B7 TAIL EMISSION", color = Dim, modifier = Modifier.padding(top = 8.dp))
            }
        }
        Divider(Modifier.padding(top = 9.dp, bottom = 7.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TinyText("SOURCE", color = Dim)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(if (state.route == RpcRoute.NODE) GreenSoft else Amber))
                MonoText(
                    if (state.route == RpcRoute.NODE) {
                        "monerod RPC \u00B7 ${state.nodeHost.ifBlank { "node" }} \u00B7 " +
                            (state.chain.rttMs.takeIf { it > 0 }?.let { "$it ms" } ?: "connected")
                    } else {
                        "PUBLIC API \u00B7 PRIVACY \u2193"
                    },
                    size = 8.6f,
                    color = if (state.route == RpcRoute.NODE) Color(0xFF98A2B6) else Color(0xFFFFC45C),
                )
            }
        }
    }
}

@Composable
private fun NetworkCard(state: PulseUiState) {
    val network = state.network
    val (hashValue, hashUnit) = Hashrate.split(network.hashrateHs.takeIf { it > 0 })
    val (diffValue, diffUnit) = Difficulty.split(network.difficulty)
    val blockTime = network.blockTimeSeconds
    val blockText = if (blockTime <= 0) "\u2014" else {
        val minutes = (blockTime / 60).toInt()
        val seconds = (blockTime % 60).toInt()
        if (minutes > 0) "${minutes}m ${seconds}s" else "${seconds}s"
    }
    ScCard(padding = 10.dp) {
        SectionHeader("NETWORK") {
            Chip(
                if (state.chain.synced && state.available) "SYNCED" else if (state.available) "SYNCING" else "OFFLINE",
                tone = if (state.chain.synced && state.available) ChipTone.Green else ChipTone.Dim,
                dot = state.available,
                height = 17.dp,
                fontSize = 7f,
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 9.dp)) {
            Column(Modifier.weight(1f)) {
                TinyText("HASHRATE", color = Color(0xFF69728A))
                ValueWithUnit(hashValue, hashUnit, modifier = Modifier.padding(top = 4.dp))
                TinyText("24H \u2014", color = Color(0xFF69728A), modifier = Modifier.padding(top = 3.dp))
            }
            Column(Modifier.weight(1f)) {
                TinyText("DIFFICULTY", color = Color(0xFF69728A))
                ValueWithUnit(diffValue, diffUnit, modifier = Modifier.padding(top = 4.dp))
                TinyText("24H \u2014", color = Color(0xFF69728A), modifier = Modifier.padding(top = 3.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
            Column(Modifier.weight(1f)) {
                TinyText("BLOCK TIME", color = Color(0xFF69728A))
                ValueWithUnit(blockText, "", modifier = Modifier.padding(top = 4.dp))
            }
            Column(Modifier.weight(1f)) {
                TinyText("TX RATE", color = Color(0xFF69728A))
                ValueWithUnit(
                    if (network.txRate > 0) String.format(java.util.Locale.US, "%.1f", network.txRate) else "\u2014",
                    "/s",
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun HashrateSessionCard(state: PulseUiState) {
    val series = state.hashrateSeries
    ScCard(padding = 9.dp) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            LabelText("HASHRATE \u00B7 SESSION")
            TinyText("GH/S CONTINUOUS", color = Dim)
        }
        if (series.size >= 2) {
            Sparkline(values = series, modifier = Modifier.fillMaxWidth().height(34.dp).padding(top = 4.dp))
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TinyText("APP OPEN", color = Dim)
                TinyText("${series.size} samples", color = Dim)
                TinyText("NOW", color = Dim)
            }
        } else {
            Box(Modifier.fillMaxWidth().height(42.dp), contentAlignment = Alignment.Center) {
                TinyText(
                    if (state.available) "Collecting samples \u2014 one per 5 s" else "Waiting for a node",
                    color = Dim,
                )
            }
        }
    }
}

@Composable
private fun MempoolCard(state: PulseUiState) {
    val mempool = state.mempool
    val fraction = (mempool.bytes.toFloat() / 60_000_000f).coerceIn(0f, 1f)
    ScCard(padding = 10.dp) {
        SectionHeader("MEMPOOL") {
            Chip(
                if (mempool.bytes > 0) ByteText.format(mempool.bytes) else "\u2014",
                tone = ChipTone.Amber,
                dot = true,
                height = 17.dp,
                fontSize = 7f,
            )
        }
        ScBar(
            fraction = fraction,
            modifier = Modifier.fillMaxWidth().padding(top = 9.dp),
            height = 6.dp,
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TinyText("0 B", color = Dim)
            TinyText("SOFT LIMIT 60 MB", color = Dim)
        }
        Divider(Modifier.padding(top = 7.dp, bottom = 1.dp))
        KeyValueRow("PENDING TXS", if (mempool.pendingTxs > 0) Numbers.grouped(mempool.pendingTxs) else "\u2014")
        val feeXmr = Xmr.fromAtomic(mempool.medianFeeAtomicPerKb).toDouble()
        val feeUsd = state.price?.let { Usd.precise(feeXmr * it.usd) }
        KeyValueRow(
            "MEDIAN FEE",
            when {
                mempool.medianFeeAtomicPerKb <= 0 -> "\u2014"
                feeUsd == null -> "${Xmr.formatAtomic(mempool.medianFeeAtomicPerKb, minDecimals = 6, maxDecimals = 8)} XMR/kB"
                else -> "${Xmr.formatAtomic(mempool.medianFeeAtomicPerKb, minDecimals = 6, maxDecimals = 8)} XMR/kB \u00B7 $feeUsd"
            },
        )
    }
}

@Composable
private fun LivePulseCard(state: PulseUiState, now: Long) {
    ScCard(padding = 9.dp) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            LabelText("LIVE PULSE")
            TinyText(
                if (state.lastPollAt <= 0) "WAITING" else "${((now - state.lastPollAt) / 1000).coerceAtLeast(0)}S AGO",
                color = Dim,
            )
        }
        Column(Modifier.padding(top = 2.dp)) {
            if (state.feed.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.Center) {
                    TinyText("No block seen yet in this session", color = Dim)
                }
            } else {
                state.feed.take(3).forEachIndexed { index, item ->
                    if (index > 0) Divider(color = com.corejbh.shadowcore.ui.theme.LineSoft)
                    FeedRow(
                        tag = if (item.kind == FeedKind.Block) "BLK" else "TX",
                        tone = when {
                            item.kind == FeedKind.Tx -> ChipTone.Blue
                            index == 0 -> ChipTone.Orange
                            else -> ChipTone.Dim
                        },
                        body = item.describe(),
                        age = DurationText.clock(((now - item.atEpochMs) / 1000).coerceAtLeast(0)),
                    )
                }
            }
        }
    }
}

@Composable
private fun PriceCard(price: com.corejbh.shadowcore.model.PriceQuote) {
    ScCard(padding = 10.dp) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LabelText("XMR / USD")
                    if (price.stale) Chip("STALE", tone = ChipTone.Amber, height = 16.dp, fontSize = 6.6f)
                }
                Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(Usd.format(price.usd), style = ScType.mono(19f, Color.White, FontWeight.Bold))
                    Text(
                        Percent.signed(price.change24hPercent),
                        style = ScType.mono(
                            9f,
                            if ((price.change24hPercent ?: 0.0) >= 0) GreenSoft else com.corejbh.shadowcore.ui.theme.Danger,
                            FontWeight.SemiBold,
                        ),
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }
            }
            if (price.series.size >= 2) {
                Sparkline(
                    values = price.series,
                    modifier = Modifier.width(112.dp).height(36.dp),
                    strokeWidth = 1.2f,
                )
            }
        }
        TinyText(
            "24H VOLUME ${Usd.compact(price.volumeUsd)} \u00B7 MARKET CAP ${Usd.compact(price.marketCapUsd)}",
            color = Dim,
            modifier = Modifier.padding(top = 7.dp),
        )
    }
}
