package com.corejbh.shadowcore.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import com.corejbh.shadowcore.ui.theme.Orange
import com.corejbh.shadowcore.ui.theme.OrangeHi

/**
 * The 5-minute hashrate line of the mockups: a soft orange glow, a 1.4dp line
 * and the gradient wash under it. The line is a Catmull-Rom curve so a phone's
 * noisy hashrate does not look like a bar chart.
 *
 * [values] are drawn left to right; when only a few samples exist the line grows
 * from the right edge, the way a live buffer fills.
 */
@Composable
fun Sparkline(
    values: List<Double>,
    modifier: Modifier = Modifier,
    color: Color = Orange,
    fill: Boolean = true,
    strokeWidth: Float = 1.4f,
    glow: Boolean = true,
    floorAtZero: Boolean = false,
) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val min = if (floorAtZero) 0.0 else values.min()
        val max = values.max()
        val range = (max - min).takeIf { it > 1e-9 } ?: 1.0
        val padY = size.height * 0.10f
        val usableH = size.height - padY * 2f

        fun px(index: Int): Float = size.width * index / (values.size - 1).toFloat()
        fun py(value: Double): Float =
            (padY + usableH * (1.0 - ((value - min) / range))).toFloat()

        val points = values.mapIndexed { index, value -> Offset(px(index), py(value)) }
        val line = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 0 until points.size - 1) {
                val p0 = points[if (i == 0) 0 else i - 1]
                val p1 = points[i]
                val p2 = points[i + 1]
                val p3 = points[if (i + 2 > points.lastIndex) points.lastIndex else i + 2]
                val c1 = Offset(p1.x + (p2.x - p0.x) / 6f, p1.y + (p2.y - p0.y) / 6f)
                val c2 = Offset(p2.x - (p3.x - p1.x) / 6f, p2.y - (p3.y - p1.y) / 6f)
                cubicTo(c1.x, c1.y, c2.x, c2.y, p2.x, p2.y)
            }
        }

        if (fill) {
            val wash = Path().apply {
                addPath(line)
                lineTo(points.last().x, size.height)
                lineTo(points.first().x, size.height)
                close()
            }
            drawPath(
                wash,
                brush = Brush.verticalGradient(
                    colors = listOf(color.copy(alpha = 0.26f), color.copy(alpha = 0.10f), Color.Transparent),
                    startY = 0f,
                    endY = size.height,
                ),
            )
        }

        if (glow) {
            drawPath(line, color.copy(alpha = 0.09f), style = Stroke(strokeWidth * 6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(line, color.copy(alpha = 0.18f), style = Stroke(strokeWidth * 3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        drawPath(
            line,
            brush = Brush.horizontalGradient(listOf(color, OrangeHi)),
            style = Stroke(strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // The bright tip that marks "now", as in the mockups.
        val tip = points.last()
        drawCircle(color.copy(alpha = 0.20f), strokeWidth * 5f, tip)
        drawCircle(Color.White, strokeWidth * 1.15f, tip)
    }
}

/**
 * The RTT line on the NODE card: green, thin, no fill, drawn against a baseline
 * that does not jump between polls (0..200 ms scale, clamped).
 */
@Composable
fun FlatSparkline(
    values: List<Double>,
    modifier: Modifier = Modifier,
    color: Color,
    min: Double,
    max: Double,
) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val range = (max - min).takeIf { it > 1e-9 } ?: 1.0
        val usable = size.height * 0.8f
        val pad = size.height * 0.1f
        val path = Path()
        var last = Offset.Zero
        values.forEachIndexed { index, value ->
            val x = size.width * index / (values.size - 1).toFloat()
            val normalized = ((value - min) / range).coerceIn(0.0, 1.0)
            val y = (pad + usable * (1.0 - normalized)).toFloat()
            last = Offset(x, y)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color.copy(alpha = 0.10f), style = Stroke(6f, cap = StrokeCap.Round))
        drawPath(path, color.copy(alpha = 0.25f), style = Stroke(3f, cap = StrokeCap.Round))
        drawPath(path, color, style = Stroke(1.2f, cap = StrokeCap.Round))
        drawCircle(Color.White, 1.6f, last)
    }
}
