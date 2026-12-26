package com.newapi.ops.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal data class SegmentBounds(val leftPx: Float, val widthPx: Float)

/**
 * 滑块状态只有一个写入方：下面那个 `LaunchedEffect`。组合阶段只读不写；
 * `onGloballyPositioned` 只写各选项的位置表 `bounds`。
 */
@Stable
private class SliderTrackState {
    val bounds = mutableStateMapOf<Int, SegmentBounds>()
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
    enabled: Boolean = true,
) {
    val colors = AppTheme.colors
    val outerRadius = if (compact) 10.dp else 12.dp
    val shadowElevation = if (colors.isDark) 2.5.dp else 1.5.dp
    val shadowAlpha = if (colors.isDark) 0.42f else 0.14f
    SlidingOptionTrack(
        options = options,
        counts = null,
        selectedIndex = selectedIndex,
        // 禁用时整体降到 0.5，点按不再改选择（读屏仍能读到当前选项）。
        onSelect = if (enabled) onSelect else { _ -> },
        modifier = modifier
            .then(if (enabled) Modifier else Modifier.alpha(0.5f))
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

/**
 * [optionLayer] animates each option on its own (e.g. a staggered entrance); [optionTappable] is its touch side: an
 * option for which it returns false does not take a tap (a swipe starting on it still scrolls), for an option that is
 * on screen but not yet (or no longer) really shown.
 */
@Composable
fun FilterPillGroup(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    counts: List<Int?>? = null,
    indicatorAlpha: (() -> Float)? = null,
    optionLayer: (GraphicsLayerScope.(index: Int) -> Unit)? = null,
    optionTappable: ((index: Int) -> Boolean)? = null,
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
        optionTappable = optionTappable,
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
    optionTappable: ((index: Int) -> Boolean)? = null,
    capsule: CapsuleFirstLevel? = null,
) {
    if (options.isEmpty()) return
    val itemPadding: Modifier = if (itemHorizontalPadding > 0.dp) Modifier.padding(horizontal = itemHorizontalPadding) else Modifier
    val trackState = rememberSliderTrack(options, selectedIndex)
    val baseLabelStyle = MaterialTheme.typography.labelLarge
    val optionTextStyle = remember(baseLabelStyle, fontSize) {
        baseLabelStyle.copy(
            fontSize = fontSize,
            fontWeight = FontWeight.Medium,
        )
    }
    val contentWidths = remember(options.size) { IntArray(options.size) }
    if (capsule != null) ReportCapsuleWidths(capsule, options, counts, optionTextStyle)
    Box(modifier = modifier) {
        if (pillShadow > 0.dp && capsule == null && selectedIndex in options.indices && trackState.initialized) {
            RaisedSlider(trackState, selectedIndex, pillRadius, pillShadow, pillShadowAlpha, pillColor)
        }
        val row = if (equalWidth) Modifier.fillMaxWidth().fillMaxHeight() else Modifier.fillMaxHeight()
        Row(
            modifier = if (pillShadow > 0.dp) row else row.sliderBackground(
                selectedIndex, capsule, contentWidths, trackState, itemSpacing, pillColor, pillRadius, indicatorAlpha,
            ),
            horizontalArrangement = if (equalWidth) Arrangement.Start else Arrangement.spacedBy(itemSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { index, label ->
                val isSelected = index == selectedIndex
                val count = counts?.getOrNull(index)
                val semanticsDesc = if (count != null) "$label $count" else label
                val color by animateColorAsState(
                    targetValue = if (isSelected) selectedTextColor else unselectedTextColor,
                    animationSpec = Motion.standardTween(Motion.Medium),
                    label = "slider_text_$index",
                )
                val onPositioned: (SegmentBounds) -> Unit = { trackState.bounds[index] = it }
                val optionContent: @Composable () -> Unit = {
                    SegmentLabel(label, count, equalWidth, color, optionTextStyle)
                }
                if (capsule != null) {
                    CapsuleOptionCell(
                        index, isSelected, semanticsDesc, onSelect, pillRadius, itemSpacing,
                        capsule.morph, contentWidths, onPositioned, optionLayer, optionContent,
                    )
                } else {
                    SegmentCell(
                        index, isSelected, semanticsDesc, onSelect, pillRadius, equalWidth, pillShadow, itemPadding,
                        onPositioned, optionLayer, optionTappable, optionContent,
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberSliderTrack(options: List<String>, selectedIndex: Int): SliderTrackState {
    val trackState = remember(options.size) { SliderTrackState() }
    val activeBounds = if (selectedIndex in options.indices) trackState.bounds[selectedIndex] else null

    LaunchedEffect(trackState, selectedIndex, activeBounds) {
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
    return trackState
}

@Composable
private fun RaisedSlider(
    trackState: SliderTrackState,
    selectedIndex: Int,
    pillRadius: Dp,
    pillShadow: Dp,
    pillShadowAlpha: Float,
    pillColor: Color,
) {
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
                    trackState.bounds[selectedIndex]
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
            .shadow(elevation = pillShadow, shape = shape, ambientColor = shadowColor, spotColor = shadowColor)
            .background(pillColor, shape),
    )
}

@Composable
private fun Modifier.sliderBackground(
    selectedIndex: Int,
    capsule: CapsuleFirstLevel?,
    contentWidths: IntArray,
    trackState: SliderTrackState,
    itemSpacing: Dp,
    pillColor: Color,
    pillRadius: Dp,
    indicatorAlpha: (() -> Float)?,
): Modifier {
    // 在同一帧绘制文字与滑块，避免计数宽度变化时滑块滞后。
    val gapPx = with(LocalDensity.current) { itemSpacing.roundToPx() }
    return drawBehind {
        if (selectedIndex !in contentWidths.indices || !trackState.initialized) return@drawBehind
        val crossing = trackState.isAnimating || trackState.placedIndex != selectedIndex
        val x: Float
        val w: Float
        if (capsule != null) {
            val morph = capsule.morph
            val left = { fit: CapsuleFit -> fitPillLeft(contentWidths, selectedIndex, gapPx, fit) }
            val width = { fit: CapsuleFit -> fitPillWidth(contentWidths[selectedIndex], fit) }
            x = if (crossing) trackState.leftAnim.value + morph.offset(left) else morph.visual(left)
            w = if (crossing) trackState.widthAnim.value + morph.offset(width) else morph.visual(width)
        } else {
            val settled = if (crossing) null else trackState.bounds[selectedIndex]
            x = settled?.leftPx ?: trackState.leftAnim.value
            w = settled?.widthPx ?: trackState.widthAnim.value
        }
        if (w <= 0f) return@drawBehind
        drawRoundRect(
            color = pillColor,
            topLeft = Offset(x, 0f),
            size = Size(w, size.height),
            cornerRadius = CornerRadius(pillRadius.toPx()),
            alpha = indicatorAlpha?.invoke()?.coerceIn(0f, 1f) ?: 1f,
        )
    }
}
