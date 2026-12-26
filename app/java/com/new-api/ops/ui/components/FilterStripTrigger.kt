package com.newapi.ops.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.ChipLabelStyle
import com.newapi.ops.ui.theme.Motion
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Narrowest the trigger button gets in the full-width strip. */
internal val MinTriggerWidth = 36.dp

/**
 * Side padding of the first-level pills (and the trigger's leading padding) in the floating capsule, in the strip's
 * own units (before the capsule's [FloatingChipScale]): how far [fitCapsuleRow] may go to fill it.
 */
internal val CapsulePadMin = 6.dp
internal val CapsulePadMax = 14.dp

@Stable
internal class StripLabel(label: String, width: Float) {
    var displayed by mutableStateOf(label)
    val alpha = Animatable(1f)
    val buttonWidth = Animatable(width)
}

@Composable
internal fun rememberStripLabel(targetLabel: String, targetBtnWidthPx: Float): StripLabel {
    val label = remember { StripLabel(targetLabel, targetBtnWidthPx) }
    var firstMount by remember { mutableStateOf(true) }

    LaunchedEffect(targetLabel, targetBtnWidthPx) {
        if (firstMount) {
            firstMount = false
            label.displayed = targetLabel
            label.buttonWidth.snapTo(targetBtnWidthPx)
        } else if (targetLabel != label.displayed) {
            coroutineScope {
                launch {
                    label.buttonWidth.animateTo(targetBtnWidthPx, Motion.moveTween(Motion.Slow))
                }
                launch {
                    label.alpha.animateTo(0f, Motion.fadeOutFast())
                    label.displayed = targetLabel
                    label.alpha.animateTo(1f, Motion.standardTween(Motion.Medium))
                }
            }
        } else {
            label.buttonWidth.snapTo(targetBtnWidthPx)
            label.alpha.animateTo(1f, Motion.standardTween(Motion.Medium))
        }
    }
    return label
}

@Composable
internal fun measureTriggerWidth(targetLabel: String): Float {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    // +1dp slack: the measured label width is rounded, and a sub-pixel shortfall would ellipsize short labels.
    val chromeWidthPx = with(density) {
        (
            FilterBarTokens.ChipLeadingPad +
                FilterBarTokens.ChipIconGap +
                FilterBarTokens.ChipTrailingIconSize +
                FilterBarTokens.ChipTrailingIconPad +
                1.dp
            ).toPx()
    }
    val labelMaxPx = with(density) { ChipLabelMaxWidth.toPx() }
    return remember(targetLabel, density, textMeasurer, chromeWidthPx) {
        if (targetLabel.isEmpty()) {
            with(density) { MinTriggerWidth.toPx() }
        } else {
            val textW = textMeasurer.measure(text = targetLabel, style = ChipLabelStyle, maxLines = 1).size.width
            textW.toFloat().coerceAtMost(labelMaxPx) + chromeWidthPx
        }
    }
}

@Composable
internal fun StripTrigger(
    label: StripLabel,
    description: String,
    mirrored: Boolean,
    expanded: Boolean,
    isActive: Boolean,
    morph: FitMorph,
    onToggle: () -> Unit,
    modifier: Modifier,
) {
    val colors = AppTheme.colors
    val triggerBg by animateColorAsState(
        targetValue = when {
            expanded -> colors.bg2
            isActive -> colors.primarySoft
            else -> colors.bg.copy(alpha = 0f)
        },
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "fexp_btn_bg",
    )
    val triggerFg by animateColorAsState(
        targetValue = when {
            expanded -> colors.ink
            isActive -> colors.onPrimarySoft
            else -> colors.ink2
        },
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "fexp_btn_fg",
    )
    val chevronRotation by animateFloatAsState(
        targetValue = if (!expanded) 0f else if (mirrored) -90f else 90f,
        animationSpec = Motion.moveTween(Motion.Slow),
        label = "fexp_chevron",
    )
    FexpTrigger(
        label = label.displayed,
        labelAlpha = { label.alpha.value },
        contentDescription = description,
        mirrored = mirrored,
        expanded = expanded,
        background = triggerBg,
        foreground = triggerFg,
        chevronRotation = { chevronRotation },
        baseWidthPx = { label.buttonWidth.value },
        leadPx = with(LocalDensity.current) { FilterBarTokens.ChipLeadingPad.toPx() },
        morph = morph,
        onToggle = onToggle,
        modifier = modifier,
    )
}

