package com.newapi.ops.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.ChipCountTabularStyle
import com.newapi.ops.ui.theme.Motion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private data class SegmentBounds(val leftPx: Float, val widthPx: Float)

/**
 * 滑块状态只有一个写入方：下面那个 `LaunchedEffect`。组合阶段只读不写；
 * `onGloballyPositioned` 只写各选项的位置表 `bounds`。
 */
@Stable
private class SliderTrackState {
    /** 已经放置过滑块（首次拿到有效位置时直接落位，不做动画）。 */
    var initialized by mutableStateOf(false)
    /** 正在做跨项切换的动画：布局阶段读动画值，否则直接读当前选项的位置。 */
    var isAnimating by mutableStateOf(false)
    /** 滑块最近一次落到（或正在去往）的选项。effect 写，布局阶段读。 */
    var placedIndex by mutableIntStateOf(-1)
    val leftAnim = Animatable(0f)
    val widthAnim = Animatable(0f)
}

@Composable
fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val colors = AppTheme.colors
    val outerRadius = if (compact) 10.dp else 12.dp
    val shadowElevation = if (colors.isDark) 2.5.dp else 1.5.dp
    val shadowAlpha = if (colors.isDark) 0.42f else 0.14f
    SlidingOptionTrack(
        options = options,
        counts = null,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        modifier = modifier
            .height(if (compact) 30.dp else 40.dp)
            .clip(RoundedCornerShape(outerRadius))
            .background(colors.bg2)
            .padding(if (compact) 2.dp else 3.dp),
        pillRadius = if (compact) 8.dp else 9.dp,
        pillColor = colors.raised,
        pillShadow = shadowElevation,
        pillShadowAlpha = shadowAlpha,
        selectedTextColor = colors.ink,
        unselectedTextColor = colors.ink2,
        fontSize = if (compact) 12.sp else 13.sp,
        equalWidth = !compact,
        itemHorizontalPadding = if (compact) 10.dp else 0.dp,
        itemSpacing = 0.dp,
    )
}

@Composable
fun FilterPillGroup(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    counts: List<Int?>? = null,
    indicatorAlpha: (() -> Float)? = null,
    optionLayer: (GraphicsLayerScope.(index: Int) -> Unit)? = null,
) {
    val colors = AppTheme.colors
    SlidingOptionTrack(
        options = options,
        counts = counts,
        capsule = LocalCapsuleFirstLevel.current,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        modifier = modifier.height(30.dp),
        pillRadius = 15.dp,
        pillColor = colors.ink,
        pillShadow = 0.dp,
        pillShadowAlpha = 0f,
        selectedTextColor = colors.bg,
        unselectedTextColor = colors.ink2,
        fontSize = 13.5.sp,
        equalWidth = false,
        itemHorizontalPadding = 12.dp,
        itemSpacing = 2.dp,
        indicatorAlpha = indicatorAlpha,
        optionLayer = optionLayer,
    )
}

