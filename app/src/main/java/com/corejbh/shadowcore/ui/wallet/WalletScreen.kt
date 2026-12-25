package com.corejbh.shadowcore.ui.wallet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.corejbh.shadowcore.core.AppGraph
import com.corejbh.shadowcore.model.TransportKind
import com.corejbh.shadowcore.ui.components.AppHeader
import com.corejbh.shadowcore.ui.components.Chip
import com.corejbh.shadowcore.ui.components.ChipTone
import com.corejbh.shadowcore.ui.components.Divider
import com.corejbh.shadowcore.ui.components.LabelText
import com.corejbh.shadowcore.ui.components.NoticeBand
import com.corejbh.shadowcore.ui.components.ScCard
import com.corejbh.shadowcore.ui.components.ScTextField
import com.corejbh.shadowcore.ui.components.ScToggle
import com.corejbh.shadowcore.ui.components.SectionHeader
import com.corejbh.shadowcore.ui.components.ScreenColumn
import com.corejbh.shadowcore.ui.components.TinyText
import com.corejbh.shadowcore.ui.components.WalletGlyph
import com.corejbh.shadowcore.ui.components.WalletGlyphIcon
import com.corejbh.shadowcore.ui.theme.Danger
import com.corejbh.shadowcore.ui.theme.Dim
import com.corejbh.shadowcore.ui.theme.GreenSoft
import com.corejbh.shadowcore.ui.theme.GreenText
import com.corejbh.shadowcore.ui.theme.Inter
import com.corejbh.shadowcore.ui.theme.LabelHi
import com.corejbh.shadowcore.ui.theme.Line
import com.corejbh.shadowcore.ui.theme.Orange
import com.corejbh.shadowcore.ui.theme.OrangeHi
import com.corejbh.shadowcore.ui.theme.OrangeText
import com.corejbh.shadowcore.ui.theme.ScType
import com.corejbh.shadowcore.ui.theme.TextPrimary
import com.corejbh.shadowcore.ui.theme.TextSoft
import com.corejbh.shadowcore.wallet.TxDirection
import com.corejbh.shadowcore.wallet.TxRecord
import com.corejbh.shadowcore.wallet.WalletEngine
import com.corejbh.shadowcore.wallet.WalletFormat
import com.corejbh.shadowcore.wallet.WalletPhase

/** Panel and hairline colours the wallet mockup settled on. */
internal val Panel = Color(0xFF111622)
internal val PanelEdge = Color(0xFF1F2633)
internal val Glass = Color(0xFF0E121B)
internal val GlassEdge = Color(0xFF2A3242)

