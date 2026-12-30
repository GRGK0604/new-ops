package com.newapi.ops.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.rememberIsReducedMotion
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt

/**
 * 顶栏与筛选条共享的几何常量，避免 `FloatingFilters` 与 `FilterChipRow` / `ExpandableFilterStrip` 各自硬编码。
 */
object FilterBarTokens {
    val TopBarRowHeight = 56.dp
    val FloatingCapsuleHeight = 40.dp
    val ChipHeight = 30.dp
    val HorizontalPad = 12.dp
    val BottomPad = 8.dp
    val BandHeight = ChipHeight + BottomPad
    val ChipCenterFromBottom = BottomPad + ChipHeight / 2
    val ChipLeadingPad = 12.dp
    val ChipTrailingIconPad = 6.dp
    val ChipIconGap = 5.dp
    val ChipTrailingIconSize = 16.dp
}

/**
 * Free horizontal span of the compact first row between the navigation button and the trailing buttons.
 * The floating capsule fills it completely, starting right after the navigation button.
 */
@Stable
internal class FloatingFilterSlot {
    var left by mutableIntStateOf(0)
        private set
    var right by mutableIntStateOf(0)
        private set

    fun update(left: Int, right: Int) {
        if (this.left != left) this.left = left
        if (this.right != right) this.right = right
    }
}

/**
 * Scale of the filter content inside the floating capsule. It is the one thing that sets the on-screen size of
 * floating filter text (about 12.5sp from the 13.5sp chip label), the same on every page: strips refit only their
 * padding ([fitCapsuleRow]), never the text. The 30dp chip row scales to about 28dp, inside the 40dp capsule.
 */
internal const val FloatingChipScale = 0.93f

/** Inset between the capsule edge and the scaled filter content, on each side. */
private val CapsuleInset = 6.dp
private const val ID_CAPSULE = "filters_capsule"
private const val ID_FILTERS = "filters_content"

/**
 * Filter row under the top bar. In compact mode it flies up into the free slot of the first row
 * (filling it from the menu button to the trailing buttons, content left-aligned) and becomes a frosted-glass capsule,
 * styled like [GlassIconButton]. The same composable instance stays mounted throughout, so filter chips and
 * the expandable group keep working (and keep their state) while floating.
 *
 * - progress `p` (t3 EaseEmphasized) drives position, content width, chip scale and the capsule outline;
 * - background, stroke and shadow fade in with `fade` (t3 EaseStandard);
 * - while a search opens in compact mode the capsule yields (t1 fade out) and returns after it closes;
 * - content wider than the capsule scrolls inside it and fades out towards the edge that has more (see `FilterChipRow`);
 * - the capsule is anchored left and always as wide as the slot, so it starts at the same x on every page and
 *   a floating fexp never moves the tapped button.
 * All per-frame values are read in layout / layer / draw lambdas only.
 */
@Composable
internal fun FloatingFilters(
    filters: @Composable () -> Unit,
    compact: Boolean,
    isSelecting: Boolean,
    isSearching: Boolean,
    hazeState: HazeState,
    slot: FloatingFilterSlot,
) {
    val colors = AppTheme.colors
    val reducedMotion = rememberIsReducedMotion()
    val yieldToSearch = compact && isSearching

    val moveState = animateFloatAsState(
        targetValue = if (compact) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else Motion.moveTween(Motion.Slow),
        label = "filters_float_move",
    )
    val fade by animateFloatAsState(
        targetValue = if (compact) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else Motion.standardTween(Motion.Slow),
        label = "filters_float_fade",
    )
    val searchAlpha by searchVisibility(reducedMotion, yieldToSearch)
    val selectAlpha by animateFloatAsState(
        targetValue = if (isSelecting) 0.38f else 1f,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "filters_alpha",
    )
    val filtersBgColor by animateColorAsState(
        targetValue = if (isSelecting) colors.bg else colors.bg.copy(alpha = 0f),
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "filters_sel_bg",
    )
    val settled = remember(moveState) { derivedStateOf { moveState.value >= 0.999f } }
    // Width the filter content gets once floating, in its own (unscaled) pixels, inside the chip row's side padding.
    // Same arithmetic as the layout below at p = 1; the slot only changes when the top bar's buttons do.
    val capsuleContentWidth = rememberCapsuleContentWidth(slot)
    val capsuleRadius: Density.() -> Float = {
        lerp(0f, FilterBarTokens.FloatingCapsuleHeight.toPx() / 2f, moveState.value)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                if (filtersBgColor.alpha > 0f) drawRect(filtersBgColor)
            },
    ) {
        Layout(
            content = {
                FilterCapsule(hazeState, capsuleRadius) { fade * searchAlpha }
                FilterContent(isSelecting, compact, settled, capsuleContentWidth, filters)
            },
        ) { measurables, constraints ->
            measureFilters(
                measurables, constraints, slot, moveState.value, capsuleRadius(),
                fade * searchAlpha > 0.01f, selectAlpha * searchAlpha,
            )
        }
    }
}

/** Rounded-rect outline at an arbitrary sub-rect of the layer, used to clip floating filter content. */
private data class CapsuleClipShape(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val radius: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(left, top, right, bottom, CornerRadius(radius, radius)))
}

