package com.corejbh.shadowcore.ui.wallet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.corejbh.shadowcore.common.MoneroAddress
import com.corejbh.shadowcore.core.AppGraph
import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.wallet.MoneroUri
import com.corejbh.shadowcore.wallet.RestorePlan
import com.corejbh.shadowcore.wallet.SeedBackup
import com.corejbh.shadowcore.wallet.SeedPhrase
import com.corejbh.shadowcore.wallet.WalletDaemon
import com.corejbh.shadowcore.wallet.WalletEngine
import com.corejbh.shadowcore.wallet.WalletRepository
import com.corejbh.shadowcore.wallet.XmrAmount
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SendStep { FORM, REVIEW, SENT }

enum class CreateStep { FORM, SEED, VERIFY }

enum class HeightMode { MONTH, MANUAL }

data class WalletUiState(
    val wallet: WalletRepository.Model = WalletRepository.Model(),
    val settings: AppSettings = AppSettings(),
    val usdPerXmr: Double = 0.0,
    val priceStale: Boolean = false,

    val receiveOpen: Boolean = false,
    val selectedIndex: Int = 0,
    val newLabel: String = "",
    val receiveError: String? = null,

    val sendOpen: Boolean = false,
    val sendStep: SendStep = SendStep.FORM,
    val sendTo: String = "",
    val sendAmount: String = "",
    val sendPriority: WalletEngine.Priority = WalletEngine.Priority.MEDIUM,
    val prepared: WalletEngine.PreparedSend? = null,
    val sendBusy: Boolean = false,
    val sendError: String? = null,
    val sentTxid: String? = null,
    /** Set when the payment may have gone out but the node never confirmed it. */
    val sentUnconfirmed: Boolean = false,
    val sentDetail: String? = null,

    val createOpen: Boolean = false,
    val createStep: CreateStep = CreateStep.FORM,
    val createPassword: String = "",
    val createPassphrase: String = "",
    val createBusy: Boolean = false,
    val seedWords: List<String> = emptyList(),
    val askPositions: List<Int> = emptyList(),
    val answers: Map<Int, String> = emptyMap(),
    val seedError: String? = null,

    val restoreOpen: Boolean = false,
    val restoreSeed: String = "",
    val restorePassphrase: String = "",
    val restorePassword: String = "",
    val restoreBusy: Boolean = false,
    val restoreError: String? = null,
    val heightMode: HeightMode = HeightMode.MONTH,
    val restoreYear: Int = 2024,
    val restoreMonth: Int = 1,
    val manualHeight: String = "",

    val activityOpen: Boolean = false,
    val scanOpen: Boolean = false,
    val scanText: String = "",
    val scanError: String? = null,
    val toast: String? = null,
) {
    val open: Boolean get() = wallet.open

    val primaryAddress: String
        get() = wallet.addresses[selectedIndex] ?: wallet.addresses[0] ?: wallet.meta?.address.orEmpty()

    val restoreHeight: Long
        get() = when (heightMode) {
            HeightMode.MANUAL -> manualHeight.trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            HeightMode.MONTH -> RestorePlan.height(restoreYear, restoreMonth)
        }
}

/**
 * The WALLET tab's view model: holds the sheet/form state, and is the only place
 * that calls [WalletRepository]. The seed exists in [WalletUiState] only while
 * the backup sheet is on screen, and is dropped when that sheet closes.
 */
class WalletViewModel(private val graph: AppGraph) : ViewModel() {

    private val repo = graph.wallet

    private val _state = MutableStateFlow(
        WalletUiState(wallet = repo.state.value, settings = graph.settings.value),
    )
    val state: StateFlow<WalletUiState> = _state.asStateFlow()

    init {
        repo.start()
        viewModelScope.launch {
            repo.state.collect { model -> _state.update { it.copy(wallet = model) } }
        }
        viewModelScope.launch {
            graph.settings.collect { settings -> _state.update { it.copy(settings = settings) } }
        }
        refreshPrice()
    }

    fun refreshPrice() {
        val settings = graph.settings.value
        if (!settings.priceEnabled) return
        viewModelScope.launch {
            val quote = graph.price.quote(settings) ?: return@launch
            _state.update { it.copy(usdPerXmr = quote.usd, priceStale = quote.stale) }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            graph.walletEngine.refreshNow()
            refreshPrice()
        }
    }

