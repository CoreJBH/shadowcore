package com.corejbh.shadowcore.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WalletStateTest {

    @Test
    fun aWalletStartsEmptyAndOnlyOpensOnce() {
        assertEquals(WalletPhase.OPENING, WalletTransitions.openRequested(WalletPhase.NO_WALLET))
        assertEquals(WalletPhase.OPENING, WalletTransitions.openRequested(WalletPhase.ERROR))
        assertNull(WalletTransitions.openRequested(WalletPhase.OPENING))
        assertNull(WalletTransitions.openRequested(WalletPhase.READY))
    }

    @Test
    fun openingEndsInReadyOrError() {
        assertEquals(WalletPhase.READY, WalletTransitions.openSucceeded(WalletPhase.OPENING))
        assertEquals(WalletPhase.ERROR, WalletTransitions.openFailed(WalletPhase.OPENING))
        assertNull(WalletTransitions.openSucceeded(WalletPhase.READY))
        assertNull(WalletTransitions.openFailed(WalletPhase.NO_WALLET))
    }

    @Test
    fun closingReturnsToTheEmptyState() {
        assertEquals(WalletPhase.NO_WALLET, WalletTransitions.closeFinished(WalletPhase.READY))
        assertEquals(WalletPhase.NO_WALLET, WalletTransitions.closeFinished(WalletPhase.ERROR))
        assertNull(WalletTransitions.closeFinished(WalletPhase.NO_WALLET))
    }

    @Test
    fun aFailureWhileOpenDoesNotCloseTheWallet() {
        assertEquals(WalletPhase.READY, WalletTransitions.operationFailed(WalletPhase.READY))
    }

    @Test
    fun theWalletPasswordPolicyIsStated() {
        assertEquals("Choose a wallet password.", WalletPolicy.passwordProblem(""))
        assertEquals("Use at least 8 characters.", WalletPolicy.passwordProblem("short"))
        assertEquals("A digits-only password is too weak for a wallet file.", WalletPolicy.passwordProblem("12345678"))
        assertNull(WalletPolicy.passwordProblem("shadowcore-2026"))
    }

    @Test
    fun aWalletNameCannotWalkOutOfItsDirectory() {
        assertEquals("shadowcore", WalletEngine.WalletLayout.walletName("../../etc/passwd"))
        assertEquals("shadowcore", WalletEngine.WalletLayout.walletName("../.."))
        assertEquals("shadowcore", WalletEngine.WalletLayout.walletName(""))
        assertEquals("shadowcore", WalletEngine.WalletLayout.walletName("a/b"))
        assertEquals("shadowcore.gen", WalletEngine.WalletLayout.walletName("shadowcore.gen"))
        assertEquals("shadowcore-2", WalletEngine.WalletLayout.walletName("shadowcore-2"))
        assertEquals("shadowcore", WalletEngine.WalletLayout.walletName("..."))
    }
}
