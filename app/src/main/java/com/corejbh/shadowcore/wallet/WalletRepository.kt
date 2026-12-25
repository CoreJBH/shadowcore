package com.corejbh.shadowcore.wallet

import com.corejbh.shadowcore.data.settings.AppSettings
import com.corejbh.shadowcore.data.vault.KeyVault
import com.corejbh.shadowcore.telemetry.LocalLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Password rules the create/restore forms apply before the engine is called. */
object WalletPolicy {
    const val MIN_PASSWORD = 8

    /** Null when the password is acceptable; the reason otherwise. */
    fun passwordProblem(password: String): String? = when {
        password.isEmpty() -> "Choose a wallet password."
        password.length < MIN_PASSWORD -> "Use at least $MIN_PASSWORD characters."
        password.all { it.isDigit() } -> "A digits-only password is too weak for a wallet file."
        else -> null
    }

    /**
     * The 25th word is one word: a seed offset holds no whitespace, and a typed
     * space would quietly turn the seed into 26 words on restore.
     */
    fun passphraseProblem(passphrase: String): String? = when {
        passphrase.isEmpty() -> null
        passphrase.any { it.isWhitespace() } -> "The passphrase must be a single word, with no spaces."
        passphrase.length > 32 -> "Keep the passphrase to 32 characters or fewer."
        else -> null
    }
}

/**
 * The WALLET tab's behaviour, with nothing Android in it.
 *
 * It owns the wallet's life cycle (create, restore, open, close), keeps the
 * metadata, the subaddress list and the local send journal in the encrypted
 * vault, and turns engine calls into the small model the screen draws.
 */
