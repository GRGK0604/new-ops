package com.newapi.ops.ui.channels

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.components.AppFilterChip
import com.newapi.ops.ui.components.FilterBarTokens
import com.newapi.ops.ui.components.FilterChipStyle
import com.newapi.ops.ui.components.tapsOnlyWhen
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.ChipLabelStyle
import com.newapi.ops.ui.theme.EaseEmphasized
import com.newapi.ops.ui.theme.Motion

private val TestTriggerWidth = 32.dp

/** 在弹层完成一次选择后，模型（渠道有模型时）与协议均已选定非默认值则自动收起回测速胶囊。 */
internal fun shouldCollapseTestOptions(
    hasModels: Boolean,
    model: String?,
    endpoint: ChannelTestEndpoint,
): Boolean = (!hasModels || !model.isNullOrBlank()) && endpoint != ChannelTestEndpoint.Auto

/**
 * 标题右侧的测速控件：收起时「测速」与下拉箭头包在同一个 primary-soft 胶囊内，中间以细竖线分隔；
 * 展开时箭头从向下旋至指向左（+90°），胶囊收成右侧箭头按钮，向左露出「模型」与「协议」两个按钮，
 * 各自点击后弹出底部半屏选择框，不再把协议选项直接铺进顶栏。
 * 在父布局中始终只占收起态宽度，展开的按钮向左浮出并由标题淡出让位，避免状态行挤压跳动。
 */
@Composable
internal fun TestControls(
    isTesting: Boolean,
    expanded: Boolean,
    endpoint: ChannelTestEndpoint,
    model: String?,
    hasModels: Boolean,
    onTest: () -> Unit,
    onToggleExpand: () -> Unit,
    onCollapse: () -> Unit,
    onPickModel: () -> Unit,
    onPickEndpoint: () -> Unit,
) {
    BackHandler(enabled = expanded, onBack = onCollapse)
    val colors = AppTheme.colors
    val isDefault = endpoint == ChannelTestEndpoint.Auto && model == null
    val summary = listOfNotNull(
        model,
        endpoint.takeIf { it != ChannelTestEndpoint.Auto }?.label,
    ).joinToString("，")

    val pillProgress = animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = Motion.moveTween(Motion.Slow),
        label = "test_pill_progress",
    )
    val restAlpha = animateFloatAsState(
        targetValue = if (expanded) 0f else 1f,
        animationSpec = if (expanded) Motion.fadeOutFast() else Motion.fadeInAfterExit(Motion.Medium),
        label = "test_rest_alpha",
    )
    val optsAlpha = animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = if (expanded) Motion.fadeInAfterExit(Motion.Medium) else Motion.fadeOutFast(),
        label = "test_opts_alpha",
    )
    val capsuleBg = animateColorAsState(
        targetValue = if (expanded) colors.bg2 else colors.primarySoft,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "test_capsule_bg",
    )
    val testClickable = !expanded && !isTesting
    val testDesc = when {
        isTesting -> "正在测速"
        isDefault -> "测速渠道"
        else -> "按 $summary 测速渠道"
    }
    val triggerDesc = if (isDefault) "测试模型和协议" else "测试模型和协议，当前 $summary"

    Layout(
        modifier = Modifier.drawBehind { drawTestCapsule(pillProgress.value, capsuleBg.value) },
        content = {
            TestAction(isTesting, testClickable, testDesc, restAlpha, pillProgress, onTest)
            TestTrigger(expanded, triggerDesc, onToggleExpand)
            TestOptions(expanded, hasModels, model, endpoint, optsAlpha, onPickModel, onPickEndpoint)
        },
    ) { measurables, constraints ->
        measureTestControls(measurables, constraints, expanded, restAlpha, optsAlpha)
    }
}

