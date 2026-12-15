package com.newapi.ops.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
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
import com.newapi.ops.ui.theme.rememberIsReducedMotion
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
private const val ID_FEXP_SEP = "fexp_sep"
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
 * In the floating capsule the first level (trigger + a [FilterPillGroup] in [restContent]) is laid out again so it
 * fills the capsule with larger text ([fitCapsuleRow]); the separator folds away. The layout changes once at each end
 * of the fly-up and the transition in between is drawn by graphics layers only (see [FitMorph]), so nothing is
 * re-measured per frame. Other content in [restContent] is not refitted; put a single [FilterPillGroup] there.
 *
 * [trailingContent] (optional) sits at the far right of the strip's full width, vertically centred on the chips,
 * and the chip row scrolls within whatever space is left. It makes way whenever the options are open or the top bar
 * collapses into the floating capsule (t1 fade-out, its space handed back as it fades) and comes back with a t2 fade-in
 * after t1, once the options have closed and the bar has fully expanded. Without it the strip lays out exactly as before.
 *
 * Keep [trailingContent] declared before [restContent]: call sites pass the rest filters as the trailing lambda.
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
    val compact = LocalFilterCompact.current
    val capsuleContentWidth = LocalCapsuleContentWidth.current
    val reducedMotion = rememberIsReducedMotion()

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

    // First level (trigger + rest pills) in the floating capsule: one fit, computed from the capsule width and the
    // text blocks, that makes them fill the capsule with larger text (see [fitCapsuleRow]). The layout switches to it
    // once when the bar starts collapsing and back once it has fully expanded; in between only graphics layers and
    // draw calls move, in step with the fly-up (t3 EaseEmphasized). The expanded options are not touched.
    val leadPx = with(density) { FilterBarTokens.ChipLeadingPad.toPx() }
    val trailPx = with(density) { FilterBarTokens.ChipTrailingIconPad.toPx() }
    val baseFit = remember(density) {
        with(density) {
            CapsuleFit(
                textScale = 1f,
                // The trigger's leading padding, and also the side padding of FilterPillGroup options (both 12dp).
                padPx = FilterBarTokens.ChipLeadingPad.toPx(),
                // [FilterSeparator] (1dp line + 2dp margin on each side) and the 2dp gap after it.
                separatorPx = (2 * 2.dp.roundToPx() + 1.dp.roundToPx() + 2.dp.roundToPx()).toFloat(),
            )
        }
    }
    val fitMetrics = remember(density) {
        with(density) {
            CapsuleFitMetrics(
                triggerTrailPx = FilterBarTokens.ChipTrailingIconPad.toPx(),
                gapPx = 2.dp.toPx(),
                padMinPx = CapsulePadMin.toPx(),
                padPreferredPx = CapsulePadPreferred.toPx(),
                padMaxPx = CapsulePadMax.toPx(),
                maxTextScale = 1f / FloatingChipScale,
            )
        }
    }
    val firstLevel = remember(baseFit) { CapsuleFirstLevel(FitMorph(baseFit)) }
    val morph = firstLevel.morph
    val pillBlocks = if (restContent == null) emptyList() else firstLevel.pillBlocks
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

    val chipRow: @Composable (Modifier) -> Unit = { rowModifier ->
        FilterChipRow(
            modifier = rowModifier,
            scrollState = scrollState,
        ) {
            Layout(
                content = {
                    // 1. Trigger button `.fexp-btn`
                    FexpTrigger(
                        label = displayedLabel,
                        labelAlpha = { labelAlpha.value },
                        contentDescription = targetLabel,
                        expanded = expanded,
                        background = triggerBg,
                        foreground = triggerFg,
                        chevronRotation = { chevronRotation },
                        baseWidthPx = { btnWidthAnim.value },
                        leadPx = leadPx,
                        trailPx = trailPx,
                        morph = morph,
                        onToggle = onToggleExpand,
                        modifier = Modifier.layoutId(ID_FEXP_BTN),
                    )

                    // 2. Trailing rest filters `.fexp-rest` (none when the strip is the only filter, e.g. the home range),
                    // after a separator that folds away in the floating capsule.
                    if (restContent != null) {
                        FilterSeparator(modifier = Modifier.layoutId(ID_FEXP_SEP))
                        Row(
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
                            CompositionLocalProvider(
                                LocalFilterFloating provides floating,
                                LocalCapsuleFirstLevel provides firstLevel,
                            ) {
                                restContent()
                            }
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
                val minBtnW = MinTriggerWidth.roundToPx()
                val triggerWidth = { fit: CapsuleFit ->
                    fitTriggerWidth(btnWidthAnim.value, leadPx, trailPx, fit).coerceAtLeast(minBtnW)
                }
                val separatorWidth = { fit: CapsuleFit -> fit.separatorPx.roundToInt() }
                // Laid out with the morph's layout fit (switches once per transition). Where things are drawn follows
                // the morph progress through the layers below, without measuring again.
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
                val showOpts = expanded || clip > 0.002f
                val showRest = !expanded || restA > 0.002f

                val restEnd = if (restPlaceable != null) restX + restPlaceable.width else btnW
                val optsEnd = btnW + gap6 + optsPlaceable.width
                val totalW = when {
                    expanded -> maxOf(optsEnd, if (showRest) restEnd else btnW)
                    showOpts -> maxOf(restEnd, btnW + gap6 + (optsPlaceable.width * clip).roundToInt())
                    else -> restEnd
                }.coerceAtLeast(constraints.minWidth)

                layout(totalW, chipH) {
                    btnPlaceable.placeRelative(0, 0)
                    if (showRest && sepPlaceable != null) {
                        val fullSeparator = separatorWidth(baseFit).toFloat()
                        sepPlaceable.placeRelativeWithLayer(btnW + gap2, 0) {
                            val shown = if (fullSeparator > 0f) morph.visual(separatorWidth) / fullSeparator else 0f
                            alpha = restA * shown.coerceIn(0f, 1f)
                            translationX = restShiftPx * choreography.restTxFrac() + morph.offset(triggerWidth)
                        }
                    }
                    if (showRest && restPlaceable != null) {
                        restPlaceable.placeRelativeWithLayer(restX, 0) {
                            alpha = restA
                            translationX = restShiftPx * choreography.restTxFrac() +
                                morph.offset(triggerWidth) + morph.offset(separatorWidth)
                        }
                    }
                    if (showOpts) {
                        optsPlaceable.placeRelativeWithLayer(btnW + gap6, 0) {
                            translationX = morph.offset(triggerWidth)
                        }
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
            // Still laid out for the capsule: the bar is on its way back and the row is narrower than it will be.
            inCapsule = morph.layoutFit != baseFit,
            chipRow = chipRow,
            trailingContent = trailingContent,
            modifier = modifier,
        )
    }
}

/** Narrowest the trigger button gets in the full-width strip. */
private val MinTriggerWidth = 36.dp

/**
 * Side padding of the first-level pills (and the trigger's leading padding) in the floating capsule, in the strip's
 * own units (before the capsule's 0.86 scale): preferred, and how far [fitCapsuleRow] may go either way to fill it.
 */
private val CapsulePadMin = 6.dp
private val CapsulePadPreferred = 8.dp
private val CapsulePadMax = 14.dp

/**
 * Trigger button `.fexp-btn`: label (fades on change), chevron (rotates when open) and its pill background.
 *
 * Laid out at the width the strip gives it (the morph's layout fit); the label is always measured at its
 * full-width-strip size, so it ellipsizes exactly as before. In the floating capsule the label and chevron are scaled
 * up and moved by graphics layers, and the background is drawn at the on-screen width, both following the morph
 * progress, so nothing here is re-measured while the bar collapses or expands.
 */
@Composable
private fun FexpTrigger(
    label: String,
    labelAlpha: () -> Float,
    contentDescription: String,
    expanded: Boolean,
    background: Color,
    foreground: Color,
    chevronRotation: () -> Float,
    baseWidthPx: () -> Float,
    leadPx: Float,
    trailPx: Float,
    morph: FitMorph,
    onToggle: () -> Unit,
    modifier: Modifier,
) {
    val minWidthPx = with(LocalDensity.current) { MinTriggerWidth.roundToPx() }
    val width = { fit: CapsuleFit -> fitTriggerWidth(baseWidthPx(), leadPx, trailPx, fit).coerceAtLeast(minWidthPx) }
    val labelLeft = { fit: CapsuleFit -> fit.padPx.roundToInt() }
    val textScale = { lerp(morph.from.textScale, morph.to.textScale, morph.progress) }
    Layout(
        content = {
            // Touch target and ripple: the laid-out button.
            Box(
                modifier = Modifier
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
                    val scale = textScale()
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0f, 0.5f)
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
                        val scale = textScale()
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(1f, 0.5f)
                    }
                    .size(FilterBarTokens.ChipTrailingIconSize)
                    .graphicsLayer { rotationZ = chevronRotation() },
            )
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
        layout(w, h) {
            touch.place(0, 0)
            text.placeRelative(labelLeft(morph.layoutFit), ((h - text.height) / 2f).roundToInt())
            icon.placeRelative(
                w - FilterBarTokens.ChipTrailingIconPad.roundToPx() - icon.width,
                ((h - icon.height) / 2f).roundToInt(),
            )
        }
    }
}

private const val ID_STRIP_ROW = "strip_row"
private const val ID_STRIP_TRAILING = "strip_trailing"

/** Gap between the trailing slot and the strip's right edge (same inset as the summary lines under the bar). */
private val TrailingEndPad = 20.dp

@Composable
private fun StripWithTrailing(
    expanded: Boolean,
    inCapsule: Boolean,
    chipRow: @Composable (Modifier) -> Unit,
    trailingContent: @Composable () -> Unit,
    modifier: Modifier,
) {
    // Comes back only once the bar has fully expanded again: taking its space while the row is still capsule-narrow
    // would clip the rightmost filters during the flight.
    val shown = !expanded && !LocalFilterCompact.current && !inCapsule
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
        // Only alpha is read here (layout phase): the slot takes its space in step with its fade, so the chip row
        // edge slides instead of jumping when the slot goes or comes back.
        val a = alpha.value
        val visible = a > 0.001f && trailing.width > 0
        val reserved = if (trailing.width > 0) ((trailing.width + endPad) * a).roundToInt() else 0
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