    fun dismissToast() = _state.update { it.copy(toast = null) }

    // ---------------------------------------------------------------- receive

    fun openReceive() = _state.update {
        it.copy(receiveOpen = true, receiveError = null, selectedIndex = 0, newLabel = "")
    }

    fun closeReceive() = _state.update {
        it.copy(receiveOpen = false, newLabel = "", receiveError = null)
    }

    fun selectSubaddress(index: Int) = _state.update { it.copy(selectedIndex = index) }

    fun setNewLabel(label: String) = _state.update { it.copy(newLabel = label) }

    fun addSubaddress() {
        val label = _state.value.newLabel.trim()
        if (label.isEmpty()) {
            _state.update { it.copy(receiveError = "Give the subaddress a label.") }
            return
        }
        viewModelScope.launch {
            when (val result = repo.addSubaddress(label)) {
                is WalletRepository.SubaddressResult.Ok -> _state.update {
                    it.copy(
                        newLabel = "",
                        receiveError = null,
                        selectedIndex = result.entry.index,
                        toast = "SUBADDRESS #${result.entry.index} ADDED",
                    )
                }
                is WalletRepository.SubaddressResult.Failed -> _state.update {
                    it.copy(receiveError = result.message)
                }
            }
        }
    }

    // ---------------------------------------------------------------- send

    fun openSend(to: String = "", amount: String = "") = _state.update {
        it.copy(
            sendOpen = true,
            sendStep = SendStep.FORM,
            sendTo = to,
            sendAmount = amount,
            prepared = null,
            sendError = null,
            sentTxid = null,
        )
    }

    fun closeSend() {
        val prepared = _state.value.prepared
        if (prepared != null) viewModelScope.launch { repo.discard(prepared) }
        _state.update {
            it.copy(
                sendOpen = false,
                sendStep = SendStep.FORM,
                prepared = null,
                sendError = null,
                sentTxid = null,
            )
        }
    }

    fun setSendTo(value: String) = _state.update { it.copy(sendTo = value, sendError = null) }

    fun setSendAmount(value: String) = _state.update { it.copy(sendAmount = value, sendError = null) }

    fun setSendPriority(priority: WalletEngine.Priority) {
        val prepared = _state.value.prepared
        if (prepared != null) viewModelScope.launch { repo.discard(prepared) }
        _state.update {
            it.copy(sendPriority = priority, prepared = null, sendStep = SendStep.FORM, sendError = null)
        }
    }

    fun reviewSend() {
        val current = _state.value
        val address = current.sendTo.trim()
        if (!MoneroAddress.isPlausible(address)) {
            _state.update {
                it.copy(sendError = "That is not a Monero address (95 or 106 characters, starting with 4 or 8).")
            }
            return
        }
        val amount = XmrAmount.parse(current.sendAmount)
        if (amount == null) {
            _state.update { it.copy(sendError = "Enter an amount in XMR, up to 12 decimals.") }
            return
        }
        val unlocked = current.wallet.snapshot.unlocked
        if (unlocked > 0L && amount > unlocked) {
            _state.update { it.copy(sendError = "That is more than the unlocked balance.") }
            return
        }
        _state.update { it.copy(sendBusy = true, sendError = null) }
        viewModelScope.launch {
            when (val quote = repo.quote(address, amount, current.sendPriority)) {
                is WalletRepository.QuoteResult.Ok -> _state.update {
                    it.copy(prepared = quote.prepared, sendStep = SendStep.REVIEW, sendBusy = false)
                }
                is WalletRepository.QuoteResult.Failed -> _state.update {
                    it.copy(sendBusy = false, sendError = quote.message)
                }
            }
        }
    }

