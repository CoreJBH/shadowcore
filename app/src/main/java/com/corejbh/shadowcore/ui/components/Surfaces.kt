package com.corejbh.shadowcore.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.shadowcore.ui.theme.Amber
import com.corejbh.shadowcore.ui.theme.Bg
import com.corejbh.shadowcore.ui.theme.Blue
import com.corejbh.shadowcore.ui.theme.CardBottom
import com.corejbh.shadowcore.ui.theme.CardTop
import com.corejbh.shadowcore.ui.theme.Danger
import com.corejbh.shadowcore.ui.theme.Dim
import com.corejbh.shadowcore.ui.theme.GreenSoft
import com.corejbh.shadowcore.ui.theme.GreenText
import com.corejbh.shadowcore.ui.theme.HeroBottom
import com.corejbh.shadowcore.ui.theme.HeroLine
import com.corejbh.shadowcore.ui.theme.HeroMid
import com.corejbh.shadowcore.ui.theme.HeroTop
import com.corejbh.shadowcore.ui.theme.Label
import com.corejbh.shadowcore.ui.theme.Line
import com.corejbh.shadowcore.ui.theme.LineSoft
import com.corejbh.shadowcore.ui.theme.Mono
import com.corejbh.shadowcore.ui.theme.Muted
import com.corejbh.shadowcore.ui.theme.Orange
import com.corejbh.shadowcore.ui.theme.OrangeHi
import com.corejbh.shadowcore.ui.theme.OrangeSoft
import com.corejbh.shadowcore.ui.theme.OrangeText
import com.corejbh.shadowcore.ui.theme.ScType
import com.corejbh.shadowcore.ui.theme.TextPrimary
import com.corejbh.shadowcore.ui.theme.TextSoft
import kotlin.math.cos
import kotlin.math.sin

/**
 * The full-screen backdrop: the dark navy field, two orange glows and the faint
 * 26dp engineering grid, masked so it fades out toward the edges.
 */
@Composable
fun ShadowBackground(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF0C1017), Bg, Color(0xFF090C12)),
            ),
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Orange.copy(alpha = 0.10f), Color.Transparent),
                center = Offset(size.width * 0.88f, -size.height * 0.02f),
                radius = size.width * 1.35f,
            ),
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Orange.copy(alpha = 0.055f), Color.Transparent),
                center = Offset(-size.width * 0.10f, size.height * 1.08f),
                radius = size.width * 1.1f,
            ),
        )

        val step = 26.dp.toPx()
        val alphaBase = 0.024f
        var x = 0f
        while (x <= size.width) {
            val t = (x / size.width - 0.5f) * 2f
            val alpha = alphaBase * (1f - kotlin.math.abs(t) * 0.55f)
            drawLine(Color.White.copy(alpha = alpha), Offset(x, 0f), Offset(x, size.height), 1f)
            x += step
        }
        var y = 0f
        while (y <= size.height) {
            val t = (y / size.height - 0.15f) * 1.2f
            val alpha = alphaBase * (1f - kotlin.math.abs(t) * 0.7f).coerceAtLeast(0f)
            drawLine(Color.White.copy(alpha = alpha), Offset(0f, y), Offset(size.width, y), 1f)
            y += step
        }
    }
}

@Composable
fun ScCard(
    modifier: Modifier = Modifier,
    hero: Boolean = false,
    padding: Dp = 11.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(15.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    colors = if (hero) listOf(HeroTop, HeroMid, HeroBottom) else listOf(CardTop, CardBottom),
                ),
            )
            .border(1.dp, if (hero) HeroLine else Line, shape),
    ) {
        if (hero) {
            Canvas(Modifier.fillMaxWidth().height(1.dp)) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, OrangeHi.copy(alpha = 0.65f), Color.Transparent),
                        startX = size.width * 0.04f,
                        endX = size.width * 0.96f,
                    ),
                )
            }
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = padding), content = content)
    }
}

enum class ChipTone { Orange, Green, Amber, Blue, Dim, Danger }

