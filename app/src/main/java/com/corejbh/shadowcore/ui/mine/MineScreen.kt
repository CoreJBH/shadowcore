package com.corejbh.shadowcore.ui.mine

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.corejbh.shadowcore.common.Percent
import com.corejbh.shadowcore.common.Usd
import com.corejbh.shadowcore.common.Xmr
import com.corejbh.shadowcore.core.AppGraph
import com.corejbh.shadowcore.model.EngineKind
import com.corejbh.shadowcore.model.GateVerdict
import com.corejbh.shadowcore.model.MinerState
import com.corejbh.shadowcore.model.RandomXMode
import com.corejbh.shadowcore.model.ExecBadge
import com.corejbh.shadowcore.model.PoolHost
import com.corejbh.shadowcore.ui.components.AppHeader
import com.corejbh.shadowcore.ui.components.Chip
import com.corejbh.shadowcore.ui.components.ChipTone
import com.corejbh.shadowcore.ui.components.Divider
import com.corejbh.shadowcore.ui.components.HeaderAction
import com.corejbh.shadowcore.ui.components.KeyValueRow
import com.corejbh.shadowcore.ui.components.LabelText
import com.corejbh.shadowcore.ui.components.MonoText
import com.corejbh.shadowcore.ui.components.NoticeBand
import com.corejbh.shadowcore.ui.components.PrimaryButton
import com.corejbh.shadowcore.ui.components.ScBar
import com.corejbh.shadowcore.ui.components.ScCard
import com.corejbh.shadowcore.ui.components.ScToggle
import com.corejbh.shadowcore.ui.components.SectionHeader
import com.corejbh.shadowcore.ui.components.Sparkline
import com.corejbh.shadowcore.ui.components.StackedStat
import com.corejbh.shadowcore.ui.components.StatTriple
import com.corejbh.shadowcore.ui.components.Stepper
import com.corejbh.shadowcore.ui.components.StopIcon
import com.corejbh.shadowcore.ui.components.TinyText
import com.corejbh.shadowcore.ui.components.PlayIcon
import com.corejbh.shadowcore.ui.components.thermalFraction
import com.corejbh.shadowcore.ui.theme.Amber
import com.corejbh.shadowcore.ui.theme.Danger
import com.corejbh.shadowcore.ui.theme.Dim
import com.corejbh.shadowcore.ui.theme.GreenSoft
import com.corejbh.shadowcore.ui.theme.GreenText
import com.corejbh.shadowcore.ui.theme.Label
import com.corejbh.shadowcore.ui.theme.LabelHi
import com.corejbh.shadowcore.ui.theme.Line
import com.corejbh.shadowcore.ui.theme.Mono
import com.corejbh.shadowcore.ui.theme.Muted
import com.corejbh.shadowcore.ui.theme.Orange
import com.corejbh.shadowcore.ui.theme.OrangeText
import com.corejbh.shadowcore.ui.theme.ScType
import com.corejbh.shadowcore.ui.theme.TextPrimary
import com.corejbh.shadowcore.ui.theme.TextSoft
import kotlin.math.roundToLong

@Composable
fun MineScreen(graph: AppGraph, onOpenSettings: () -> Unit) {
    val viewModel: MineViewModel = viewModel(factory = graph.viewModelFactory)
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.setActive(true) }
    DisposableEffect(Unit) { onDispose { viewModel.setActive(false) } }

    Column(Modifier.fillMaxWidth()) {
        AppHeader(
            chipText = state.statusLabel,
            chipTone = statusTone(state),
            action = HeaderAction.Settings,
            onAction = onOpenSettings,
            extraChip = state.headerPinChip,
        )
        com.corejbh.shadowcore.ui.components.ScreenColumn {
            state.notice?.let { NoticeBand(it, onDismiss = viewModel::clearNotice) }
            HashrateHero(state, viewModel)
            EngineCard(state, viewModel)
            PoolCard(state, viewModel)
            when {
                state.pinBlocked -> NoticeBand(
                    "The pool presented a certificate that does not match the saved pin, so the engine dropped it. " +
                        "START stays off until you fetch the certificate again in SETTINGS.",
                    tone = ChipTone.Danger,
                )
                state.pinMissing -> NoticeBand(
                    "This TLS pool has no pin for its host. Fetch the pool certificate in SETTINGS and save its " +
                        "SHA-256 before starting; ALLOW INSECURE STRATUM does not bypass this.",
                    tone = ChipTone.Amber,
                )
                state.plaintextBlocked -> NoticeBand(
                    "This pool address is plaintext (NO TLS). START stays off until you enable ALLOW INSECURE STRATUM in SETTINGS, or point POOL at a TLS endpoint.",
                    tone = ChipTone.Amber,
                )
            }
            PowerGatesCard(state, viewModel)
            StartStop(state, viewModel)
            if (!state.addressPlausible) {
                NoticeBand(
                    "No wallet address set. The simulated engine can run without one; add a wallet address in SETTINGS before the real engine is used.",
                    tone = ChipTone.Blue,
                )
            }
        }
    }
}

