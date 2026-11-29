package com.corejbh.shadowcore.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.corejbh.shadowcore.R

// The design tokens of the approved mockups (390x844, 3x render).
val Bg = Color(0xFF0B0E14)
val BgDeep = Color(0xFF05070B)
val CardTop = Color(0xFF151A26)
val CardBottom = Color(0xFF12161F)
val HeroTop = Color(0xFF1A1B22)
val HeroMid = Color(0xFF141721)
val HeroBottom = Color(0xFF12151E)
val HeroLine = Color(0x33FF6600)
val Line = Color(0x10FFFFFF)
val LineSoft = Color(0x09FFFFFF)
val TextPrimary = Color(0xFFEDEFF5)
val TextSoft = Color(0xFFDCE2EC)
val Muted = Color(0xFF8A93A6)
val Dim = Color(0xFF5C6577)
val Label = Color(0xFF7E8799)
val LabelHi = Color(0xFFA7B0C2)

val Orange = Color(0xFFFF6600)
val OrangeHi = Color(0xFFFF8A3D)
val OrangeSoft = Color(0xFFFFA24D)
val OrangeText = Color(0xFFFF9A52)
val Amber = Color(0xFFFFB020)
val Green = Color(0xFF37D9A0)
val GreenText = Color(0xFF58E2B2)
val GreenSoft = Color(0xFF4FE3AE)
val Danger = Color(0xFFFF5A6E)
val Blue = Color(0xFF6FA8FF)

val Inter = FontFamily(
    Font(R.font.inter, FontWeight.Normal),
    Font(R.font.inter, FontWeight.Medium),
    Font(R.font.inter, FontWeight.SemiBold),
    Font(R.font.inter, FontWeight.Bold),
    Font(R.font.inter, FontWeight.ExtraBold),
)

val Mono = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.SemiBold),
    Font(R.font.jetbrains_mono, FontWeight.Bold),
)

object ScType {
    /** Small caps label: 8.4sp, .155em, bold, uppercase in the caller. */
    fun label(size: Float = 8.4f, color: Color = Label): TextStyle = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Bold,
        fontSize = size.sp,
        letterSpacing = (size * 0.155f).sp,
        color = color,
    )

    fun tiny(size: Float = 7.4f, color: Color = Dim): TextStyle = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.SemiBold,
        fontSize = size.sp,
        letterSpacing = (size * 0.14f).sp,
        color = color,
    )

    fun mono(size: Float, color: Color = TextSoft, weight: FontWeight = FontWeight.SemiBold): TextStyle =
        TextStyle(
            fontFamily = Mono,
            fontWeight = weight,
            fontSize = size.sp,
            letterSpacing = (-0.015f * size).sp,
            color = color,
        )

    fun body(size: Float = 9.5f, color: Color = Muted): TextStyle = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Medium,
        fontSize = size.sp,
        letterSpacing = (size * 0.01f).sp,
        color = color,
    )
}

private val ShadowColors = darkColorScheme(
    primary = Orange,
    onPrimary = Color(0xFF120800),
    secondary = OrangeHi,
    background = Bg,
    onBackground = TextPrimary,
    surface = CardBottom,
    onSurface = TextPrimary,
    error = Danger,
)

@Composable
fun ShadowCoreTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ShadowColors,
        typography = Typography(
            bodyLarge = ScType.body(13f, TextPrimary),
            bodyMedium = ScType.body(11f, TextPrimary),
            labelSmall = ScType.label(),
        ),
        content = content,
    )
}
