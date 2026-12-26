package com.newapi.ops.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.rememberIsReducedMotion
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal const val ID_FEXP_BTN = "fexp_btn"
internal const val ID_FEXP_SEP = "fexp_sep"
internal const val ID_FEXP_REST = "fexp_rest"
internal const val ID_FEXP_OPTS = "fexp_opts"

@Composable
internal fun rememberStripFit(baseFit: CapsuleFit, targetBtnWidthPx: Float, hasRest: Boolean): CapsuleFirstLevel {
    val density = LocalDensity.current
    val compact = LocalFilterCompact.current
    val capsuleContentWidth = LocalCapsuleContentWidth.current
    val reducedMotion = rememberIsReducedMotion()
    val leadPx = with(density) { FilterBarTokens.ChipLeadingPad.toPx() }
    val trailPx = with(density) { FilterBarTokens.ChipTrailingIconPad.toPx() }
    val fitMetrics = remember(density) {
        with(density) {
            CapsuleFitMetrics(
                triggerTrailPx = FilterBarTokens.ChipTrailingIconPad.toPx(),
                gapPx = 2.dp.toPx(),
                padMinPx = CapsulePadMin.toPx(),
                padMaxPx = CapsulePadMax.toPx(),
            )
        }
    }
    val firstLevel = remember(baseFit) { CapsuleFirstLevel(FitMorph(baseFit)) }
    val morph = firstLevel.morph
    val pillBlocks = if (!hasRest) emptyList() else firstLevel.pillBlocks
    val capsuleFit = if (pillBlocks == null) {
        null
    } else {
        // Integer rounding of each pill and the trigger can add up to ~1px each: keep that much in hand so a
        // capsule that is exactly filled never turns scrollable by a pixel.
        val slackPx = 2f * (pillBlocks.size + 1)
        fitCapsuleRow(
            availablePx = capsuleContentWidth - slackPx,
            triggerBlockPx = targetBtnWidthPx - leadPx - trailPx,
            pillBlocksPx = pillBlocks,
            metrics = fitMetrics,
        )
    }
    val targetFit = if (compact && capsuleFit != null) capsuleFit else baseFit
    val blocksKnown = pillBlocks != null
    LaunchedEffect(targetFit, reducedMotion, blocksKnown) {
        // The first fit made from measured text lands directly (the page may open with the bar already collapsed).
        morph.morphTo(targetFit, baseFit, animate = !reducedMotion && morph.primed)
        if (blocksKnown) morph.primed = true
    }
    return firstLevel
}

@Composable
internal fun FilterStripLayout(
    expanded: Boolean,
    mirrored: Boolean,
    choreography: FexpChoreography,
    baseFit: CapsuleFit,
    firstLevel: CapsuleFirstLevel,
    label: StripLabel,
    trailingContent: (@Composable () -> Unit)?,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val morph = firstLevel.morph
    val scrollState = rememberStripScroll(expanded)
    val metrics = remember(baseFit) { StripLayoutMetrics(baseFit) }
    val geometry = remember(density, mirrored, label) {
        StripGeometry(density, mirrored, label)
    }
    val chipRow: @Composable (Modifier) -> Unit = { rowModifier ->
        FilterChipRow(
            modifier = rowModifier,
            scrollState = scrollState,
            inline = mirrored,
            reverseScrolling = mirrored,
        ) {
            Layout(
                content = content,
            ) { measurables, constraints ->
                measureStrip(measurables, constraints, geometry, expanded, choreography, morph, baseFit, metrics)
            }
        }
    }

    if (mirrored) {
        // Takes only the resting width (trigger + rest) in the parent's layout; the open options run past its start
        // edge, up to the width the parent allows. The row is end-anchored, so the trigger never moves.
        chipRow(
            modifier.layout { measurable, constraints ->
                val row = measurable.measure(constraints.copy(minWidth = 0))
                val width = metrics.restingWidth.coerceIn(0, row.width).coerceAtLeast(constraints.minWidth)
                layout(width, row.height) {
                    row.placeRelative(width - row.width, 0)
                }
            },
        )
    } else if (trailingContent == null) {
        // Fill available width so horizontalScroll's clip covers the full strip during FitMorph: layoutFit stays on
        // the narrower capsule fit throughout the 300ms expand/collapse while graphicsLayer offsets push the rightmost
        // pills further right; wrapping to layoutFit would slice them off mid-flight and flash them back at the end.
        chipRow(modifier.fillMaxWidth())
    } else {
        StripWithTrailing(
            expanded = expanded,
            inCapsule = morph.layoutFit != baseFit,
            visualContentRightPx = {
                geometry.visualRight(metrics, morph, choreography, firstLevel.pillBlocks?.size ?: 0, scrollState.value)
            },
            chipRow = chipRow,
            trailingContent = trailingContent,
            modifier = modifier,
        )
    }
}