    fun applyMax() {
        val current = _state.value
        val typed = current.sendTo.trim()
        if (!MoneroAddress.isPlausible(typed)) {
            _state.update { it.copy(sendError = "Enter the destination address before using MAX.") }
            return
        }
        _state.update { it.copy(sendBusy = true, sendError = null) }
        viewModelScope.launch {
            val max = repo.maxSpendable(typed, current.sendPriority)
            _state.update {
                when {
                    max == null -> it.copy(sendBusy = false, sendError = "No spendable balance to use MAX with.")
                    max <= 0L -> it.copy(sendBusy = false, sendError = "The fee alone exceeds the unlocked balance.")
                    else -> it.copy(
                        sendAmount = XmrAmount.format(max, minDecimals = 0, maxDecimals = 12),
                        sendBusy = false,
                    )
                }
            }
        }
    }

    fun confirmSend() {
        val prepared = _state.value.prepared ?: return
        _state.update { it.copy(sendBusy = true, sendError = null) }
        viewModelScope.launch {
            when (val result = repo.send(prepared)) {
                is WalletRepository.SendOutcome.Ok -> {
                    _state.update {
                        it.copy(
                            sendBusy = false,
                            sendStep = SendStep.SENT,
                            sentTxid = result.txid,
                            sentUnconfirmed = false,
                            sentDetail = null,
                            prepared = null,
                        )
                    }
                    refreshPrice()
                }
                is WalletRepository.SendOutcome.Unconfirmed -> _state.update {
                    it.copy(
                        sendBusy = false,
                        sendStep = SendStep.SENT,
                        sentTxid = result.txid,
                        sentUnconfirmed = true,
                        sentDetail = result.message,
                        prepared = null,
                    )
                }
                is WalletRepository.SendOutcome.Failed -> _state.update {
                    it.copy(sendBusy = false, sendError = result.message, prepared = null)
                }
            }
        }
    }

    fun backToForm() {
        val prepared = _state.value.prepared
        if (prepared != null) viewModelScope.launch { repo.discard(prepared) }
        _state.update { it.copy(sendStep = SendStep.FORM, prepared = null, sendError = null) }
    }

    // ---------------------------------------------------------------- create

    fun openCreate() = _state.update {
        it.copy(
            createOpen = true,
            createStep = CreateStep.FORM,
            createPassword = "",
            createPassphrase = "",
            seedWords = emptyList(),
            askPositions = emptyList(),
            answers = emptyMap(),
            seedError = null,
        )
    }

    fun closeCreate() {
        _state.update {
            it.copy(
                createOpen = false,
                createStep = CreateStep.FORM,
                seedWords = emptyList(),
                answers = emptyMap(),
                askPositions = emptyList(),
                createPassword = "",
                createPassphrase = "",
                seedError = null,
            )
        }
    }

    fun setCreatePassword(value: String) = _state.update { it.copy(createPassword = value, seedError = null) }

    fun setCreatePassphrase(value: String) = _state.update { it.copy(createPassphrase = value, seedError = null) }

    fun createStart() {
        val current = _state.value
        val walletPasswordProblem = com.corejbh.shadowcore.wallet.WalletPolicy.passwordProblem(current.createPassword)
        if (walletPasswordProblem != null) {
            _state.update { it.copy(seedError = walletPasswordProblem) }
            return
        }
        com.corejbh.shadowcore.wallet.WalletPolicy.passphraseProblem(current.createPassphrase.trim())?.let {
            _state.update { state -> state.copy(seedError = it) }
            return
        }
        _state.update { it.copy(createBusy = true, seedError = null) }
        viewModelScope.launch {
            when (val result = repo.create(current.createPassword, current.createPassphrase.trim())) {
                is WalletRepository.Created.Ok -> {
                    val words = SeedPhrase.words(result.seed)
                    _state.update {
                        it.copy(
                            createBusy = false,
                            createStep = CreateStep.SEED,
                            seedWords = words,
                            askPositions = SeedBackup.positions(words),
                        )
                    }
                }
                is WalletRepository.Created.Failed -> _state.update {
                    it.copy(createBusy = false, seedError = result.message)
                }
            }
        }
    }

    fun seedWrittenDown() = _state.update { it.copy(createStep = CreateStep.VERIFY, answers = emptyMap()) }

    fun setAnswer(position: Int, value: String) = _state.update {
        it.copy(answers = it.answers + (position to value), seedError = null)
    }

