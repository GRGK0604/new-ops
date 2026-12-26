package com.newapi.ops.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.ChipCountTabularStyle
import com.newapi.ops.ui.theme.ChipLabelStyle
import com.newapi.ops.ui.theme.Motion

/**
 * True once the filter row has settled into the floating top-bar capsule (see `FloatingTopBar`).
 * The capsule is narrower than the content, so pill groups scroll their selected option into view.
 */
val LocalFilterFloating = compositionLocalOf { false }

/**
 * True from the moment the top bar starts collapsing into the floating capsule (and until it has fully expanded
 * back), unlike [LocalFilterFloating] which only turns true once the capsule has settled. Used to get extras that
 * do not belong in the capsule (e.g. [ExpandableFilterStrip]'s trailing slot) out of the way before the fly-up.
 */
val LocalFilterCompact = compositionLocalOf { false }

/** Longest label a single chip shows before it ellipsizes, so one long group name never fills the capsule on its own. */
val ChipLabelMaxWidth = 144.dp

/**
 * Edge fade of the floating capsule, in the chip row's own (unscaled) units. The row's outer padding sits just
 * outside the capsule, so the fade starts [CapsuleFadeStart] in from the row edge and reaches full opacity
 * [CapsuleFadeLength] later (about 20dp on screen after the capsule's [FloatingChipScale]).
 */
private val CapsuleFadeStart = 4.dp
private val CapsuleFadeLength = 22.dp

/**
 * While floating, fades the chip row out towards whichever capsule edge still has content beyond it. The strength
 * follows the remaining scroll distance on that side, so it eases off as you reach the end instead of popping.
 * Scroll position and the fade-in are read in the draw phase only.
 */
private fun Modifier.capsuleEdgeFade(
    scrollState: ScrollState,
    reverseScrolling: Boolean,
    strength: () -> Float,
): Modifier =
    graphicsLayer {
        compositingStrategy = if (strength() > 0f && scrollState.maxValue > 0) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithContent {
        drawContent()
        val k = strength()
        if (k <= 0f || scrollState.maxValue <= 0) return@drawWithContent
        val start = CapsuleFadeStart.toPx()
        val fade = CapsuleFadeLength.toPx()
        // Reverse scrolling counts from the end: value 0 shows the right end, so the hidden content is on the left.
        val towardsStart = if (reverseScrolling) scrollState.maxValue - scrollState.value else scrollState.value
        val towardsEnd = scrollState.maxValue - towardsStart
        val left = k * (towardsStart / fade).coerceIn(0f, 1f)
        val right = k * (towardsEnd / fade).coerceIn(0f, 1f)
        if (left > 0f) {
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 1f - left),
                    1f to Color.Black,
                    startX = start,
                    endX = start + fade,
                ),
                size = Size(start + fade, size.height),
                blendMode = BlendMode.DstIn,
            )
        }
        if (right > 0f) {
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to Color.Black,
                    1f to Color.Black.copy(alpha = 1f - right),
                    startX = size.width - start - fade,
                    endX = size.width - start,
                ),
                topLeft = Offset(size.width - start - fade, 0f),
                size = Size(start + fade, size.height),
                blendMode = BlendMode.DstIn,
            )
        }
    }

/**
 * While floating, scrolls this (selected) item into the capsule's visible window, clear of the edge fade.
 * Runs a frame later so freshly placed items report bounds.
 */
@Composable
fun Modifier.keepVisibleWhenFloating(selected: Boolean): Modifier {
    val active = LocalFilterFloating.current && selected
    val requester = remember { BringIntoViewRequester() }
    val itemSize = remember { IntArray(2) }
    val marginPx = with(LocalDensity.current) { (CapsuleFadeStart + CapsuleFadeLength).toPx() }
    LaunchedEffect(active) {
        if (active) {
            withFrameNanos { }
            requester.bringIntoView(Rect(-marginPx, 0f, itemSize[0] + marginPx, itemSize[1].toFloat()))
        }
    }
    return this
        .onSizeChanged {
            itemSize[0] = it.width
            itemSize[1] = it.height
        }
        .bringIntoViewRequester(requester)
}

/**
 * Chip centre line of a [FilterChipRow], in the row's own coordinates. Parents inherit it, so the floating capsule
 * can find the chip row inside whatever the page puts in its filter slot (rows above or below it). When several
 * chip rows are stacked (logs search-mode row above the base strip) the lowest one wins.
 */