private class StripGeometry(density: Density, val mirrored: Boolean, label: StripLabel) {
    private val leadPx = with(density) { FilterBarTokens.ChipLeadingPad.toPx() }
    private val minBtnWPx = with(density) { MinTriggerWidth.roundToPx() }
    private val startPadPx = with(density) { FilterBarTokens.HorizontalPad.toPx() }
    private val gap2Px = with(density) { 2.dp.roundToPx() }
    val restShiftPx = with(density) { 16.dp.toPx() } * if (mirrored) -1f else 1f
    val triggerWidth = { fit: CapsuleFit ->
        fitTriggerWidth(label.buttonWidth.value, leadPx, fit).coerceAtLeast(minBtnWPx)
    }
    val separatorWidth = { fit: CapsuleFit -> fit.separatorPx.roundToInt() }

    fun visualRight(
        metrics: StripLayoutMetrics,
        morph: FitMorph,
        choreography: FexpChoreography,
        pillCount: Int,
        scrollOffset: Int,
    ): Float {
        val visTrigger = morph.visual(triggerWidth)
        val contentEnd = if (!metrics.hasRest) {
            startPadPx + visTrigger
        } else {
            val laidOutRestW = metrics.restWidth
            val laidOutFit = metrics.layoutFit
            val visRest = morph.visual { fit -> visualRestWidth(laidOutRestW, pillCount, laidOutFit, fit) }
            val restShift = if (choreography.isSettled) 0f else restShiftPx * choreography.restTxFrac()
            startPadPx + visTrigger + gap2Px + morph.visual(separatorWidth) + visRest + restShift
        }
        return (contentEnd - scrollOffset).coerceAtLeast(0f)
    }
}

private fun MeasureScope.measureStrip(
    measurables: List<Measurable>,
    constraints: Constraints,
    geometry: StripGeometry,
    expanded: Boolean,
    choreography: FexpChoreography,
    morph: FitMorph,
    baseFit: CapsuleFit,
    metrics: StripLayoutMetrics,
): MeasureResult = with(geometry) {
    val chipH = FilterBarTokens.ChipHeight.roundToPx()
    val gap2 = 2.dp.roundToPx()
    val gap6 = 6.dp.roundToPx()
    val layoutFit = morph.layoutFit
    val btnW = triggerWidth(layoutFit)
    val restX = btnW + gap2 + separatorWidth(layoutFit)

    val btnPlaceable = measurables.first { it.layoutId == ID_FEXP_BTN }
        .measure(Constraints.fixed(btnW, chipH))
    val unbounded = Constraints(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = 0, maxHeight = chipH)
    val sepPlaceable = measurables.firstOrNull { it.layoutId == ID_FEXP_SEP }?.measure(unbounded)
    val restPlaceable = measurables.firstOrNull { it.layoutId == ID_FEXP_REST }?.measure(unbounded)
    val optsPlaceable = measurables.first { it.layoutId == ID_FEXP_OPTS }.measure(unbounded)

    val clip = choreography.clipProgress()
    val restA = choreography.restAlpha()
    // The options still take room while their clip closes, but they are placed (and so touchable) only
    // while something of them is drawn: once faded out, the rest / page underneath takes touches at once.
    val showOpts = expanded || clip > 0.002f
    val placeOpts = showOpts && (expanded || choreography.optionsDrawn())
    // The rest is placed only while it shows: closing, it takes taps from the moment it starts to fade in.
    val showRest = restA > 0.002f

    val restEnd = if (restPlaceable != null) restX + restPlaceable.width else btnW
    metrics.restingWidth = restEnd
    metrics.restWidth = restPlaceable?.width ?: 0
    metrics.hasRest = restPlaceable != null
    metrics.layoutFit = layoutFit
    val optsEnd = btnW + gap6 + optsPlaceable.width
    val totalW = when {
        expanded -> maxOf(optsEnd, if (showRest) restEnd else btnW)
        showOpts -> maxOf(restEnd, btnW + gap6 + (optsPlaceable.width * clip).roundToInt())
        else -> restEnd
    }.coerceAtLeast(constraints.minWidth)

    layout(totalW, chipH) {
        // Positions are worked out from the trigger outwards, then mirrored for EndToStart.
        val x = { start: Int, width: Int -> if (mirrored) totalW - start - width else start }
        btnPlaceable.placeRelative(x(0, btnW), 0)
        if (showRest && sepPlaceable != null) {
            val fullSeparator = separatorWidth(baseFit).toFloat()
            sepPlaceable.placeRelativeWithLayer(x(btnW + gap2, sepPlaceable.width), 0) {
                val shown = if (fullSeparator > 0f) morph.visual(separatorWidth) / fullSeparator else 0f
                alpha = restA * shown.coerceIn(0f, 1f)
                translationX = restShiftPx * choreography.restTxFrac() + morph.offset(triggerWidth)
            }
        }
        if (showRest && restPlaceable != null) {
            restPlaceable.placeRelativeWithLayer(x(restX, restPlaceable.width), 0) {
                alpha = restA
                translationX = restShiftPx * choreography.restTxFrac() +
                    morph.offset(triggerWidth) + morph.offset(separatorWidth)
            }
        }
        if (placeOpts) {
            optsPlaceable.placeRelativeWithLayer(x(btnW + gap6, optsPlaceable.width), 0) {
                translationX = morph.offset(triggerWidth)
            }
        }
    }
}

