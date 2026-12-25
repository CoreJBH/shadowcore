package com.corejbh.shadowcore.ui.wallet

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.corejbh.shadowcore.ui.components.Chip
import com.corejbh.shadowcore.ui.components.ChipTone
import com.corejbh.shadowcore.ui.components.Divider
import com.corejbh.shadowcore.ui.components.KeyValueRow
import com.corejbh.shadowcore.ui.components.NoticeBand
import com.corejbh.shadowcore.ui.components.ScTextField
import com.corejbh.shadowcore.ui.components.Segment
import com.corejbh.shadowcore.ui.components.TinyText
import com.corejbh.shadowcore.ui.components.WalletGlyph
import com.corejbh.shadowcore.ui.components.WalletGlyphIcon
import com.corejbh.shadowcore.ui.theme.Danger
import com.corejbh.shadowcore.ui.theme.Dim
import com.corejbh.shadowcore.ui.theme.GreenSoft
import com.corejbh.shadowcore.ui.theme.GreenText
import com.corejbh.shadowcore.ui.theme.Inter
import com.corejbh.shadowcore.ui.theme.Line
import com.corejbh.shadowcore.ui.theme.Muted
import com.corejbh.shadowcore.ui.theme.Orange
import com.corejbh.shadowcore.ui.theme.OrangeHi
import com.corejbh.shadowcore.ui.theme.OrangeText
import com.corejbh.shadowcore.ui.theme.ScType
import com.corejbh.shadowcore.ui.theme.TextPrimary
import com.corejbh.shadowcore.ui.theme.TextSoft
import com.corejbh.shadowcore.wallet.RestorePlan
import com.corejbh.shadowcore.wallet.SeedPhrase
import com.corejbh.shadowcore.wallet.TxDirection
import com.corejbh.shadowcore.wallet.WalletEngine
import com.corejbh.shadowcore.wallet.WalletFormat
import com.corejbh.shadowcore.wallet.XmrAmount

// ---------------------------------------------------------------- scaffold

/**
 * The window is not capturable while this composable is on screen.
 *
 * The seed sheet puts the spend key of a mainnet wallet on the display. Without
 * FLAG_SECURE that frame is available to every screenshot surface — a screen
 * recorder, a casting session, an accessibility overlay — and Android keeps the
 * last frame as the recents thumbnail, so leaving the app with the sheet open
 * would leave the words in a file. The flag is added while the sheet is
 * composed and removed when it goes away, so the rest of the app stays
 * screenshot-able (a QR code the user wants to share still works).
 */
@Composable
private fun ScreenshotGuard() {
    val view = LocalView.current
    DisposableEffect(view) {
        // A Compose Dialog owns a window of its own, so the flag goes on that
        // window when there is one, and on the activity window otherwise.
        val dialogWindow = (view.parent as? DialogWindowProvider)?.window
        val window = dialogWindow ?: view.context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

@Composable
internal fun WalletDialog(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 42.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 680.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF141926), Color(0xFF0B0E14))))
                    .border(1.dp, PanelEdge, RoundedCornerShape(22.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        title,
                        style = ScType.label(10f, Color(0xFFEDEFF5)).copy(letterSpacing = 1.9.sp),
                    )
                    Box(
                        Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        WalletGlyphIcon(WalletGlyph.Close, Color(0xFF8A93A6), size = 14.dp)
                    }
                }
                Column(Modifier.fillMaxWidth().padding(top = 12.dp), content = content)
            }
        }
    }
}

@Composable
private fun SheetNote(text: String) {
    Text(
        text,
        style = ScType.body(9.2f, Color(0xFF6C7689)),
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun PrimaryAction(
    label: String,
    glyph: WalletGlyph,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(13.dp)
    Row(
        modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(shape)
            .background(
                if (enabled) Brush.verticalGradient(listOf(OrangeHi, Color(0xFFF25C00)))
                else Brush.verticalGradient(listOf(Color(0xFF222835), Color(0xFF1A1F2A))),
            )
            .border(1.dp, if (enabled) Orange.copy(alpha = 0.5f) else Line, shape)
            .clickable(enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WalletGlyphIcon(glyph, if (enabled) Color(0xFF180A00) else Dim, size = 14.dp)
        Text(
            label,
            style = androidx.compose.ui.text.TextStyle(
                fontFamily = Inter,
                fontWeight = FontWeight.Bold,
                fontSize = 10.4.sp,
                letterSpacing = 1.4.sp,
                color = if (enabled) Color(0xFF180A00) else Dim,
            ),
            modifier = Modifier.padding(start = 7.dp),
        )
    }
}

@Composable
private fun GhostAction(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.02f))
            .border(1.dp, Line, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = androidx.compose.ui.text.TextStyle(
                fontFamily = Inter,
                fontWeight = FontWeight.Bold,
                fontSize = 9.6.sp,
                letterSpacing = 1.2.sp,
                color = TextSoft,
            ),
        )
    }
}

