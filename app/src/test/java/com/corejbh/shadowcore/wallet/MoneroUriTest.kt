package com.corejbh.shadowcore.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MoneroUriTest {

    private val address = "4" + "A".repeat(94)
    private val subaddress = "8" + "B".repeat(94)

    @Test
    fun readsAPlainAddress() {
        val parts = MoneroUri.parse(address)
        assertNotNull(parts)
        assertEquals(address, parts!!.address)
        assertNull(parts.amountAtomic)
    }

    @Test
    fun readsAmountAndRecipient() {
        val parts = MoneroUri.parse("monero:$address?tx_amount=1.25&recipient_name=Alice")
        assertNotNull(parts)
        assertEquals(address, parts!!.address)
        assertEquals(1_250_000_000_000L, parts.amountAtomic)
        assertEquals("Alice", parts.recipientName)
    }

    @Test
    fun readsASubaddressAndAPaymentId() {
        val id = "0123456789abcdef".repeat(4)
        val parts = MoneroUri.parse("monero://$subaddress?tx_payment_id=$id")
        assertNotNull(parts)
        assertEquals(subaddress, parts!!.address)
        assertEquals(id, parts.paymentId)
    }

    @Test
    fun dropsAnAmountThatDoesNotParse() {
        val parts = MoneroUri.parse("monero:$address?tx_amount=abc")
        assertNotNull(parts)
        assertNull(parts!!.amountAtomic)
    }

    @Test
    fun refusesWhatIsNotAMoneroAddress() {
        assertNull(MoneroUri.parse(""))
        assertNull(MoneroUri.parse("https://example.com"))
        assertNull(MoneroUri.parse("monero:4abc"))
        assertNull(MoneroUri.parse("4" + "0".repeat(94))) // 0 is not base58
    }

    @Test
    fun stripsWhitespaceANewlinePasteLeavesBehind() {
        val pasted = "monero:$address?tx_amount=0.5\n"
        val parts = MoneroUri.parse(pasted)
        assertNotNull(parts)
        assertEquals(500_000_000_000L, parts!!.amountAtomic)
    }
}
