package com.newapi.ops.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.theme.ChipCountTabularStyle
import com.newapi.ops.ui.theme.EaseExit
import com.newapi.ops.ui.theme.EaseStandard
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.rememberIsReducedMotion
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun ReportCapsuleWidths(
    capsule: CapsuleFirstLevel,
    options: List<String>,
    counts: List<Int?>?,
    optionTextStyle: TextStyle,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val blocks = remember(options, counts, optionTextStyle, density, textMeasurer) {
        val labelMaxPx = with(density) { ChipLabelMaxWidth.toPx() }
        val countGapPx = with(density) { CountGap.toPx() }
        options.mapIndexed { index, label ->
            val labelPx = textMeasurer.measure(label, optionTextStyle, maxLines = 1).size.width.toFloat()
                .coerceAtMost(labelMaxPx)
            val count = counts?.getOrNull(index)
            if (count == null) {
                labelPx
            } else {
                labelPx + countGapPx + textMeasurer.measure(count.toString(), ChipCountTabularStyle).size.width
            }
        }
    }
    SideEffect {
        if (capsule.pillBlocks != blocks) capsule.pillBlocks = blocks
    }
}

@Composable
internal fun SegmentLabel(label: String, count: Int?, equalWidth: Boolean, color: Color, style: TextStyle) {
    val text: @Composable () -> Unit = {
        Text(
            text = label,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = style,
            modifier = if (equalWidth) Modifier else Modifier.widthIn(max = ChipLabelMaxWidth),
        )
    }
    if (equalWidth) {
        text()
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            text()
            AnimatedOptionCount(count, color.copy(alpha = 0.75f), ChipCountTabularStyle)
        }
    }
}

@Composable
internal fun RowScope.SegmentCell(
    index: Int,
    isSelected: Boolean,
    semanticsDesc: String,
    onSelect: (Int) -> Unit,
    pillRadius: Dp,
    equalWidth: Boolean,
    pillShadow: Dp,
    modifier: Modifier,
    onPositioned: (SegmentBounds) -> Unit,
    optionLayer: (GraphicsLayerScope.(index: Int) -> Unit)?,
    optionTappable: ((index: Int) -> Boolean)?,
    optionContent: @Composable () -> Unit,
) {
    val cellModifier = Modifier
        .then(if (equalWidth) Modifier.weight(1f) else Modifier)
        .fillMaxHeight()
        .onGloballyPositioned { coords ->
            val next = SegmentBounds(
                leftPx = coords.positionInParent().x,
                widthPx = coords.size.width.toFloat(),
            )
            onPositioned(next)
        }
        .keepVisibleWhenFloating(isSelected)
        .then(
            if (optionLayer != null) {
                Modifier.graphicsLayer { optionLayer(index) }
            } else {
                Modifier
            },
        )
        .then(
            if (optionTappable != null) {
                Modifier.tapsOnlyWhen { _, _ -> optionTappable(index) }
            } else {
                Modifier
            },
        )
        .clip(RoundedCornerShape(pillRadius))
        .then(
            if (equalWidth || pillShadow > 0.dp) {
                Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSelect(index) }
                    .then(modifier)
            } else {
                Modifier
                    .clickable { onSelect(index) }
                    .then(modifier)
            },
        )
        .clearAndSetSemantics {
            contentDescription = semanticsDesc
            role = Role.Tab
            selected = isSelected
            onClick { onSelect(index); true }
        }

    Box(modifier = cellModifier, contentAlignment = Alignment.Center) {
        optionContent()
    }
}

/** Gap between an option's label and its count (the `Row` inside each option). */
private val CountGap = 5.dp
private val CountEnterLift = 6.dp
private const val CountFadeDelay = 40
private const val CountFadeDuration = 160

/**
 * 筛选胶囊末尾的计数：
 * - 首次组合时已有值则直接落位（切回页面不重播）；
 * - 从 `null` 变为有值（如首屏加载完成）时，在 t3（EaseEmphasized）内平滑撑开间距与宽度，
 *   同时数字略微延迟淡入、轻抬并从等宽全零逐位滚动到位（开启减弱动效时直接显示）；
 * - 后续数值变化复用同一个 [RollingNumber] 正常逐位滚动；若退回 `null` 则先淡出再收起宽度。
 */
@Composable
private fun AnimatedOptionCount(
    count: Int?,
    color: Color,
    style: TextStyle,
    gap: Dp = CountGap,
) {
    val reducedMotion = rememberIsReducedMotion()
    val hasCount = count != null
    var lastDisplayed by remember { mutableStateOf(count) }
    var rollOnEnter by remember { mutableStateOf(count == null) }
    if (count != null) {
        SideEffect { lastDisplayed = count }
    }
    val reveal = remember { Animatable(if (hasCount) 1f else 0f) }
    val fade = remember { Animatable(if (hasCount) 1f else 0f) }

    LaunchedEffect(hasCount, reducedMotion) {
        if (reducedMotion) {
            val target = if (hasCount) 1f else 0f
            reveal.snapTo(target)
            fade.snapTo(target)
            if (!hasCount) {
                lastDisplayed = null
                rollOnEnter = true
            }
            return@LaunchedEffect
        }
        if (hasCount) {
            if (reveal.value >= 1f && fade.value >= 1f) return@LaunchedEffect
            coroutineScope {
                launch { reveal.animateTo(1f, Motion.moveTween(Motion.Slow)) }
                launch {
                    fade.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = CountFadeDuration, delayMillis = CountFadeDelay, easing = EaseStandard),
                    )
                }
            }
            rollOnEnter = false
        } else {
            if (reveal.value <= 0f && fade.value <= 0f) {
                lastDisplayed = null
                rollOnEnter = true
                return@LaunchedEffect
            }
            coroutineScope {
                launch { fade.animateTo(0f, Motion.fadeOutFast()) }
                launch {
                    reveal.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = Motion.Medium, delayMillis = Motion.Fast, easing = EaseExit),
                    )
                }
            }
            lastDisplayed = null
            rollOnEnter = true
        }
    }

    val shown = count ?: lastDisplayed ?: return
    val text = shown.toString()
    val initialText = if (rollOnEnter && !reducedMotion) zeroSeedFor(text) else text
    CountText(text, initialText, gap, reveal, fade, color, style)
}