@Composable
private fun rememberCapsuleContentWidth(slot: FloatingFilterSlot): Int {
    val density = LocalDensity.current
    val slotWidth = slot.right - slot.left
    return remember(slotWidth, density) {
        if (slotWidth <= 0) {
            0
        } else {
            with(density) {
                val floatW = ((slotWidth - 2 * CapsuleInset.toPx()) / FloatingChipScale + 2 * FilterBarTokens.HorizontalPad.toPx())
                    .roundToInt()
                (floatW - 2 * FilterBarTokens.HorizontalPad.roundToPx()).coerceAtLeast(0)
            }
        }
    }
}

private fun MeasureScope.measureFilters(
    measurables: List<Measurable>,
    constraints: Constraints,
    slot: FloatingFilterSlot,
    p: Float,
    radius: Float,
    capsuleVisible: Boolean,
    alpha: Float,
): MeasureResult {
    val fullW = constraints.maxWidth
    val rowH = FilterBarTokens.TopBarRowHeight.toPx()
    val capH = FilterBarTokens.FloatingCapsuleHeight.toPx()
    val inset = CapsuleInset.toPx()
    val rowPad = FilterBarTokens.HorizontalPad.toPx()
    val chipCenterFromBottom = FilterBarTokens.ChipCenterFromBottom.toPx()
    val slotW = (slot.right - slot.left).toFloat().coerceAtLeast(0f)

    val capInnerW = slotW - 2 * inset
    val floatW = (capInnerW / FloatingChipScale + 2 * rowPad).coerceAtLeast(0f)
    val maxW = lerp(fullW.toFloat(), floatW, p).roundToInt().coerceIn(0, fullW)
    val content = measurables.first { it.layoutId == ID_FILTERS }
        .measure(Constraints(minWidth = 0, maxWidth = maxW, minHeight = 0, maxHeight = constraints.maxHeight))
    val h = content.height.toFloat()
    // Chip centre of the base strip ([FilterAnchorLine]); rows above or below it (search-mode row, active
    // conditions) stay outside the capsule clip. Falls back to the bottom row.
    val anchorLine = content[FilterAnchorLine]
    val chipCenterY = if (anchorLine != AlignmentLine.Unspecified) anchorLine.toFloat() else h - chipCenterFromBottom
    val s = lerp(1f, FloatingChipScale, p)

    val capW1 = slotW
    val capX1 = slot.left.toFloat()
    val capY1 = -rowH + (rowH - capH) / 2f
    val x = lerp(0f, capX1, p)
    val y = lerp(0f, capY1, p)
    val w = lerp(fullW.toFloat(), capW1, p)
    val hh = lerp(h, capH, p)
    val cx = lerp(0f, capX1 + inset - rowPad * FloatingChipScale, p)
    val cy = lerp(0f, capY1 + capH / 2f - chipCenterY * FloatingChipScale, p)

    val capsulePlaceable = measurables.first { it.layoutId == ID_CAPSULE }
        .measure(Constraints.fixed(w.roundToInt().coerceAtLeast(0), hh.roundToInt().coerceAtLeast(0)))

    return layout(fullW, content.height) {
        if (capsuleVisible) {
            capsulePlaceable.place(x.roundToInt(), y.roundToInt())
        }
        if (alpha > 0.01f) {
            content.placeRelativeWithLayer(0, 0) {
                this.alpha = alpha
                translationX = cx
                translationY = cy
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0f, 0f)
                if (p > 0.001f) {
                    clip = true
                    shape = CapsuleClipShape(
                        left = (x - cx) / s,
                        top = (y - cy) / s,
                        right = (x + w - cx) / s,
                        bottom = (y + hh - cy) / s,
                        radius = radius / s,
                    )
                } else {
                    clip = false
                }
            }
        }
    }
}

@Composable
private fun FilterContent(
    isSelecting: Boolean,
    compact: Boolean,
    settled: State<Boolean>,
    capsuleContentWidth: Int,
    filters: @Composable () -> Unit,
) {
    val interaction = if (isSelecting) {
        Modifier.focusProperties { canFocus = false }.clearAndSetSemantics { }
    } else Modifier
    Box(modifier = Modifier.layoutId(ID_FILTERS).then(interaction)) {
        CompositionLocalProvider(
            LocalFilterFloating provides (compact && settled.value),
            LocalFilterCompact provides compact,
            LocalCapsuleContentWidth provides capsuleContentWidth,
        ) {
            filters()
        }
        if (isSelecting) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                            }
                        }
                    },
            )
        }
    }
}

@Composable
private fun FilterCapsule(hazeState: HazeState, capsuleRadius: Density.() -> Float, opacity: () -> Float) {
    Box(
        modifier = Modifier
            .layoutId(ID_CAPSULE)
            .frostedGlass(
                hazeState = hazeState,
                progress = opacity,
                cornerRadius = { capsuleRadius() },
            ),
    )
}

@Composable
private fun searchVisibility(reducedMotion: Boolean, yieldToSearch: Boolean): State<Float> {
    return animateFloatAsState(
        targetValue = if (yieldToSearch) 0f else 1f,
        animationSpec = when {
            reducedMotion -> snap()
            yieldToSearch -> Motion.fadeOutFast()
            else -> Motion.fadeInAfterExit(Motion.Medium)
        },
        label = "filters_search_yield",
    )
}