@Composable
private fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = ScType.tiny(8f, Color(0xFF69728A)),
        modifier = modifier.padding(bottom = 5.dp, top = 10.dp),
    )
}

// ---------------------------------------------------------------- receive

@Composable
internal fun ReceiveSheet(state: WalletUiState, viewModel: WalletViewModel, context: Context) {
    val address = state.primaryAddress
    WalletDialog("RECEIVE", viewModel::closeReceive) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            QrImage(address, size = 184.dp)
        }
        Text(
            address.ifBlank { "\u2014" },
            style = ScType.mono(10f, TextSoft, FontWeight.Normal),
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        )
        Spacer(Modifier.height(10.dp))
        PrimaryAction("COPY ADDRESS", WalletGlyph.Copy) {
            copyToClipboard(context, "Address", address, viewModel)
        }
        SheetNote(
            "The QR carries the bare address: it is drawn on this device and the address never " +
                "leaves it until someone scans your screen.",
        )

        Divider(Modifier.padding(vertical = 12.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WalletSectionLabel("SUBADDRESSES")
            Chip("${state.wallet.meta?.subaddresses?.size ?: 0}", tone = ChipTone.Dim, height = 18.dp, fontSize = 7.4f)
        }
        Column(Modifier.padding(top = 4.dp)) {
            state.wallet.meta?.subaddresses?.sortedBy { it.index }?.forEach { entry ->
                val selected = entry.index == state.selectedIndex
                val entryAddress = state.wallet.addresses[entry.index].orEmpty()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) Orange.copy(alpha = 0.08f) else Color.Transparent)
                        .clickable { viewModel.selectSubaddress(entry.index) }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (selected) Orange else Color(0xFF39414F)),
                    )
                    Text(
                        "${entry.label} #${entry.index}",
                        style = ScType.body(10.2f, if (selected) TextPrimary else Color(0xFFB7C0D0)),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        WalletFormat.shortAddress(entryAddress),
                        style = ScType.mono(9.6f, Color(0xFF7C8598), FontWeight.Normal),
                    )
                    if (entryAddress.isNotBlank()) {
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { copyToClipboard(context, "Subaddress", entryAddress, viewModel) },
                            contentAlignment = Alignment.Center,
                        ) {
                            WalletGlyphIcon(WalletGlyph.Copy, Color(0xFF8A93A6), size = 12.dp)
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                ScTextField(
                    value = state.newLabel,
                    onValueChange = viewModel::setNewLabel,
                    placeholder = "new subaddress label",
                    mono = false,
                    height = 34.dp,
                )
            }
            Chip(
                "+ SUBADDR",
                tone = ChipTone.Orange,
                height = 26.dp,
                fontSize = 7.6f,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { viewModel.addSubaddress() },
            )
        }
        state.receiveError?.let {
            Text(it, style = ScType.body(9.2f, Danger), modifier = Modifier.padding(top = 6.dp))
        }
    }
}

// ---------------------------------------------------------------- send

@Composable
internal fun SendSheet(state: WalletUiState, viewModel: WalletViewModel, context: Context) {
    when (state.sendStep) {
        SendStep.FORM -> SendForm(state, viewModel, context)
        SendStep.REVIEW -> SendReview(state, viewModel)
        SendStep.SENT -> SendDone(state, viewModel)
    }
}

