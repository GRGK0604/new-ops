package com.newapi.ops.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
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
import androidx.compose.ui.util.lerp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.ChipLabelStyle
import com.newapi.ops.ui.theme.EaseEmphasized
import com.newapi.ops.ui.theme.EaseExit
import com.newapi.ops.ui.theme.EaseStandard
import com.newapi.ops.ui.theme.Motion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Stable
private class FexpChoreography(initialExpanded: Boolean) {
    var targetExpanded by mutableStateOf(initialExpanded)
    val clockMs = Animatable(SettledClockMs)
    var totalDurationMs: Float = 1f
    var selectedIdxSnapshot: Int = 0

    var startClip: Float = if (initialExpanded) 1f else 0f
    var startRestAlpha: Float = if (initialExpanded) 0f else 1f
    var startRestTxFrac: Float = if (initialExpanded) 1f else 0f
    var startIndAlpha: Float = if (initialExpanded) 1f else 0f

    val isSettled: Boolean
        get() = clockMs.value >= totalDurationMs

    fun clipProgress(): Float {
        val t = clockMs.value
        if (t >= totalDurationMs) return if (targetExpanded) 1f else 0f
        return if (targetExpanded) {
            val p = EaseEmphasized.transform(((t - Motion.Fast) / Motion.Slow.toFloat()).coerceIn(0f, 1f))
            lerp(startClip, 1f, p)
        } else {
            val p = EaseExit.transform((t / Motion.Medium.toFloat()).coerceIn(0f, 1f))
            lerp(startClip, 0f, p)
        }
    }

    fun restAlpha(): Float {
        val t = clockMs.value
        if (t >= totalDurationMs) return if (targetExpanded) 0f else 1f
        return if (targetExpanded) {
            val p = EaseStandard.transform((t / Motion.Fast.toFloat()).coerceIn(0f, 1f))
            lerp(startRestAlpha, 0f, p)
        } else {
            val p = EaseStandard.transform(((t - Motion.Fast) / Motion.Medium.toFloat()).coerceIn(0f, 1f))
            lerp(startRestAlpha, 1f, p)
        }
    }

    fun restTxFrac(): Float {
        val t = clockMs.value
        if (t >= totalDurationMs) return if (targetExpanded) 1f else 0f
        return if (targetExpanded) {
            val p = EaseExit.transform((t / Motion.Medium.toFloat()).coerceIn(0f, 1f))
            lerp(startRestTxFrac, 1f, p)
        } else {
            val p = EaseEmphasized.transform((t / Motion.Slow.toFloat()).coerceIn(0f, 1f))
            lerp(startRestTxFrac, 0f, p)
        }
    }

    fun optionAlpha(index: Int): Float {
        val t = clockMs.value
        if (t >= totalDurationMs) return if (targetExpanded) 1f else 0f
        return if (targetExpanded) {
            val delay = Motion.Fast + index * Motion.FexpStaggerStep
            EaseStandard.transform(((t - delay) / Motion.Medium.toFloat()).coerceIn(0f, 1f))
        } else {
            1f - EaseStandard.transform((t / Motion.Fast.toFloat()).coerceIn(0f, 1f))
        }
    }

    fun optionTxFrac(index: Int): Float {
        val t = clockMs.value
        if (t >= totalDurationMs) return if (targetExpanded) 0f else 1f
        return if (targetExpanded) {
            val delay = Motion.Fast + index * Motion.FexpStaggerStep
            1f - EaseEmphasized.transform(((t - delay) / Motion.Slow.toFloat()).coerceIn(0f, 1f))
        } else {
            EaseExit.transform((t / Motion.Medium.toFloat()).coerceIn(0f, 1f))
        }
    }

    fun indicatorAlpha(): Float {
        val t = clockMs.value
        if (t >= totalDurationMs) return if (targetExpanded) 1f else 0f
        return if (targetExpanded) {
            val delay = Motion.Fast + selectedIdxSnapshot.coerceAtLeast(0) * Motion.FexpStaggerStep + Motion.FexpIndicatorExtraDelay
            val p = EaseStandard.transform(((t - delay) / Motion.Medium.toFloat()).coerceIn(0f, 1f))
            lerp(startIndAlpha, 1f, p)
        } else {
            val p = EaseStandard.transform((t / Motion.Fast.toFloat()).coerceIn(0f, 1f))
            lerp(startIndAlpha, 0f, p)
        }
    }

    companion object {
        private const val SettledClockMs = 10_000f
    }
}

private const val ID_FEXP_BTN = "fexp_btn"
private const val ID_FEXP_REST = "fexp_rest"
private const val ID_FEXP_OPTS = "fexp_opts"

