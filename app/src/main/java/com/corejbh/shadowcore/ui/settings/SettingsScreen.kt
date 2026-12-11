package com.corejbh.shadowcore.ui.settings

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.corejbh.shadowcore.core.AppGraph
import com.corejbh.shadowcore.model.RandomXMode
import com.corejbh.shadowcore.model.TransportKind
import com.corejbh.shadowcore.ui.components.AppHeader
import com.corejbh.shadowcore.ui.components.Chip
import com.corejbh.shadowcore.ui.components.ChipTone
import com.corejbh.shadowcore.ui.components.Divider
import com.corejbh.shadowcore.ui.components.LabelText
import com.corejbh.shadowcore.ui.components.MonoText
import com.corejbh.shadowcore.ui.components.NoticeBand
import com.corejbh.shadowcore.ui.components.ScCard
import com.corejbh.shadowcore.ui.components.ScTextField
import com.corejbh.shadowcore.ui.components.ScToggle
import com.corejbh.shadowcore.ui.components.ScreenColumn
import com.corejbh.shadowcore.ui.components.SectionHeader
import com.corejbh.shadowcore.ui.components.Segment
import com.corejbh.shadowcore.ui.components.SettingRow
import com.corejbh.shadowcore.ui.components.Stepper
import com.corejbh.shadowcore.ui.components.TinyText
import com.corejbh.shadowcore.ui.theme.Dim
import com.corejbh.shadowcore.ui.theme.GreenText
import com.corejbh.shadowcore.ui.theme.Label
import com.corejbh.shadowcore.ui.theme.OrangeText
import com.corejbh.shadowcore.ui.theme.ScType
import com.corejbh.shadowcore.ui.theme.TextSoft
import java.util.Locale