@Composable
private fun SendForm(state: WalletUiState, viewModel: WalletViewModel, context: Context) {
    WalletDialog("SEND", viewModel::closeSend) {
        FieldLabel("TO ADDRESS")
        ScTextField(
            value = state.sendTo,
            onValueChange = viewModel::setSendTo,
            placeholder = "4\u2026 or 8\u2026 Monero address",
            keyboardType = KeyboardType.Text,
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Chip(
                "PASTE",
                tone = ChipTone.Dim,
                height = 20.dp,
                fontSize = 7f,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val text = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    val parts = com.corejbh.shadowcore.wallet.MoneroUri.parse(text)
                    if (parts != null) {
                        viewModel.setSendTo(parts.address)
                        parts.amountAtomic?.let { atomic ->
                            viewModel.setSendAmount(XmrAmount.format(atomic, 0, 12))
                        }
                    } else {
                        viewModel.setSendTo(text.trim())
                    }
                },
            )
            Chip(
                "FROM QR",
                tone = ChipTone.Dim,
                height = 20.dp,
                fontSize = 7f,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { viewModel.openScan() },
            )
            Spacer(Modifier.weight(1f))
            TinyText("${state.sendTo.trim().length}/106", color = Color(0xFF5F6878), size = 7.6f)
        }

        FieldLabel("AMOUNT")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                ScTextField(
                    value = state.sendAmount,
                    onValueChange = viewModel::setSendAmount,
                    placeholder = "0.000000",
                    keyboardType = KeyboardType.Decimal,
                )
            }
            Text(
                "XMR",
                style = ScType.mono(10f, Muted, FontWeight.Medium),
                modifier = Modifier.padding(start = 8.dp),
            )
            Chip(
                "MAX",
                tone = ChipTone.Orange,
                height = 26.dp,
                fontSize = 7.4f,
                modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(7.dp))
                    .clickable { viewModel.applyMax() },
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TinyText(
                "UNLOCKED ${WalletFormat.amount(state.wallet.snapshot.unlocked)} XMR",
                color = Color(0xFF69728A),
                size = 8f,
            )
            TinyText(
                WalletFormat.usd(state.wallet.snapshot.unlocked, state.usdPerXmr) + " USD",
                color = Color(0xFF69728A),
                size = 8f,
            )
        }

        FieldLabel("PRIORITY")
        Segment(
            options = listOf("Slow", "Normal", "Fast"),
            selected = WalletFormat.priorityLabel(state.sendPriority),
            onSelect = { label ->
                viewModel.setSendPriority(
                    when (label) {
                        "Slow" -> WalletEngine.Priority.LOW
                        "Fast" -> WalletEngine.Priority.HIGH
                        else -> WalletEngine.Priority.MEDIUM
                    },
                )
            },
        )
        SheetNote("Slow pays the base fee and can wait; Fast pays more for the next blocks.")
        state.sendError?.let {
            Text(it, style = ScType.body(9.4f, Danger), modifier = Modifier.padding(top = 8.dp))
        }
        PrimaryAction(
            if (state.sendBusy) "QUOTING FEE\u2026" else "REVIEW PAYMENT",
            WalletGlyph.Send,
            enabled = !state.sendBusy,
            modifier = Modifier.padding(top = 12.dp),
            onClick = viewModel::reviewSend,
        )
    }
}

@Composable
private fun SendReview(state: WalletUiState, viewModel: WalletViewModel) {
    val prepared = state.prepared
    WalletDialog("CONFIRM PAYMENT", viewModel::closeSend) {
        if (prepared == null) {
            Text("The quote expired. Go back and review again.", style = ScType.body(10f, Danger))
            GhostAction("BACK", Modifier.padding(top = 10.dp), viewModel::backToForm)
            return@WalletDialog
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.02f))
                .border(1.dp, Line, RoundedCornerShape(12.dp))
                .padding(horizontal = 11.dp, vertical = 6.dp),
        ) {
            Column(Modifier.fillMaxWidth()) {
                KeyValueRow("TO", WalletFormat.shortAddress(prepared.to))
                KeyValueRow("AMOUNT", WalletFormat.balance(prepared.amountAtomic) + " XMR")
                KeyValueRow("NETWORK FEE", WalletFormat.balance(prepared.feeAtomic) + " XMR", valueColor = OrangeText)
                Divider(Modifier.padding(vertical = 3.dp))
                KeyValueRow(
                    "TOTAL",
                    WalletFormat.balance(prepared.totalAtomic) + " XMR",
                    valueColor = Color.White,
                )
                KeyValueRow(
                    "PRIORITY",
                    WalletFormat.priorityLabel(prepared.priority).uppercase(),
                    valueColor = Color(0xFF8A93A6),
                )
            }
        }
        Text(
            WalletFormat.usd(prepared.totalAtomic, state.usdPerXmr) + " USD at the current quote",
            style = ScType.mono(9.4f, Color(0xFF8A93A6), FontWeight.Normal),
            modifier = Modifier.padding(top = 8.dp),
        )
        SheetNote(
            "The fee came from an unsigned transaction the engine built and kept. Approving commits " +
                "that same transaction, so the fee charged is the fee above.",
        )
        state.sendError?.let {
            Text(it, style = ScType.body(9.4f, Danger), modifier = Modifier.padding(top = 8.dp))
        }
        PrimaryAction(
            if (state.sendBusy) "SENDING\u2026" else "CONFIRM & SEND",
            WalletGlyph.Send,
            enabled = !state.sendBusy,
            modifier = Modifier.padding(top = 12.dp),
            onClick = viewModel::confirmSend,
        )
        GhostAction("BACK", Modifier.padding(top = 8.dp), viewModel::backToForm)
    }
}