val FilterAnchorLine = HorizontalAlignmentLine { a, b -> maxOf(a, b) }

private fun Modifier.filterAnchor(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val center = (placeable.height - FilterBarTokens.BottomPad.roundToPx()) / 2
    layout(placeable.width, placeable.height, mapOf(FilterAnchorLine to center)) {
        placeable.place(0, 0)
    }
}

enum class FilterChipStyle {
    Default,
    Selected,
    ActiveFilter,
    Expanded,
}

/**
 * The horizontally scrolling row every filter strip sits in.
 *
 * [inline] is for a strip placed inside page content instead of the top bar band: no band padding around the chips,
 * soft edges wherever content is scrolled out of view, and with [reverseScrolling] the row is anchored at its end
 * (scroll position 0 shows the end, content grows towards the start).
 */
@Composable
fun FilterChipRow(
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    inline: Boolean = false,
    reverseScrolling: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val floating = LocalFilterFloating.current
    val fadeStrength = animateFloatAsState(
        targetValue = if (floating || inline) 1f else 0f,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "capsule_edge_fade",
    )
    Row(
        modifier = modifier
            .then(if (inline) Modifier else Modifier.filterAnchor())
            .capsuleEdgeFade(scrollState, reverseScrolling) { fadeStrength.value }
            .horizontalScroll(scrollState, reverseScrolling = reverseScrolling)
            .then(
                if (inline) {
                    Modifier
                } else {
                    Modifier.padding(
                        start = FilterBarTokens.HorizontalPad,
                        end = FilterBarTokens.HorizontalPad,
                        top = 0.dp,
                        bottom = FilterBarTokens.BottomPad,
                    )
                },
            ),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** Prototype `.fsep`: `width: 1px; height: 18px; margin: 6px 2px; background: var(--line)`. */
@Composable
fun FilterSeparator(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(horizontal = 2.dp, vertical = 6.dp)
            .width(1.dp)
            .height(18.dp)
            .background(AppTheme.colors.line),
    )
}

@Composable
fun AppFilterChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: FilterChipStyle = FilterChipStyle.Default,
    count: Int? = null,
    trailingIcon: ImageVector? = null,
) {
    val colors = AppTheme.colors
    val targetBg = when (style) {
        FilterChipStyle.Default -> colors.bg.copy(alpha = 0f)
        FilterChipStyle.Selected -> colors.ink
        FilterChipStyle.ActiveFilter -> colors.primarySoft
        FilterChipStyle.Expanded -> colors.bg2
    }
    val targetText = when (style) {
        FilterChipStyle.Default -> colors.ink2
        FilterChipStyle.Selected -> colors.bg
        FilterChipStyle.ActiveFilter -> colors.onPrimarySoft
        FilterChipStyle.Expanded -> colors.ink
    }
    val bg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "chip_bg",
    )
    val textColor by animateColorAsState(
        targetValue = targetText,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "chip_fg",
    )

    val isSelected = style == FilterChipStyle.Selected || style == FilterChipStyle.ActiveFilter
    val desc = if (count != null) "$label $count" else label

    Row(
        modifier = modifier
            .height(FilterBarTokens.ChipHeight)
            .clip(RoundedCornerShape(FilterBarTokens.ChipHeight / 2))
            .background(bg)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = desc
                role = Role.Button
                selected = isSelected
                onClick { onClick(); true }
            }
            .padding(
                start = FilterBarTokens.ChipLeadingPad,
                end = if (trailingIcon != null) FilterBarTokens.ChipTrailingIconPad else FilterBarTokens.ChipLeadingPad,
            ),
        horizontalArrangement = Arrangement.spacedBy(FilterBarTokens.ChipIconGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = ChipLabelStyle,
            modifier = Modifier.widthIn(max = ChipLabelMaxWidth),
        )
        if (count != null) {
            RollingNumber(
                text = count.toString(),
                color = textColor.copy(alpha = 0.75f),
                style = ChipCountTabularStyle,
            )
        }
        if (trailingIcon != null) {
            Icon(
                imageVector = trailingIcon,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(FilterBarTokens.ChipTrailingIconSize),
            )
        }
    }
}