private const val ID_STRIP_ROW = "strip_row"
private const val ID_STRIP_TRAILING = "strip_trailing"

/** Gap between the trailing slot and the strip's right edge (same inset as the summary lines under the bar). */
private val TrailingEndPad = 20.dp

/** Overlap distance over which [trailingClearance] eases from `1f` down to `0f` as the chips clear the trailing slot. */
private val TrailingClearanceFade = 12.dp

/**
 * Last measured geometry of the strip's resting row, written in layout and read in [StripWithTrailing]'s draw layer
 * to derive the exact visual right edge of the chips across [FitMorph] without triggering extra layout passes.
 */
@Stable
private class StripLayoutMetrics(initialFit: CapsuleFit) {
    var restingWidth: Int = 0
    var restWidth: Int = 0
    var hasRest: Boolean = false
    var layoutFit: CapsuleFit = initialFit
}

/**
 * Width of the resting [FilterPillGroup] at [targetFit], derived from its measured width at [layoutFit].
 * Each of the [pillCount] pills changes width by `2 * (targetPad - layoutPad)` (matching [fitPillWidth]), so
 * interpolating with [FitMorph.visual] stays continuous when [FitMorph.layoutFit] switches at the end of a morph.
 */
internal fun visualRestWidth(
    laidOutRestWidthPx: Int,
    pillCount: Int,
    layoutFit: CapsuleFit,
    targetFit: CapsuleFit,
): Int = (laidOutRestWidthPx + 2 * pillCount * (targetFit.padPx.roundToInt() - layoutFit.padPx.roundToInt()))
    .coerceAtLeast(0)

/**
 * Visibility factor in `[0f, 1f]` for the trailing slot against the chip row's visible right edge.
 *
 * Returns `1f` once `min(visualContentRightPx, rowMaxPx)` is at or left of [trailingLeftPx] (no overlap). While the
 * chips still extend past [trailingLeftPx], eases linearly to `0f` over [fadeSpanPx] so the trailing text neither
 * paints over a filter chip nor pops in abruptly.
 */
internal fun trailingClearance(
    trailingLeftPx: Float,
    visualContentRightPx: Float,
    rowMaxPx: Float,
    fadeSpanPx: Float,
): Float {
    val visibleChipRight = minOf(visualContentRightPx, rowMaxPx)
    val overlap = visibleChipRight - trailingLeftPx
    if (overlap <= 0f) return 1f
    if (fadeSpanPx <= 0f) return 0f
    return (1f - overlap / fadeSpanPx).coerceIn(0f, 1f)
}