/**
 * Prototype `.fexp` expandable filter strip shared by Channels (`chGroup`), Logs and Home (`lgRange`, via [TimeRangeStrip]):
 * - Trigger button smoothly morphs width (`300ms EaseEmphasized`), fades old text out (`120ms EaseStandard`)
 *   then new text in (`200ms EaseStandard`), and rotates chevron `0° -> 90°` (`300ms EaseEmphasized`).
 * - Trailing filter items (`.fexp-rest`) fade out (`120ms EaseStandard`) and shift right `+16dp` (`200ms EaseExit`),
 *   reversing on collapse (`120ms` delayed `200ms` fade-in + `300ms` slide back).
 * - Option pills (`.fexp-opts`) clip-reveal left-to-right (`120ms` delay, `300ms EaseEmphasized`),
 *   stagger-slide in at `24ms` intervals from `-8dp`, and fade the dark slider in after `120 + selIdx*24 + 60ms`.
 * - Scrolls horizontal filter row smoothly back to `0` on expand.
 *
 * Inside the floating capsule the trigger stays where the finger is instead: it keeps its label (no width morph),
 * the row does not scroll, and options reveal rightwards inside the fixed-slot capsule. Closing runs the same path
 * back, restores the scroll position the row had when it opened, and only then updates the trigger to the newly
 * picked value.
 *
 * [trailingContent] (optional) sits at the far right of the strip's full width, vertically centred on the chips,
 * and the chip row scrolls within whatever space is left. It makes way whenever the options are open or the top bar
 * collapses into the floating capsule (t1 fade-out, then its space is released) and comes back with a t2 fade-in
 * after t1, in step with the rest filters. Without it the strip lays out exactly as before.
 */
