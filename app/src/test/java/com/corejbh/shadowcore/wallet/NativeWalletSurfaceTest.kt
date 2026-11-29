package com.corejbh.shadowcore.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * The JNI surface is a contract with `libshadowcore_wallet.so`: the C symbols
 * are named after these methods, so a rename is a runtime linker failure.
 */
class NativeWalletSurfaceTest {

    private val expected = setOf(
        // engine / manager
        "nativeEngineInfo", "nativeCreateManager", "nativeManagerError", "nativeWalletExists",
        // create / recover / open
        "nativeCreateWallet", "nativeRecoverWallet", "nativeOpenWallet", "nativeCloseWallet",
        "nativeStore", "nativeError",
        // network
        "nativeInitNetwork", "nativeSetProxy", "nativeSetTrustedDaemon", "nativeSetupBackgroundSync",
        // sync / snapshot
        "nativeSetRefreshFromHeight", "nativeStartRefresh", "nativePauseRefresh", "nativeRefresh",
        "nativeStatus", "nativeConnected", "nativeBlockChainHeight", "nativeDaemonHeight",
        // keys / address / balance
        "nativeSeed", "nativeAddress", "nativeAddressValid", "nativeBalance",
        "nativeUnlockedBalance", "nativeAddSubaddress", "nativeSubaddressLabel", "nativeNumSubaddresses",
        // send
        "nativeCreateTransaction", "nativePendingStatus", "nativePendingFee", "nativePendingAmount",
        "nativePendingTxid", "nativePendingError", "nativePendingCommit", "nativeDisposeTransaction",
    )

    @Test
    fun theContractIsThirtyEightNativeFunctions() {
        val natives = NativeWallet::class.java.declaredMethods
            .filter { it.name.startsWith("native") && Modifier.isNative(it.modifiers) }
            .map { it.name }
            .toSet()
        assertEquals(38, natives.size)
        assertEquals(expected, natives)
    }

    @Test
    fun aBuildWithoutTheLibrariesReportsTheReasonAndNeverThrows() {
        // On the JVM there is no arm64 .so: the loader says so instead of
        // throwing UnsatisfiedLinkError into the UI.
        assertFalse(NativeWallet.available)
        assertNotNull(NativeWallet.loadFailure)
        assertEquals("monero_wallet2_api_c", NativeWallet.ENGINE_LIB)
        assertEquals("shadowcore_wallet", NativeWallet.SHIM_LIB)
    }

    @Test
    fun theNativeBackendDegradesInsteadOfCrashing() {
        val backend = NativeWalletBackend()
        assertEquals(BackendKind.NATIVE, backend.kind)
        assertEquals(0L, backend.createManager())
        assertTrue(backend.status(1L) != 0)
        assertFalse(backend.connected(1L))
        assertNotNull(backend.failure)
    }

    @Test
    fun theSimulatedBackendIsAlwaysAvailable() {
        val backend = SimulatedWalletBackend()
        assertEquals(BackendKind.SIMULATED, backend.kind)
        assertTrue(backend.engineInfo.contains("simulated"))
        val manager = backend.createManager()
        assertTrue(manager != 0L)
    }
}
