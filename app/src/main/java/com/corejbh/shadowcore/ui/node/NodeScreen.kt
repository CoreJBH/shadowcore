package com.corejbh.shadowcore.ui.node

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.corejbh.shadowcore.common.ByteText
import com.corejbh.shadowcore.model.DurationText
import com.corejbh.shadowcore.common.Numbers
import com.corejbh.shadowcore.common.Text as TextUtil
import com.corejbh.shadowcore.common.Usd
import com.corejbh.shadowcore.common.Xmr
import com.corejbh.shadowcore.core.AppGraph
import com.corejbh.shadowcore.model.LookupKind
import com.corejbh.shadowcore.model.RpcRoute
import com.corejbh.shadowcore.model.TransportKind
import com.corejbh.shadowcore.ui.components.AppHeader
import com.corejbh.shadowcore.ui.components.Chip
import com.corejbh.shadowcore.ui.components.ChipTone
import com.corejbh.shadowcore.ui.components.Divider
import com.corejbh.shadowcore.ui.components.FlatSparkline
import com.corejbh.shadowcore.ui.components.HeaderAction
import com.corejbh.shadowcore.ui.components.KeyValueRow
import com.corejbh.shadowcore.ui.components.LabelText
import com.corejbh.shadowcore.ui.components.MonoText
import com.corejbh.shadowcore.ui.components.NoticeBand
import com.corejbh.shadowcore.ui.components.RadioRow
import com.corejbh.shadowcore.ui.components.ScBar
import com.corejbh.shadowcore.ui.components.ScCard
import com.corejbh.shadowcore.ui.components.ScTextField
import com.corejbh.shadowcore.ui.components.ScToggle
import com.corejbh.shadowcore.ui.components.ScreenColumn
import com.corejbh.shadowcore.ui.components.SectionHeader
import com.corejbh.shadowcore.ui.components.TinyText
import com.corejbh.shadowcore.ui.theme.Amber
import com.corejbh.shadowcore.ui.theme.Danger
import com.corejbh.shadowcore.ui.theme.Dim
import com.corejbh.shadowcore.ui.theme.GreenSoft
import com.corejbh.shadowcore.ui.theme.GreenText
import com.corejbh.shadowcore.ui.theme.LabelHi
import com.corejbh.shadowcore.ui.theme.Line
import com.corejbh.shadowcore.ui.theme.OrangeText
import com.corejbh.shadowcore.ui.theme.ScType
import com.corejbh.shadowcore.ui.theme.TextPrimary
import com.corejbh.shadowcore.ui.theme.TextSoft

@Composable
fun NodeScreen(graph: AppGraph, onOpenSettings: () -> Unit) {
    val viewModel: NodeViewModel = viewModel(factory = graph.viewModelFactory)
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.setActive(true) }
    DisposableEffect(Unit) { onDispose { viewModel.setActive(false) } }

    var customOpen by remember { mutableStateOf(false) }
    var customHost by remember(state.settings.nodeHost) { mutableStateOf(state.settings.nodeHost) }
    var customPort by remember(state.settings.nodePort) { mutableStateOf(state.settings.nodePort.toString()) }
    var customTls by remember(state.settings.nodeTls) { mutableStateOf(state.settings.nodeTls) }

    Column(Modifier.fillMaxWidth()) {
        AppHeader(
            chipText = when {
                state.connected -> "CONNECTED"
                state.chain.height > 0 -> "DEGRADED"
                else -> "OFFLINE"
            },
            chipTone = when {
                state.connected -> ChipTone.Green
                state.chain.height > 0 -> ChipTone.Amber
                else -> ChipTone.Dim
            },
            action = HeaderAction.Settings,
            onAction = onOpenSettings,
        )
        ScreenColumn {
            state.error?.takeIf { !state.connected }?.let {
                NoticeBand("Node did not answer: $it", tone = ChipTone.Danger)
            }
            NodeHero(state)
            PresetsCard(
                state = state,
                customOpen = customOpen,
                onCustomToggle = { customOpen = !customOpen },
                onPreset = { preset ->
                    customOpen = false
                    if (preset.id == com.corejbh.shadowcore.data.settings.AppSettings.PRESET_ONION &&
                        !state.settings.nodeHost.endsWith(".onion")
                    ) {
                        viewModel.setTransport(TransportKind.TOR)
                        customOpen = true
                    } else {
                        viewModel.selectPreset(preset)
                    }
                },
                customHost = customHost,
                customPort = customPort,
                customTls = customTls,
                onHost = { customHost = it },
                onPort = { customPort = it },
                onTls = { customTls = it },
                onApply = {
                    viewModel.setCustom(customHost.trim(), customPort.toIntOrNull() ?: 18089, customTls)
                    customOpen = false
                },
            )
            ChainSyncCard(state)
            RpcLoginCard(state, viewModel)
            LookupCard(state, viewModel)
            TransportCard(state, viewModel)
        }
    }
}

