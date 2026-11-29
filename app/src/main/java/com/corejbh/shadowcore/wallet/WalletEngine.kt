package com.corejbh.shadowcore.wallet

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The Monero wallet engine, Kotlin side.
 *
 * Native side: `libshadowcore_wallet.so` (our JNI shim) -> `libmonero_wallet2_api_c.so`
 * (monero_c). Rules the native layer depends on:
 *
 *  - one wallet handle at a time, and every native call goes through [lock]
 *    (wallet2 is not thread safe);
 *  - blocking calls (create/recover/open/createTransaction/refresh) run on
 *    `Dispatchers.IO`;
 *  - the seed and the wallet password never reach a log; the wallet file is
 *    encrypted by the same password;
 *  - a `PendingTransaction` is not a GC object: every path that creates one
 *    disposes it exactly once.
 */
class WalletEngine(
    val layout: WalletLayout,
    private val io: CoroutineScope,
    val backend: WalletBackend = NativeWalletBackend(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Wallet file layout: `<filesDir>/wallet/<name>.keys|.cache` plus the cache dir. */
    data class WalletLayout(val walletDir: File, val backgroundCacheDir: File) {
        fun keysPath(name: String): String = File(walletDir, walletName(name)).absolutePath

        companion object {
            /**
             * A wallet name is a file name. The engine appends `.keys`, so a name
             * from the vault must not be able to walk out of the wallet directory.
             */
            fun walletName(name: String): String {
                val trimmed = name.trim()
                if (trimmed.isEmpty() ||
                    trimmed.contains('/') ||
                    trimmed.contains('\\') ||
                    trimmed.contains("..")
                ) {
                    return WalletMeta.DEFAULT_NAME
                }
                return trimmed
                    .filter { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }
                    .trim('.')
                    .ifBlank { WalletMeta.DEFAULT_NAME }
            }
        }
    }

    enum class Network(val jniValue: Int) {
        MAINNET(0),
        TESTNET(1),
    }

    /** Mirrors `Monero::Wallet::Status` in wallet2_api.h. */
    enum class Status(val jniValue: Int) {
        OK(0),
        ERROR(1),
        CRITICAL(2),
        UNKNOWN(-1),
        ;

        companion object {
            fun of(value: Int): Status = entries.firstOrNull { it.jniValue == value } ?: UNKNOWN
        }
    }

    /** `PendingTransaction::Priority`, with the names the SEND sheet shows. */
    enum class Priority(val jniValue: Int, val label: String) {
        DEFAULT(0, "Normal"),
        LOW(1, "Slow"),
        MEDIUM(2, "Normal"),
        HIGH(3, "Fast"),
    }

    /** The seven fields the 1 s pull loop reads; nothing else is polled. */
    data class Snapshot(
        val status: Status = Status.UNKNOWN,
        val connected: Boolean = false,
        val height: Long = 0,
        val daemonHeight: Long = 0,
        val balance: Long = 0,
        val unlocked: Long = 0,
        val syncing: Boolean = false,
    ) {
        val progress: Float
            get() = if (daemonHeight <= 0L) 0f else (height.toFloat() / daemonHeight).coerceIn(0f, 1f)

        val synced: Boolean
            get() = daemonHeight > 0L && height >= daemonHeight

        val percent: Int
            get() = (progress * 100f).toInt().coerceIn(0, 100)
    }

    /** Why an engine call did not produce a wallet, a quote or a transaction. */
    enum class Failure {
        NOT_LOADED,
        CREATE_FAILED,
        OPEN_FAILED,
        RECOVER_FAILED,
        WALLET_CLOSED,
        TRANSACTION_FAILED,
        QUOTE_EXPIRED,
        NOT_ENOUGH,
        BUSY,
    }

    data class Restore(
        val mnemonic: String,
        val height: Long,
        val seedOffset: String = "",
    ) {
        companion object {
            /** Start a day of blocks early: reorgs and a clock that is off. */
            fun forMonth(mnemonic: String, year: Int, month: Int): Restore =
                Restore(mnemonic, RestoreHeights.withMargin(RestoreHeights.forMonth(year, month)))
        }
    }

    data class OpenRequest(
        val name: String,
        val password: String,
        val daemon: String,
        val useSsl: Boolean,
        val network: Network = Network.MAINNET,
        val proxy: String = "",
        val restore: Restore? = null,
        val generate: Boolean = false,
        val refreshFromHeight: Long? = null,
    )

    sealed interface OpenResult {
        data class Opened(val generation: Int, val address: String?) : OpenResult
        data class Failed(val failure: Failure, val message: String?) : OpenResult
    }

    /**
     * A quoted payment whose `PendingTransaction` is still alive, so the fee the
     * user approves is the fee the engine commits — the engine has no
     * `estimateTransactionFee` export, and re-creating the transaction at commit
     * time could quote a different fee.
     *
     * [id] is this engine's own monotonic quote number, not the native handle:
     * the handle is a heap address that the allocator reuses as soon as a
     * previous quote is disposed, so a stale [PreparedSend] still holding the old
     * address must never be able to reach the quote that took its place.
     */
    data class PreparedSend(
        val id: Long,
        val to: String,
        val amountAtomic: Long,
        val feeAtomic: Long,
        val priority: Priority,
        val generation: Int,
        val expiresAtEpochMs: Long,
    ) {
        val totalAtomic: Long get() = amountAtomic + feeAtomic
    }

    /** A live quote: the value the UI holds, plus the native handle behind it. */
    private data class LiveQuote(val send: PreparedSend, val handle: Long)

    sealed interface SendPreparation {
        data class Ready(val prepared: PreparedSend) : SendPreparation
        data class Failed(val failure: Failure, val message: String?) : SendPreparation
    }

    sealed interface SendResult {
        data class Sent(val txid: String, val feeAtomic: Long) : SendResult
        data class Failed(val failure: Failure, val message: String?) : SendResult
    }

    data class NewSubaddress(val index: Int, val address: String?)

    val kind: BackendKind get() = backend.kind

    /** True when the engine `.so` files are not in this build and the SIM stands in. */
    val nativePending: Boolean get() = backend.kind == BackendKind.SIMULATED && !NativeWallet.available

    val loadFailure: String? get() = if (backend.kind == BackendKind.SIMULATED) NativeWallet.loadFailure else null

    private val lock = Mutex()

    // Read from other threads by [isOpen] and by the UI's quick checks; every
    // write happens under [lock], and @Volatile makes those writes visible.
    @Volatile
    private var manager: Long = 0L

    @Volatile
    private var wallet: Long = 0L

    @Volatile
    private var generation: Int = 0

    /** Live quotes, keyed by quote id (see [PreparedSend.id]). */
    private var quoteSeq: Long = 0L
    private val prepared = HashMap<Long, LiveQuote>()

    private val _snapshot = MutableStateFlow(Snapshot())
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()

    private var pollJob: Job? = null
    private var checkpointJob: Job? = null

    val isOpen: Boolean get() = wallet != 0L

    // ---------------------------------------------------------------- open/close

    suspend fun walletExists(name: String): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (manager == 0L) manager = backend.createManager()
            manager != 0L && backend.walletExists(manager, layout.keysPath(name))
        }
    }

    suspend fun open(request: OpenRequest): OpenResult = withContext(Dispatchers.IO) {
        lock.withLock {
            openLocked(request)
        }
    }

    private fun openLocked(request: OpenRequest): OpenResult {
        if (wallet != 0L) closeLocked(store = true)
        layout.walletDir.mkdirs()
        layout.backgroundCacheDir.mkdirs()
        if (manager == 0L) manager = backend.createManager()
        if (manager == 0L) {
            return OpenResult.Failed(
                if (backend.kind == BackendKind.NATIVE) Failure.NOT_LOADED else Failure.CREATE_FAILED,
                backend.managerError(0L) ?: NativeWallet.loadFailure ?: "the engine returned no manager",
            )
        }
        val path = layout.keysPath(request.name)
        val handle = when {
            request.restore != null -> backend.recoverWallet(
                manager, path, request.password, request.restore.mnemonic,
                request.network.jniValue, request.restore.height, request.restore.seedOffset,
            )
            request.generate -> backend.createWallet(
                manager, path, request.password, "English", request.network.jniValue,
            )
            else -> backend.openWallet(manager, path, request.password, request.network.jniValue)
        }
        if (handle == 0L) {
            val reason = backend.managerError(manager) ?: "the engine returned no wallet handle"
            val failure = when {
                request.restore != null -> Failure.RECOVER_FAILED
                request.generate -> Failure.CREATE_FAILED
                else -> Failure.OPEN_FAILED
            }
            return OpenResult.Failed(failure, reason)
        }
        wallet = handle
        generation += 1
        backend.initNetwork(
            handle, request.daemon, "", "", request.useSsl,
            lightWallet = true, proxyAddress = request.proxy,
        )
        backend.setTrustedDaemon(handle, true)
        // The app drives refresh itself; a cached background sync would keep a
        // second wallet copy and a second password on disk.
        backend.setupBackgroundSync(handle, 0, "", null)
        request.refreshFromHeight?.takeIf { it > 0L }?.let { backend.setRefreshFromHeight(handle, it) }
        startCheckpointLoop()
        return OpenResult.Opened(generation, backend.address(handle, 0, 0))
    }

    suspend fun close() = withContext(Dispatchers.IO) {
        lock.withLock { closeLocked(store = true) }
    }

    private fun closeLocked(store: Boolean) {
        stopLoops()
        prepared.values.forEach { backend.disposeTransaction(it.handle) }
        prepared.clear()
        if (wallet != 0L) {
            backend.closeWallet(manager, wallet, store)
            wallet = 0L
        }
        _snapshot.value = Snapshot()
    }

    // ---------------------------------------------------------------- sync

    /**
     * Starts the engine's scan thread. `Wallet_startRefresh` is a native call
     * like any other: wallet2 is not thread safe, so it runs inside [lock] and
     * off the main thread, exactly like the calls it will overlap with.
     */
    suspend fun startSync() = withContext(Dispatchers.IO) {
        lock.withLock {
            val handle = wallet
            if (handle == 0L) return@withLock
            backend.startRefresh(handle)
            startPolling()
        }
    }

    suspend fun pauseSync() = withContext(Dispatchers.IO) {
        lock.withLock {
            val handle = wallet
            if (handle != 0L) backend.pauseRefresh(handle)
        }
    }    /**
     * Re-points an open wallet at another daemon or proxy.
     *
     * Used by the NODE <-> WALLET link: when the NODE tab changes its node or a
     * Tor toggle flips, the wallet session re-inits against the new endpoint
     * without closing the wallet file or losing the scan.
     */
    suspend fun reconnect(daemon: String, useSsl: Boolean, proxy: String): Boolean =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val handle = wallet
                if (handle == 0L) return@withLock false
                val ok = backend.initNetwork(handle, daemon, "", "", useSsl, lightWallet = true, proxyAddress = proxy)
                backend.setTrustedDaemon(handle, true)
                backend.startRefresh(handle)
                ok
            }
        }

    /** One blocking refresh, for the pull-to-refresh button. */
    suspend fun refreshNow(): Boolean = withContext(Dispatchers.IO) {
        lock.withLock { wallet.takeIf { it != 0L }?.let { backend.refresh(it) } ?: false }
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = io.launch {
            while (isActive) {
                runCatching { refreshSnapshot() }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    suspend fun refreshSnapshot() = withContext(Dispatchers.IO) {
        lock.withLock {
            val handle = wallet
            if (handle == 0L) return@withLock
            val height = backend.blockChainHeight(handle)
            val daemon = backend.daemonHeight(handle)
            _snapshot.value = Snapshot(
                status = Status.of(backend.status(handle)),
                connected = backend.connected(handle),
                height = height,
                daemonHeight = daemon,
                balance = backend.balance(handle, 0),
                unlocked = backend.unlockedBalance(handle, 0),
                syncing = daemon > 0L && height < daemon,
            )
        }
    }

    /** Store the wallet every 45 s while the engine scans: the LMK can kill it. */
    private fun startCheckpointLoop() {
        checkpointJob?.cancel()
        checkpointJob = io.launch {
            while (isActive) {
                delay(CHECKPOINT_INTERVAL_MS)
                withContext(Dispatchers.IO) {
                    lock.withLock { if (wallet != 0L) backend.store(wallet, "") }
                }
            }
        }
    }

    private fun stopLoops() {
        pollJob?.cancel()
        pollJob = null
        checkpointJob?.cancel()
        checkpointJob = null
    }

    // ---------------------------------------------------------------- queries

    suspend fun address(account: Int = 0, index: Int = 0): String? = withContext(Dispatchers.IO) {
        lock.withLock { wallet.takeIf { it != 0L }?.let { backend.address(it, account, index) } }
    }

    /** For the backup screen only; the caller must not log or store the result. */
    suspend fun seed(): String? = withContext(Dispatchers.IO) {
        lock.withLock { wallet.takeIf { it != 0L }?.let { backend.seed(it, "") } }
    }

    suspend fun newSubaddress(label: String, account: Int = 0): NewSubaddress? = withContext(Dispatchers.IO) {
        lock.withLock {
            val handle = wallet
            if (handle == 0L) return@withLock null
            backend.addSubaddress(handle, account, label)
            val index = (0..MAX_SUBADDRESS_SCAN).firstOrNull { i ->
                backend.subaddressLabel(handle, account, i) == label
            } ?: return@withLock null
            NewSubaddress(index, backend.address(handle, account, index))
        }
    }

    suspend fun subaddressLabel(index: Int, account: Int = 0): String? = withContext(Dispatchers.IO) {
        lock.withLock { wallet.takeIf { it != 0L }?.let { backend.subaddressLabel(it, account, index) } }
    }

    suspend fun setProxy(proxyAddress: String): Boolean = withContext(Dispatchers.IO) {
        lock.withLock { wallet.takeIf { it != 0L }?.let { backend.setProxy(it, proxyAddress) } ?: false }
    }

    /**
     * Best-effort removal of a throwaway wallet's files. Used by the
     * create-with-passphrase step, where a seed is generated once and the file
     * it lived in has to go before the real wallet takes the name. Only files
     * the engine wrote for that exact name are touched, and only while closed.
     */
    suspend fun forgetFiles(name: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (wallet != 0L) return@withLock
            val safe = WalletLayout.walletName(name)
            WALLET_FILE_SUFFIXES.forEach { suffix ->
                File(layout.walletDir, "$safe$suffix").takeIf { it.isFile }?.delete()
            }
        }
        Unit
    }

    // ---------------------------------------------------------------- send

    /**
     * Quotes a payment: `createTransaction` -> `fee`, and the pending handle is
     * kept until [commit] or [discard]. This is the engine's only fee API — the
     * build has no `estimateTransactionFee` export.
     */
    suspend fun prepareSend(
        to: String,
        amountAtomic: Long,
        priority: Priority = Priority.DEFAULT,
    ): SendPreparation = withContext(Dispatchers.IO) {
        lock.withLock { prepareLocked(to, amountAtomic, priority) }
    }

    private fun prepareLocked(to: String, amountAtomic: Long, priority: Priority): SendPreparation {
        val handle = wallet
        if (handle == 0L) return SendPreparation.Failed(Failure.WALLET_CLOSED, "No wallet is open.")
        if (prepared.size >= MAX_PREPARED) {
            return SendPreparation.Failed(Failure.BUSY, "Another payment is waiting for confirmation.")
        }
        val pending = backend.createTransaction(handle, to, "", amountAtomic, priority.jniValue, 0)
        if (pending == 0L) {
            return SendPreparation.Failed(Failure.TRANSACTION_FAILED, backend.error(handle))
        }
        val status = Status.of(backend.pendingStatus(pending))
        if (status != Status.OK) {
            val message = backend.pendingError(pending)
            backend.disposeTransaction(pending)
            return SendPreparation.Failed(Failure.TRANSACTION_FAILED, message)
        }
        val fee = backend.pendingFee(pending)
        if (fee <= 0L) {
            val message = backend.pendingError(pending)
            backend.disposeTransaction(pending)
            return SendPreparation.Failed(Failure.TRANSACTION_FAILED, message ?: "The engine quoted no fee.")
        }
        val send = PreparedSend(
            id = ++quoteSeq,
            to = to,
            amountAtomic = amountAtomic,
            feeAtomic = fee,
            priority = priority,
            generation = generation,
            expiresAtEpochMs = clock() + QUOTE_TTL_MS,
        )
        prepared[send.id] = LiveQuote(send, pending)
        return SendPreparation.Ready(send)
    }

    /** Broadcasts a quote the user approved. The handle is disposed on every path. */
    suspend fun commit(preparedSend: PreparedSend): SendResult = withContext(Dispatchers.IO) {
        lock.withLock { commitLocked(preparedSend) }
    }

    private fun commitLocked(send: PreparedSend): SendResult {
        if (send.generation != generation || wallet == 0L) {
            prepared.remove(send.id)?.let { backend.disposeTransaction(it.handle) }
            return SendResult.Failed(Failure.WALLET_CLOSED, "The wallet closed before the payment was confirmed.")
        }
        val live = prepared.remove(send.id)
            ?: return SendResult.Failed(Failure.QUOTE_EXPIRED, "This quote was already used or released.")
        val handle = live.handle
        return try {
            when {
                clock() > send.expiresAtEpochMs ->
                    SendResult.Failed(Failure.QUOTE_EXPIRED, "The quote expired. Review the payment again.")

                Status.of(backend.pendingStatus(handle)) != Status.OK ->
                    SendResult.Failed(Failure.TRANSACTION_FAILED, backend.pendingError(handle))

                !backend.pendingCommit(handle) ->
                    SendResult.Failed(
                        Failure.TRANSACTION_FAILED,
                        backend.pendingError(handle) ?: "The engine refused to commit the payment.",
                    )

                else -> {
                    val txid = backend.pendingTxid(handle).orEmpty()
                    if (txid.isBlank()) {
                        SendResult.Failed(Failure.TRANSACTION_FAILED, "The engine committed without a txid.")
                    } else {
                        SendResult.Sent(txid, send.feeAtomic)
                    }
                }
            }
        } finally {
            backend.disposeTransaction(handle)
        }
    }

    /** Releases a quote the user backed out of. */
    suspend fun discard(send: PreparedSend) = withContext(Dispatchers.IO) {
        lock.withLock {
            prepared.remove(send.id)?.let { backend.disposeTransaction(it.handle) }
        }
        Unit
    }

    /** create -> fee -> dispose, for a preview with no intent to send. */
    suspend fun estimateFee(to: String, amountAtomic: Long, priority: Priority = Priority.DEFAULT): Long? =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val handle = wallet
                if (handle == 0L) return@withLock null
                val pending = backend.createTransaction(handle, to, "", amountAtomic, priority.jniValue, 0)
                if (pending == 0L) return@withLock null
                try {
                    if (Status.of(backend.pendingStatus(pending)) != Status.OK) null
                    else backend.pendingFee(pending).takeIf { it > 0L }
                } finally {
                    backend.disposeTransaction(pending)
                }
            }
        }

    companion object {
        const val POLL_INTERVAL_MS = 1_000L
        const val CHECKPOINT_INTERVAL_MS = 45_000L
        const val QUOTE_TTL_MS = 10 * 60_000L
        const val MAX_PREPARED = 2
        const val MAX_SUBADDRESS_SCAN = 20
        val WALLET_FILE_SUFFIXES = listOf(".keys", ".cache", ".address.txt", ".keys.bak")
    }
}