@Composable
fun ExpandableFilterStrip(
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    expandedTitle: String,
    collapsedLabel: String,
    isActive: Boolean,
    options: List<String>,
    selectedOptionIndex: Int,
    onOptionClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    trailingContent: (@Composable () -> Unit)? = null,
    restContent: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val density = LocalDensity.current
    val scrollState = rememberScrollState()
    val textMeasurer = rememberTextMeasurer()
    val floating = LocalFilterFloating.current

    val scrollBeforeExpand = remember { IntArray(1) }
    LaunchedEffect(expanded) {
        if (floating) {
            if (expanded) {
                scrollBeforeExpand[0] = scrollState.value
            } else if (scrollState.value != scrollBeforeExpand[0]) {
                scrollState.animateScrollTo(scrollBeforeExpand[0], Motion.moveTween(Motion.Slow))
            }
        } else if (expanded && scrollState.value > 0) {
            scrollState.animateScrollTo(0, Motion.moveTween(Motion.Slow))
        }
    }

    val choreography = remember { FexpChoreography(expanded) }
    val animatingOpen by remember {
        derivedStateOf { choreography.targetExpanded || !choreography.isSettled }
    }
    val holdLabel = floating && (expanded || animatingOpen)

    // Floating: the trigger keeps the value it showed when it was tapped until the options have closed again,
    // then updates in place.
    val floatingLabel = rememberLastNonNull(collapsedLabel.takeIf { !holdLabel }) ?: collapsedLabel
    val targetLabel = if (expanded && !floating) expandedTitle else floatingLabel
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
    val targetBtnWidthPx = remember(targetLabel, density, chromeWidthPx) {
        val textW = textMeasurer.measure(text = targetLabel, style = ChipLabelStyle, maxLines = 1).size.width
        textW.toFloat().coerceAtMost(labelMaxPx) + chromeWidthPx
    }

    var displayedLabel by remember { mutableStateOf(targetLabel) }
    val labelAlpha = remember { Animatable(1f) }
    val btnWidthAnim = remember { Animatable(targetBtnWidthPx) }
    var firstMount by remember { mutableStateOf(true) }

    LaunchedEffect(targetLabel, targetBtnWidthPx) {
        if (firstMount) {
            firstMount = false
            displayedLabel = targetLabel
            btnWidthAnim.snapTo(targetBtnWidthPx)
        } else if (targetLabel != displayedLabel) {
            coroutineScope {
                launch {
                    btnWidthAnim.animateTo(targetBtnWidthPx, Motion.moveTween(Motion.Slow))
                }
                launch {
                    labelAlpha.animateTo(0f, Motion.fadeOutFast())
                    displayedLabel = targetLabel
                    labelAlpha.animateTo(1f, Motion.standardTween(Motion.Medium))
                }
            }
        } else {
            btnWidthAnim.snapTo(targetBtnWidthPx)
        }
    }

    LaunchedEffect(expanded) {
        if (expanded != choreography.targetExpanded) {
            choreography.startClip = choreography.clipProgress()
            choreography.startRestAlpha = choreography.restAlpha()
            choreography.startRestTxFrac = choreography.restTxFrac()
            choreography.startIndAlpha = choreography.indicatorAlpha()
            choreography.selectedIdxSnapshot = selectedOptionIndex.coerceAtLeast(0)
            choreography.targetExpanded = expanded
            val totalMs = if (expanded) {
                val maxOptEnd = Motion.Fast + (options.size - 1).coerceAtLeast(0) * Motion.FexpStaggerStep + Motion.Slow
                val indEnd = Motion.Fast + choreography.selectedIdxSnapshot * Motion.FexpStaggerStep + Motion.FexpIndicatorExtraDelay + Motion.Medium
                maxOf(maxOptEnd, indEnd).toFloat()
            } else {
                (Motion.Fast + Motion.Medium).toFloat()
            }
            choreography.totalDurationMs = totalMs
            choreography.clockMs.snapTo(0f)
            choreography.clockMs.animateTo(
                targetValue = totalMs,
                animationSpec = tween(durationMillis = totalMs.roundToInt(), easing = LinearEasing),
            )
        }
    }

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
        targetValue = if (expanded) 90f else 0f,
        animationSpec = Motion.moveTween(Motion.Slow),
        label = "fexp_chevron",
    )

    val restShiftPx = with(density) { 16.dp.toPx() }
    val optSlidePx = with(density) { (-8).dp.toPx() }
    val clipExtraPx = with(density) { 4.dp.toPx() }
    val clipRadiusPx = with(density) { (FilterBarTokens.ChipHeight / 2).toPx() }
    val clipPath = remember { Path() }
    val labelEndPad = FilterBarTokens.ChipIconGap + FilterBarTokens.ChipTrailingIconSize + FilterBarTokens.ChipTrailingIconPad

    val chipRow: @Composable (Modifier) -> Unit = { rowModifier ->
        FilterChipRow(
            modifier = rowModifier,
            scrollState = scrollState,
        ) {
            Layout(
                content = {
                    // 1. Trigger button `.fexp-btn`
                    Box(
                        modifier = Modifier
                            .layoutId(ID_FEXP_BTN)
                            .height(FilterBarTokens.ChipHeight)
                            .clip(RoundedCornerShape(FilterBarTokens.ChipHeight / 2))
                            .background(triggerBg)
                            .clickable(onClick = onToggleExpand)
                            .clearAndSetSemantics {
                                contentDescription = targetLabel
                                stateDescription = if (expanded) "已展开" else "已收起"
                                role = Role.Button
                                onClick { onToggleExpand(); true }
                            },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = displayedLabel,
                            color = triggerFg,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            style = ChipLabelStyle,
                            modifier = Modifier
                                .padding(start = FilterBarTokens.ChipLeadingPad, end = labelEndPad)
                                .graphicsLayer { alpha = labelAlpha.value },
                        )
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = triggerFg,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = FilterBarTokens.ChipTrailingIconPad)
                                .size(FilterBarTokens.ChipTrailingIconSize)
                                .graphicsLayer { rotationZ = chevronRotation },
                        )
                    }

                    // 2. Trailing rest filters `.fexp-rest` (none when the strip is the only filter, e.g. the home range).
                    if (restContent != null) Row(
                        modifier = Modifier
                            .layoutId(ID_FEXP_REST)
                            .height(FilterBarTokens.ChipHeight)
                            .then(
                                if (expanded) {
                                    Modifier.pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                                ev.changes.forEach { it.consume() }
                                            }
                                        }
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Keyed on `floating` only: opening / closing the strip must not re-run the scroll-into-view.
                        CompositionLocalProvider(LocalFilterFloating provides floating) {
                            FilterSeparator()
                            restContent()
                        }
                    }

                    // 3. Expanded options `.fexp-opts`
                    Box(
                        modifier = Modifier
                            .layoutId(ID_FEXP_OPTS)
                            .height(FilterBarTokens.ChipHeight)
                            .then(
                                if (!expanded) {
                                    Modifier.pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                                ev.changes.forEach { it.consume() }
                                            }
                                        }
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .drawWithContent {
                                val clip = choreography.clipProgress()
                                if (clip <= 0.001f) return@drawWithContent
                                if (clip >= 0.999f) {
                                    drawContent()
                                } else {
                                    val rightEdge = (size.width + clipExtraPx) * clip
                                    clipPath.reset()
                                    clipPath.addRoundRect(
                                        RoundRect(
                                            left = 0f,
                                            top = 0f,
                                            right = rightEdge,
                                            bottom = size.height,
                                            cornerRadius = CornerRadius(clipRadiusPx, clipRadiusPx),
                                        ),
                                    )
                                    clipPath(clipPath) {
                                        this@drawWithContent.drawContent()
                                    }
                                }
                            },
                    ) {
                        // Options never auto-scroll: that would drag the trigger out from under the finger.
                        CompositionLocalProvider(LocalFilterFloating provides false) {
                            FilterPillGroup(
                                options = options,
                                selectedIndex = selectedOptionIndex,
                                onSelect = onOptionClick,
                                indicatorAlpha = { choreography.indicatorAlpha() },
                                optionLayer = { idx ->
                                    alpha = choreography.optionAlpha(idx)
                                    translationX = optSlidePx * choreography.optionTxFrac(idx)
                                },
                            )
                        }
                    }
                },
            ) { measurables, constraints ->
                val chipH = FilterBarTokens.ChipHeight.roundToPx()
                val gap2 = 2.dp.roundToPx()
                val gap6 = 6.dp.roundToPx()
                val btnW = btnWidthAnim.value.roundToInt().coerceAtLeast(36.dp.roundToPx())

                val btnPlaceable = measurables.first { it.layoutId == ID_FEXP_BTN }
                    .measure(Constraints.fixed(btnW, chipH))
                val unbounded = Constraints(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = 0, maxHeight = chipH)
                val restPlaceable = measurables.firstOrNull { it.layoutId == ID_FEXP_REST }?.measure(unbounded)
                val optsPlaceable = measurables.first { it.layoutId == ID_FEXP_OPTS }.measure(unbounded)

                val clip = choreography.clipProgress()
                val restA = choreography.restAlpha()
                val showOpts = expanded || clip > 0.002f
                val showRest = !expanded || restA > 0.002f

                val restEnd = if (restPlaceable != null) btnW + gap2 + restPlaceable.width else btnW
                val optsEnd = btnW + gap6 + optsPlaceable.width
                val totalW = when {
                    expanded -> maxOf(optsEnd, if (showRest) restEnd else btnW)
                    showOpts -> maxOf(restEnd, btnW + gap6 + (optsPlaceable.width * clip).roundToInt())
                    else -> restEnd
                }.coerceAtLeast(constraints.minWidth)

                layout(totalW, chipH) {
                    btnPlaceable.placeRelative(0, 0)
                    if (showRest && restPlaceable != null) {
                        restPlaceable.placeRelativeWithLayer(btnW + gap2, 0) {
                            alpha = restA
                            translationX = restShiftPx * choreography.restTxFrac()
                        }
                    }
                    if (showOpts) {
                        optsPlaceable.placeRelative(btnW + gap6, 0)
                    }
                }
            }
        }
    }

    if (trailingContent == null) {
        chipRow(modifier)
    } else {
        StripWithTrailing(
            expanded = expanded,
            chipRow = chipRow,
            trailingContent = trailingContent,
            modifier = modifier,
        )
    }
}