@Composable
private fun TrailingVisibility(
    visible: Boolean,
    compact: Boolean,
    alpha: Animatable<Float, AnimationVector1D>,
    room: Animatable<Float, AnimationVector1D>,
) {
    val reducedMotion = rememberIsReducedMotion()
    LaunchedEffect(visible, compact, reducedMotion) {
        if (reducedMotion) {
            val target = if (visible) 1f else 0f
            alpha.snapTo(target)
            room.snapTo(target)
            return@LaunchedEffect
        }
        if (visible) {
            val spec = Motion.fadeInAfterExit<Float>(Motion.Medium)
            coroutineScope {
                launch { alpha.animateTo(1f, spec) }
                launch { room.animateTo(1f, spec) }
            }
        } else if (compact) {
            // 收起时立即归零预留宽度，防止 maxW 快速收窄期间挤窄 chipRow 裁掉最右侧筛选词。
            room.snapTo(0f)
            alpha.animateTo(0f, Motion.fadeOutFast())
        } else {
            coroutineScope {
                launch { alpha.animateTo(0f, Motion.fadeOutFast()) }
                launch { room.animateTo(0f, Motion.fadeOutFast()) }
            }
        }
    }
}

@Composable
private fun StripWithTrailing(
    expanded: Boolean,
    inCapsule: Boolean,
    visualContentRightPx: () -> Float,
    chipRow: @Composable (Modifier) -> Unit,
    trailingContent: @Composable () -> Unit,
    modifier: Modifier,
) {
    // 顶部栏收起或选项条展开时立即 t1 淡出；收起时当帧归零预留宽度，防止胶囊收窄期间挤窄 chipRow 裁掉最右侧筛选词。
    // 展开时与顶栏标题同节奏（t1 后 t2 淡入并同步收回预留宽度），无需等待 300ms 胶囊变形结束；绘制层再按
    // trailingClearance 校验筛选条此刻真实视觉右缘，确保窄屏或长触发词下绝不叠字、绝不闪烁。
    val compact = LocalFilterCompact.current
    val visible = !expanded && !compact
    val alpha = remember { Animatable(if (visible) 1f else 0f) }
    val room = remember { Animatable(if (visible) 1f else 0f) }
    val lastExpandedWidth = remember { IntArray(1) }
    TrailingVisibility(visible, compact, alpha, room)

    Layout(
        content = {
            chipRow(Modifier.layoutId(ID_STRIP_ROW))
            Box(modifier = Modifier.layoutId(ID_STRIP_TRAILING), contentAlignment = Alignment.CenterEnd) {
                trailingContent()
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val chipH = FilterBarTokens.ChipHeight.roundToPx()
        val endPad = TrailingEndPad.roundToPx()
        val clearanceFadePx = TrailingClearanceFade.toPx()
        val bounded = constraints.hasBoundedWidth
        val trailing = measurables.first { it.layoutId == ID_STRIP_TRAILING }.measure(
            Constraints(
                maxWidth = if (bounded) constraints.maxWidth else Constraints.Infinity,
                maxHeight = chipH,
            ),
        )
        // Read in the layout phase only. On collapse, drop reserved width on frame 0 so the row keeps the full maxW.
        val r = if (compact) 0f else room.value
        val reserved = if (trailing.width > 0) ((trailing.width + endPad) * r).roundToInt() else 0
        val rowMax = if (bounded) (constraints.maxWidth - reserved).coerceAtLeast(0) else Constraints.Infinity
        // Stretch the chip row to rowMax when bounded so horizontalScroll's clip never trims FitMorph-shifted pills.
        val row = measurables.first { it.layoutId == ID_STRIP_ROW }
            .measure(constraints.copy(minWidth = if (bounded) rowMax else 0, maxWidth = rowMax))
        val width = if (bounded) constraints.maxWidth else row.width + reserved
        if (!compact && !inCapsule && bounded) lastExpandedWidth[0] = width
        val showTrailing = alpha.value > 0.001f && trailing.width > 0
        val anchorWidth = if ((compact || inCapsule) && lastExpandedWidth[0] > width) lastExpandedWidth[0] else width
        layout(width, row.height) {
            row.placeRelative(0, 0)
            if (showTrailing) {
                val trailingX = anchorWidth - endPad - trailing.width
                trailing.placeRelativeWithLayer(trailingX, (chipH - trailing.height) / 2) {
                    val clearance = if (bounded) {
                        trailingClearance(
                            trailingLeftPx = trailingX.toFloat(),
                            visualContentRightPx = visualContentRightPx(),
                            rowMaxPx = rowMax.toFloat(),
                            fadeSpanPx = clearanceFadePx,
                        )
                    } else {
                        1f
                    }
                    this.alpha = alpha.value * clearance
                }
            }
        }
    }
}
