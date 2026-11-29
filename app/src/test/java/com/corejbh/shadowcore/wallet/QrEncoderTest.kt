package com.corejbh.shadowcore.wallet

import com.corejbh.shadowcore.ui.wallet.QrEncoder
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrEncoderTest {

    private val address = "4" + "A".repeat(94)

    @Test
    fun aMoneroAddressSurvivesTheRoundTrip() {
        val code = QrEncoder.encode(address)
        assertNotNull(code)
        assertEquals(512, code!!.size)
        assertEquals(512 * 512, code.pixels.size)

        val result = QRCodeReader().decode(
            BinaryBitmap(HybridBinarizer(RGBLuminanceSource(code.size, code.size, code.pixels))),
        )
        assertEquals(address, result.text)
    }

    @Test
    fun aPaymentUriSurvivesTheRoundTrip() {
        val uri = "monero:$address?tx_amount=1.25"
        val code = QrEncoder.encode(uri)!!
        val result = QRCodeReader().decode(
            BinaryBitmap(HybridBinarizer(RGBLuminanceSource(code.size, code.size, code.pixels))),
        )
        assertEquals(uri, result.text)
    }

    @Test
    fun theDarkModulesUseTheAppBackgroundInsteadOfPureBlack() {
        val code = QrEncoder.encode(address)!!
        assertTrue(code.pixels.contains(QrEncoder.DARK))
        assertTrue(code.pixels.contains(QrEncoder.LIGHT))
        // Every pixel is either the dark or the light tone, never transparent.
        assertTrue(code.pixels.all { it == QrEncoder.DARK || it == QrEncoder.LIGHT })
    }

    @Test
    fun blankTextIsNoCodeRatherThanAnEmptyImage() {
        assertNull(QrEncoder.encode(""))
        assertNull(QrEncoder.encode("   "))
        assertNull(QrEncoder.encode("x", size = 0))
    }
}
