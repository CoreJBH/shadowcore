package com.corejbh.shadowcore.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import com.corejbh.shadowcore.ui.theme.Bg
import com.corejbh.shadowcore.ui.theme.Blue
import com.corejbh.shadowcore.ui.theme.Danger
import com.corejbh.shadowcore.ui.theme.Dim
import com.corejbh.shadowcore.ui.theme.GreenSoft
import com.corejbh.shadowcore.ui.theme.Label
import com.corejbh.shadowcore.ui.theme.Line
import com.corejbh.shadowcore.ui.theme.LineSoft
import com.corejbh.shadowcore.ui.theme.Mono
import com.corejbh.shadowcore.ui.theme.Orange
import com.corejbh.shadowcore.ui.theme.OrangeHi
import com.corejbh.shadowcore.ui.theme.OrangeSoft
import com.corejbh.shadowcore.ui.theme.ScType
import com.corejbh.shadowcore.ui.theme.TextPrimary
import com.corejbh.shadowcore.ui.theme.TextSoft
import com.corejbh.shadowcore.ui.theme.Inter

@Composable
fun AppHeader(
    chipText: String,
    chipTone: ChipTone,
    modifier: Modifier = Modifier,
    action: HeaderAction? = HeaderAction.Settings,
    onAction: () -> Unit = {},
    extraChip: Pair<String, ChipTone>? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            BrandMark(size = 28)
            Column {
                Text(
                    "SHADOWCORE",
                    style = TextStyle(
                        fontFamily = Inter,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                        letterSpacing = 2.6.sp,
                        color = Color(0xFFF4F6FA),
                    ),
                )
                Text(
                    "MONERO WORKBENCH",
                    style = TextStyle(
                        fontFamily = Inter,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 6.6.sp,
                        letterSpacing = 1.25.sp,
                        color = Dim,
                    ),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(chipText, tone = chipTone, dot = true)
            if (extraChip != null) {
                Chip(extraChip.first, tone = extraChip.second)
            }
            if (action != null) {
                HeaderButton(action, onAction)
            }
        }
    }
}

enum class HeaderAction { Settings, Refresh }

@Composable
private fun HeaderButton(action: HeaderAction, onClick: () -> Unit) {
    Box(
        Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.02f))
            .border(1.dp, Line, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .semantics { role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        val tint = Color(0xFF9BA4B6)
        when (action) {
            HeaderAction.Settings -> GearIcon(tint, Modifier.size(14.dp))
            HeaderAction.Refresh -> RefreshIcon(tint, Modifier.size(14.dp))
        }
    }
}

@Composable
fun ScreenColumn(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp)
            .padding(top = 2.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        content = content,
    )
}

@Composable
fun BottomNav(selected: Int, onSelect: (Int) -> Unit) {
    val items = listOf(
        "MINE" to TabIcon.Mine,
        "PULSE" to TabIcon.Pulse,
        "WALLET" to TabIcon.Wallet,
        "NODE" to TabIcon.Node,
        "SETTINGS" to TabIcon.Settings,
    )
    Column(
        Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xB80A0D13), Color(0xFA090B10)),
                ),
            ),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
        // The inset is applied OUTSIDE the fixed height, so the three-button
        // navigation bar (~48 dp) is added to the tab bar instead of eating
        // into it: 76 dp of fixed height left 28 dp for icons, the indicator
        // and the labels, and the labels fell behind the system bar. Now the
        // row is 64 dp of real tab bar above whatever inset the device uses,
        // and a gesture bar leaves the same 64 dp.
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(64.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { index, (label, icon) ->
                val active = index == selected
                val color = if (active) OrangeHi else Color(0xFF5F697D)
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(index) }
                        .semantics { role = Role.Tab },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.height(10.dp), contentAlignment = Alignment.TopCenter) {
                        if (active) {
                            Box(
                                Modifier
                                    .size(width = 18.dp, height = 2.dp)
                                    .background(
                                        Brush.horizontalGradient(listOf(Orange, OrangeSoft)),
                                        RoundedCornerShape(bottomStart = 3.dp, bottomEnd = 3.dp),
                                    ),
                            )
                        }
                    }
                    NavIcon(icon, color, Modifier.size(19.dp))
                    Text(
                        label,
                        style = TextStyle(
                            fontFamily = Inter,
                            fontWeight = FontWeight.Bold,
                            fontSize = 7.4.sp,
                            letterSpacing = 0.95.sp,
                            color = color,
                        ),
                    )
                }
            }
        }
    }
}

/** A labelled row inside a settings card. */
@Composable
fun SettingRow(
    label: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: @Composable () -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(if (subtitle == null) 30.dp else 38.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            LabelText(label, color = Label)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = ScType.tiny(7.2f, Color(0xFF5F6878)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            trailing()
        }
    }
}

