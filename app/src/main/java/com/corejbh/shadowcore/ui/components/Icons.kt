package com.corejbh.shadowcore.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import com.corejbh.shadowcore.ui.theme.Orange
import com.corejbh.shadowcore.ui.theme.OrangeHi
import kotlin.math.cos
import kotlin.math.sin

/**
 * The app's own mark: the shadowed tesseract, drawn from the launcher artwork.
 *
 * A slate wireframe cube inside its own outline, six spokes running from the
 * corners of the orange core cube out to the outer hexagon. It is the header
 * size of the icon, so the strokes are sized for ~28 dp: the core is a little
 * larger than the artwork's proportion and the middle ring sits between, which
 * is what keeps the cube readable when the whole mark is 28 px wide.
 */
@Composable
fun BrandMark(modifier: Modifier = Modifier, size: Int = 28) {
    Canvas(modifier.then(Modifier.size(size.dp))) {
        val unit = this.size.minDimension / 32f
        scale(unit, pivot = Offset.Zero) {
            val center = Offset(16f, 16f)
            val slate = Color(0xFF7C8698)
            val slateDim = Color(0xFF4A5361)

            fun corners(radius: Float): List<Offset> = List(6) { index ->
                val angle = Math.toRadians(-90.0 + 60.0 * index)
                Offset(
                    center.x + radius * cos(angle).toFloat(),
                    center.y + radius * sin(angle).toFloat(),
                )
            }

            fun hexagon(radius: Float): Path = Path().apply {
                corners(radius).forEachIndexed { index, point ->
                    if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
                }
                close()
            }

            val outer = corners(13.4f)
            val core = corners(5.4f)

            // The six edges that make it a tesseract rather than a hexagon.
            outer.indices.forEach { index ->
                drawLine(slateDim, core[index], outer[index], strokeWidth = 0.9f)
            }

            drawPath(
                hexagon(9.1f),
                slateDim,
                style = Stroke(0.9f, join = StrokeJoin.Round),
            )
            drawPath(
                hexagon(13.4f),
                slate,
                style = Stroke(1.4f, join = StrokeJoin.Round),
            )

            // The core cube: a soft outer stroke for the glow, the crisp cube
            // on top, and its near edges (upper-right, upper-left, bottom).
            drawPath(
                hexagon(5.4f),
                Orange.copy(alpha = 0.18f),
                style = Stroke(2.6f, join = StrokeJoin.Round),
            )
            drawPath(
                hexagon(5.4f),
                OrangeHi,
                style = Stroke(1.3f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawLine(OrangeHi, core[1], center, strokeWidth = 1.0f, cap = StrokeCap.Round)
            drawLine(OrangeHi, center, core[5], strokeWidth = 1.0f, cap = StrokeCap.Round)
            drawLine(OrangeHi, center, core[3], strokeWidth = 1.0f, cap = StrokeCap.Round)
        }
    }
}

/** A 24-unit line icon scaled into 19dp, the size the nav uses. */
@Composable
fun NavIcon(kind: TabIcon, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val unit = size.minDimension / 24f
        scale(unit, pivot = Offset.Zero) {
            when (kind) {
                TabIcon.Mine -> drawPickaxe(color)
                TabIcon.Pulse -> drawPulse(color)
                TabIcon.Wallet -> drawWallet(color)
                TabIcon.Node -> drawCube(color)
                TabIcon.Settings -> drawSliders(color)
            }
        }
    }
}

enum class TabIcon { Mine, Pulse, Wallet, Node, Settings }

/** A wallet with a card slot, the WALLET tab's mark. */
private fun DrawScope.drawWallet(color: Color) {
    val stroke = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val body = Path().apply {
        moveTo(3.2f, 7.4f)
        lineTo(18.4f, 7.4f)
        quadraticBezierTo(20.8f, 7.4f, 20.8f, 9.8f)
        lineTo(20.8f, 17.4f)
        quadraticBezierTo(20.8f, 19.8f, 18.4f, 19.8f)
        lineTo(5.6f, 19.8f)
        quadraticBezierTo(3.2f, 19.8f, 3.2f, 17.4f)
        close()
    }
    drawPath(body, color.copy(alpha = 0.10f))
    drawPath(body, color, style = stroke)
    val flap = Path().apply {
        moveTo(3.2f, 10.6f)
        lineTo(14.6f, 10.6f)
        quadraticBezierTo(16.4f, 10.6f, 16.4f, 12.4f)
        quadraticBezierTo(16.4f, 14.2f, 14.6f, 14.2f)
        lineTo(3.2f, 14.2f)
    }
    drawPath(flap, color, style = stroke)
    drawCircle(color, radius = 0.95f, center = Offset(18.1f, 12.4f))
}

private fun DrawScope.drawPickaxe(color: Color) {
    val stroke = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawLine(color, Offset(5.0f, 19.0f), Offset(15.2f, 8.8f), strokeWidth = 1.7f, cap = StrokeCap.Round)
    val head = Path().apply {
        moveTo(8.4f, 5.6f)
        cubicTo(13.0f, 4.2f, 17.3f, 6.2f, 18.6f, 9.6f)
        cubicTo(15.8f, 8.1f, 13.0f, 8.6f, 11.0f, 11.4f)
        close()
    }
    drawPath(head, color, style = Stroke(1.7f, join = StrokeJoin.Round))
    drawLine(color, Offset(11.0f, 11.4f), Offset(13.3f, 13.7f), strokeWidth = 1.7f, cap = StrokeCap.Round)
}

private fun DrawScope.drawPulse(color: Color) {
    val path = Path().apply {
        moveTo(2f, 12.5f)
        lineTo(5.6f, 12.5f)
        lineTo(7.6f, 6.2f)
        lineTo(11.6f, 18.2f)
        lineTo(14.6f, 10.2f)
        lineTo(17.2f, 12.5f)
        lineTo(22f, 12.5f)
    }
    drawPath(path, color, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawCube(color: Color) {
    val stroke = Stroke(1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val outer = Path().apply {
        moveTo(12f, 2.4f)
        lineTo(21.2f, 7.4f)
        lineTo(21.2f, 16.6f)
        lineTo(12f, 21.6f)
        lineTo(2.8f, 16.6f)
        lineTo(2.8f, 7.4f)
        close()
    }
    drawPath(outer, color, style = stroke)
    drawLine(color, Offset(12f, 12f), Offset(12f, 21.4f), strokeWidth = 1.6f, cap = StrokeCap.Round)
    drawLine(color, Offset(12f, 12f), Offset(2.9f, 7.4f), strokeWidth = 1.6f, cap = StrokeCap.Round)
    drawLine(color, Offset(12f, 12f), Offset(21.1f, 7.4f), strokeWidth = 1.6f, cap = StrokeCap.Round)
}

private fun DrawScope.drawSliders(color: Color) {
    val stroke = 1.6f
    drawLine(color, Offset(3f, 6.6f), Offset(21f, 6.6f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(3f, 12f), Offset(21f, 12f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(3f, 17.4f), Offset(21f, 17.4f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawCircle(Color(0xFF0B0E14), 2.6f, Offset(15.4f, 6.6f))
    drawCircle(color, 2.4f, Offset(15.4f, 6.6f), style = Stroke(1.5f))
    drawCircle(Color(0xFF0B0E14), 2.6f, Offset(8.6f, 12f))
    drawCircle(color, 2.4f, Offset(8.6f, 12f), style = Stroke(1.5f))
    drawCircle(Color(0xFF0B0E14), 2.6f, Offset(17.2f, 17.4f))
    drawCircle(color, 2.4f, Offset(17.2f, 17.4f), style = Stroke(1.5f))
}

@Composable
fun GearIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val unit = size.minDimension / 24f
        scale(unit, pivot = Offset.Zero) {
            drawCircle(color, 3.2f, Offset(12f, 12f), style = Stroke(1.7f))
            val ticks = listOf(
                Offset(12f, 3.2f) to Offset(12f, 5.6f),
                Offset(12f, 18.4f) to Offset(12f, 20.8f),
                Offset(3.2f, 12f) to Offset(5.6f, 12f),
                Offset(18.4f, 12f) to Offset(20.8f, 12f),
                Offset(5.8f, 5.8f) to Offset(7.5f, 7.5f),
                Offset(16.5f, 16.5f) to Offset(18.2f, 18.2f),
                Offset(18.2f, 5.8f) to Offset(16.5f, 7.5f),
                Offset(7.5f, 16.5f) to Offset(5.8f, 18.2f),
            )
            ticks.forEach { (a, b) -> drawLine(color, a, b, strokeWidth = 1.7f, cap = StrokeCap.Round) }
        }
    }
}

@Composable
fun RefreshIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val unit = size.minDimension / 24f
        scale(unit, pivot = Offset.Zero) {
            drawArc(
                color = color,
                startAngle = -60f,
                sweepAngle = 280f,
                useCenter = false,
                topLeft = Offset(4.2f, 4.2f),
                size = Size(15.6f, 15.6f),
                style = Stroke(1.7f, cap = StrokeCap.Round),
            )
            val head = Path().apply {
                moveTo(17.6f, 3.2f)
                lineTo(20.2f, 8.6f)
                lineTo(14.6f, 8.0f)
            }
            drawPath(head, color, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun PlayIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val path = Path().apply {
            moveTo(size.width * 0.3f, size.height * 0.2f)
            lineTo(size.width * 0.82f, size.height * 0.5f)
            lineTo(size.width * 0.3f, size.height * 0.8f)
            close()
        }
        drawPath(path, color)
    }
}

@Composable
fun StopIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.22f, size.height * 0.22f),
            size = Size(size.width * 0.56f, size.height * 0.56f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * 0.1f),
        )
    }
}

/** Tiny chevron used by the "live pulse" age and row values. */
@Composable
fun ChevronIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val path = Path().apply {
            moveTo(size.width * 0.35f, size.height * 0.25f)
            lineTo(size.width * 0.68f, size.height * 0.5f)
            lineTo(size.width * 0.35f, size.height * 0.75f)
        }
        drawPath(path, color, style = Stroke(size.height * 0.14f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A dotted or dashed hairline, used under the brand header. */
fun DrawScope.hairline(color: Color, dotted: Boolean = false) {
    drawLine(
        color = color,
        start = Offset(0f, 0f),
        end = Offset(size.width, 0f),
        strokeWidth = 1f,
        pathEffect = if (dotted) PathEffect.dashPathEffect(floatArrayOf(2f, 3f)) else null,
    )
}