@Composable
private fun NodeHero(state: NodeUiState) {
    ScCard(hero = true, padding = 12.dp) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            LabelText("REMOTE NODE \u00B7 MONEROD RPC", color = LabelHi)
            Chip("V${state.version.removePrefix("v").ifBlank { "\u2014" }}", tone = ChipTone.Green, dot = true, height = 17.dp, fontSize = 7f)
        }
        Row(Modifier.padding(top = 9.dp)) {
            Text(
                state.settings.nodeHost,
                style = ScType.mono(13f, Color.White, FontWeight.SemiBold),
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(":${state.settings.nodePort}", style = ScType.mono(13f, Color(0xFF6B7488), FontWeight.SemiBold))
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (state.settings.nodeTls) {
                Chip("TLS 1.3", tone = ChipTone.Dim, height = 17.dp, fontSize = 7f)
            } else {
                Chip("CLEARNET HTTP", tone = ChipTone.Amber, height = 17.dp, fontSize = 7f)
            }
            Chip(
                if (state.settings.pinEnabled && state.nodePinStored && state.connected) "CERT PIN OK"
                else if (state.settings.pinEnabled && state.nodePinStored) "CERT PIN ON"
                else if (state.settings.pinEnabled) "CERT PIN NO KEY"
                else "CERT PIN OFF",
                tone = if (state.settings.pinEnabled && !state.nodePinStored) ChipTone.Amber else ChipTone.Dim,
                height = 17.dp,
                fontSize = 7f,
            )
            Chip(
                state.rttMs?.let { "$it MS" } ?: "\u2014",
                tone = ChipTone.Orange,
                dot = state.rttMs != null,
                height = 17.dp,
                fontSize = 7f,
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TinyText("RTT \u00B7 60 S", color = Dim)
                TinyText("UPTIME ${state.sessionLabel.uppercase()}", color = Dim)
            }
            MonoText("${Numbers.grouped(state.requests)} req", size = 8.6f, color = Color(0xFF7C8598))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TinyText("0 MS", color = Dim)
            FlatSparkline(
                values = state.rttHistory,
                modifier = Modifier.weight(1f).height(26.dp).padding(horizontal = 4.dp),
                color = GreenSoft,
                min = 0.0,
                max = 200.0,
            )
            TinyText("200", color = Dim)
        }
    }
}

