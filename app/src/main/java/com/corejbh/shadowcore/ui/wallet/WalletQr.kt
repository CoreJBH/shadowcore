package com.corejbh.shadowcore.ui.wallet

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * A QR code drawn on the device.
 *
 * ZXing's encoder is pure Java, so nothing leaves the phone and no Play Service
 * is involved: the address is rendered straight into an ARGB pixel buffer. The
 * dark modules use the app's background colour instead of pure black, which
 * still scans (the contrast is ~19:1) and looks like the rest of the screen.
 */
object QrEncoder {
    data class Code(val size: Int, val pixels: IntArray) {
        override fun equals(other: Any?): Boolean =
            this === other || (other is Code && other.size == size && other.pixels.contentEquals(pixels))

        override fun hashCode(): Int = 31 * size + pixels.contentHashCode()
    }

    const val DARK = 0xFF0B0E14.toInt()
    const val LIGHT = 0xFFFFFFFF.toInt()

    fun encode(text: String, size: Int = 512): Code? {
        if (text.isBlank() || size <= 0) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.MARGIN to 1,
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.CHARACTER_SET to "UTF-8",
            )
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
            val pixels = IntArray(size * size)
            for (y in 0 until size) {
                for (x in 0 until size) {
                    pixels[y * size + x] = if (matrix.get(x, y)) DARK else LIGHT
                }
            }
            Code(size, pixels)
        }.getOrNull()
    }
}

/** White card with the QR inside, the way a scanner expects to find it. */
@Composable
fun QrImage(text: String, size: Dp = 176.dp, modifier: Modifier = Modifier) {
    val code = remember(text) { QrEncoder.encode(text, QR_PIXELS) }
    Box(
        modifier
            .size(size)
            .background(Color.White, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = remember(code) {
            code?.let {
                Bitmap.createBitmap(it.pixels, it.size, it.size, Bitmap.Config.ARGB_8888).asImageBitmap()
            }
        }
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "Payment address QR code",
                modifier = Modifier.size(size - 12.dp),
            )
        }
    }
}

private const val QR_PIXELS = 512
