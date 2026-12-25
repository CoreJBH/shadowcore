package com.corejbh.shadowcore.wallet

import com.corejbh.shadowcore.data.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Keeps the WALLET -> MINE link alive.
 *
 * The rule is small enough to state in one line: while the payout address is in
 * AUTO mode and the wallet has an address, the payout address is that address.
 * A simulated wallet has none to offer: nobody holds the key to what it shows.
 * It is a separate object so the rule can be tested with two flows and a fake
 * writer, and so the wallet, MINE and SETTINGS can all stay unaware of each
 * other.
 */
class WalletLinker(
    private val settings: StateFlow<AppSettings>,
    private val wallet: StateFlow<WalletRepository.Model>,
    private val writePoolWallet: suspend (String) -> Unit,
    private val scope: CoroutineScope,
) {
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            combine(settings, wallet) { current, model ->
                Triple(
                    current.poolWalletAuto,
                    model.payoutAddress,
                    current.walletAddress,
                )
            }.collect { (auto, walletAddress, stored) ->
                val linked = walletAddress?.trim().orEmpty()
                if (auto && linked.isNotEmpty() && linked != stored.trim()) {
                    writePoolWallet(linked)
                }
            }
        }
    }
}
