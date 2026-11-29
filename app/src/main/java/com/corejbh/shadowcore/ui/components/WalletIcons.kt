package com.corejbh.shadowcore.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Which arrow a wallet action or an activity row draws. */
enum class WalletGlyph { Receive, Send, Copy, Plus, Qr, Filter, Close, Shield }

/**
 * The 24-unit line glyphs the WALLET tab uses, drawn on a canvas so they carry
 * the same 1.7-unit stroke as the navigation icons.
 */
@Composable
fun WalletGlyphIcon(
    glyph: WalletGlyph,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    Canvas(modifier.size(size)) {
        val unit = this.size.minDimension / 24f
        scale(unit, pivot = Offset.Zero) {
            when (glyph) {
                WalletGlyph.Receive -> drawArrowDown(color)
                WalletGlyph.Send -> drawArrowUp(color)
                WalletGlyph.Copy -> drawCopy(color)
                WalletGlyph.Plus -> drawPlus(color)
                WalletGlyph.Qr -> drawQr(color)
                WalletGlyph.Filter -> drawFilter(color)
                WalletGlyph.Close -> drawClose(color)
                WalletGlyph.Shield -> drawShield(color)
            }
        }
    }
}

private fun DrawScope.drawArrowDown(color: Color) {
    val stroke = 1.8f
    drawLine(color, Offset(12f, 4.4f), Offset(12f, 16.2f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(7.4f, 11.8f), Offset(12f, 16.4f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(16.6f, 11.8f), Offset(12f, 16.4f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(5.4f, 19.6f), Offset(18.6f, 19.6f), strokeWidth = stroke, cap = StrokeCap.Round)
}

private fun DrawScope.drawArrowUp(color: Color) {
    val stroke = 1.8f
    drawLine(color, Offset(12f, 19.6f), Offset(12f, 7.8f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(7.4f, 12.2f), Offset(12f, 7.6f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(16.6f, 12.2f), Offset(12f, 7.6f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(5.4f, 4.4f), Offset(18.6f, 4.4f), strokeWidth = stroke, cap = StrokeCap.Round)
}

private fun DrawScope.drawCopy(color: Color) {
    val stroke = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val back = Path().apply {
        moveTo(8.6f, 3.6f)
        lineTo(19.4f, 3.6f)
        lineTo(19.4f, 14.4f)
    }
    val front = Path().apply {
        moveTo(15.4f, 8.2f)
        lineTo(4.6f, 8.2f)
        lineTo(4.6f, 19.4f)
        lineTo(15.4f, 19.4f)
        close()
    }
    drawPath(back, color, style = stroke)
    drawPath(front, color.copy(alpha = 0.14f))
    drawPath(front, color, style = stroke)
}

private fun DrawScope.drawPlus(color: Color) {
    val stroke = 1.9f
    drawLine(color, Offset(12f, 5.6f), Offset(12f, 18.4f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(5.6f, 12f), Offset(18.4f, 12f), strokeWidth = stroke, cap = StrokeCap.Round)
}

private fun DrawScope.drawQr(color: Color) {
    val stroke = 1.7f
    fun frame(left: Float, top: Float) {
        drawRoundRect(
            color = color,
            topLeft = Offset(left, top),
            size = Size(6.4f, 6.4f),
            cornerRadius = CornerRadius(1.4f),
            style = Stroke(stroke),
        )
    }
    frame(3.6f, 3.6f)
    frame(14f, 3.6f)
    frame(3.6f, 14f)
    drawRect(color, topLeft = Offset(15.4f, 15.4f), size = Size(2.4f, 2.4f))
    drawRect(color, topLeft = Offset(18.6f, 18.6f), size = Size(1.8f, 1.8f))
    drawRect(color, topLeft = Offset(15.2f, 19.6f), size = Size(1.8f, 1.8f))
}

private fun DrawScope.drawFilter(color: Color) {
    val stroke = 1.7f
    drawLine(color, Offset(4f, 8f), Offset(20f, 8f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(4f, 16f), Offset(20f, 16f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawCircle(color, radius = 2.2f, center = Offset(9f, 8f))
    drawCircle(color, radius = 2.2f, center = Offset(15.4f, 16f))
}

private fun DrawScope.drawClose(color: Color) {
    val stroke = 1.8f
    drawLine(color, Offset(6.4f, 6.4f), Offset(17.6f, 17.6f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(17.6f, 6.4f), Offset(6.4f, 17.6f), strokeWidth = stroke, cap = StrokeCap.Round)
}

private fun DrawScope.drawShield(color: Color) {
    val stroke = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val path = Path().apply {
        moveTo(12f, 3.4f)
        lineTo(19.4f, 6.4f)
        lineTo(19.4f, 12.2f)
        quadraticBezierTo(19.4f, 18.2f, 12f, 20.8f)
        quadraticBezierTo(4.6f, 18.2f, 4.6f, 12.2f)
        lineTo(4.6f, 6.4f)
        close()
    }
    drawPath(path, color.copy(alpha = 0.12f))
    drawPath(path, color, style = stroke)
}