private fun DrawScope.drawTestCapsule(progress: Float, background: Color) {
    val triggerW = TestTriggerWidth.toPx().coerceAtMost(size.width)
    val inset = (size.width - triggerW) * progress
    val pillW = (size.width - inset).coerceAtLeast(triggerW)
    val left = if (layoutDirection == LayoutDirection.Rtl) 0f else inset
    drawRoundRect(
        color = background,
        topLeft = Offset(left, 0f),
        size = Size(pillW, size.height),
        cornerRadius = CornerRadius(size.height / 2f),
    )
}

@Composable
private fun TestAction(
    isTesting: Boolean,
    testClickable: Boolean,
    testDesc: String,
    restAlpha: State<Float>,
    pillProgress: State<Float>,
    onTest: () -> Unit,
) {
    val colors = AppTheme.colors
    val chipHeight = FilterBarTokens.ChipHeight
    val chipRadius = chipHeight / 2
    val actionClipPath = remember { Path() }
    Row(
        modifier = Modifier
            .height(chipHeight)
            .graphicsLayer { alpha = restAlpha.value }
            .drawWithContent {
                val p = pillProgress.value
                if (p <= 0.001f) {
                    drawContent()
                } else if (p < 0.999f) {
                    val triggerW = TestTriggerWidth.toPx()
                    val inset = size.width * p
                    val radius = size.height / 2f
                    actionClipPath.reset()
                    actionClipPath.addRoundRect(
                        RoundRect(
                            left = if (layoutDirection == LayoutDirection.Rtl) -triggerW else inset,
                            top = 0f,
                            right = if (layoutDirection == LayoutDirection.Rtl) size.width - inset else size.width + triggerW,
                            bottom = size.height,
                            cornerRadius = CornerRadius(radius, radius),
                        ),
                    )
                    clipPath(actionClipPath) { this@drawWithContent.drawContent() }
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .clip(RoundedCornerShape(topStart = chipRadius, bottomStart = chipRadius))
                .clickable(enabled = testClickable, onClick = onTest)
                .clearAndSetSemantics {
                    contentDescription = testDesc
                    role = Role.Button
                    if (testClickable) onClick { onTest(); true } else disabled()
                }
                .padding(start = 10.dp, end = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            TestLabel(isTesting)
        }
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(14.dp)
                .background(colors.onPrimarySoft.copy(alpha = 0.16f)),
        )
    }
}

@Composable
private fun TestLabel(isTesting: Boolean) {
    val colors = AppTheme.colors
    val contentColor = colors.onPrimarySoft
    AnimatedContent(
        targetState = isTesting to (if (isTesting) "测速中" else "测速"),
        transitionSpec = { Motion.contentSwap() },
        label = "test_pill_action",
    ) { (loading, label) ->
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading) {
                Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.8.dp,
                        color = contentColor,
                        trackColor = Color.Transparent,
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Default.Bolt,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(text = label, color = contentColor, style = ChipLabelStyle, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun TestTrigger(expanded: Boolean, triggerDesc: String, onToggleExpand: () -> Unit) {
    val colors = AppTheme.colors
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val chipHeight = FilterBarTokens.ChipHeight
    val chipRadius = chipHeight / 2
    // KeyboardArrowDown 默认向下（0°），顺时针 +90° 指向左（指向左侧展开的「模型 / 协议」按钮）。
    val chevronRotation = animateFloatAsState(
        targetValue = if (!expanded) 0f else if (isRtl) -90f else 90f,
        animationSpec = Motion.moveTween(Motion.Slow),
        label = "test_chevron_rotation",
    )
    val triggerFg by animateColorAsState(
        targetValue = if (expanded) colors.ink else colors.onPrimarySoft,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "test_trigger_fg",
    )
    val triggerInnerCorner by animateDpAsState(
        targetValue = if (expanded) chipRadius else 0.dp,
        animationSpec = Motion.moveTween(Motion.Slow),
        label = "test_trigger_corner",
    )
    Box(
        modifier = Modifier
            .clip(
                RoundedCornerShape(
                    topStart = triggerInnerCorner,
                    bottomStart = triggerInnerCorner,
                    topEnd = chipRadius,
                    bottomEnd = chipRadius,
                ),
            )
            .clickable(onClick = onToggleExpand)
            .clearAndSetSemantics {
                contentDescription = triggerDesc
                stateDescription = if (expanded) "已展开" else "已收起"
                role = Role.Button
                onClick { onToggleExpand(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            tint = triggerFg,
            modifier = Modifier
                .size(FilterBarTokens.ChipTrailingIconSize)
                .graphicsLayer { rotationZ = chevronRotation.value },
        )
    }
}

@Composable
private fun TestOptions(
    expanded: Boolean,
    hasModels: Boolean,
    model: String?,
    endpoint: ChannelTestEndpoint,
    optsAlpha: State<Float>,
    onPickModel: () -> Unit,
    onPickEndpoint: () -> Unit,
) {
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val chipHeight = FilterBarTokens.ChipHeight
    val optsShift = animateFloatAsState(
        targetValue = if (expanded) 0f else 1f,
        animationSpec = if (expanded) {
            tween(durationMillis = Motion.Slow, delayMillis = Motion.Fast, easing = EaseEmphasized)
        } else {
            Motion.exitTween(Motion.Medium)
        },
        label = "test_opts_shift",
    )
    val slidePx = with(density) { 8.dp.toPx() } * if (isRtl) -1f else 1f
    Row(
        modifier = Modifier
            .height(chipHeight)
            .tapsOnlyWhen { _, _ -> expanded && optsAlpha.value >= 0.2f }
            .graphicsLayer {
                alpha = optsAlpha.value
                translationX = slidePx * optsShift.value
            }
            .horizontalScroll(rememberScrollState(), reverseScrolling = true),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasModels) {
            AppFilterChip(
                label = "模型",
                onClick = onPickModel,
                style = if (model != null) FilterChipStyle.ActiveFilter else FilterChipStyle.Expanded,
                trailingIcon = Icons.Default.KeyboardArrowDown,
            )
        }
        AppFilterChip(
            label = "协议",
            onClick = onPickEndpoint,
            style = if (endpoint != ChannelTestEndpoint.Auto) FilterChipStyle.ActiveFilter else FilterChipStyle.Expanded,
            trailingIcon = Icons.Default.KeyboardArrowDown,
        )
    }
}

private fun MeasureScope.measureTestControls(
    measurables: List<Measurable>,
    constraints: Constraints,
    expanded: Boolean,
    restAlpha: State<Float>,
    optsAlpha: State<Float>,
): MeasureResult {
    val chipHeight = FilterBarTokens.ChipHeight
    val chipH = chipHeight.roundToPx()
    val triggerW = TestTriggerWidth.roundToPx().let {
        if (constraints.hasBoundedWidth) it.coerceAtMost(constraints.maxWidth) else it
    }
    val gap = 6.dp.roundToPx()
    val actionMaxW = if (constraints.hasBoundedWidth) (constraints.maxWidth - triggerW).coerceAtLeast(0) else Constraints.Infinity
    val optsMaxW = if (constraints.hasBoundedWidth) (constraints.maxWidth - triggerW - gap).coerceAtLeast(0) else Constraints.Infinity
    val actionPlaceable = measurables[0].measure(Constraints(minWidth = 0, maxWidth = actionMaxW, minHeight = chipH, maxHeight = chipH))
    val triggerPlaceable = measurables[1].measure(Constraints.fixed(triggerW, chipH))
    val optsPlaceable = measurables[2].measure(Constraints(minWidth = 0, maxWidth = optsMaxW, minHeight = chipH, maxHeight = chipH))
    val collapsedW = actionPlaceable.width + triggerW
    return layout(collapsedW, chipH) {
        if (restAlpha.value > 0.002f) {
            actionPlaceable.placeRelative(0, 0)
        }
        if (expanded || optsAlpha.value > 0.002f) {
            optsPlaceable.placeRelative(collapsedW - triggerW - gap - optsPlaceable.width, 0)
        }
        triggerPlaceable.placeRelative(collapsedW - triggerW, 0)
    }
}