@Composable
fun SettingsScreen(graph: AppGraph) {
    val viewModel: SettingsViewModel = viewModel(factory = graph.viewModelFactory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val settings = state.settings

    var nodeHost by remember(settings.nodeHost) { mutableStateOf(settings.nodeHost) }
    var nodePort by remember(settings.nodePort) { mutableStateOf(settings.nodePort.toString()) }
    var torPort by remember(settings.torPort) { mutableStateOf(settings.torPort.toString()) }
    var poolHost by remember(settings.poolHost) { mutableStateOf(settings.poolHost) }
    var poolPort by remember(settings.poolPort) { mutableStateOf(settings.poolPort.toString()) }
    var worker by remember(settings.workerId) { mutableStateOf(settings.workerId) }
    var wallet by remember(settings.walletAddress) { mutableStateOf(settings.walletAddress) }
    var password by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }

    Column(Modifier.fillMaxWidth()) {
        AppHeader(chipText = "NO TELEMETRY", chipTone = ChipTone.Green, action = null)
        ScreenColumn {
            state.notice?.let { NoticeBand(it, onDismiss = viewModel::clearNotice) }

            ScCard(padding = 10.dp) {
                SectionHeader("NODE") {
                    Chip(
                        if (settings.nodeTls) "TLS" else "HTTP",
                        tone = if (settings.nodeTls) ChipTone.Green else ChipTone.Amber,
                        height = 17.dp,
                        fontSize = 7f,
                    )
                }
                ScTextField(nodeHost, { nodeHost = it }, "node host", keyboardType = KeyboardType.Uri)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        ScTextField(nodePort, { nodePort = it }, "18089", keyboardType = KeyboardType.Number)
                    }
                    Chip(
                        "SET",
                        tone = ChipTone.Orange,
                        height = 22.dp,
                        fontSize = 7.2f,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                            viewModel.setNode(nodeHost.trim(), nodePort.toIntOrNull() ?: 18089)
                            viewModel.setTorProxy(settings.torHost, torPort.toIntOrNull() ?: 9050)
                        },
                    )
                }
                SettingRow("NODE TLS", subtitle = "http is refused for anything but loopback and .onion") {
                    ScToggle(checked = settings.nodeTls, onCheckedChange = viewModel::setNodeTls)
                }
                TinyText(
                    "LAN nodes use TLS on 18089: Android's cleartext policy cannot be opened for a private range.",
                    color = Dim,
                    size = 7.2f,
                    modifier = Modifier.padding(top = 5.dp),
                )
                Divider(Modifier.padding(vertical = 8.dp))
                SettingRow("TRANSPORT", subtitle = "Orbot SOCKS5 for node and price reads; mining traffic is direct") {
                    Segment(
                        options = listOf("Direct", "Tor"),
                        selected = if (settings.transport == TransportKind.TOR) "Tor" else "Direct",
                        onSelect = { choice ->
                            viewModel.setTransport(if (choice == "Tor") TransportKind.TOR else TransportKind.DIRECT)
                        },
                    )
                }
                SettingRow("TOR PROXY", subtitle = "${settings.torHost}:${settings.torPort}") {
                    Box(Modifier.height(30.dp)) {
                        ScTextField(torPort, { torPort = it }, "9050", keyboardType = KeyboardType.Number)
                    }
                }
                SettingRow("TLS CERT PIN", subtitle = if (state.pinStored) "pin stored in the vault" else "no pin in the vault") {
                    ScToggle(checked = settings.pinEnabled, onCheckedChange = viewModel::setNodePinEnabled)
                }
                ScTextField(pin, { pin = it }, "sha256 SPKI pin\u2026", height = 30.dp)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                    Chip(
                        "SAVE PIN",
                        tone = ChipTone.Dim,
                        height = 20.dp,
                        fontSize = 6.8f,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                            viewModel.saveNodePin(pin)
                            pin = ""
                        },
                    )
                }
            }

            ScCard(padding = 10.dp) {
                SectionHeader("POOL") {
                    Chip(
                        if (settings.poolTls) "STRATUM + TLS" else "NO TLS",
                        tone = if (settings.poolTls) ChipTone.Green else ChipTone.Amber,
                        height = 17.dp,
                        fontSize = 7f,
                    )
                }
                ScTextField(poolHost, { poolHost = it }, "pool host")
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        ScTextField(poolPort, { poolPort = it }, "3333", keyboardType = KeyboardType.Number)
                    }
                    Chip(
                        "SET",
                        tone = ChipTone.Orange,
                        height = 22.dp,
                        fontSize = 7.2f,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                            viewModel.setPool(poolHost.trim(), poolPort.toIntOrNull() ?: 3333, settings.poolTls)
                        },
                    )
                }
                SettingRow("POOL TLS", subtitle = "stratum+ssl; plaintext is refused unless allowed") {
                    ScToggle(checked = settings.poolTls, onCheckedChange = { viewModel.setPool(poolHost.trim(), poolPort.toIntOrNull() ?: 3333, it) })
                }
                PoolCertPinBlock(state, viewModel)
                SettingRow("ALLOW INSECURE STRATUM", subtitle = "plaintext stratum has no certificate to pin") {
                    ScToggle(checked = settings.allowInsecureStratum, onCheckedChange = viewModel::setAllowInsecureStratum)
                }
                Divider(Modifier.padding(vertical = 8.dp))
                SettingRow("WORKER ID", subtitle = if (state.workerIdSet) "stored in the vault" else "rig id sent to the pool") {
                    TinyText(if (state.workerIdSet) "VAULT" else "PLAIN", color = if (state.workerIdSet) GreenText else Dim)
                }
                ScTextField(worker, { worker = it }, "shadowcore", height = 30.dp)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                    Chip(
                        "SAVE WORKER",
                        tone = ChipTone.Dim,
                        height = 20.dp,
                        fontSize = 6.8f,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { viewModel.saveWorkerId(worker.trim()) },
                    )
                }
                Divider(Modifier.padding(vertical = 8.dp))
                SettingRow("POOL PASSWORD", subtitle = if (state.poolPasswordSet) "stored in the Keystore vault" else "not set \u00B7 pools accept x") {
                    TinyText(if (state.poolPasswordSet) "SET" else "EMPTY", color = if (state.poolPasswordSet) GreenText else Dim)
                }
                ScTextField(password, { password = it }, "pool password", password = true, height = 30.dp)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                    Chip(
                        "SAVE PASSWORD",
                        tone = ChipTone.Dim,
                        height = 20.dp,
                        fontSize = 6.8f,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                            viewModel.savePoolPassword(password)
                            password = ""
                        },
                    )
                }
                Divider(Modifier.padding(vertical = 8.dp))
                SettingRow("POOL PAYOUT WALLET", subtitle = "the WALLET tab fills this in AUTO") {
                    Chip(
                        state.payoutMode,
                        tone = if (state.settings.poolWalletAuto) ChipTone.Orange else ChipTone.Dim,
                        height = 18.dp,
                        fontSize = 6.6f,
                    )
                    if (!state.settings.poolWalletAuto) {
                        Chip(
                            "USE WALLET ADDRESS",
                            tone = ChipTone.Orange,
                            height = 18.dp,
                            fontSize = 6.4f,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { viewModel.useWalletAddress() },
                        )
                    }
                }
                if (state.settings.poolWalletAuto) {
                    MonoText(
                        com.corejbh.shadowcore.wallet.WalletFormat.shortAddress(state.payoutWallet)
                            .takeIf { state.payoutWallet.isNotBlank() } ?: "OPEN THE WALLET TAB",
                        size = 10f,
                        color = if (state.payoutWallet.isNotBlank()) TextSoft else Dim,
                    )
                } else {
                    ScTextField(wallet, { wallet = it }, "4\u2026 or 8\u2026", height = 30.dp)
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                        Chip(
                            "SAVE ADDRESS",
                            tone = ChipTone.Dim,
                            height = 20.dp,
                            fontSize = 6.8f,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { viewModel.setWalletAddress(wallet.trim()) },
                        )
                    }
                }
            }

            ScCard(padding = 10.dp) {
                SectionHeader("MINING")
                SettingRow("THREADS", subtitle = "max ${state.cores} on this device") {
                    Stepper(settings.threads, state.cores, viewModel::setThreads)
                }
                SettingRow("RANDOMX MODE", subtitle = if (settings.mode == RandomXMode.FAST) "2 GB dataset" else "256 MB dataset") {
                    Segment(
                        options = listOf("Light", "Fast"),
                        selected = if (settings.mode == RandomXMode.FAST) "Fast" else "Light",
                        onSelect = { viewModel.setMode(if (it == "Fast") RandomXMode.FAST else RandomXMode.LIGHT) },
                    )
                }
                SettingRow("HUGE PAGES", subtitle = "faster when the kernel allows it") {
                    ScToggle(checked = settings.hugePages, onCheckedChange = viewModel::setHugePages)
                }
            }

            ScCard(padding = 10.dp) {
                SectionHeader("POWER")
                SettingRow("STOP BELOW 20%", subtitle = "battery floor while unplugged") {
                    ScToggle(checked = settings.stopBelow20, onCheckedChange = viewModel::setStopBelow20)
                }
                SettingRow("CHARGING ONLY", subtitle = "the default posture") {
                    ScToggle(checked = settings.chargingOnly, onCheckedChange = viewModel::setChargingOnly)
                }
                TinyText(
                    "Thermal: 40 \u00B0C raises the THROTTLED badge and 43 \u00B0C pauses the session. A paused session never resumes by itself. The v2 engine has no runtime thread control, so a thread change applies on the next start.",
                    color = Dim,
                    size = 7.2f,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            ScCard(padding = 10.dp) {
                SectionHeader("PRIVACY")
                SettingRow("MARKET PRICE", subtitle = "CoinGecko XMR/USD, once a minute") {
                    ScToggle(checked = settings.priceEnabled, onCheckedChange = viewModel::setPriceEnabled)
                }
                SettingRow("PUBLIC API FALLBACK", subtitle = "warned in PULSE when it is used") {
                    ScToggle(checked = settings.allowPublicFallback, onCheckedChange = viewModel::setAllowPublicFallback)
                }
                TinyText(
                    "No analytics, no crash reporting, no account. Logs stay in a 5,000-line memory buffer until you export them.",
                    color = Dim,
                    size = 7.2f,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            ScCard(padding = 10.dp) {
                SectionHeader("DIAGNOSTICS") {
                    Chip(
                        "EXPORT",
                        tone = ChipTone.Dim,
                        height = 17.dp,
                        fontSize = 6.8f,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "ShadowCore log")
                                putExtra(Intent.EXTRA_TEXT, viewModel.exportLog().ifBlank { "no log lines" })
                            }
                            context.startActivity(Intent.createChooser(intent, "Export log"))
                        },
                    )
                }
                TinyText(
                    "ENGINE ${if (state.engineAvailable) "NATIVE (libxmrig)" else "SIMULATED ADAPTER"} \u00B7 ABI ${state.abi}",
                    color = if (state.engineAvailable) GreenText else OrangeText,
                    size = 7.4f,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (state.logs.isEmpty()) {
                        TinyText("No entries yet.", color = Dim)
                    } else {
                        state.logs.takeLast(6).forEach { line ->
                            Text(
                                line,
                                style = ScType.mono(7.4f, Color(0xFF9AA4B6), FontWeight.Normal),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            ScCard(padding = 10.dp) {
                SectionHeader("ABOUT")
                SettingRow("VERSION", subtitle = "arm64-v8a \u00B7 API 28+") {
                    MonoText("${state.versionName} (${state.commit})", size = 9.4f, color = TextSoft)
                }
                SettingRow("ENGINE ABI") {
                    MonoText("sc-${state.abi}", size = 9.4f, color = TextSoft)
                }
                SettingRow("LICENSE") {
                    MonoText("GPL-3.0", size = 9.4f, color = TextSoft)
                }
                TinyText(
                    "ShadowCore is a Monero workbench, not a wallet. Mining on a phone earns a fraction of a cent per day; it is built for learning and for contributing a few hashes.",
                    color = Dim,
                    size = 7.4f,
                    modifier = Modifier.padding(top = 7.dp),
                )
                TinyText("No telemetry. Settings and secrets stay on this device.", color = Dim, size = 7.4f, modifier = Modifier.padding(top = 4.dp))
            }

            Box(Modifier.height(6.dp))
            LabelText("BUILT FOR MONERO \u00B7 0.6000 XMR TAIL EMISSION", color = Color(0xFF3F4655), size = 6.8f)
        }
    }

    FetchPoolCertificateDialog(state, viewModel)
}
