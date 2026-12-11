package com.corejbh.shadowcore.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.corejbh.shadowcore.security.PoolCertificate
import com.corejbh.shadowcore.ui.components.Chip
import com.corejbh.shadowcore.ui.components.ChipTone
import com.corejbh.shadowcore.ui.components.Divider
import com.corejbh.shadowcore.ui.components.LabelText
import com.corejbh.shadowcore.ui.components.MonoText
import com.corejbh.shadowcore.ui.components.ScTextField
import com.corejbh.shadowcore.ui.components.SettingRow
import com.corejbh.shadowcore.ui.components.TinyText
import com.corejbh.shadowcore.ui.mine.PoolPinState
import com.corejbh.shadowcore.ui.theme.Amber
import com.corejbh.shadowcore.ui.theme.Blue
import com.corejbh.shadowcore.ui.theme.Danger
import com.corejbh.shadowcore.ui.theme.Dim
import com.corejbh.shadowcore.ui.theme.GreenText
import com.corejbh.shadowcore.ui.theme.Line
import com.corejbh.shadowcore.ui.theme.Orange
import com.corejbh.shadowcore.ui.theme.OrangeText
import com.corejbh.shadowcore.ui.theme.ScType
import com.corejbh.shadowcore.ui.theme.TextSoft
import com.corejbh.shadowcore.ui.wallet.PanelEdge

/**
 * The POOL card's certificate block: the badge, the two ways to set a pin
 * (fetch it from the pool, or type the 64 hex digest), and the clear action.
 *
 * It sits between POOL TLS and ALLOW INSECURE STRATUM on purpose: the switch
 * above it decides whether a pin is possible at all, and the switch below it
 * only ever applies to plaintext stratum.
 */
@Composable
fun PoolCertPinBlock(state: SettingsUiState, viewModel: SettingsViewModel) {
    val settings = state.settings
    val pinState = state.poolPinState
    var manual by remember(settings.poolHost) { mutableStateOf("") }

    SettingRow(
        "POOL CERT PIN",
        subtitle = "the engine compares the certificate's own SHA-256, never an SPKI pin",
    ) {
        Chip(pinState.badge, tone = pinState.tone, dot = true, height = 17.dp, fontSize = 6.4f)
    }
    if (state.poolPinStored) {
        TinyText(
            "pinned for ${settings.poolPinHost.ifBlank { "no host recorded" }}",
            color = if (pinState == PoolPinState.PinOtherHost) Amber else Dim,
            size = 7f,
            modifier = Modifier.padding(top = 1.dp),
        )
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Chip(
            "FETCH CERT",
            tone = ChipTone.Orange,
            height = 20.dp,
            fontSize = 6.8f,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { viewModel.openPoolCertificateFetch() },
        )
        if (state.poolPinStored) {
            Chip(
                "CLEAR PIN",
                tone = ChipTone.Dim,
                height = 20.dp,
                fontSize = 6.6f,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { viewModel.clearPoolPin() },
            )
        }
        Box(Modifier.weight(1f))
        if (!settings.poolTls) {
            TinyText("TLS is off \u00B7 a pin waits for it", color = Dim, size = 6.8f)
        }
    }
    ScTextField(manual, { manual = it }, "64 hex SHA-256\u2026", height = 30.dp)
    Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.End) {
        Chip(
            "SAVE PIN",
            tone = ChipTone.Dim,
            height = 20.dp,
            fontSize = 6.8f,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                viewModel.savePoolPin(manual, settings.poolHost)
                manual = ""
            },
        )
    }
    TinyText(
        "A TLS pool starts only with a pin captured for that host. ALLOW INSECURE STRATUM is for plaintext pools " +
            "and never turns a TLS pool into one, nor excuses a mismatched pin.",
        color = Dim,
        size = 7f,
        modifier = Modifier.padding(top = 5.dp),
    )
}