    fun verifySeed() {
        val current = _state.value
        if (!SeedBackup.matches(current.seedWords, current.askPositions, current.answers)) {
            _state.update { it.copy(seedError = "One of the words does not match. Check the paper, not the screen.") }
            return
        }
        viewModelScope.launch {
            repo.markSeedBackedUp()
            _state.update {
                it.copy(
                    createOpen = false,
                    seedWords = emptyList(),
                    answers = emptyMap(),
                    askPositions = emptyList(),
                    createPassword = "",
                    createPassphrase = "",
                    toast = "WALLET CREATED \u00B7 SEED VERIFIED",
                )
            }
        }
    }

    // ---------------------------------------------------------------- restore

    fun openRestore() {
        val latest = RestorePlan.latest()
        _state.update {
            it.copy(
                restoreOpen = true,
                restoreSeed = "",
                restorePassphrase = "",
                restorePassword = "",
                restoreError = null,
                restoreYear = latest.first,
                restoreMonth = latest.second,
                heightMode = HeightMode.MONTH,
                manualHeight = "",
            )
        }
    }

    fun closeRestore() = _state.update { it.copy(restoreOpen = false, restoreError = null) }

    fun setRestoreSeed(value: String) = _state.update { it.copy(restoreSeed = value, restoreError = null) }

    fun setRestorePassphrase(value: String) = _state.update { it.copy(restorePassphrase = value, restoreError = null) }

    fun setRestorePassword(value: String) = _state.update { it.copy(restorePassword = value, restoreError = null) }

    fun setHeightMode(mode: HeightMode) = _state.update { it.copy(heightMode = mode, restoreError = null) }

    fun setRestoreMonth(year: Int, month: Int) {
        val clamped = RestorePlan.clamp(year, month)
        _state.update { it.copy(restoreYear = clamped.first, restoreMonth = clamped.second) }
    }

    fun stepRestoreMonth(delta: Int) {
        val current = _state.value
        val months = RestorePlan.months(current.restoreYear)
        val index = months.indexOf(current.restoreMonth).coerceAtLeast(0)
        val next = index + delta
        when {
            next in months.indices -> _state.update { it.copy(restoreMonth = months[next]) }
            delta > 0 -> {
                val years = RestorePlan.years()
                val yearIndex = years.indexOf(current.restoreYear)
                if (yearIndex in 0 until years.lastIndex) {
                    val year = years[yearIndex + 1]
                    _state.update { it.copy(restoreYear = year, restoreMonth = RestorePlan.months(year).first()) }
                }
            }
            else -> {
                val years = RestorePlan.years()
                val yearIndex = years.indexOf(current.restoreYear)
                if (yearIndex > 0) {
                    val year = years[yearIndex - 1]
                    _state.update { it.copy(restoreYear = year, restoreMonth = RestorePlan.months(year).last()) }
                }
            }
        }
    }

    fun setManualHeight(value: String) = _state.update {
        it.copy(manualHeight = value.filter { char -> char.isDigit() }, restoreError = null)
    }

    fun restoreStart() {
        val current = _state.value
        val check = SeedPhrase.check(current.restoreSeed)
        if (!check.ok) {
            _state.update {
                it.copy(
                    restoreError = when (check.problem) {
                        com.corejbh.shadowcore.wallet.SeedProblem.EMPTY -> "Paste the seed first."
                        com.corejbh.shadowcore.wallet.SeedProblem.WORD_COUNT ->
                            "A Monero seed is 25 words (24 work with the passphrase kept separate)."
                        com.corejbh.shadowcore.wallet.SeedProblem.NON_ALPHABETIC -> "Seeds use lowercase letters only."
                        null -> "That seed does not look right."
                    },
                )
            }
            return
        }
        com.corejbh.shadowcore.wallet.WalletPolicy.passwordProblem(current.restorePassword)?.let {
            _state.update { state -> state.copy(restoreError = it) }
            return
        }
        com.corejbh.shadowcore.wallet.WalletPolicy.passphraseProblem(current.restorePassphrase.trim())?.let {
            _state.update { state -> state.copy(restoreError = it) }
            return
        }
        if (current.heightMode == HeightMode.MANUAL && current.restoreHeight <= 0L) {
            _state.update { it.copy(restoreError = "Enter a block height, or pick a month.") }
            return
        }
        _state.update { it.copy(restoreBusy = true, restoreError = null) }
        viewModelScope.launch {
            val result = repo.restore(
                seedText = current.restoreSeed,
                height = current.restoreHeight,
                passphrase = current.restorePassphrase.trim(),
                password = current.restorePassword,
            )
            when (result) {
                is WalletRepository.Created.Ok -> _state.update {
                    it.copy(
                        restoreBusy = false,
                        restoreOpen = false,
                        restoreSeed = "",
                        restorePassphrase = "",
                        restorePassword = "",
                        toast = "WALLET RESTORED \u00B7 SCANNING FROM ${current.restoreHeight}",
                    )
                }
                is WalletRepository.Created.Failed -> _state.update {
                    it.copy(restoreBusy = false, restoreError = result.message)
                }
            }
        }
    }