private const val ID_STRIP_ROW = "strip_row"
private const val ID_STRIP_TRAILING = "strip_trailing"

/** Gap between the trailing slot and the strip's right edge (same inset as the summary lines under the bar). */
private val TrailingEndPad = 20.dp

@Composable
private fun StripWithTrailing(
    expanded: Boolean,
    chipRow: @Composable (Modifier) -> Unit,
    trailingContent: @Composable () -> Unit,
    modifier: Modifier,
) {
    val shown = !expanded && !LocalFilterCompact.current
    val alpha = remember { Animatable(if (shown) 1f else 0f) }
    LaunchedEffect(shown) {
        alpha.animateTo(
            targetValue = if (shown) 1f else 0f,
            animationSpec = if (shown) Motion.fadeInAfterExit() else Motion.fadeOutFast(),
        )
    }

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
        val bounded = constraints.hasBoundedWidth
        val trailing = measurables.first { it.layoutId == ID_STRIP_TRAILING }.measure(
            Constraints(
                maxWidth = if (bounded) constraints.maxWidth else Constraints.Infinity,
                maxHeight = chipH,
            ),
        )
        // Only alpha is read here (layout phase): the space is held while the slot is visible or fading, and handed
        // to the chip row once it has faded out, so the options never get squeezed by it.
        val a = alpha.value
        val visible = a > 0.001f && trailing.width > 0
        val reserved = if ((shown || visible) && trailing.width > 0) trailing.width + endPad else 0
        val rowMax = if (bounded) (constraints.maxWidth - reserved).coerceAtLeast(0) else Constraints.Infinity
        val row = measurables.first { it.layoutId == ID_STRIP_ROW }
            .measure(constraints.copy(minWidth = 0, maxWidth = rowMax))
        val width = if (bounded) constraints.maxWidth else row.width + reserved
        layout(width, row.height) {
            row.placeRelative(0, 0)
            if (visible) {
                trailing.placeRelativeWithLayer(width - endPad - trailing.width, (chipH - trailing.height) / 2) {
                    this.alpha = a
                }
            }
        }
    }
}