@Composable
private fun CountText(
    text: String,
    initialText: String,
    gap: Dp,
    reveal: Animatable<Float, AnimationVector1D>,
    fade: Animatable<Float, AnimationVector1D>,
    color: Color,
    style: TextStyle,
) {
    val liftPx = with(LocalDensity.current) { CountEnterLift.toPx() }
    Box(
        modifier = Modifier
            .clipToBounds()
            .layout { measurable, constraints ->
                val gapPx = gap.roundToPx()
                val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
                val p = reveal.value.coerceIn(0f, 1f)
                val totalW = ((gapPx + placeable.width) * p).roundToInt()
                layout(totalW, placeable.height) {
                    placeable.placeRelativeWithLayer(gapPx, 0) {
                        alpha = fade.value.coerceIn(0f, 1f)
                        translationY = liftPx * (1f - p)
                    }
                }
            },
    ) {
        RollingNumber(
            text = text,
            initialText = initialText,
            color = color,
            style = style,
        )
    }
}

/**
 * One option of a [FilterPillGroup] that is the first level of an [ExpandableFilterStrip].
 *
 * Laid out with the morph's [FitMorph.layoutFit] (which changes once per transition, never per frame): the content
 * is measured at its normal size and the cell is as wide as the content plus the fit's side padding. On screen the
 * content is moved by a graphics layer to where [FitMorph.from] / [FitMorph.to] put it at the current progress, and the
 * touch target and ripple are moved and stretched by another layer onto the pill drawn there, so a tap always lands on
 * the pill under the finger. The content is not clipped to the cell, so the label is never cut while the cell and the
 * drawn position differ.
 */
@Composable
internal fun CapsuleOptionCell(
    index: Int,
    isSelected: Boolean,
    semanticsDesc: String,
    onSelect: (Int) -> Unit,
    pillRadius: Dp,
    itemSpacing: Dp,
    morph: FitMorph,
    contentWidths: IntArray,
    onPositioned: (SegmentBounds) -> Unit,
    optionLayer: (GraphicsLayerScope.(index: Int) -> Unit)?,
    content: @Composable () -> Unit,
) {
    val gapPx = with(LocalDensity.current) { itemSpacing.roundToPx() }
    Layout(
        content = {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        // Touch target and ripple sit where the pill is drawn (same geometry as the slider), so a tap
                        // mid-flight lands on the pill under the finger. Layers only: nothing is measured again.
                        val left = { fit: CapsuleFit -> fitPillLeft(contentWidths, index, gapPx, fit) }
                        val width = { fit: CapsuleFit -> fitPillWidth(contentWidths[index], fit) }
                        translationX = morph.offset(left)
                        scaleX = if (size.width > 0f) morph.visual(width) / size.width else 1f
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .clip(RoundedCornerShape(pillRadius))
                    .clickable { onSelect(index) },
            )
            Box(
                modifier = Modifier.graphicsLayer {
                    // Left edge of the content inside the group, for a given fit.
                    val contentLeft = { fit: CapsuleFit ->
                        val c = contentWidths[index]
                        fitPillLeft(contentWidths, index, gapPx, fit) + (fitPillWidth(c, fit) - c) / 2
                    }
                    translationX = morph.offset(contentLeft)
                },
            ) {
                content()
            }
        },
        modifier = Modifier
            .fillMaxHeight()
            .onGloballyPositioned { coords ->
                onPositioned(SegmentBounds(leftPx = coords.positionInParent().x, widthPx = coords.size.width.toFloat()))
            }
            .keepVisibleWhenFloating(isSelected)
            .then(if (optionLayer != null) Modifier.graphicsLayer { optionLayer(index) } else Modifier)
            .clearAndSetSemantics {
                contentDescription = semanticsDesc
                role = Role.Tab
                selected = isSelected
                onClick { onSelect(index); true }
            },
    ) { measurables, constraints ->
        val h = constraints.maxHeight
        val contentPlaceable = measurables[1].measure(Constraints(maxHeight = h))
        contentWidths[index] = contentPlaceable.width
        val w = fitPillWidth(contentPlaceable.width, morph.layoutFit)
        val touch = measurables[0].measure(Constraints.fixed(w, h))
        layout(w, h) {
            touch.place(0, 0)
            contentPlaceable.place((w - contentPlaceable.width) / 2, ((h - contentPlaceable.height) / 2f).roundToInt())
        }
    }
}
