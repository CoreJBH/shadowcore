package com.corejbh.shadowcore.wallet

/**
 * Where the WALLET tab stands, separated from the coroutine that moves it so the
 * rules can be tested without Android, a chain or a native library.
 *
 * NO_WALLET --create/restore/open--> OPENING --ok--> READY
 *                                        \--fail--> ERROR
 * READY --close--> NO_WALLET
 *
 * There is deliberately no LOCKED phase: the wallet password is held in the
 * Keystore-backed vault, so opening the tab opens the wallet. The seed itself is
 * still behind an explicit reveal.
 */
enum class WalletPhase { NO_WALLET, OPENING, READY, ERROR }

object WalletTransitions {
    private val canStart = setOf(WalletPhase.NO_WALLET, WalletPhase.ERROR)

    fun openRequested(current: WalletPhase): WalletPhase? =
        if (current in canStart) WalletPhase.OPENING else null

    fun openSucceeded(current: WalletPhase): WalletPhase? =
        if (current == WalletPhase.OPENING) WalletPhase.READY else null

    fun openFailed(current: WalletPhase): WalletPhase? =
        if (current == WalletPhase.OPENING) WalletPhase.ERROR else null

    fun closeFinished(current: WalletPhase): WalletPhase? =
        if (current == WalletPhase.READY || current == WalletPhase.ERROR) WalletPhase.NO_WALLET else null

    /** A failure while already open does not throw the wallet away. */
    fun operationFailed(current: WalletPhase): WalletPhase = current
}
