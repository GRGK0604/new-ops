package com.newapi.ops.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * 展开时先让出一级筛选的位置，再按离触发按钮的距离依次展开选项。
 * 悬浮时保持按钮位置和标签直到收起。镜像模式只占用收起时的宽度，向左展开。
 * [trailingContent] 位于整行末尾，折叠为胶囊或展开选项时隐藏。
 * [restContent] 中的单个 [FilterPillGroup] 会跟随胶囊宽度调整内边距。
 */
@Composable
fun ExpandableFilterStrip(
    state: ExpandableStripState,
    expandedTitle: String,
    collapsedLabel: String,
    isActive: Boolean,
    options: List<String>,
    selectedOptionIndex: Int,
    onOptionClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    direction: FilterStripDirection = FilterStripDirection.StartToEnd,
    triggerDescription: String? = null,
    optionsLeading: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    restContent: (@Composable RowScope.() -> Unit)? = null,
) {
    val expanded = state.expanded
    BackHandler(enabled = expanded) { state.collapse() }
    val mirrored = direction == FilterStripDirection.EndToStart
    require(!mirrored || trailingContent == null) { "EndToStart strips have no trailing slot" }
    // Option stagger / indicator delays count from the trigger outwards; the leading extra comes first.
    val leadingSlots = if (optionsLeading != null) 1 else 0
    val density = LocalDensity.current
    val floating = LocalFilterFloating.current
    val choreography = rememberStripMotion(expanded, options.size, selectedOptionIndex, leadingSlots)
    val animatingOpen by remember {
        derivedStateOf { choreography.targetExpanded || !choreography.isSettled }
    }
    val holdLabel = floating && (expanded || animatingOpen)

    // Floating: the trigger keeps the value it showed when it was tapped until the options have closed again,
    // then updates in place.
    val floatingLabel = rememberLastNonNull(collapsedLabel.takeIf { !holdLabel }) ?: collapsedLabel
    val targetLabel = if (expanded && !floating) expandedTitle else floatingLabel
    val targetWidth = measureTriggerWidth(targetLabel)
    val label = rememberStripLabel(targetLabel, targetWidth)
    val baseFit = remember(density) {
        with(density) {
            CapsuleFit(
                // The trigger's leading padding, and also the side padding of FilterPillGroup options (both 12dp).
                padPx = FilterBarTokens.ChipLeadingPad.toPx(),
                // [FilterSeparator] (1dp line + 2dp margin on each side) and the 2dp gap after it.
                separatorPx = (2 * 2.dp.roundToPx() + 1.dp.roundToPx() + 2.dp.roundToPx()).toFloat(),
            )
        }
    }
    val firstLevel = rememberStripFit(baseFit, targetWidth, restContent != null)
    FilterStripLayout(expanded, mirrored, choreography, baseFit, firstLevel, label, trailingContent, modifier) {
        StripTrigger(
            label = label,
            description = triggerDescription ?: targetLabel,
            mirrored = mirrored,
            expanded = expanded,
            isActive = isActive,
            morph = firstLevel.morph,
            onToggle = state::toggle,
            modifier = Modifier.layoutId(ID_FEXP_BTN),
        )
        if (restContent != null) {
            FilterSeparator(modifier = Modifier.layoutId(ID_FEXP_SEP))
            Row(
                modifier = Modifier
                    .layoutId(ID_FEXP_REST)
                    .height(FilterBarTokens.ChipHeight)
                    // Leaving while the options open: still fading out, but no longer tappable. It is
                    // only placed while it shows (see the layout), so closing it takes taps as it comes back.
                    .tapsOnlyWhen { _, _ -> !state.expanded },
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Keyed on `floating` only: opening / closing the strip must not re-run the scroll-into-view.
                CompositionLocalProvider(
                    LocalFilterFloating provides floating,
                    LocalCapsuleFirstLevel provides firstLevel,
                ) {
                    restContent()
                }
            }
        }
        StripOptions(state, mirrored, choreography, options, selectedOptionIndex, onOptionClick, optionsLeading)
    }
}