private fun statusTone(state: MineUiState): ChipTone = when (state.snapshot.state) {
    MinerState.MINING -> if (state.fresh) ChipTone.Green else ChipTone.Danger
    MinerState.STARTING, MinerState.STOPPING, MinerState.CONNECTING -> ChipTone.Orange
    MinerState.ERROR -> ChipTone.Danger
    MinerState.IDLE, MinerState.STOPPED -> if (state.snapshot.stopReason != null) ChipTone.Amber else ChipTone.Dim
}

@Composable
private fun HashrateHero(state: MineUiState, viewModel: MineViewModel) {
    val (value, unit) = Hashrate.split(state.currentHashrate)
    ScCard(hero = true, padding = 12.dp) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            LabelText("SESSION HASHRATE", color = LabelHi)
            Chip(
                if (state.settings.mode == RandomXMode.FAST) "RANDOMX \u00B7 FAST 2 GB" else "RANDOMX \u00B7 LIGHT",
                tone = if (state.settings.mode == RandomXMode.FAST) ChipTone.Amber else ChipTone.Orange,
                dot = true,
                height = 18.dp,
                fontSize = 7.2f,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(value, style = ScType.mono(38f, Color.White, FontWeight.Bold).copy(letterSpacing = (-1.3).sp))
                Text(unit, style = ScType.mono(13f, Color(0xFF9AA3B5), FontWeight.SemiBold), modifier = Modifier.padding(bottom = 3.dp))
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(bottom = 4.dp)) {
                val delta = state.deltaPercent
                Text(
                    Percent.signed(delta),
                    style = ScType.mono(9f, if ((delta ?: 0.0) >= 0) GreenSoft else Danger, FontWeight.SemiBold),
                )
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TinyText("PEAK ", color = Dim)
                    MonoText(Hashrate.format(state.peakHashrate).substringBefore(' '), size = 8.6f, color = Color(0xFFB6BFCF))
                }
            }
        }
        Sparkline(
            values = state.chart,
            modifier = Modifier.fillMaxWidth().height(40.dp).padding(top = 6.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ChartRange.entries.forEach { range ->
                    val active = range == state.range
                    Text(
                        range.label,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (active) Orange.copy(alpha = 0.12f) else Color.Transparent)
                            .border(1.dp, if (active) Orange.copy(alpha = 0.28f) else Color.Transparent, RoundedCornerShape(5.dp))
                            .clickable { viewModel.selectRange(range) }
                            .padding(horizontal = 7.dp, vertical = 4.dp),
                        style = ScType.tiny(7.6f, if (active) Color(0xFFFFB07A) else Color(0xFF6C7689)),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TinyText("AVG ", color = Dim)
                MonoText(Hashrate.format(state.average), size = 8.4f, color = Color(0xFF9AA4B6))
            }
        }
        Divider(Modifier.padding(vertical = 6.dp))
        StatTriple(
            first = {
                LabelText("SHARES OK/REJ", size = 7f, color = Color(0xFF69728A))
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
                    MonoText("${state.snapshot.accepted}", size = 11.5f, color = GreenText)
                    MonoText(" / ${state.snapshot.rejected}", size = 11.5f, color = Color(0xFF5D6B7E))
                }
            },
            second = {
                LabelText("LAST SHARE", size = 7f, color = Color(0xFF69728A))
                MonoText(state.snapshot.lastShareLabel, size = 11.5f, color = TextSoft, modifier = Modifier.padding(top = 4.dp))
            },
            third = {
                LabelText("UPTIME", size = 7f, color = Color(0xFF69728A))
                MonoText(DurationText.clock(state.snapshot.uptimeSeconds), size = 11.5f, color = TextSoft, modifier = Modifier.padding(top = 4.dp))
            },
        )
    }
}