@Composable
private fun SendDone(state: WalletUiState, viewModel: WalletViewModel) {
    val unconfirmed = state.sentUnconfirmed
    WalletDialog(if (unconfirmed) "PAYMENT NOT CONFIRMED" else "PAYMENT SENT", viewModel::closeSend) {
        Text(
            if (unconfirmed) "This payment may have been sent. Do not pay again yet." else "Broadcast",
            style = ScType.body(12f, if (unconfirmed) Danger else GreenText),
        )
        state.sentDetail?.takeIf { unconfirmed && it.isNotBlank() }?.let {
            Text(it, style = ScType.body(9.4f, Color(0xFF9AA4B6)), modifier = Modifier.padding(top = 6.dp))
        }
        Text(
            state.sentTxid.orEmpty().replace(",", "\n"),
            style = ScType.mono(9.6f, TextSoft, FontWeight.Normal),
            modifier = Modifier.padding(top = 8.dp),
        )
        SheetNote(
            if (unconfirmed) {
                "The node did not confirm that it took the payment, and it may have. Wait some minutes and " +
                    "look the transaction up before you send again. It is kept in ACTIVITY."
            } else {
                "The transaction is in the pool. The engine build does not export transfer status, so " +
                    "the ACTIVITY row counts confirmations from the wallet height it was signed at."
            },
        )
        PrimaryAction("DONE", WalletGlyph.Receive, modifier = Modifier.padding(top = 12.dp)) {
            viewModel.closeSend()
        }
    }
}

// ---------------------------------------------------------------- create