@Composable
fun Chip(
    text: String,
    tone: ChipTone = ChipTone.Dim,
    dot: Boolean = false,
    modifier: Modifier = Modifier,
    height: Dp = 21.dp,
    fontSize: Float = 8f,
) {
    val (fg, bg, border, dotColor) = when (tone) {
        ChipTone.Orange -> listOf(OrangeText, Orange.copy(alpha = 0.13f), Orange.copy(alpha = 0.34f), Orange)
        ChipTone.Green -> listOf(GreenText, GreenSoft.copy(alpha = 0.10f), GreenSoft.copy(alpha = 0.26f), GreenSoft)
        ChipTone.Amber -> listOf(Color(0xFFFFC45C), Amber.copy(alpha = 0.10f), Amber.copy(alpha = 0.30f), Amber)
        ChipTone.Blue -> listOf(Color(0xFF8FBEFF), Blue.copy(alpha = 0.10f), Blue.copy(alpha = 0.26f), Blue)
        ChipTone.Danger -> listOf(Danger, Danger.copy(alpha = 0.10f), Danger.copy(alpha = 0.28f), Danger)
        ChipTone.Dim -> listOf(Color(0xFF8791A5), Color.White.copy(alpha = 0.035f), Line, Color(0xFF6E7890))
    }
    Row(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (dot) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(dotColor))
        }
        Text(
            text = text,
            style = TextStyle(
                fontFamily = com.corejbh.shadowcore.ui.theme.Inter,
                fontWeight = FontWeight.Bold,
                fontSize = fontSize.sp,
                letterSpacing = (fontSize * 0.11f).sp,
                color = fg,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun LabelText(text: String, modifier: Modifier = Modifier, color: Color = Label, size: Float = 8.4f) {
    Text(text, modifier = modifier, style = ScType.label(size, color), maxLines = 1)
}

@Composable
fun TinyText(text: String, modifier: Modifier = Modifier, color: Color = Dim, size: Float = 7.4f) {
    Text(text, modifier = modifier, style = ScType.tiny(size, color), maxLines = 1)
}

@Composable
fun MonoText(
    text: String,
    modifier: Modifier = Modifier,
    size: Float = 10.5f,
    color: Color = TextSoft,
    weight: FontWeight = FontWeight.SemiBold,
    maxLines: Int = 1,
) {
    Text(
        text = text,
        modifier = modifier,
        style = ScType.mono(size, color, weight).copy(fontWeight = weight),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun Divider(modifier: Modifier = Modifier, color: Color = LineSoft) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

@Composable
fun SectionHeader(label: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        LabelText(label)
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            trailing()
        }
    }
}

/** The 30x17dp orange capsule of the mockups, with the same off state. */
@Composable
fun ScToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val track by animateColorAsState(
        if (checked) Orange.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.09f),
        tween(140),
        label = "toggleTrack",
    )
    val knobColor by animateColorAsState(
        if (checked) Color.White else Color(0xFF8C97AB),
        tween(140),
        label = "toggleKnob",
    )
    val offset by animateDpAsState(if (checked) 13.dp else 2.dp, tween(140), label = "toggleOffset")
    Box(
        modifier = modifier
            .size(width = 30.dp, height = 17.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(track)
            .then(if (enabled) Modifier.clickable { onCheckedChange(!checked) } else Modifier)
            .semantics { role = Role.Switch },
    ) {
        Box(
            Modifier
                .padding(start = offset, top = 2.dp)
                .size(13.dp)
                .clip(CircleShape)
                .background(knobColor),
        )
    }
}

@Composable
fun Stepper(
    value: Int,
    max: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        StepButton("\u2212", enabled && value > 1) { onChange(value - 1) }
        Text(
            "$value",
            style = ScType.mono(14f, Color.White, FontWeight.Bold),
            modifier = Modifier.width(22.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Text("/ $max", style = ScType.mono(10f, Dim, FontWeight.Medium))
        StepButton("+", enabled && value < max) { onChange(value + 1) }
    }
}

@Composable
private fun StepButton(symbol: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color.White.copy(alpha = if (enabled) 0.03f else 0.015f))
            .border(1.dp, Line, RoundedCornerShape(6.dp))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            symbol,
            style = TextStyle(
                fontFamily = com.corejbh.shadowcore.ui.theme.Inter,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = if (enabled) Color(0xFFC6CDDB) else Dim,
            ),
        )
    }
}

@Composable
fun ScBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    height: Dp = 5.dp,
    green: Boolean = false,
    track: Color = Color.White.copy(alpha = 0.06f),
) {
    val colors = if (green) listOf(Color(0xFF1FB983), GreenSoft) else listOf(Orange, OrangeSoft)
    Box(modifier.height(height).clip(RoundedCornerShape(height / 2)).background(track)) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(height)
                .clip(RoundedCornerShape(height / 2))
                .background(Brush.horizontalGradient(colors)),
        )
    }
}