class WalletRepository(
    private val engine: WalletEngine,
    private val store: WalletStore,
    private val vault: KeyVault,
    private val settings: StateFlow<AppSettings>,
    private val log: LocalLog,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    /**
     * The WALLET -> MINE link. Called with the wallet's address whenever one is
     * known; the settings repository ignores it while the address is manual.
     */
    private val onWalletAddress: suspend (String) -> Unit = {},
) {
    data class Model(
        val phase: WalletPhase = WalletPhase.NO_WALLET,
        val meta: WalletMeta? = null,
        val snapshot: WalletEngine.Snapshot = WalletEngine.Snapshot(),
        val addresses: Map<Int, String> = emptyMap(),
        val journal: List<TxRecord> = emptyList(),
        val backend: BackendKind = BackendKind.SIMULATED,
        val nativePending: Boolean = false,
        val busy: Boolean = false,
        val error: String? = null,
    ) {
        val open: Boolean get() = phase == WalletPhase.READY

        /**
         * The address mining may pay to: empty for a simulated wallet, whose
         * address belongs to nobody, so coins paid to it would be lost.
         */
        val payoutAddress: String
            get() = if (backend == BackendKind.NATIVE) addresses[0] ?: meta?.address.orEmpty() else ""

        /** True until the wallet has scanned up to the daemon's tip. */
        val syncing: Boolean get() = snapshot.daemonHeight > 0L && !snapshot.synced
    }

    sealed interface Created {
        /** [seed] is shown once, inside the backup sheet, and never stored. */
        data class Ok(val seed: String, val meta: WalletMeta) : Created
        data class Failed(val message: String) : Created
    }

    sealed interface SubaddressResult {
        data class Ok(val entry: SubaddressMeta, val address: String?) : SubaddressResult
        data class Failed(val message: String) : SubaddressResult
    }

    sealed interface QuoteResult {
        data class Ok(val prepared: WalletEngine.PreparedSend) : QuoteResult
        data class Failed(val message: String) : QuoteResult
    }

    sealed interface SendOutcome {
        data class Ok(val txid: String, val feeAtomic: Long, val journal: List<TxRecord>) : SendOutcome

        /** The payment may have been sent. It is in the journal so its txid can be looked up. */
        data class Unconfirmed(val txid: String, val message: String?, val journal: List<TxRecord>) : SendOutcome

        data class Failed(val message: String) : SendOutcome
    }

    /** False for the simulated engine, which holds no key to the address it shows. */
    private val ownsKeys: Boolean get() = engine.kind == BackendKind.NATIVE

    private val operation = Mutex()

    private val _state = MutableStateFlow(
        Model(backend = engine.kind, nativePending = engine.nativePending),
    )
    val state: StateFlow<Model> = _state.asStateFlow()

    init {
        scope.launch {
            engine.snapshot.collect { snapshot -> _state.update { it.copy(snapshot = snapshot) } }
        }
        scope.launch {
            // The NODE tab owns the daemon and the transport switch. While the
            // wallet is open, a change of node or Tor re-points the session at
            // the new endpoint; a change of nothing does nothing.
            settings.collect { current ->
                val key = linkKey(current)
                val applied = appliedLink
                if (applied == null) {
                    if (engine.isOpen) appliedLink = key
                    return@collect
                }
                if (key == applied) return@collect
                appliedLink = key
                if (!engine.isOpen) return@collect
                applyLink(current)
            }
        }
    }

    private var started = false

    /**
     * The endpoint the open session currently talks to, as a comparable key.
     * The login user name and the trust flag are part of it: changing either
     * re-points the session, the way a new host does.
     */
    private var appliedLink: String? = null

    private fun linkKey(current: AppSettings): String {
        val endpoint = WalletLinks.walletEndpoint(current)
        return "${endpoint.url}|${endpoint.transport}|${current.torHost.trim()}:${current.torPort}" +
            "|${endpoint.user}|${endpoint.trusted}"
    }

    /**
     * Re-points the open session at the current endpoint with its current
     * login. Called by the settings collector, and by the NODE screen after an
     * RPC password change (a vault write is not a settings change, so nothing
     * would notice it otherwise).
     */
    suspend fun relink() {
        val current = settings.value
        appliedLink = linkKey(current)
        if (!engine.isOpen) return
        applyLink(current)
    }

    private suspend fun applyLink(current: AppSettings) {
        val ok = runCatching {
            engine.reconnect(
                daemon = WalletDaemon.endpoint(current),
                useSsl = WalletDaemon.useSsl(current),
                proxy = WalletDaemon.proxy(current),
                daemonUser = WalletDaemon.rpcUser(current),
                daemonPassword = WalletDaemon.rpcPassword(vault, current),
                trustedDaemon = WalletDaemon.trusted(current),
            )
        }.getOrDefault(false)
        if (!ok) log.warn("wallet", "node re-link failed")
    }

    /**
     * Opens the existing wallet the first time the WALLET tab is shown. Nothing
     * runs at app start: a wallet that is not being looked at holds no engine
     * handle and makes no connection.
     */
    fun start() {
        if (started) return
        started = true
        scope.launch { bootstrap() }
    }

    // ---------------------------------------------------------------- life cycle

    suspend fun bootstrap() {
        val meta = runCatching { store.meta() }.getOrNull()
        val journal = runCatching { store.journal() }.getOrDefault(emptyList())
        _state.update { it.copy(journal = journal) }
        if (meta == null || meta.address.isBlank()) {
            _state.update { it.copy(phase = WalletPhase.NO_WALLET, meta = meta) }
            return
        }
        _state.update { it.copy(meta = meta) }
        openExisting(meta)
    }

    private suspend fun openExisting(meta: WalletMeta) {
        val phase = WalletTransitions.openRequested(_state.value.phase) ?: return
        val password = runCatching { store.password() }.getOrNull()
        if (password == null) {
            _state.update {
                it.copy(
                    phase = WalletPhase.ERROR,
                    error = "The wallet password is not readable \u2014 the Keystore key may have been " +
                        "invalidated. Restoring from the seed is the way back.",
                )
            }
            return
        }
        _state.update { it.copy(phase = phase, busy = true, error = null) }
        val current = settings.value
        val result = engine.open(
            WalletEngine.OpenRequest(
                name = meta.name,
                password = password,
                daemon = WalletDaemon.endpoint(current),
                useSsl = WalletDaemon.useSsl(current),
                network = networkOf(meta.network),
                proxy = WalletDaemon.proxy(current),
                daemonUser = WalletDaemon.rpcUser(current),
                daemonPassword = WalletDaemon.rpcPassword(vault, current),
                trustedDaemon = WalletDaemon.trusted(current),
                generate = false,
            ),
        )
        when (result) {
            is WalletEngine.OpenResult.Opened -> onOpened(meta, result)
            is WalletEngine.OpenResult.Failed -> onOpenFailed(result)
        }
    }

    private suspend fun onOpened(meta: WalletMeta, opened: WalletEngine.OpenResult.Opened) {
        val addresses = loadAddresses(meta)
        val resolved = if (meta.address.isBlank()) {
            opened.address?.let { meta.copy(address = it) } ?: meta
        } else {
            meta
        }
        if (resolved.address != meta.address && resolved.address.isNotBlank()) {
            runCatching { store.saveMeta(resolved) }
        }
        appliedLink = linkKey(settings.value)
        _state.update {
            it.copy(
                phase = WalletPhase.READY,
                meta = resolved,
                addresses = addresses,
                busy = false,
                error = null,
            )
        }
        engine.startSync()
        resolved.address.takeIf { it.isNotBlank() && ownsKeys }?.let { address ->
            runCatching { onWalletAddress(address) }
        }
        log.info("wallet", "wallet opened (${engine.kind.name.lowercase()})")
    }

    private fun onOpenFailed(failure: WalletEngine.OpenResult.Failed) {
        val message = failure.message ?: when (failure.failure) {
            WalletEngine.Failure.NOT_LOADED ->
                "The wallet engine is not in this build (libshadowcore_wallet.so)."
            WalletEngine.Failure.OPEN_FAILED -> "The engine could not open the wallet file."
            else -> "The engine could not open the wallet."
        }
        _state.update {
            it.copy(phase = WalletTransitions.openFailed(it.phase) ?: it.phase, busy = false, error = message)
        }
        log.warn("wallet", "open failed: ${failure.failure}")
    }

    /** Creates a wallet; [passphrase] becomes the 25th word when it is not blank. */
    suspend fun create(password: String, passphrase: String = ""): Created = operation.withLock {
        WalletPolicy.passwordProblem(password)?.let { return@withLock Created.Failed(it) }
        WalletPolicy.passphraseProblem(passphrase)?.let { return@withLock Created.Failed(it) }
        if (!_state.value.phase.let { it == WalletPhase.NO_WALLET || it == WalletPhase.ERROR }) {
            return@withLock Created.Failed("A wallet is already open.")
        }
        _state.update { it.copy(busy = true, error = null) }
        return@withLock try {
            val meta = build(WalletMeta.DEFAULT_NAME, passphrase = passphrase.isNotBlank())
            val seed = withContext(Dispatchers.IO) { generateWallet(meta, password, passphrase) }
            if (seed == null) {
                _state.update { it.copy(busy = false, error = "The engine could not create the wallet.") }
                Created.Failed("The engine could not create the wallet.")
            } else {
                finishWallet(meta, password, seed)
            }
        } catch (error: Throwable) {
            _state.update { it.copy(busy = false, error = error.message ?: "Wallet creation failed.") }
            Created.Failed(error.message ?: "Wallet creation failed.")
        }
    }

    private suspend fun generateWallet(meta: WalletMeta, password: String, passphrase: String): String? {
        val current = settings.value
        val daemonUser = WalletDaemon.rpcUser(current)
        val daemonPassword = WalletDaemon.rpcPassword(vault, current)
        val trusted = WalletDaemon.trusted(current)
        val request = {
            name: String,
            generate: Boolean,
            restore: WalletEngine.Restore?,
        ->
            WalletEngine.OpenRequest(
                name = name,
                password = password,
                daemon = WalletDaemon.endpoint(current),
                useSsl = WalletDaemon.useSsl(current),
                network = networkOf(meta.network),
                proxy = WalletDaemon.proxy(current),
                daemonUser = daemonUser,
                daemonPassword = daemonPassword,
                trustedDaemon = trusted,
                restore = restore,
                generate = generate,
            )
        }

        if (passphrase.isBlank()) {
            val opened = engine.open(request(meta.name, true, null))
            if (opened !is WalletEngine.OpenResult.Opened) {
                log.warn("wallet", "create failed: ${(opened as? WalletEngine.OpenResult.Failed)?.failure}")
                return null
            }
            return engine.seed()
        }

        // A passphrase is the 25th word, and the shipped create call takes no
        // seed offset. So: create once to obtain a seed, discard that file, then
        // recover the same seed with the offset — the wallet the user can
        // restore later from "24 words + passphrase".
        val temp = "${meta.name}.gen"
        val generated = engine.open(request(temp, true, null))
        if (generated !is WalletEngine.OpenResult.Opened) return null
        val seed25 = engine.seed() ?: run {
            engine.close()
            engine.forgetFiles(temp)
            return null
        }
        engine.close()
        engine.forgetFiles(temp)
        val seed24 = SeedPhrase.words(seed25).take(24).joinToString(" ")
        val recovered = engine.open(
            request(meta.name, false, WalletEngine.Restore(seed24, 0L, passphrase)),
        )
        if (recovered !is WalletEngine.OpenResult.Opened) {
            log.warn("wallet", "passphrase recovery failed: ${(recovered as? WalletEngine.OpenResult.Failed)?.failure}")
            return null
        }
        return (SeedPhrase.words(seed24) + passphrase).joinToString(" ")
    }

    private suspend fun finishWallet(meta: WalletMeta, password: String, seed: String): Created {
        // A fresh read so a created wallet records the tip it started at; a
        // restored wallet keeps the height the user chose.
        engine.refreshSnapshot()
        val snapshot = engine.snapshot.value
        val address = engine.address(0, 0).orEmpty()
        val resolved = meta.copy(
            address = address,
            createdAtEpochMs = clock(),
            restoreHeight = meta.restoreHeight.takeIf { it > 0L }
                ?: snapshot.daemonHeight.takeIf { it > 0L }
                ?: 0L,
        )
        store.savePassword(password)
        store.saveMeta(resolved)
        appliedLink = linkKey(settings.value)
        _state.update {
            it.copy(
                phase = WalletPhase.READY,
                meta = resolved,
                addresses = mapOf(0 to address).filterValues { it.isNotBlank() },
                busy = false,
                error = null,
            )
        }
        engine.startSync()
        address.takeIf { it.isNotBlank() && ownsKeys }?.let { resolvedAddress ->
            runCatching { onWalletAddress(resolvedAddress) }
        }
        log.info("wallet", "wallet created")
        return Created.Ok(seed, resolved)
    }

    /** Restores from a 24/25-word seed; [height] is the block to start scanning. */
    suspend fun restore(
        seedText: String,
        height: Long,
        passphrase: String,
        password: String,
    ): Created = operation.withLock {
        WalletPolicy.passwordProblem(password)?.let { return@withLock Created.Failed(it) }
        WalletPolicy.passphraseProblem(passphrase)?.let { return@withLock Created.Failed(it) }
        val check = SeedPhrase.check(seedText)
        if (!check.ok) {
            return@withLock Created.Failed(
                when (check.problem) {
                    SeedProblem.EMPTY -> "Paste the 25-word seed."
                    SeedProblem.WORD_COUNT -> "A Monero seed is 25 words (24 work too, with the passphrase separate)."
                    SeedProblem.NON_ALPHABETIC -> "Seeds use lowercase letters only."
                    null -> "That seed does not look right."
                },
            )
        }
        val seed = check.words.joinToString(" ")
        _state.update { it.copy(busy = true, error = null) }
        return@withLock try {
            val current = settings.value
            val meta = build(WalletMeta.DEFAULT_NAME, passphrase = passphrase.isNotBlank(), restoreHeight = height)
            val opened = engine.open(
                WalletEngine.OpenRequest(
                    name = meta.name,
                    password = password,
                    daemon = WalletDaemon.endpoint(current),
                    useSsl = WalletDaemon.useSsl(current),
                    network = networkOf(meta.network),
                    proxy = WalletDaemon.proxy(current),
                    daemonUser = WalletDaemon.rpcUser(current),
                    daemonPassword = WalletDaemon.rpcPassword(vault, current),
                    trustedDaemon = WalletDaemon.trusted(current),
                    restore = WalletEngine.Restore(seed, height, passphrase),
                    generate = false,
                    refreshFromHeight = height.takeIf { it > 0L },
                ),
            )
            if (opened !is WalletEngine.OpenResult.Opened) {
                val message = (opened as? WalletEngine.OpenResult.Failed)?.message
                    ?: "The engine rejected the seed or the wallet file."
                _state.update { it.copy(busy = false, error = message) }
                return@withLock Created.Failed(message)
            }
            finishWallet(meta, password, seed)
        } catch (error: Throwable) {
            _state.update { it.copy(busy = false, error = error.message ?: "Restore failed.") }
            Created.Failed(error.message ?: "Restore failed.")
        }
    }

    private fun build(name: String, passphrase: Boolean, restoreHeight: Long = 0L) = WalletMeta(
        name = name,
        network = WalletNetwork.MAINNET,
        passphrase = passphrase,
        restoreHeight = restoreHeight,
    )

    suspend fun closeWallet(): Boolean = operation.withLock {
        engine.close()
        appliedLink = null
        _state.update {
            it.copy(phase = WalletTransitions.closeFinished(it.phase) ?: it.phase, addresses = emptyMap())
        }
        true
    }

    suspend fun markSeedBackedUp() {
        val meta = _state.value.meta ?: return
        val updated = meta.copy(seedBackedUp = true)
        runCatching { store.saveMeta(updated) }
        _state.update { it.copy(meta = updated) }
    }

    // ---------------------------------------------------------------- receive

    private suspend fun loadAddresses(meta: WalletMeta): Map<Int, String> {
        val map = LinkedHashMap<Int, String>()
        meta.subaddresses.sortedBy { it.index }.forEach { entry ->
            val address = engine.address(0, entry.index)
            if (!address.isNullOrBlank()) map[entry.index] = address
        }
        if (map.isEmpty()) {
            engine.address(0, 0)?.let { map[0] = it }
        }
        return map
    }

    suspend fun addSubaddress(label: String): SubaddressResult = operation.withLock {
        val meta = _state.value.meta
        if (meta == null || !engine.isOpen) {
            return@withLock SubaddressResult.Failed("No wallet is open.")
        }
        val clean = label.trim().ifBlank { "Subaddress ${meta.subaddresses.size}" }
        if (meta.subaddresses.any { it.label.equals(clean, ignoreCase = true) }) {
            return@withLock SubaddressResult.Failed("That label is already used.")
        }
        val created = withContext(Dispatchers.IO) { engine.newSubaddress(clean) }
            ?: return@withLock SubaddressResult.Failed("The engine did not return a subaddress.")
        val entry = SubaddressMeta(created.index, clean)
        val updated = meta.copy(subaddresses = (meta.subaddresses + entry).sortedBy { it.index })
        runCatching { store.saveMeta(updated) }
        val address = created.address ?: engine.address(0, created.index)
        _state.update {
            it.copy(
                meta = updated,
                addresses = if (address != null) it.addresses + (created.index to address) else it.addresses,
            )
        }
        SubaddressResult.Ok(entry, address)
    }

    suspend fun subaddressAddress(index: Int): String? = _state.value.addresses[index] ?: engine.address(0, index)

    // ---------------------------------------------------------------- send

    suspend fun quote(
        to: String,
        amountAtomic: Long,
        priority: WalletEngine.Priority,
    ): QuoteResult = operation.withLock {
        if (!engine.isOpen) return@withLock QuoteResult.Failed("No wallet is open.")
        val prepared = engine.prepareSend(to, amountAtomic, priority)
        when (prepared) {
            is WalletEngine.SendPreparation.Ready -> QuoteResult.Ok(prepared.prepared)
            is WalletEngine.SendPreparation.Failed -> QuoteResult.Failed(
                prepared.message ?: "The engine could not build the payment.",
            )
        }
    }

    suspend fun send(prepared: WalletEngine.PreparedSend): SendOutcome = operation.withLock {
        val result = engine.commit(prepared)
        when (result) {
            is WalletEngine.SendResult.Sent -> {
                record(prepared, result.txid, result.feeAtomic, unconfirmed = false)
                log.info("wallet", "payment broadcast, fee ${result.feeAtomic}")
                SendOutcome.Ok(result.txid, result.feeAtomic, _state.value.journal)
            }
            is WalletEngine.SendResult.Unconfirmed -> {
                record(prepared, result.txid, result.feeAtomic, unconfirmed = true)
                log.warn("wallet", "payment may have been sent, the daemon did not confirm it")
                SendOutcome.Unconfirmed(result.txid, result.message, _state.value.journal)
            }
            is WalletEngine.SendResult.Failed -> SendOutcome.Failed(
                result.message ?: "The engine refused to send the payment.",
            )
        }
    }

    private suspend fun record(
        prepared: WalletEngine.PreparedSend,
        txid: String,
        feeAtomic: Long,
        unconfirmed: Boolean,
    ) {
        val record = TxRecord(
            txid = txid,
            direction = TxDirection.SENT,
            amountAtomic = prepared.amountAtomic,
            feeAtomic = feeAtomic,
            createdAtEpochMs = clock(),
            createdHeight = engine.snapshot.value.height,
            counterparty = prepared.to,
            unconfirmed = unconfirmed,
        )
        val journal = runCatching { store.appendJournal(record) }
            .getOrElse { _state.value.journal + record }
        _state.update { it.copy(journal = TxJournalCodec.trim(journal), error = null) }
    }

    suspend fun discard(prepared: WalletEngine.PreparedSend) {
        engine.discard(prepared)
    }

    /**
     * The largest sendable amount: unlocked balance minus the fee the engine
     * quotes for spending it.
     *
     * A quote for the whole balance always fails — the fee is part of the spend —
     * so this reads the fee from a quote for half the balance and subtracts it.
     */
    suspend fun maxSpendable(to: String, priority: WalletEngine.Priority): Long? {
        // Quote against a fresh read, not against whatever the last 1 s poll saw.
        engine.refreshSnapshot()
        val unlocked = engine.snapshot.value.unlocked
        if (unlocked <= 0L || !engine.isOpen) return null
        // Half the balance is always affordable, so this quote never fails on
        // "not enough money"; the fee it reports is the fee the payment pays.
        val fee = engine.estimateFee(to, unlocked / 2L, priority) ?: return null
        var amount = XmrAmount.maxSpendable(unlocked, fee)
        if (amount <= 0L) return 0L
        // One refinement for an engine whose fee did move with the amount.
        engine.estimateFee(to, amount, priority)?.let { refined ->
            amount = XmrAmount.maxSpendable(unlocked, refined).coerceAtMost(amount)
        }
        return amount
    }

    private fun networkOf(network: WalletNetwork): WalletEngine.Network =
        if (network == WalletNetwork.TESTNET) WalletEngine.Network.TESTNET else WalletEngine.Network.MAINNET
}
