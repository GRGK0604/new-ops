package com.newapi.ops.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.ChipCountTabularStyle
import com.newapi.ops.ui.theme.ChipLabelStyle
import com.newapi.ops.ui.theme.MonoTextStyle
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.tabular

private val SelectableChipMonoStyle = MonoTextStyle.copy(
    fontWeight = FontWeight.Medium,
    fontSize = 13.5.sp,
    lineHeight = 20.sp,
)

@Composable
fun ToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val colors = AppTheme.colors
    val bleed = LocalMenuBleed.current
    val description = remember(title, subtitle) {
        if (!subtitle.isNullOrBlank()) "$title，$subtitle" else title
    }

    Row(
        modifier = modifier
            .bleedHorizontally(bleed)
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(if (bleed in 1.dp..8.dp) 12.dp else 16.dp))
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Switch
                toggleableState = ToggleableState(checked)
                if (enabled) onClick { onCheckedChange(!checked); true } else disabled()
            }
            .padding(horizontal = if (bleed > 0.dp) bleed else 2.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (enabled) colors.ink else colors.ink3,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = colors.ink2,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        ToggleIndicator(checked)
    }
}

@Composable
fun Stepper(
    value: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    minValue: Int,
    maxValue: Int,
    inputLabel: String? = null,
) = Stepper(value.toLong(), { onValueChange(it.toInt()) }, modifier, minValue.toLong(), maxValue.toLong(), inputLabel)

@Composable
fun Stepper(
    value: Long,
    onValueChange: (Long) -> Unit,
    modifier: Modifier = Modifier,
    minValue: Long,
    maxValue: Long,
    inputLabel: String? = null,
) {
    val colors = AppTheme.colors
    val canDecrease = value > minValue
    val canIncrease = value < maxValue
    val style = MaterialTheme.typography.titleSmall.tabular().copy(
        color = colors.ink,
        textAlign = TextAlign.Center,
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
    )

    Row(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(colors.bg2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepperButton(Icons.Default.Remove, "减少", canDecrease) { onValueChange(value - 1) }
        if (inputLabel == null) {
            Text(text = value.toString(), style = style, modifier = Modifier.weight(1f))
        } else {
            StepperInput(value, onValueChange, minValue..maxValue, inputLabel, style, Modifier.weight(1f))
        }
        StepperButton(Icons.Default.Add, "增加", canIncrease) { onValueChange(value + 1) }
    }
}

@Composable
private fun StepperInput(
    value: Long,
    onValueChange: (Long) -> Unit,
    range: LongRange,
    label: String,
    style: TextStyle,
    modifier: Modifier,
) {
    val focusManager = LocalFocusManager.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var input by remember { mutableStateOf(TextFieldValue(value.toString())) }
    LaunchedEffect(value) {
        if (input.text.toLongOrNull() != value) input = TextFieldValue(value.toString())
    }
    // 等首次点击定位光标后再全选，后续点击仍可调整光标。
    LaunchedEffect(focused) {
        input = if (focused) {
            input.copy(selection = TextRange(0, input.text.length))
        } else {
            TextFieldValue(value.toString())
        }
    }
    BasicTextField(
        value = input,
        onValueChange = { next ->
            val number = next.text.toLongOrNull()
            // 清空重输和单独的负号只留在输入框，失焦时恢复最近的有效值。
            if (next.text.isEmpty() || (next.text == "-" && range.first < 0)) {
                input = next
            } else if (number != null && number in range) {
                if (next.text != input.text) onValueChange(number)
                input = next
            }
        },
        singleLine = true,
        interactionSource = interaction,
        textStyle = style,
        cursorBrush = SolidColor(AppTheme.colors.primary),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        modifier = modifier.height(44.dp).semantics { contentDescription = label },
        decorationBox = { inner -> Box(contentAlignment = Alignment.Center) { inner() } },
    )
}

/** [SelectableChip] 文字两侧的标准内边距（原型 `.opt` 的 `padding: 0 14px`）。 */
val SelectableChipPadding: Dp = 14.dp

/**
 * 原型 `.opt`：36dp 高的选项胶囊，选中时 primary-soft 底 + primary 描边。
 * [horizontalPadding] 只给需要把一行选项收紧到放得下的地方用（如日志筛选的「类型」），其他地方用标准值。
 */
@Composable
fun SelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    mono: Boolean = false,
    enabled: Boolean = true,
    horizontalPadding: Dp = SelectableChipPadding,
) {
    val colors = AppTheme.colors
    val bg by animateColorAsState(
        targetValue = if (selected) colors.primarySoft else colors.bg2,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "chip_sel_bg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) colors.onPrimarySoft else colors.ink2,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "chip_sel_fg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.primary.copy(alpha = 0f),
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "chip_sel_border",
    )

    val semanticsDesc = if (!badge.isNullOrBlank()) "$label，$badge" else label
    val shape = RoundedCornerShape(18.dp)

    Row(
        modifier = modifier
            .height(36.dp)
            .clip(shape)
            .background(bg)
            .border(
                width = 1.dp,
                color = borderColor,
                shape = shape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = semanticsDesc
                role = Role.Checkbox
                this.selected = selected
                if (enabled) onClick { onClick(); true } else disabled()
            }
            .padding(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = if (mono) SelectableChipMonoStyle else ChipLabelStyle,
        )
        if (!badge.isNullOrBlank()) {
            Text(
                text = badge,
                color = fg.copy(alpha = 0.65f),
                maxLines = 1,
                style = ChipCountTabularStyle,
            )
        }
    }
}

@Composable
private fun ToggleIndicator(checked: Boolean) {
    val colors = AppTheme.colors
    val trackColor by animateColorAsState(
        targetValue = if (checked) colors.primary else colors.lineStrong,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "tg_track",
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) colors.onPrimary else colors.bg,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "tg_thumb",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 21.dp else 3.dp,
        animationSpec = Motion.enterTween(Motion.Medium),
        label = "tg_offset",
    )
    Box(
        modifier = Modifier
            .width(44.dp)
            .height(26.dp)
            .drawBehind {
                val corner = size.height / 2f
                drawRoundRect(
                    color = trackColor,
                    cornerRadius = CornerRadius(corner, corner),
                )
                val radius = 10.dp.toPx()
                val cx = thumbOffset.toPx() + radius
                val cy = size.height / 2f
                drawCircle(
                    color = Color.Black.copy(alpha = 0.20f),
                    radius = radius,
                    center = Offset(cx, cy + 0.75.dp.toPx()),
                )
                drawCircle(
                    color = thumbColor,
                    radius = radius,
                    center = Offset(cx, cy),
                )
            },
    )
}

@Composable
private fun StepperButton(icon: ImageVector, label: String, enabled: Boolean, onStep: () -> Unit) {
    val colors = AppTheme.colors
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onStep)
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                if (enabled) {
                    onClick { onStep(); true }
                } else {
                    disabled()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) colors.ink2 else colors.ink3.copy(alpha = 0.4f),
            modifier = Modifier.size(22.dp),
        )
    }
}