@Composable
private fun PresetsCard(
    state: NodeUiState,
    customOpen: Boolean,
    onCustomToggle: () -> Unit,
    onPreset: (com.corejbh.shadowcore.model.NodePreset) -> Unit,
    customHost: String,
    customPort: String,
    customTls: Boolean,
    onHost: (String) -> Unit,
    onPort: (String) -> Unit,
    onTls: (Boolean) -> Unit,
    onApply: () -> Unit,
) {
    ScCard(padding = 9.dp) {
        SectionHeader("PRESETS") {
            Chip(
                "CUSTOM RPC\u2026",
                tone = if (customOpen) ChipTone.Orange else ChipTone.Dim,
                height = 17.dp,
                fontSize = 7f,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { onCustomToggle() },
            )
        }
        Column(Modifier.padding(top = 3.dp)) {
            state.presets.forEach { preset ->
                Divider(color = com.corejbh.shadowcore.ui.theme.LineSoft)
                RadioRow(
                    selected = state.selectedId == preset.id,
                    title = preset.label,
                    subtitle = preset.note,
                    value = if (preset.kind == com.corejbh.shadowcore.model.NodeKind.ONION) "socks5" else "${preset.port}",
                    onClick = { onPreset(preset) },
                )
            }
            if (customOpen) {
                Divider(color = com.corejbh.shadowcore.ui.theme.LineSoft)
                Column(Modifier.padding(top = 7.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ScTextField(
                        value = customHost,
                        onValueChange = onHost,
                        placeholder = "host or .onion address",
                        keyboardType = KeyboardType.Uri,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            ScTextField(
                                value = customPort,
                                onValueChange = onPort,
                                placeholder = "18089",
                                keyboardType = KeyboardType.Number,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TinyText("TLS", color = Dim, modifier = Modifier.padding(end = 5.dp))
                            ScToggle(checked = customTls, onCheckedChange = onTls)
                        }
                        Chip(
                            "APPLY",
                            tone = ChipTone.Orange,
                            height = 22.dp,
                            fontSize = 7.2f,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { onApply() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RpcLoginCard(state: NodeUiState, viewModel: NodeViewModel) {
    var user by remember(state.settings.nodeRpcUser) { mutableStateOf(state.settings.nodeRpcUser) }
    var password by remember { mutableStateOf("") }
    val hasLogin = state.settings.nodeRpcUser.isNotEmpty() || state.rpcPasswordSet
    ScCard(padding = 10.dp) {
        SectionHeader("RPC LOGIN") {
            Chip(
                when {
                    state.rpcPasswordSet && state.settings.nodeRpcUser.isNotEmpty() -> "USER + PASSWORD"
                    state.settings.nodeRpcUser.isNotEmpty() -> "USER ONLY"
                    state.rpcPasswordSet -> "PASSWORD ONLY"
                    else -> "NONE"
                },
                tone = if (hasLogin) ChipTone.Green else ChipTone.Dim,
                dot = hasLogin,
                height = 17.dp,
                fontSize = 7f,
            )
        }
        TinyText(
            "A monerod started with --rpc-login answers nothing without this pair. The wallet sends it " +
                "when it connects; the password stays in the Keystore vault and is never shown again.",
            color = Dim,
            modifier = Modifier.padding(top = 6.dp),
        )
        Column(Modifier.padding(top = 7.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ScTextField(
                value = user,
                onValueChange = { user = it },
                placeholder = "rpc user",
                keyboardType = KeyboardType.Text,
            )
            ScTextField(
                value = password,
                onValueChange = { password = it },
                placeholder = if (state.rpcPasswordSet) "password stored \u00B7 type to replace" else "rpc password",
                password = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip(
                    "SAVE LOGIN",
                    tone = ChipTone.Orange,
                    height = 22.dp,
                    fontSize = 7.2f,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                        viewModel.setRpcLogin(user.trim(), password)
                        password = ""
                    },
                )
                if (state.rpcPasswordSet) {
                    Chip(
                        "CLEAR PASSWORD",
                        tone = ChipTone.Dim,
                        height = 22.dp,
                        fontSize = 7.2f,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                            password = ""
                            viewModel.clearRpcPassword()
                        },
                    )
                }
            }
        }
        Divider(Modifier.padding(top = 9.dp, bottom = 2.dp))
        Row(
            Modifier.fillMaxWidth().height(28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                LabelText("TRUSTED NODE", color = com.corejbh.shadowcore.ui.theme.Label)
                TinyText(
                    if (state.settings.nodeTrusted) "your node \u00B7 the wallet may rely on it"
                    else "public node \u00B7 wallet trusts nothing it says",
                    color = Dim,
                )
            }
            ScToggle(checked = state.settings.nodeTrusted, onCheckedChange = viewModel::setTrusted)
        }
    }
}

@Composable
private fun ChainSyncCard(state: NodeUiState) {
    val chain = state.chain
    ScCard(padding = 10.dp) {
        SectionHeader("CHAIN SYNC") {
            Chip(
                if (chain.height > 0) "${chain.syncPercent}%" else "\u2014",
                tone = if (chain.synced && chain.height > 0) ChipTone.Green else ChipTone.Dim,
                dot = chain.height > 0,
                height = 17.dp,
                fontSize = 7f,
            )
        }
        Row(Modifier.padding(top = 8.dp)) {
            MonoText(Numbers.grouped(chain.height), size = 13f, color = Color.White)
            MonoText(" / ${Numbers.grouped(chain.targetHeight)}", size = 13f, color = Color(0xFF5F6878))
        }
        ScBar(
            fraction = if (chain.syncPercent > 0) chain.syncPercent / 100f else 0f,
            modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
            green = true,
        )
        Divider(Modifier.padding(top = 8.dp, bottom = 1.dp))
        KeyValueRow("PEERS", chain.peersLabel)
        KeyValueRow(
            "TOP BLOCK AGE",
            if (chain.lastBlockTimestamp > 0) {
                DurationText.clock((System.currentTimeMillis() / 1000 - chain.lastBlockTimestamp).coerceAtLeast(0))
            } else {
                "\u2014"
            },
        )
    }
}

@Composable
private fun LookupCard(state: NodeUiState, viewModel: NodeViewModel) {
    ScCard(padding = 10.dp) {
        SectionHeader("RPC LOOKUP") {
            Chip(
                "GET_INFO \u00B7 ${state.rttMs?.let { "$it MS" } ?: "\u2014"}",
                tone = ChipTone.Dim,
                height = 17.dp,
                fontSize = 7f,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                ScTextField(
                    value = state.lookupQuery,
                    onValueChange = viewModel::setLookupQuery,
                    placeholder = if (state.lookupKind == LookupKind.BLOCK) "block height\u2026" else "txid\u2026",
                    keyboardType = if (state.lookupKind == LookupKind.BLOCK) KeyboardType.Number else KeyboardType.Text,
                    height = 30.dp,
                )
            }
            Chip(
                "BLOCK",
                tone = if (state.lookupKind == LookupKind.BLOCK) ChipTone.Orange else ChipTone.Dim,
                height = 22.dp,
                fontSize = 6.8f,
                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                    .clickable { viewModel.setLookupKind(LookupKind.BLOCK) },
            )
            Chip(
                "TX",
                tone = if (state.lookupKind == LookupKind.TX) ChipTone.Orange else ChipTone.Dim,
                height = 22.dp,
                fontSize = 6.8f,
                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                    .clickable { viewModel.setLookupKind(LookupKind.TX) },
            )
            Chip(
                if (state.lookupBusy) "\u2026" else "GO",
                tone = ChipTone.Green,
                height = 22.dp,
                fontSize = 6.8f,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { viewModel.lookup() },
            )
        }
        Divider(Modifier.padding(top = 8.dp, bottom = 2.dp))
        val result = state.lookupResult
        if (result == null) {
            TinyText("Enter a height or txid and press GO", color = Dim, modifier = Modifier.padding(top = 4.dp))
        } else if (result.error.isNotBlank()) {
            TinyText("NOT FOUND \u00B7 ${result.error.uppercase()}", color = Danger, modifier = Modifier.padding(top = 4.dp))
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TinyText(
                    "RESULT \u00B7 ${result.kind.name} ${result.height}",
                    color = Dim,
                )
                MonoText(TextUtil.elideMiddle(result.hash, 4, 4), size = 8.4f, color = Color(0xFF7C8598))
            }
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TinyText("${ByteText.format(result.weightBytes)} WEIGHT", color = Dim)
                TinyText("${result.txCount} TX", color = Dim)
                if (result.feeAtomic > 0) {
                    TinyText("${Xmr.formatAtomic(result.feeAtomic, minDecimals = 6, maxDecimals = 8)} XMR FEE", color = Dim)
                }
                TinyText("VERIFIED", color = GreenText)
            }
        }
    }
}

@Composable
private fun TransportCard(state: NodeUiState, viewModel: NodeViewModel) {
    ScCard(padding = 10.dp) {
        SectionHeader("TRANSPORT") {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Chip(
                    "DIRECT",
                    tone = if (state.settings.transport == TransportKind.DIRECT) ChipTone.Orange else ChipTone.Dim,
                    height = 17.dp,
                    fontSize = 7f,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                        .clickable { viewModel.setTransport(TransportKind.DIRECT) },
                )
                Chip(
                    "TOR / ORBOT",
                    tone = if (state.settings.transport == TransportKind.TOR) ChipTone.Orange else ChipTone.Dim,
                    height = 17.dp,
                    fontSize = 7f,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                        .clickable { viewModel.setTransport(TransportKind.TOR) },
                )
            }
        }
        Divider(Modifier.padding(top = 7.dp, bottom = 3.dp))
        Row(Modifier.fillMaxWidth().height(26.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                LabelText("PUBLIC API FALLBACK", color = ChipTone.Dim.let { com.corejbh.shadowcore.ui.theme.Label })
                Chip(
                    if (state.route == RpcRoute.PUBLIC_API) "IN USE" else "PRIVACY \u2193",
                    tone = if (state.route == RpcRoute.PUBLIC_API) ChipTone.Amber else ChipTone.Dim,
                    dot = state.route == RpcRoute.PUBLIC_API,
                    height = 17.dp,
                    fontSize = 6.6f,
                )
            }
            TinyText("warn when used", color = Dim)
        }
        Row(Modifier.fillMaxWidth().height(26.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            LabelText("TOR CIRCUIT", color = com.corejbh.shadowcore.ui.theme.Label)
            when {
                state.settings.transport == TransportKind.DIRECT -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TinyText("not used \u00B7 direct connection", color = Dim)
                        Chip(
                            "CHECK ORBOT",
                            tone = ChipTone.Dim,
                            height = 17.dp,
                            fontSize = 6.6f,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { viewModel.checkTor() },
                        )
                    }
                }
                state.torAvailable == true -> MonoText("3 hops \u00B7 verified", size = 9f, color = Color(0xFFB7C0D0))
                state.torAvailable == false -> TinyText("Orbot is not running on ${state.settings.torHost}:${state.settings.torPort}", color = Amber)
                else -> Chip(
                    "CHECK",
                    tone = ChipTone.Dim,
                    height = 17.dp,
                    fontSize = 6.6f,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { viewModel.checkTor() },
                )
            }
        }
        if (state.settings.transport == TransportKind.TOR && state.settings.nodeHost.endsWith(".onion")) {
            TinyText(".ONION READY \u00B7 SOCKS5 REMOTE DNS", color = GreenText, modifier = Modifier.padding(top = 3.dp))
        }
    }
}