@Composable
fun ScTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    mono: Boolean = true,
    password: Boolean = false,
    singleLine: Boolean = true,
    height: Dp = 32.dp,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.025f))
            .border(1.dp, Line, RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(
                placeholder,
                style = if (mono) ScType.mono(9.6f, Color(0xFF7C8598), FontWeight.Normal)
                else ScType.body(9.6f, Color(0xFF7C8598)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = singleLine,
            textStyle = if (mono) {
                ScType.mono(10.4f, TextPrimary, FontWeight.Medium)
            } else {
                ScType.body(11f, TextPrimary)
            },
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            cursorBrush = SolidColor(OrangeHi),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A row of chips acting as one choice, with the selected one in orange. */
@Composable
fun Segment(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            val active = option == selected
            Chip(
                option.uppercase(),
                tone = if (active) ChipTone.Orange else ChipTone.Dim,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onSelect(option) },
                height = 22.dp,
                fontSize = 7.2f,
            )
        }
    }
}

@Composable
fun PrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    leading: @Composable (() -> Unit)? = null,
) {
    val colors = if (destructive) {
        listOf(Color(0xFFFF7A1A), Color(0xFFF25C00))
    } else {
        listOf(OrangeHi, Color(0xFFF25C00))
    }
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(shape)
            .background(if (enabled) Brush.verticalGradient(colors) else SolidColor(Color(0xFF222835)))
            .border(1.dp, if (enabled) Orange.copy(alpha = 0.55f) else Line, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            leading?.invoke()
            Text(
                label,
                style = TextStyle(
                    fontFamily = Inter,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 12.sp,
                    letterSpacing = 1.9.sp,
                    color = if (enabled) Color(0xFF120800) else Dim,
                ),
            )
        }
    }
}

@Composable
fun NoticeBand(text: String, modifier: Modifier = Modifier, tone: ChipTone = ChipTone.Amber, onDismiss: (() -> Unit)? = null) {
    val (fg, bg, border) = when (tone) {
        ChipTone.Danger -> Triple(Danger, Danger.copy(alpha = 0.08f), Danger.copy(alpha = 0.30f))
        ChipTone.Green -> Triple(GreenSoft, GreenSoft.copy(alpha = 0.08f), GreenSoft.copy(alpha = 0.28f))
        ChipTone.Blue -> Triple(Color(0xFF8FBEFF), Blue.copy(alpha = 0.08f), Blue.copy(alpha = 0.26f))
        else -> Triple(Color(0xFFFFC45C), Orange.copy(alpha = 0.06f), Color(0xFF5A4520))
    }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .clickable(enabled = onDismiss != null) { onDismiss?.invoke() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = TextStyle(
                fontFamily = Inter,
                fontWeight = FontWeight.Medium,
                fontSize = 8.6.sp,
                lineHeight = 12.sp,
                color = fg,
            ),
        )
    }
}

/** A row that looks like a radio option in the presets card. */
@Composable
fun RadioRow(
    selected: Boolean,
    title: String,
    subtitle: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(28.dp)
            .clickable(onClick = onClick)
            .semantics { role = Role.RadioButton },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(
                Modifier
                    .size(9.dp)
                    .clip(RoundedCornerShape(50))
                    .border(2.dp, if (selected) OrangeHi else Color(0xFF3A4254), RoundedCornerShape(50)),
            )
            Text(
                title,
                style = TextStyle(
                    fontFamily = Inter,
                    fontWeight = FontWeight.Medium,
                    fontSize = 9.5.sp,
                    color = if (selected) TextPrimary else Color(0xFFB7C0D0),
                ),
            )
            Text(subtitle, style = ScType.tiny(7.4f, Color(0xFF5F6878)), maxLines = 1)
        }
        MonoText(value, size = 8.6f, color = Color(0xFF7C8598))
    }
}

/** The 0.4dp hairline between setting rows. */
@Composable
fun ThinDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(LineSoft))
}

@Composable
fun LabeledValue(label: String, value: String, valueColor: Color = TextSoft, modifier: Modifier = Modifier) {
    Column(modifier) {
        LabelText(label, size = 7f, color = Color(0xFF69728A))
        MonoText(value, size = 11.5f, color = valueColor, modifier = Modifier.padding(top = 3.dp))
    }
}

@Composable
fun PillRow(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier
            .clip(RoundedCornerShape(5.dp))
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.25f), RoundedCornerShape(5.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        style = ScType.tiny(7.2f, color),
    )
}

@Composable
fun ValueWithUnit(value: String, unit: String, size: Float = 15f, unitSize: Float = 9f, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(value, style = ScType.mono(size, Color.White, FontWeight.Bold))
        Text(unit, style = ScType.mono(unitSize, Color(0xFF8A93A6), FontWeight.Medium))
    }
}

@Composable
fun MonoBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

@Composable
fun DimGap(height: Dp) {
    Box(Modifier.fillMaxWidth().height(height))
}