@Composable
fun WalletScreen(graph: AppGraph, onOpenSettings: () -> Unit) {
    val viewModel: WalletViewModel = viewModel(factory = graph.viewModelFactory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val phaseChip = when {
        state.wallet.phase == WalletPhase.ERROR -> "ERROR" to ChipTone.Danger
        state.wallet.phase == WalletPhase.OPENING -> "OPENING" to ChipTone.Orange
        !state.open -> "NO WALLET" to ChipTone.Dim
        state.wallet.syncing -> "SYNCING ${state.wallet.snapshot.percent}%" to ChipTone.Amber
        state.wallet.snapshot.connected -> "SYNCED" to ChipTone.Green
        else -> "OFFLINE" to ChipTone.Dim
    }
    val transportChip = if (state.settings.transport == TransportKind.TOR) {
        "TOR" to ChipTone.Blue
    } else {
        "DIRECT" to ChipTone.Dim
    }

    Column(Modifier.fillMaxWidth()) {
        AppHeader(
            chipText = phaseChip.first,
            chipTone = phaseChip.second,
            action = com.corejbh.shadowcore.ui.components.HeaderAction.Settings,
            onAction = onOpenSettings,
            extraChip = transportChip,
        )
        ScreenColumn {
            if (state.wallet.nativePending) {
                NoticeBand(
                    "WALLET ENGINE PENDING — libshadowcore_wallet.so is not in this build. Everything " +
                        "below is the SIM adapter: no keys, no funds, no node traffic.",
                    tone = ChipTone.Amber,
                )
            }
            when {
                state.wallet.phase == WalletPhase.OPENING -> OpeningCard()
                state.wallet.phase == WalletPhase.READY -> {
                    BalanceHero(state)
                    ActionRow(
                        onReceive = viewModel::openReceive,
                        onSend = { viewModel.openSend() },
                        onScan = viewModel::openScan,
                    )
                    SubaddressBar(
                        state = state,
                        onOpen = viewModel::openReceive,
                        onCopy = { copyToClipboard(context, "Address", state.primaryAddress, viewModel) },
                        onNew = viewModel::openReceive,
                    )
                    ActivityCard(
                        state = state,
                        onAll = viewModel::openActivity,
                    )
                    LinksCard(state, viewModel)
                    FooterNote(state)
                }
                else -> {
                    if (state.wallet.error != null) {
                        NoticeBand(state.wallet.error ?: "", tone = ChipTone.Danger)
                    }
                    Onboarding(
                        onCreate = viewModel::openCreate,
                        onRestore = viewModel::openRestore,
                        backendNote = if (state.wallet.nativePending) {
                            "SIMULATED WALLET — the native engine .so files are not in this APK."
                        } else {
                            "NATIVE ENGINE \u00B7 libshadowcore_wallet.so + libmonero_wallet2_api_c.so"
                        },
                    )
                }
            }
        }
    }

    if (state.receiveOpen) ReceiveSheet(state, viewModel, context)
    if (state.sendOpen) SendSheet(state, viewModel, context)
    if (state.createOpen) CreateSheet(state, viewModel)
    if (state.restoreOpen) RestoreSheet(state, viewModel)
    if (state.activityOpen) ActivitySheet(state, viewModel)
    if (state.scanOpen) ScanSheet(state, viewModel, context)
    state.toast?.let { ToastLine(it, viewModel::dismissToast) }
}

// ---------------------------------------------------------------- hero

@Composable
private fun BalanceHero(state: WalletUiState) {
    val snapshot = state.wallet.snapshot
    Box(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(216.dp)) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Orange.copy(alpha = 0.22f), Orange.copy(alpha = 0.06f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.40f),
                    radius = size.width * 0.66f,
                ),
            )
        }
        Column(
            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "TOTAL BALANCE",
                style = ScType.label(10f, LabelHi).copy(letterSpacing = 2.4.sp),
            )
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
                Text(
                    WalletFormat.balance(snapshot.balance),
                    style = ScType.mono(40f, Color.White, FontWeight.Normal).copy(letterSpacing = (-1.1).sp),
                )
                Text(
                    "XMR",
                    style = ScType.mono(14f, Color(0xFFA7B0C2), FontWeight.Medium),
                    modifier = Modifier.padding(start = 9.dp, bottom = 8.dp),
                )
            }
            Row(Modifier.padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    WalletFormat.usd(snapshot.balance, state.usdPerXmr) + " USD",
                    style = ScType.body(11.5f, Color(0xFF8A93A6)),
                )
                Text(" \u00B7 ", style = ScType.body(11.5f, Color(0xFF4E5769)))
                Text(
                    if (snapshot.unlocked < snapshot.balance) {
                        "Locked " + WalletFormat.amount(snapshot.balance - snapshot.unlocked)
                    } else {
                        "Unlocked"
                    },
                    style = ScType.body(11.5f, OrangeText),
                )
            }
            SyncProgress(snapshot, Modifier.fillMaxWidth().padding(horizontal = 26.dp).padding(top = 18.dp))
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (snapshot.daemonHeight > 0L) {
                        "Block ${WalletFormat.block(snapshot.height)} \u00B7 ${snapshot.percent}%"
                    } else {
                        "Waiting for ${state.settings.nodeHost.trim()}"
                    },
                    style = ScType.mono(10f, Color(0xFF6C7689), FontWeight.Medium),
                )
                if (state.priceStale) {
                    Text(
                        " \u00B7 STALE PRICE",
                        style = ScType.mono(8.4f, Color(0xFF6C7689), FontWeight.Medium),
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncProgress(snapshot: WalletEngine.Snapshot, modifier: Modifier = Modifier) {
    val fraction = if (snapshot.daemonHeight <= 0L) 0.02f else snapshot.progress.coerceAtLeast(0.02f)
    Canvas(modifier.height(12.dp)) {
        val y = size.height / 2f
        val stroke = 2.dp.toPx()
        drawLine(
            Color.White.copy(alpha = 0.07f),
            Offset(0f, y),
            Offset(size.width, y),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        val end = size.width * fraction
        drawLine(
            Brush.horizontalGradient(listOf(Orange, OrangeHi)),
            Offset(0f, y),
            Offset(end, y),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawCircle(Orange.copy(alpha = 0.30f), radius = 5.5.dp.toPx(), center = Offset(end, y))
        drawCircle(Color(0xFFFFC08A), radius = 2.2.dp.toPx(), center = Offset(end, y))
    }
}

// ---------------------------------------------------------------- actions

@Composable
private fun ActionRow(onReceive: () -> Unit, onSend: () -> Unit, onScan: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        PillButton("Receive", WalletGlyph.Receive, solid = true, Modifier.weight(1.15f), onReceive)
        PillButton("Send", WalletGlyph.Send, solid = false, Modifier.weight(1f), onSend)
        ScanButton(onScan)
    }
}

@Composable
private fun PillButton(
    label: String,
    glyph: WalletGlyph,
    solid: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(23.dp)
    val background = if (solid) {
        Brush.verticalGradient(listOf(Color(0xFFFF7A1A), Color(0xFFF25C00)))
    } else {
        Brush.verticalGradient(listOf(Color(0xFF141925), Color(0xFF0E121B)))
    }
    Row(
        modifier
            .height(46.dp)
            .clip(shape)
            .background(background)
            .border(1.dp, if (solid) Orange.copy(alpha = 0.7f) else GlassEdge, shape)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WalletGlyphIcon(
            glyph,
            if (solid) Color(0xFF180A00) else TextPrimary,
            size = 16.dp,
        )
        Text(
            label,
            style = TextStyleWallet.button(if (solid) Color(0xFF180A00) else TextPrimary),
            modifier = Modifier.padding(start = 7.dp),
        )
    }
}

@Composable
private fun ScanButton(onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .width(60.dp)
            .height(46.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF141925), Color(0xFF0E121B))))
            .border(1.dp, GlassEdge, shape)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        WalletGlyphIcon(WalletGlyph.Qr, TextSoft, size = 14.dp)
        Text(
            "QR SCAN",
            style = ScType.tiny(6.8f, Color(0xFF8A93A6)),
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

private object TextStyleWallet {
    fun button(color: Color) = androidx.compose.ui.text.TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.5.sp,
        letterSpacing = 0.1.sp,
        color = color,
    )
}

// ---------------------------------------------------------------- subaddress

@Composable
private fun SubaddressBar(
    state: WalletUiState,
    onOpen: () -> Unit,
    onCopy: () -> Unit,
    onNew: () -> Unit,
) {
    val entry = state.wallet.meta?.subaddresses?.firstOrNull { it.index == state.selectedIndex }
        ?: state.wallet.meta?.subaddresses?.firstOrNull()
    val shape = RoundedCornerShape(23.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(shape)
            .background(Glass)
            .border(1.dp, PanelEdge, shape)
            .clickable(onClick = onOpen)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .border(1.6.dp, Orange, CircleShape),
        )
        Text(
            "${entry?.label ?: "Primary"} #${state.selectedIndex}",
            style = ScType.body(11.5f, TextPrimary),
            modifier = Modifier.padding(start = 9.dp),
            maxLines = 1,
        )
        Text(" \u00B7 ", style = ScType.body(11.5f, Color(0xFF4E5769)))
        Text(
            WalletFormat.shortAddress(state.primaryAddress),
            style = ScType.mono(11f, Color(0xFFB7C0D0), FontWeight.Medium),
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        GlyphTap(WalletGlyph.Copy, onCopy)
        Box(Modifier.width(1.dp).height(18.dp).background(PanelEdge))
        Row(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onNew)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WalletGlyphIcon(WalletGlyph.Plus, OrangeText, size = 12.dp)
            Text(
                "New",
                style = ScType.tiny(8.4f, OrangeText),
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

@Composable
private fun GlyphTap(glyph: WalletGlyph, onClick: () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        WalletGlyphIcon(glyph, Color(0xFF98A2B6), size = 16.dp)
    }
}

// ---------------------------------------------------------------- activity

@Composable
private fun ActivityCard(state: WalletUiState, onAll: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Panel)
            .border(1.dp, PanelEdge, shape)
            .padding(top = 12.dp, bottom = 6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "Activity",
                style = androidx.compose.ui.text.TextStyle(
                    fontFamily = Inter,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = Color(0xFFF1F4FA),
                ),
            )
            WalletGlyphIcon(WalletGlyph.Filter, Color(0xFF66708A), size = 16.dp)
        }
        val rows = state.wallet.journal.take(4)
        if (rows.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 14.dp, bottom = 12.dp)) {
                Text(
                    "No payments from this device yet.",
                    style = ScType.body(10.4f, Color(0xFF9AA4B6)),
                )
                Text(
                    "Incoming transfers are shielded and are not exported by this engine build.",
                    style = ScType.body(9.2f, Color(0xFF5F6878)),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        } else {
            rows.forEachIndexed { index, record ->
                if (index > 0) {
                    Divider(Modifier.padding(horizontal = 14.dp), color = Color(0xFF1A2130))
                }
                ActivityRow(record, state)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF1A2130)))
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onAll)
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("View all activity", style = ScType.body(10.4f, OrangeText))
            Text("  \u203A", style = ScType.body(11f, OrangeText))
        }
    }
}