/**
 * Trigger button `.fexp-btn`: label (fades on change), chevron (rotates when open) and its pill background.
 *
 * Laid out at the width the strip gives it (the morph's layout fit); the label is always measured at its
 * full-width-strip size, so it ellipsizes exactly as before. In the floating capsule the label and chevron are moved
 * by graphics layers, and the background (and with it the touch target) is drawn at the on-screen width, all following
 * the morph progress, so nothing here is re-measured while the bar collapses or expands.
 */
@Composable
private fun FexpTrigger(
    label: String,
    labelAlpha: () -> Float,
    contentDescription: String,
    mirrored: Boolean,
    expanded: Boolean,
    background: Color,
    foreground: Color,
    chevronRotation: () -> Float,
    baseWidthPx: () -> Float,
    leadPx: Float,
    morph: FitMorph,
    onToggle: () -> Unit,
    modifier: Modifier,
) {
    val minWidthPx = with(LocalDensity.current) { MinTriggerWidth.roundToPx() }
    val width = { fit: CapsuleFit -> fitTriggerWidth(baseWidthPx(), leadPx, fit).coerceAtLeast(minWidthPx) }
    val labelLeft = { fit: CapsuleFit -> fit.padPx.roundToInt() }
    Layout(
        content = {
            TriggerContent(label, labelAlpha, foreground, chevronRotation, morph, width, labelLeft, onToggle)
        },
        modifier = modifier
            .drawBehind {
                if (background.alpha <= 0f) return@drawBehind
                drawRoundRect(
                    color = background,
                    size = Size(morph.visual(width), size.height),
                    cornerRadius = CornerRadius(size.height / 2f),
                )
            }
            .clearAndSetSemantics {
                this.contentDescription = contentDescription
                stateDescription = if (expanded) "已展开" else "已收起"
                role = Role.Button
                onClick { onToggle(); true }
            },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val baseW = baseWidthPx().roundToInt().coerceAtLeast(minWidthPx)
        val labelEndPad = FilterBarTokens.ChipIconGap + FilterBarTokens.ChipTrailingIconSize + FilterBarTokens.ChipTrailingIconPad
        val touch = measurables[0].measure(Constraints.fixed(w, h))
        val text = measurables[1].measure(
            Constraints(
                maxWidth = (baseW - FilterBarTokens.ChipLeadingPad.roundToPx() - labelEndPad.roundToPx()).coerceAtLeast(0),
                maxHeight = h,
            ),
        )
        val icon = measurables[2].measure(Constraints(maxWidth = w, maxHeight = h))
        val iconY = ((h - icon.height) / 2f).roundToInt()
        val textY = ((h - text.height) / 2f).roundToInt()
        val iconPad = FilterBarTokens.ChipTrailingIconPad.roundToPx()
        layout(w, h) {
            touch.place(0, 0)
            when {
                // Chevron only (empty label): centred in the pill.
                label.isEmpty() -> icon.placeRelative((w - icon.width) / 2, iconY)
                // Mirror image: chevron towards the options (the start), label after it.
                mirrored -> {
                    icon.placeRelative(iconPad, iconY)
                    text.placeRelative(w - FilterBarTokens.ChipLeadingPad.roundToPx() - text.width, textY)
                }
                else -> {
                    text.placeRelative(labelLeft(morph.layoutFit), textY)
                    icon.placeRelative(w - iconPad - icon.width, iconY)
                }
            }
        }
    }
}

@Composable
private fun TriggerContent(
    label: String,
    labelAlpha: () -> Float,
    foreground: Color,
    chevronRotation: () -> Float,
    morph: FitMorph,
    width: (CapsuleFit) -> Int,
    labelLeft: (CapsuleFit) -> Int,
    onToggle: () -> Unit,
) {
    // Touch target and ripple: stretched from the button's start edge to the width the background is drawn
    // at, so mid-flight a tap lands on the button as seen (a layer only, nothing is measured again).
    Box(
        modifier = Modifier
            .graphicsLayer {
                scaleX = if (size.width > 0f) morph.visual(width) / size.width else 1f
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .clip(RoundedCornerShape(FilterBarTokens.ChipHeight / 2))
            .clickable(onClick = onToggle),
    )
    Text(
        text = label,
        color = foreground,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        style = ChipLabelStyle,
        modifier = Modifier.graphicsLayer {
            alpha = labelAlpha()
            translationX = morph.offset(labelLeft)
        },
    )
    Icon(
        imageVector = Icons.Default.KeyboardArrowDown,
        contentDescription = null,
        tint = foreground,
        modifier = Modifier
            .graphicsLayer {
                // Kept against the button's on-screen right edge.
                translationX = morph.offset(width)
            }
            .size(FilterBarTokens.ChipTrailingIconSize)
            .graphicsLayer { rotationZ = chevronRotation() },
    )
}