    // ---------------------------------------------------------------- activity / scan

    fun openActivity() = _state.update { it.copy(activityOpen = true) }

    fun closeActivity() = _state.update { it.copy(activityOpen = false) }

    fun openScan() = _state.update { it.copy(scanOpen = true, scanText = "", scanError = null) }

    fun closeScan() = _state.update { it.copy(scanOpen = false, scanError = null) }

    fun setScanText(value: String) = _state.update { it.copy(scanText = value, scanError = null) }

    /** A monero: URI (or a bare address) from the clipboard becomes a SEND draft. */
    fun useScanText() {
        val parts = MoneroUri.parse(_state.value.scanText)
        if (parts == null) {
            _state.update { it.copy(scanError = "That is not a monero: address or URI.") }
            return
        }
        _state.update {
            it.copy(
                scanOpen = false,
                scanText = "",
                sendOpen = true,
                sendStep = SendStep.FORM,
                sendTo = parts.address,
                sendAmount = parts.amountAtomic?.let { atomic ->
                    XmrAmount.format(atomic, minDecimals = 0, maxDecimals = 12)
                } ?: "",
                prepared = null,
                sendError = null,
                sentTxid = null,
                toast = parts.recipientName.takeIf { name -> name.isNotBlank() }
                    ?.let { name -> "PAYEE: ${name.uppercase()}" },
            )
        }
    }

    // ---------------------------------------------------------------- links

    /** WALLET -> MINE: back to AUTO and adopt this wallet's address. */
    fun useThisWalletForMining() {
        viewModelScope.launch {
            graph.settingsRepository.setPoolWalletAuto(true)
            val primary = _state.value.wallet.addresses[0] ?: _state.value.wallet.meta?.address
            if (!primary.isNullOrBlank()) graph.settingsRepository.linkPoolWallet(primary)
        }
    }

    /** NODE -> WALLET: drop the wallet-only node and follow the NODE tab again. */
    fun followNodeTab() {
        viewModelScope.launch { graph.settingsRepository.setWalletNodeFollow(true) }
    }

    /** A wallet-only node. The wallet reconnects once the settings have changed. */
    fun setWalletNode(
        host: String,
        port: Int,
        tls: Boolean,
        tor: Boolean,
        rpcUser: String = "",
        rpcPassword: String? = null,
        trusted: Boolean = false,
    ) {
        viewModelScope.launch {
            // The password goes in first: the settings writes below wake the
            // repository's collector, and it must find the new login already
            // stored when it re-points the session.
            rpcPassword?.let { password ->
                WalletDaemon.setRpcPassword(
                    graph.vault,
                    com.corejbh.shadowcore.model.VaultKey.WALLET_NODE_RPC_PASSWORD,
                    password,
                )
            }
            graph.settingsRepository.setWalletNodeRpcUser(rpcUser)
            graph.settingsRepository.setWalletNodeTrusted(trusted)
            graph.settingsRepository.setWalletNode(
                host = host,
                port = port,
                tls = tls,
                transport = if (tor) com.corejbh.shadowcore.model.TransportKind.TOR else com.corejbh.shadowcore.model.TransportKind.DIRECT,
            )
            graph.settingsRepository.setWalletNodeFollow(false)
            graph.wallet.relink()
        }
    }

    /** "COPY ADDRESS" feedback; the clipboard write itself happens in the UI. */
    fun noteCopied(what: String) = _state.update { it.copy(toast = "$what COPIED") }
}