@Composable
private fun StripOptions(
    state: ExpandableStripState,
    mirrored: Boolean,
    choreography: FexpChoreography,
    options: List<String>,
    selectedOptionIndex: Int,
    onOptionClick: (Int) -> Unit,
    optionsLeading: (@Composable () -> Unit)?,
) {
    val density = LocalDensity.current
    val leadingSlots = if (optionsLeading != null) 1 else 0
    val optSlidePx = with(density) { (-8).dp.toPx() } * if (mirrored) -1f else 1f
    Box(Modifier.layoutId(ID_FEXP_OPTS).height(FilterBarTokens.ChipHeight).optionReveal(state, mirrored, choreography)) {
        // Options never auto-scroll: that would drag the trigger out from under the finger.
        CompositionLocalProvider(LocalFilterFloating provides false) {
            // Mirrored, the first option sits next to the trigger, i.e. at the end of the row.
            val shownOptions = if (mirrored) options.asReversed() else options
            val toLogical = { shown: Int -> if (mirrored) options.lastIndex - shown else shown }
            val pills: @Composable () -> Unit = {
                FilterPillGroup(
                    options = shownOptions,
                    selectedIndex = if (selectedOptionIndex in options.indices) {
                        toLogical(selectedOptionIndex)
                    } else {
                        -1
                    },
                    onSelect = { onOptionClick(toLogical(it)) },
                    indicatorAlpha = { choreography.indicatorAlpha() },
                    optionLayer = { idx ->
                        val slot = toLogical(idx) + leadingSlots
                        alpha = choreography.optionAlpha(slot)
                        translationX = optSlidePx * choreography.optionTxFrac(slot)
                    },
                    // The reveal runs ahead of the staggered fade-in: an option inside the revealed
                    // part can still be (nearly) invisible.
                    optionTappable = { idx -> choreography.optionTappable(toLogical(idx) + leadingSlots) },
                )
            }
            if (optionsLeading == null) {
                pills()
            } else {
                LeadingOptionRow(choreography, optSlidePx, mirrored, optionsLeading, pills)
            }
        }
    }
}

@Composable
private fun LeadingOptionRow(
    choreography: FexpChoreography,
    optSlidePx: Float,
    mirrored: Boolean,
    optionsLeading: @Composable () -> Unit,
    pills: @Composable () -> Unit,
) {
    // The leading control and its separator reveal together, first in the stagger.
    val leading: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .graphicsLayer {
                    alpha = choreography.optionAlpha(0)
                    translationX = optSlidePx * choreography.optionTxFrac(0)
                }
                .tapsOnlyWhen { _, _ -> choreography.optionTappable(0) },
        ) {
            optionsLeading()
        }
    }
    val separator: @Composable () -> Unit = {
        FilterSeparator(
            modifier = Modifier.graphicsLayer { alpha = choreography.optionAlpha(0) },
        )
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Read outwards from the trigger: leading control, separator, option pills.
        if (mirrored) {
            pills()
            separator()
            leading()
        } else {
            leading()
            separator()
            pills()
        }
    }
}

@Composable
private fun Modifier.optionReveal(
    state: ExpandableStripState,
    mirrored: Boolean,
    choreography: FexpChoreography,
): Modifier {
    val density = LocalDensity.current
    val clipExtraPx = with(density) { 4.dp.toPx() }
    val clipRadiusPx = with(density) { (FilterBarTokens.ChipHeight / 2).toPx() }
    val clipPath = remember { Path() }
    return this
        // Taps only while open and only inside the part revealed so far (the clip below cuts the
        // drawing, not the touch area). Closing, the options take none; once they have faded out
        // they are not placed at all, so what comes back under them takes touches (see the layout).
        .tapsOnlyWhen { position, size ->
            state.expanded && isRevealed(
                x = position.x,
                width = size.width.toFloat(),
                clip = choreography.clipProgress(),
                extraPx = clipExtraPx,
                mirrored = mirrored,
            )
        }
        .drawWithContent {
            val clip = choreography.clipProgress()
            if (clip <= 0.001f) return@drawWithContent
            if (clip >= 0.999f) {
                drawContent()
            } else {
                // Revealed from the trigger side: the left edge in the full-width strip, the
                // right edge when mirrored. Same geometry as [isRevealed].
                val revealed = (size.width + clipExtraPx) * clip
                clipPath.reset()
                clipPath.addRoundRect(
                    RoundRect(
                        left = if (mirrored) size.width - revealed else 0f,
                        top = 0f,
                        right = if (mirrored) size.width else revealed,
                        bottom = size.height,
                        cornerRadius = CornerRadius(clipRadiusPx, clipRadiusPx),
                    ),
                )
                clipPath(clipPath) {
                    this@drawWithContent.drawContent()
                }
            }
        }
}