@Composable
private fun ActivityRow(record: TxRecord, state: WalletUiState) {
    val sent = record.direction == TxDirection.SENT
    val tint = if (sent) OrangeHi else GreenSoft
    val amount = WalletFormat.signed(record) + " XMR"
    Row(
        Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.13f))
                .border(1.dp, tint.copy(alpha = 0.22f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            WalletGlyphIcon(if (sent) WalletGlyph.Send else WalletGlyph.Receive, tint, size = 15.dp)
        }
        Column(Modifier.weight(1f).padding(start = 11.dp)) {
            Text(
                when {
                    record.unconfirmed -> "Not confirmed"
                    sent -> "Sent"
                    else -> "Received"
                },
                style = ScType.body(11.5f, Color(0xFFE8ECF4)),
            )
            Text(
                (if (sent) "To " else "From ") + WalletFormat.shortAddress(record.counterparty),
                style = ScType.body(9.4f, Color(0xFF6C7689)),
                modifier = Modifier.padding(top = 2.dp),
                maxLines = 1,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                amount,
                style = ScType.mono(11.5f, if (sent) OrangeText else GreenText, FontWeight.Medium),
            )
            Text(
                WalletFormat.usdSigned(record, state.usdPerXmr),
                style = ScType.mono(9f, Color(0xFF6C7689), FontWeight.Normal),
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Text(
            WalletFormat.age(record.createdAtEpochMs),
            style = ScType.body(9f, Color(0xFF6C7689)),
            modifier = Modifier.padding(start = 10.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun LinksCard(state: WalletUiState, viewModel: WalletViewModel) {
    val settings = state.settings
    val endpoint = com.corejbh.shadowcore.wallet.WalletLinks.walletEndpoint(settings)
    var editing by remember { mutableStateOf(!endpoint.followed) }
    var host by remember(settings.walletNodeHost) { mutableStateOf(settings.walletNodeHost) }
    var port by remember(settings.walletNodePort) { mutableStateOf(settings.walletNodePort.toString()) }
    var tls by remember(settings.walletNodeTls) { mutableStateOf(settings.walletNodeTls) }
    var tor by remember(settings.walletNodeTransport) {
        mutableStateOf(settings.walletNodeTransport == TransportKind.TOR)
    }
    var rpcUser by remember(settings.walletNodeRpcUser) { mutableStateOf(settings.walletNodeRpcUser) }
    var rpcPassword by remember { mutableStateOf("") }
    var trusted by remember(settings.walletNodeTrusted) { mutableStateOf(settings.walletNodeTrusted) }
    val primary = state.wallet.addresses[0] ?: state.wallet.meta?.address

    ScCard(padding = 12.dp) {
        SectionHeader("LINKS") {
            Chip(
                if (endpoint.followed) "NODE TAB" else "WALLET NODE",
                tone = if (endpoint.followed) ChipTone.Dim else ChipTone.Orange,
                height = 18.dp,
                fontSize = 6.8f,
            )
        }
        Row(
            Modifier.fillMaxWidth().height(30.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LabelText("MINING PAYOUT", size = 8.8f)
                Chip(
                    if (settings.poolWalletAuto) "WALLET" else "MANUAL",
                    tone = if (settings.poolWalletAuto) ChipTone.Orange else ChipTone.Dim,
                    height = 16.dp,
                    fontSize = 6.4f,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            if (!settings.poolWalletAuto) {
                Chip(
                    "USE THIS WALLET",
                    tone = ChipTone.Orange,
                    height = 18.dp,
                    fontSize = 6.4f,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                        .clickable { viewModel.useThisWalletForMining() },
                )
            }
        }
        Text(
            if (settings.poolWalletAuto) {
                if (primary.isNullOrBlank()) "Waiting for the wallet address" else WalletFormat.shortAddress(primary)
            } else {
                "Manual: " + WalletFormat.shortAddress(settings.walletAddress)
            },
            style = ScType.mono(9.4f, Color(0xFF8A93A6), FontWeight.Normal),
        )
        Divider(Modifier.padding(vertical = 9.dp))
        Row(
            Modifier.fillMaxWidth().height(28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LabelText("SYNC NODE", size = 8.8f)
                Chip(
                    if (endpoint.followed) "FOLLOW NODE" else "CUSTOM",
                    tone = if (endpoint.followed) ChipTone.Dim else ChipTone.Orange,
                    height = 16.dp,
                    fontSize = 6.4f,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!endpoint.followed) {
                    Chip(
                        "FOLLOW NODE",
                        tone = ChipTone.Dim,
                        height = 18.dp,
                        fontSize = 6.4f,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                            editing = false
                            viewModel.followNodeTab()
                        },
                    )
                }
                Chip(
                    if (editing) "CLOSE" else "EDIT",
                    tone = ChipTone.Dim,
                    height = 18.dp,
                    fontSize = 6.4f,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { editing = !editing },
                )
            }
        }
        Text(
            (if (endpoint.followed) "NODE tab \u00B7 " else "Wallet only \u00B7 ") + endpoint.label +
                (if (endpoint.transport == TransportKind.TOR) " \u00B7 TOR" else " \u00B7 DIRECT"),
            style = ScType.mono(9.4f, Color(0xFF8A93A6), FontWeight.Normal),
        )
        if (editing) {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ScTextField(
                    value = host,
                    onValueChange = { host = it },
                    placeholder = "wallet node host or .onion",
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        ScTextField(
                            value = port,
                            onValueChange = { port = it.filter { char -> char.isDigit() } },
                            placeholder = "18089",
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TinyText("TLS", color = Dim, size = 7.6f, modifier = Modifier.padding(end = 4.dp))
                        com.corejbh.shadowcore.ui.components.ScToggle(checked = tls, onCheckedChange = { tls = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TinyText("TOR", color = Dim, size = 7.6f, modifier = Modifier.padding(end = 4.dp))
                        com.corejbh.shadowcore.ui.components.ScToggle(checked = tor, onCheckedChange = { tor = it })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.weight(1f)) {
                        ScTextField(
                            value = rpcUser,
                            onValueChange = { rpcUser = it },
                            placeholder = "rpc user (optional)",
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        ScTextField(
                            value = rpcPassword,
                            onValueChange = { rpcPassword = it },
                            placeholder = "rpc password (unchanged)",
                            password = true,
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().height(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TinyText(
                        if (trusted) "TRUSTED NODE \u00B7 YOUR OWN" else "PUBLIC NODE \u00B7 UNTRUSTED",
                        color = if (trusted) GreenText else Dim,
                        size = 7.6f,
                    )
                    com.corejbh.shadowcore.ui.components.ScToggle(checked = trusted, onCheckedChange = { trusted = it })
                }
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    Chip(
                        "SAVE WALLET NODE",
                        tone = ChipTone.Orange,
                        height = 22.dp,
                        fontSize = 6.8f,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                            viewModel.setWalletNode(
                                host = host.trim(),
                                port = port.toIntOrNull() ?: 18089,
                                tls = tls,
                                tor = tor,
                                rpcUser = rpcUser.trim(),
                                // An untouched field keeps the stored password.
                                rpcPassword = rpcPassword.takeIf { it.isNotEmpty() },
                                trusted = trusted,
                            )
                            rpcPassword = ""
                            editing = false
                        },
                    )
                }
            }
        }
        com.corejbh.shadowcore.wallet.WalletLinks.endpointProblem(settings)?.let {
            TinyText(it.uppercase(), color = Danger, size = 7.6f, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun FooterNote(state: WalletUiState) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
        val endpoint = com.corejbh.shadowcore.wallet.WalletLinks.walletEndpoint(state.settings)
        val tor = endpoint.transport == TransportKind.TOR
        TinyText(
            "NODE ${endpoint.label} \u00B7 " +
                (if (tor) "SOCKS5 ${state.settings.torHost}:${state.settings.torPort}" else "DIRECT") +
                (if (!endpoint.followed) " \u00B7 WALLET-ONLY" else ""),
            color = Color(0xFF5F6878),
            size = 8f,
        )
        TinyText(
            "Sends made here are kept on this device only. Incoming transfers are shielded and " +
                "are not exported by this engine build.",
            color = Color(0xFF5F6878),
            size = 8f,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

// ---------------------------------------------------------------- onboarding

@Composable
private fun Onboarding(onCreate: () -> Unit, onRestore: () -> Unit, backendNote: String) {
    ScCard(hero = true, padding = 14.dp) {
        LabelText("NO WALLET YET", color = LabelHi)
        Text(
            "A wallet is 25 words and a password. This device signs payments locally; the keys never " +
                "leave the phone and the file is encrypted with the password you choose.",
            style = ScType.body(10.6f, Color(0xFFB7C0D0)),
            modifier = Modifier.padding(top = 8.dp),
        )
        TinyText(backendNote, color = Color(0xFF5F6878), size = 8f, modifier = Modifier.padding(top = 8.dp))
        OutlineAction("CREATE NEW WALLET", WalletGlyph.Plus, primary = true, Modifier.padding(top = 12.dp), onCreate)
        OutlineAction("RESTORE 25-WORD SEED", WalletGlyph.Receive, primary = false, Modifier.padding(top = 8.dp), onRestore)
    }
    ScCard(padding = 12.dp) {
        LabelText("HOW IT WORKS")
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Bullet("CREATE", "The engine draws a 25-word seed. Write it down and prove three words before the wallet opens.")
            Bullet("RESTORE", "Paste the seed, choose the month the wallet was created, and the scan starts a day early.")
            Bullet("RECEIVE", "Each subaddress is its own label; the primary address is subaddress #0.")
            Bullet("SEND", "The fee is quoted from a throw-away transaction, then the same transaction is committed after you approve it.")
        }
    }
    NoticeBand(
        "The wallet password is stored in the Keystore-backed vault, so the tab opens without a prompt. " +
            "The seed is never stored and is only readable while a backup sheet is open.",
        tone = ChipTone.Blue,
    )
}

@Composable
private fun OpeningCard() {
    ScCard(padding = 14.dp) {
        LabelText("OPENING WALLET", color = LabelHi)
        Text(
            "Reading the encrypted wallet file and starting the refresh.",
            style = ScType.body(10.4f, Color(0xFF9AA4B6)),
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun Bullet(title: String, body: String) {
    Row(Modifier.fillMaxWidth()) {
        Box(
            Modifier.padding(top = 4.dp).size(5.dp).clip(CircleShape).background(Orange.copy(alpha = 0.8f)),
        )
        Column(Modifier.padding(start = 7.dp)) {
            Text(title, style = ScType.tiny(8.4f, Color(0xFFB7C0D0)))
            Text(body, style = ScType.body(9.6f, Color(0xFF7C8598)))
        }
    }
}

@Composable
fun OutlineAction(
    label: String,
    glyph: WalletGlyph,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(shape)
            .background(if (primary) Orange.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.02f))
            .border(1.dp, if (primary) Orange.copy(alpha = 0.55f) else Line, shape)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WalletGlyphIcon(glyph, if (primary) OrangeText else TextSoft, size = 14.dp)
        Text(
            label,
            style = androidx.compose.ui.text.TextStyle(
                fontFamily = Inter,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 1.4.sp,
                color = if (primary) OrangeText else TextSoft,
            ),
            modifier = Modifier.padding(start = 7.dp),
        )
    }
}

// ---------------------------------------------------------------- shared helpers

@Composable
private fun ToastLine(text: String, onDone: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF141A26))
                .border(1.dp, PanelEdge, RoundedCornerShape(10.dp))
                .clickable(onClick = onDone)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(GreenSoft))
            Text(
                text,
                style = ScType.tiny(8.2f, Color(0xFFB7C0D0)),
                modifier = Modifier.padding(start = 6.dp),
                textAlign = TextAlign.Center,
            )
        }
    }
}

internal fun copyToClipboard(context: Context, label: String, value: String, viewModel: WalletViewModel) {
    if (value.isBlank()) return
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    manager.setPrimaryClip(ClipData.newPlainText("ShadowCore $label", value))
    viewModel.noteCopied(label.uppercase())
}

@Composable
internal fun WalletSectionLabel(text: String) {
    Text(text, style = ScType.label(9.6f, LabelHi).copy(letterSpacing = 1.8.sp))
}