/** The block countdown ring: a 96dp ring with a mono time in its middle. */
@Composable
fun ChainRing(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    stroke: Dp = 6.dp,
    content: @Composable () -> Unit,
) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val strokePx = stroke.toPx()
            val inset = strokePx / 2f
            drawArc(
                color = Color.White.copy(alpha = 0.07f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(this.size.width - strokePx, this.size.height - strokePx),
                style = Stroke(strokePx),
            )
            rotate(-90f) {
                drawArc(
                    brush = Brush.linearGradient(listOf(Orange, Color(0xFFFFB27A))),
                    startAngle = 0f,
                    sweepAngle = 360f * progress.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(this.size.width - strokePx, this.size.height - strokePx),
                    style = Stroke(strokePx, cap = StrokeCap.Round),
                )
            }
        }
        content()
    }
}

@Composable
fun StatTriple(
    modifier: Modifier = Modifier,
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    third: @Composable () -> Unit,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.weight(1f)) { first() }
        Box(Modifier.width(1.dp).height(24.dp).background(LineSoft))
        Box(Modifier.weight(1f).padding(start = 10.dp)) { second() }
        Box(Modifier.width(1.dp).height(24.dp).background(LineSoft))
        Box(Modifier.weight(1f).padding(start = 10.dp)) { third() }
    }
}

@Composable
fun KeyValueRow(label: String, value: String, valueColor: Color = TextSoft, modifier: Modifier = Modifier, valueSize: Float = 10.5f) {
    Row(
        modifier.fillMaxWidth().height(24.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LabelText(label)
        MonoText(value, size = valueSize, color = valueColor)
    }
}

@Composable
fun FeedRow(tag: String, tone: ChipTone, body: String, age: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val tagColor = when (tone) {
            ChipTone.Orange -> OrangeText
            ChipTone.Blue -> Color(0xFF8FBEFF)
            ChipTone.Green -> GreenSoft
            else -> Color(0xFF98A2B6)
        }
        val tagBg = when (tone) {
            ChipTone.Orange -> Orange.copy(alpha = 0.12f)
            ChipTone.Blue -> Blue.copy(alpha = 0.11f)
            ChipTone.Green -> GreenSoft.copy(alpha = 0.11f)
            else -> Color.White.copy(alpha = 0.05f)
        }
        Text(
            tag,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(tagBg)
                .padding(horizontal = 4.dp, vertical = 3.dp),
            style = TextStyle(
                fontFamily = com.corejbh.shadowcore.ui.theme.Inter,
                fontWeight = FontWeight.Bold,
                fontSize = 7.2.sp,
                letterSpacing = 0.6.sp,
                color = tagColor,
            ),
        )
        Text(
            body,
            modifier = Modifier.weight(1f),
            style = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 9.3.sp, color = Color(0xFFB9C2D2)),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TinyText(age, color = Color(0xFF6C7689))
    }
}

/** A label/value pair that stacks, the way the RandomX card lays out. */
@Composable
fun StackedStat(label: String, value: String, valueColor: Color = Color(0xFFE4E9F2), modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LabelText(label, size = 7.2f, color = Color(0xFF69728A))
        MonoText(value, size = 12f, color = valueColor)
    }
}

/** Small dot used before source lines and radio rows. */
@Composable
fun GlowDot(color: Color, size: Dp = 6.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(color))
}

@Composable
fun RingLabel(value: String, caption: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = ScType.mono(19f, Color.White, FontWeight.Bold))
        TinyText(caption, color = Color(0xFF7A8398), size = 6.4f)
    }
}

fun blend(a: Color, b: Color, t: Float): Color = lerp(a, b, t)

/** Used by the thermal gauge to place the fill against 43 C. */
fun thermalFraction(celsius: Double?): Float {
    if (celsius == null) return 0f
    return ((celsius - 20.0) / (43.0 - 20.0)).coerceIn(0.0, 1.0).toFloat()
}

fun bearingDegrees(x: Float, y: Float): Float = Math.toDegrees(atan2(y.toDouble(), x.toDouble())).toFloat()

private fun atan2(y: Double, x: Double): Double = kotlin.math.atan2(y, x)

internal fun polarOffset(center: Offset, radius: Float, degrees: Float): Offset {
    val rad = Math.toRadians(degrees.toDouble())
    return Offset(center.x + radius * cos(rad).toFloat(), center.y + radius * sin(rad).toFloat())
}

/** A filled dot with a soft halo, drawn where a real LED would be. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.glowDot(center: Offset, color: Color, radius: Float) {
    drawCircle(color.copy(alpha = 0.18f), radius * 2.4f, center)
    drawCircle(color, radius, center, style = Fill)
    drawCircle(Color.White.copy(alpha = 0.5f), radius * 0.4f, center)
}