@Composable
private fun SlidingOptionTrack(
    options: List<String>,
    counts: List<Int?>?,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier,
    pillRadius: Dp,
    pillColor: Color,
    pillShadow: Dp,
    pillShadowAlpha: Float,
    selectedTextColor: Color,
    unselectedTextColor: Color,
    fontSize: TextUnit,
    equalWidth: Boolean,
    itemHorizontalPadding: Dp,
    itemSpacing: Dp,
    indicatorAlpha: (() -> Float)? = null,
    optionLayer: (GraphicsLayerScope.(index: Int) -> Unit)? = null,
    capsule: CapsuleFirstLevel? = null,
) {
    if (options.isEmpty()) return
    val itemPadding: Modifier = if (itemHorizontalPadding > 0.dp) Modifier.padding(horizontal = itemHorizontalPadding) else Modifier
    val bounds = remember(options.size) { mutableStateMapOf<Int, SegmentBounds>() }
    val trackState = remember(options.size) { SliderTrackState() }
    val activeBounds = if (selectedIndex in options.indices) bounds[selectedIndex] else null

    LaunchedEffect(selectedIndex, activeBounds) {
        if (selectedIndex !in options.indices) {
            // 没有选中项：滑块隐藏，下次选中时直接落位。
            trackState.initialized = false
            trackState.isAnimating = false
            trackState.placedIndex = -1
            return@LaunchedEffect
        }
        val target = activeBounds ?: return@LaunchedEffect
        val crossItem = trackState.initialized &&
            (trackState.placedIndex != selectedIndex || trackState.isAnimating)
        trackState.placedIndex = selectedIndex
        if (!crossItem) {
            // 首次落位，或同一项的位置/宽度变化：直接跟上。
            trackState.leftAnim.snapTo(target.leftPx)
            trackState.widthAnim.snapTo(target.widthPx)
            trackState.initialized = true
            return@LaunchedEffect
        }
        // 跨项切换：Animatable 从当前帧的位置接续，中途再切换或位置变化都会无缝改道。
        // 被打断时 isAnimating 保持为 true，由新一轮 effect 从当前帧接续。
        trackState.isAnimating = true
        coroutineScope {
            launch { trackState.leftAnim.animateTo(target.leftPx, Motion.moveTween(Motion.Slow)) }
            launch { trackState.widthAnim.animateTo(target.widthPx, Motion.moveTween(Motion.Slow)) }
        }
        trackState.isAnimating = false
    }

    val baseLabelStyle = MaterialTheme.typography.labelLarge
    val optionTextStyle = remember(baseLabelStyle, fontSize) {
        baseLabelStyle.copy(
            fontSize = fontSize,
            fontWeight = FontWeight.Medium,
        )
    }

    // Content-sized options (filter pills) cap their label so one long group name ellipsizes instead of
    // pushing everything else out of the capsule.
    val labelModifier = if (equalWidth) Modifier else Modifier.widthIn(max = ChipLabelMaxWidth)

    // First level of an ExpandableFilterStrip: report the text blocks so the strip can fit the floating capsule,
    // and keep the content widths the cells measured, from which the on-screen positions are derived.
    val contentWidths = remember(options.size) { IntArray(options.size) }
    if (capsule != null) {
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

    Box(modifier = modifier) {
        if (capsule == null && selectedIndex in options.indices && trackState.initialized) {
            val shape = RoundedCornerShape(pillRadius)
            val shadowColor = if (pillShadow > 0.dp) Color.Black.copy(alpha = pillShadowAlpha) else Color.Transparent
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .layout { measurable, constraints ->
                        // 不在跨项动画中时直接读当前选项的位置，宽度变化当帧跟上。
                        // 选中项刚变、effect 还没接手的那一帧仍停在动画值（旧位置），不会先跳到新位置。
                        val settled = if (trackState.isAnimating || trackState.placedIndex != selectedIndex) {
                            null
                        } else {
                            bounds[selectedIndex]
                        }
                        val leftPx = settled?.leftPx ?: trackState.leftAnim.value
                        val widthPx = settled?.widthPx ?: trackState.widthAnim.value
                        val w = widthPx.roundToInt().coerceAtLeast(0)
                        val placeable = measurable.measure(Constraints.fixed(w, constraints.maxHeight))
                        layout(w, placeable.height) {
                            if (w > 0) {
                                placeable.placeRelative(leftPx.roundToInt(), 0)
                            }
                        }
                    }
                    .then(
                        if (indicatorAlpha != null) {
                            Modifier.graphicsLayer { alpha = indicatorAlpha() }
                        } else {
                            Modifier
                        },
                    )
                    .then(
                        if (pillShadow > 0.dp) {
                            Modifier.shadow(
                                elevation = pillShadow,
                                shape = shape,
                                ambientColor = shadowColor,
                                spotColor = shadowColor,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .background(pillColor, shape),
            )
        }

        val rowModifier = if (equalWidth) Modifier.fillMaxWidth().fillMaxHeight() else Modifier.fillMaxHeight()
        Row(
            modifier = if (capsule == null) {
                rowModifier
            } else {
                // The slider is drawn here, from the same geometry and in the same frame as the option text, so it
                // never trails the text while the strip morphs between the full-width and capsule layouts.
                val gapPx = with(LocalDensity.current) { itemSpacing.roundToPx() }
                rowModifier.drawBehind {
                    if (selectedIndex !in options.indices || !trackState.initialized) return@drawBehind
                    val morph = capsule.morph
                    val index = selectedIndex
                    val left = { fit: CapsuleFit -> fitPillLeft(contentWidths, index, gapPx, fit) }
                    val width = { fit: CapsuleFit -> fitPillWidth(contentWidths[index], fit) }
                    val crossing = trackState.isAnimating || trackState.placedIndex != selectedIndex
                    val x = if (crossing) trackState.leftAnim.value + morph.offset(left) else morph.visual(left)
                    val w = if (crossing) trackState.widthAnim.value + morph.offset(width) else morph.visual(width)
                    if (w <= 0f) return@drawBehind
                    drawRoundRect(
                        color = pillColor,
                        topLeft = Offset(x, 0f),
                        size = Size(w, size.height),
                        cornerRadius = CornerRadius(pillRadius.toPx()),
                        alpha = indicatorAlpha?.invoke()?.coerceIn(0f, 1f) ?: 1f,
                    )
                }
            },
            horizontalArrangement = if (equalWidth || itemSpacing == 0.dp) {
                Arrangement.Start
            } else {
                Arrangement.spacedBy(itemSpacing)
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { index, label ->
                val isSelected = index == selectedIndex
                val count = counts?.getOrNull(index)
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) selectedTextColor else unselectedTextColor,
                    animationSpec = Motion.standardTween(Motion.Medium),
                    label = "slider_text_$index",
                )
                val semanticsDesc = if (count != null) "$label $count" else label
                val optionContent: @Composable () -> Unit = {
                    if (count != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(CountGap),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = label,
                                color = textColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = optionTextStyle,
                                modifier = labelModifier,
                            )
                            RollingNumber(
                                text = count.toString(),
                                color = textColor.copy(alpha = 0.75f),
                                style = ChipCountTabularStyle,
                            )
                        }
                    } else {
                        Text(
                            text = label,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = optionTextStyle,
                            modifier = labelModifier,
                        )
                    }
                }
                if (capsule != null) {
                    CapsuleOptionCell(
                        index = index,
                        isSelected = isSelected,
                        semanticsDesc = semanticsDesc,
                        onSelect = onSelect,
                        pillRadius = pillRadius,
                        itemSpacing = itemSpacing,
                        morph = capsule.morph,
                        contentWidths = contentWidths,
                        onPositioned = { next -> if (bounds[index] != next) bounds[index] = next },
                        optionLayer = optionLayer,
                        content = optionContent,
                    )
                } else {
                    val cellModifier = Modifier
                        .then(if (equalWidth) Modifier.weight(1f) else Modifier)
                        .fillMaxHeight()
                        .onGloballyPositioned { coords ->
                            val next = SegmentBounds(
                                leftPx = coords.positionInParent().x,
                                widthPx = coords.size.width.toFloat(),
                            )
                            if (bounds[index] != next) {
                                bounds[index] = next
                            }
                        }
                        .keepVisibleWhenFloating(isSelected)
                        .then(
                            if (optionLayer != null) {
                                Modifier.graphicsLayer { optionLayer(index) }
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
                                    .then(itemPadding)
                            } else {
                                Modifier
                                    .clickable { onSelect(index) }
                                    .then(itemPadding)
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
            }
        }
    }
}

/** Gap between an option's label and its count (the `Row` inside each option). */
private val CountGap = 5.dp

/**
 * One option of a [FilterPillGroup] that is the first level of an [ExpandableFilterStrip].
 *
 * Laid out with the morph's [FitMorph.layoutFit] (which changes once per transition, never per frame): the content
 * is measured at its normal size and the cell is as wide as the scaled content plus the fit's side padding. On screen
 * the content is moved and scaled by a graphics layer to where [FitMorph.from] / [FitMorph.to] put it at the current
 * progress. Touch target and ripple stay on the laid-out cell; the content is not clipped to it, so the label is
 * never cut while the cell and the drawn position differ.
 */
@Composable
private fun CapsuleOptionCell(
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
                    .clip(RoundedCornerShape(pillRadius))
                    .clickable { onSelect(index) },
            )
            Box(
                modifier = Modifier.graphicsLayer {
                    // Left edge of the (unscaled) content inside the group, for a given fit.
                    val contentLeft = { fit: CapsuleFit ->
                        val c = contentWidths[index]
                        fitPillLeft(contentWidths, index, gapPx, fit) + (fitPillWidth(c, fit) - c) / 2
                    }
                    translationX = morph.offset(contentLeft)
                    val scale = lerp(morph.from.textScale, morph.to.textScale, morph.progress)
                    scaleX = scale
                    scaleY = scale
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