@Composable
fun FetchPoolCertificateDialog(state: SettingsUiState, viewModel: SettingsViewModel) {
    val fetch = state.certFetch
    if (!fetch.open) return
    val settings = state.settings
    var checked by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = viewModel::closePoolCertificateFetch,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF0B0E14))
                    .border(1.dp, PanelEdge, RoundedCornerShape(18.dp))
                    .padding(14.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LabelText("POOL CERTIFICATE", size = 9.4f, color = Color(0xFFEDEFF5))
                    Chip(
                        "CLOSE",
                        tone = ChipTone.Dim,
                        height = 18.dp,
                        fontSize = 6.4f,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { viewModel.closePoolCertificateFetch() },
                    )
                }
                MonoText(
                    "${settings.poolHost}:${settings.poolPort}",
                    size = 11f,
                    color = Color(0xFFE2E7F0),
                    modifier = Modifier.padding(top = 8.dp),
                )
                TinyText(
                    "One TLS handshake reads the certificate this endpoint presents. No login, wallet or worker is sent.",
                    color = Dim,
                    size = 7.4f,
                    modifier = Modifier.padding(top = 6.dp),
                )
                CheckRow(
                    "I checked the pool address before fetching.",
                    checked,
                    enabled = !fetch.loading,
                ) { checked = it }

                when {
                    fetch.loading -> TinyText(
                        "HANDSHAKE\u2026",
                        color = OrangeText,
                        size = 8f,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    fetch.error != null -> Text(
                        fetch.error,
                        style = ScType.tiny(7.6f, Danger),
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    fetch.certificate != null -> CertificateDigests(fetch.certificate)
                }

                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Chip(
                        "FETCH",
                        tone = ChipTone.Orange,
                        height = 22.dp,
                        fontSize = 7f,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = checked && !fetch.loading) { viewModel.fetchPoolCertificate() },
                    )
                    Box(Modifier.weight(1f))
                    val certificate = fetch.certificate
                    if (certificate != null) {
                        Chip(
                            "SAVE PIN",
                            tone = ChipTone.Green,
                            height = 22.dp,
                            fontSize = 7f,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(enabled = checked) {
                                    viewModel.savePoolPin(certificate.derSha256Hex, certificate.host)
                                },
                        )
                    }
                }
                if (!checked) {
                    TinyText(
                        "Tick the box to fetch: you are vouching for the address, not the certificate.",
                        color = Amber,
                        size = 6.8f,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CertificateDigests(certificate: PoolCertificate) {
    Divider(Modifier.padding(vertical = 8.dp))
    LabelText("DER SHA-256 \u00B7 ENGINE PIN", size = 7f, color = Color(0xFF69728A))
    MonoText(certificate.derSha256Hex, size = 9.2f, color = GreenText, maxLines = 2)
    LabelText(
        "SPKI SHA-256 \u00B7 NODE PIN",
        size = 7f,
        color = Color(0xFF69728A),
        modifier = Modifier.padding(top = 8.dp),
    )
    MonoText(certificate.spkiSha256Base64, size = 9.2f, color = Blue, maxLines = 2)
    TinyText("subject: ${certificate.subject}", color = Dim, size = 6.8f, modifier = Modifier.padding(top = 6.dp))
    TinyText("issuer: ${certificate.issuer}", color = Dim, size = 6.8f, modifier = Modifier.padding(top = 1.dp))
    TinyText("valid to ${certificate.notAfter}", color = Dim, size = 6.8f, modifier = Modifier.padding(top = 1.dp))
    TinyText(
        if (certificate.chainTrusted) {
            "chain: trusted by this device's trust store"
        } else {
            "chain: not publicly trusted (self-signed?) \u00B7 confirm the digest out of band"
        },
        color = if (certificate.chainTrusted) GreenText else Amber,
        size = 6.8f,
        modifier = Modifier.padding(top = 5.dp),
    )
}

@Composable
private fun CheckRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = enabled) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(14.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(if (checked) Orange.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.05f))
                .border(1.dp, if (checked) Orange else Line, RoundedCornerShape(3.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Text("\u2713", style = ScType.mono(9f, Color(0xFF120800), FontWeight.Bold))
            }
        }
        Text(
            label,
            style = ScType.body(8f, if (enabled) TextSoft else Dim),
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}