@Composable
internal fun CreateSheet(state: WalletUiState, viewModel: WalletViewModel) {
    when (state.createStep) {
        CreateStep.FORM -> WalletDialog("NEW WALLET", viewModel::closeCreate) {
            FieldLabel("WALLET PASSWORD (8+ CHARACTERS)")
            ScTextField(
                value = state.createPassword,
                onValueChange = viewModel::setCreatePassword,
                placeholder = "protects the file on disk",
                password = true,
                mono = false,
            )
            FieldLabel("PASSPHRASE \u00B7 OPTIONAL 25TH WORD")
            ScTextField(
                value = state.createPassphrase,
                onValueChange = viewModel::setCreatePassphrase,
                placeholder = "leave empty to skip",
                mono = true,
            )
            SheetNote(
                "A passphrase makes the seed useless without it. Write it down next to the 25 words: " +
                    "there is no way to recover a wallet from the first 24 alone.",
            )
            SheetNote(
                "The password encrypts the wallet file; it is kept in the Keystore vault so the tab " +
                    "reopens without a prompt.",
            )
            state.seedError?.let {
                Text(it, style = ScType.body(9.4f, Danger), modifier = Modifier.padding(top = 8.dp))
            }
            PrimaryAction(
                if (state.createBusy) "GENERATING\u2026" else "CREATE WALLET",
                WalletGlyph.Plus,
                enabled = !state.createBusy,
                modifier = Modifier.padding(top = 12.dp),
                onClick = viewModel::createStart,
            )
        }

        CreateStep.SEED -> WalletDialog("YOUR 25 WORDS", viewModel::closeCreate) {
            // The words below are the wallet's spend key: no screenshots, no
            // recents thumbnail, while this step is on screen.
            ScreenshotGuard()
            NoticeBand(
                "Anyone with these words owns the wallet. Write them on paper, never a screenshot.",
                tone = ChipTone.Amber,
            )
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val words = state.seedWords
                var index = 0
                while (index < words.size) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(5) { column ->
                            val position = index + column
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.White.copy(alpha = 0.025f))
                                    .border(1.dp, Line, RoundedCornerShape(6.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (position < words.size) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "${position + 1}",
                                            style = ScType.mono(6.6f, Color(0xFF5F6878), FontWeight.Normal),
                                            modifier = Modifier.padding(end = 4.dp),
                                        )
                                        Text(
                                            words[position],
                                            style = ScType.mono(8.6f, TextPrimary, FontWeight.Medium),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    index += 5
                }
            }
            PrimaryAction("I HAVE WRITTEN THEM DOWN", WalletGlyph.Shield, modifier = Modifier.padding(top = 12.dp)) {
                viewModel.seedWrittenDown()
            }
        }

        CreateStep.VERIFY -> WalletDialog("VERIFY BACKUP", viewModel::closeCreate) {
            Text(
                "Type these three words from your paper copy.",
                style = ScType.body(10.2f, Color(0xFFB7C0D0)),
            )
            state.askPositions.forEach { position ->
                FieldLabel("WORD #${position + 1}")
                ScTextField(
                    value = state.answers[position].orEmpty(),
                    onValueChange = { viewModel.setAnswer(position, it) },
                    placeholder = "word ${position + 1}",
                )
            }
            state.seedError?.let {
                Text(it, style = ScType.body(9.4f, Danger), modifier = Modifier.padding(top = 8.dp))
            }
            PrimaryAction("VERIFY", WalletGlyph.Shield, modifier = Modifier.padding(top = 12.dp)) {
                viewModel.verifySeed()
            }
        }
    }
}

// ---------------------------------------------------------------- restore

@Composable
internal fun RestoreSheet(state: WalletUiState, viewModel: WalletViewModel) {
    WalletDialog("RESTORE WALLET", viewModel::closeRestore) {
        FieldLabel("SEED (24 OR 25 WORDS)")
        ScTextField(
            value = state.restoreSeed,
            onValueChange = viewModel::setRestoreSeed,
            placeholder = "word1 word2 word3 \u2026",
            singleLine = false,
            height = 84.dp,
            mono = true,
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TinyText(
                "${SeedPhrase.words(state.restoreSeed).size}/25 WORDS",
                color = if (SeedPhrase.check(state.restoreSeed).ok) GreenText else Color(0xFF5F6878),
                size = 7.8f,
            )
            TinyText(
                SeedPhrase.check(state.restoreSeed).warning.orEmpty(),
                color = OrangeText,
                size = 7.8f,
            )
        }
        FieldLabel("PASSPHRASE (25TH WORD, IF YOU SET ONE)")
        ScTextField(
            value = state.restorePassphrase,
            onValueChange = viewModel::setRestorePassphrase,
            placeholder = "leave empty for none",
        )

        FieldLabel("RESTORE HEIGHT")
        Segment(
            options = listOf("MONTH", "MANUAL"),
            selected = if (state.heightMode == HeightMode.MONTH) "MONTH" else "MANUAL",
            onSelect = { viewModel.setHeightMode(if (it == "MONTH") HeightMode.MONTH else HeightMode.MANUAL) },
        )
        if (state.heightMode == HeightMode.MONTH) {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Chip(
                    "\u2039",
                    tone = ChipTone.Dim,
                    height = 26.dp,
                    fontSize = 9f,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { viewModel.stepRestoreMonth(-1) },
                )
                Text(
                    RestorePlan.label(state.restoreYear, state.restoreMonth),
                    style = ScType.mono(10f, TextSoft, FontWeight.Medium),
                )
                Chip(
                    "\u203A",
                    tone = ChipTone.Dim,
                    height = 26.dp,
                    fontSize = 9f,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { viewModel.stepRestoreMonth(1) },
                )
            }
            SheetNote("Starts one day of blocks early, so a reorg cannot hide the first payment.")
        } else {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    ScTextField(
                        value = state.manualHeight,
                        onValueChange = viewModel::setManualHeight,
                        placeholder = "block height, e.g. 3304187",
                        keyboardType = KeyboardType.Number,
                    )
                }
            }
            SheetNote("Scanning from block 0 replays the whole chain: hours on a phone.")
        }

        FieldLabel("WALLET PASSWORD")
        ScTextField(
            value = state.restorePassword,
            onValueChange = viewModel::setRestorePassword,
            placeholder = "8+ characters",
            password = true,
            mono = false,
        )
        state.restoreError?.let {
            Text(it, style = ScType.body(9.4f, Danger), modifier = Modifier.padding(top = 8.dp))
        }
        PrimaryAction(
            if (state.restoreBusy) "RESTORING\u2026" else "RESTORE WALLET",
            WalletGlyph.Receive,
            enabled = !state.restoreBusy,
            modifier = Modifier.padding(top = 12.dp),
            onClick = viewModel::restoreStart,
        )
    }
}