@Composable
private fun EngineCard(state: MineUiState, viewModel: MineViewModel) {
    ScCard(padding = 10.dp) {
        SectionHeader("RANDOMX ENGINE") {
            if (state.snapshot.engine == EngineKind.SIMULATED) {
                Chip("SIM", tone = ChipTone.Amber, height = 17.dp, fontSize = 7f)
            }
            Chip(
                "JIT",
                tone = if (state.snapshot.execBadge == ExecBadge.JIT) ChipTone.Green else ChipTone.Dim,
                dot = state.snapshot.execBadge == ExecBadge.JIT,
                height = 17.dp,
                fontSize = 7f,
            )
            Chip(
                "INTERPRETER",
                tone = if (state.snapshot.execBadge == ExecBadge.INTERPRETER) ChipTone.Orange else ChipTone.Dim,
                height = 17.dp,
                fontSize = 7f,
            )
            if (state.snapshot.execBadge == ExecBadge.BLOCKED) {
                Chip("BLOCKED", tone = ChipTone.Danger, dot = true, height = 17.dp, fontSize = 7f)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            StackedStat("DATASET", if (state.settings.mode == RandomXMode.FAST) "2080 MB" else "256 MB")
            StackedStat("HUGE PAGES", if (state.settings.hugePages) "on" else "off", valueColor = Muted)
            Column(horizontalAlignment = Alignment.End) {
                LabelText("THREADS", size = 7.2f, color = Color(0xFF69728A))
                Stepper(
                    value = state.settings.threads,
                    max = state.cores,
                    onChange = viewModel::setThreads,
                    modifier = Modifier.padding(top = 2.dp),
                    enabled = !state.running,
                )
            }
        }
        TinyText(
            "process :miner \u00B7 isolated \u00B7 1 s atomic snapshot" +
                if (state.running) " \u00B7 thread change applies on next start" else "",
            color = Color(0xFF5A6376),
            modifier = Modifier.padding(top = 7.dp),
        )
    }
}

@Composable
private fun PoolCard(state: MineUiState, viewModel: MineViewModel) {
    val settings = state.settings
    ScCard(padding = 10.dp) {
        SectionHeader("POOL") {
            Chip(
                if (settings.poolHost.contains("p2pool", ignoreCase = true)) "P2POOL MINI" else "STRATUM",
                tone = ChipTone.Orange,
                dot = true,
                height = 17.dp,
                fontSize = 7f,
            )
            Chip(
                if (settings.poolTls) "STRATUM + TLS" else "NO TLS",
                tone = if (settings.poolTls) ChipTone.Dim else ChipTone.Amber,
                height = 17.dp,
                fontSize = 7f,
            )
            Chip(
                state.pinState.badge,
                tone = state.pinState.tone,
                dot = state.pinState == PoolPinState.PinMismatch || state.pinState == PoolPinState.PinnedVerified,
                height = 17.dp,
                fontSize = 6.6f,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row {
                MonoText(settings.poolHost, size = 10.6f, color = Color(0xFFE2E7F0))
                MonoText(":${settings.poolPort}", size = 10.6f, color = Color(0xFF6B7488))
            }
            MonoText(
                state.snapshot.algo.ifBlank { "\u2014" },
                size = 10.5f,
                color = GreenText,
            )
        }
        Divider(Modifier.padding(top = 7.dp, bottom = 1.dp))
        Row(
            Modifier.fillMaxWidth().height(22.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LabelText("PAYOUT WALLET")
                Chip(
                    state.payoutMode,
                    tone = if (settings.poolWalletAuto) ChipTone.Orange else ChipTone.Dim,
                    height = 16.dp,
                    fontSize = 6.4f,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            if (!settings.poolWalletAuto) {
                Chip(
                    "USE WALLET ADDRESS",
                    tone = ChipTone.Orange,
                    height = 18.dp,
                    fontSize = 6.4f,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { viewModel.useWalletAddress() },
                )
            }
        }
        MonoText(
            com.corejbh.shadowcore.wallet.WalletFormat.shortAddress(state.payoutWallet)
                .takeIf { state.payoutWallet.isNotBlank() } ?: "NOT SET",
            size = 10f,
            color = if (state.payoutWallet.isNotBlank()) Color(0xFFB7C0D0) else Danger,
        )
        KeyValueRow(
            "SHARE DIFFICULTY",
            state.snapshot.difficulty.takeIf { it > 0 }?.let { Difficulty.format(it.toString()) } ?: "\u2014",
        )
        KeyValueRow("PPLNS WINDOW", "\u2014")
        KeyValueRow("POOL CERT", state.poolCertLabel)
        Row(
            Modifier.fillMaxWidth().height(24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LabelText("EST. PAYOUT")
            val payout = state.payoutXmrPerDay
            val usd = state.payoutUsdPerDay
            MonoText(
                if (payout == null) "\u2014" else "${Xmr.formatXmr(payout, minDecimals = 5, maxDecimals = 6)} XMR \u00B7 ${Usd.precise(usd)} / d",
                size = 10.5f,
                color = OrangeText,
            )
        }
    }
}

@Composable
private fun PowerGatesCard(state: MineUiState, viewModel: MineViewModel) {
    val power = state.power
    val verdict = power.verdict
    ScCard(padding = 10.dp) {
        SectionHeader("POWER GATES") {
            Chip(
                when (verdict) {
                    GateVerdict.ALL_OK -> "ALL OK"
                    GateVerdict.THROTTLED -> "THROTTLED"
                    GateVerdict.PAUSED_THERMAL -> "PAUSED \u00B7 THERMAL"
                    GateVerdict.PAUSED_BATTERY -> "PAUSED \u00B7 BATTERY"
                    GateVerdict.PAUSED_CHARGER -> "PAUSED \u00B7 CHARGER"
                    GateVerdict.PAUSED_POWER_SAVE -> "PAUSED \u00B7 POWER SAVE"
                },
                tone = when (verdict) {
                    GateVerdict.ALL_OK -> ChipTone.Green
                    GateVerdict.THROTTLED -> ChipTone.Amber
                    else -> ChipTone.Danger
                },
                dot = true,
                height = 17.dp,
                fontSize = 7f,
            )
        }
        Row(
            Modifier.fillMaxWidth().height(30.dp).padding(top = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                LabelText("THERMAL", modifier = Modifier.width(52.dp))
                ScBar(
                    fraction = thermalFraction(power.temperatureC),
                    modifier = Modifier.width(88.dp),
                    height = 5.dp,
                )
            }
            MonoText(
                power.temperatureC?.let { String.format(java.util.Locale.US, "%.1f \u00B0C", it) } ?: "\u2014",
                size = 10.5f,
                color = TextSoft,
            )
        }
        Row(
            Modifier.fillMaxWidth().height(26.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                LabelText("BATTERY", modifier = Modifier.width(52.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        power.batteryPercent?.let { "$it%" } ?: "\u2014",
                        style = ScType.body(9.5f, GreenText),
                    )
                    TinyText(
                        if (power.charging) " \u00B7 charging" else " \u00B7 on battery",
                        color = Color(0xFF9AA4B6),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                LabelText("STOP < 20%", color = Color(0xFF69728A))
                Box(Modifier.padding(start = 6.dp)) {
                    ScToggle(checked = power.stopBelow20, onCheckedChange = viewModel::setStopBelow20)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(26.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                LabelText("CHARGING", modifier = Modifier.width(52.dp))
                TinyText("mine only while plugged", color = Color(0xFF9AA4B6), size = 9f)
            }
            ScToggle(checked = power.chargingOnly, onCheckedChange = viewModel::setChargingOnly)
        }
    }
}

@Composable
private fun StartStop(state: MineUiState, viewModel: MineViewModel) {
    val running = state.running
    val busy = state.snapshot.state == MinerState.STARTING || state.snapshot.state == MinerState.STOPPING
    PrimaryButton(
        label = if (running) "STOP MINING" else "START MINING",
        onClick = { if (running) viewModel.stop() else viewModel.start() },
        enabled = !busy && (running || !state.startBlocked),
        destructive = running,
        leading = {
            if (running) StopIcon(Color(0xFF120800), Modifier.width(12.dp).height(12.dp))
            else PlayIcon(Color(0xFF120800), Modifier.width(12.dp).height(12.dp))
        },
        modifier = Modifier.padding(top = 3.dp),
    )
    if (!running && state.startBlocked) {
        TinyText(
            when {
                state.pinBlocked -> "START OFF \u00B7 PIN MISMATCH"
                state.pinMissing -> "START OFF \u00B7 NO PIN FOR THIS HOST"
                else -> "START OFF \u00B7 PLAINTEXT STRATUM"
            },
            color = if (state.pinBlocked) Danger else Amber,
            size = 7.4f,
            modifier = Modifier.padding(top = 5.dp),
        )
    }
}