// ---------------------------------------------------------------- activity

@Composable
internal fun ActivitySheet(state: WalletUiState, viewModel: WalletViewModel) {
    WalletDialog("ACTIVITY", viewModel::closeActivity) {
        if (state.wallet.journal.isEmpty()) {
            Text("Nothing sent from this device yet.", style = ScType.body(10.4f, Color(0xFF9AA4B6)))
            SheetNote(
                "Incoming transfers are shielded. The engine build in this contract has no transfer " +
                    "export, so a payment someone sends you is not listed here — the balance shows it.",
            )
            return@WalletDialog
        }
        state.wallet.journal.forEachIndexed { index, record ->
            if (index > 0) Divider(Modifier.padding(vertical = 4.dp))
            val sent = record.direction == TxDirection.SENT
            Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        (if (sent) "SENT " else "RECEIVED ") + WalletFormat.signed(record) + " XMR",
                        style = ScType.mono(10.4f, if (sent) OrangeText else GreenText, FontWeight.Medium),
                    )
                    TinyText(
                        WalletFormat.stage(record, state.wallet.snapshot.height),
                        color = if (record.stage(state.wallet.snapshot.height) == com.corejbh.shadowcore.wallet.TxStage.UNLOCKED) GreenText else Color(0xFF8A93A6),
                        size = 7.6f,
                    )
                }
                Text(
                    (if (sent) "To " else "From ") + record.counterpartyLabel,
                    style = ScType.mono(9f, Color(0xFF7C8598), FontWeight.Normal),
                    modifier = Modifier.padding(top = 3.dp),
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TinyText(WalletFormat.stamp(record.createdAtEpochMs), color = Color(0xFF5F6878), size = 7.6f)
                    TinyText(
                        "BLOCK ${WalletFormat.block(record.createdHeight)} \u00B7 FEE ${WalletFormat.amount(record.feeAtomic)} XMR",
                        color = Color(0xFF5F6878),
                        size = 7.6f,
                    )
                }
                if (record.txid.isNotBlank()) {
                    Text(
                        WalletFormat.shortTxid(record.txid),
                        style = ScType.mono(8.4f, Color(0xFF5F6878), FontWeight.Normal),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        SheetNote(
            "Fees are what the engine charged. Confirmation state counts from the wallet height the " +
                "payment was signed at, with wallet2's ten-block rule.",
        )
    }
}

// ---------------------------------------------------------------- scan

@Composable
internal fun ScanSheet(state: WalletUiState, viewModel: WalletViewModel, context: Context) {
    WalletDialog("QR SCAN", viewModel::closeScan) {
        Text(
            "This build reads a monero: URI from the clipboard. Camera scanning needs a camera " +
                "pipeline the wallet APK does not ship yet.",
            style = ScType.body(9.6f, Color(0xFF8A93A6)),
        )
        GhostAction("PASTE FROM CLIPBOARD", Modifier.padding(top = 10.dp)) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val text = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            viewModel.setScanText(text)
        }
        FieldLabel("PAYMENT URI")
        ScTextField(
            value = state.scanText,
            onValueChange = viewModel::setScanText,
            placeholder = "monero:4\u2026?tx_amount=0.42",
            singleLine = false,
            height = 62.dp,
        )
        state.scanError?.let {
            Text(it, style = ScType.body(9.4f, Danger), modifier = Modifier.padding(top = 6.dp))
        }
        PrimaryAction("USE IN SEND", WalletGlyph.Send, modifier = Modifier.padding(top = 12.dp)) {
            viewModel.useScanText()
        }
    }
}
