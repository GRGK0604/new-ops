package com.newapi.ops.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.SectionCaptionStyle
import com.newapi.ops.ui.theme.SummaryLineStyle

private val StickyHeaderTitleStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 12.5.sp,
    lineHeight = 18.sp,
    letterSpacing = 0.sp,
)

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    count: Int? = null,
    rightText: String? = null,
    alert: Boolean = false,
    expanded: Boolean? = null,
    onToggle: (() -> Unit)? = null,
    accessibilityText: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val textColor = if (alert) colors.crit else colors.ink3
    val resolvedA11y = accessibilityText ?: remember(title, count, rightText) {
        buildList {
            add(title)
            if (count != null) add("$count 项")
            if (!rightText.isNullOrBlank()) add(rightText)
        }.joinToString("，")
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .background(colors.bg)
            .then(if (onToggle != null) Modifier.clickable(onClick = onToggle) else Modifier)
            .then(
                if (trailing == null) {
                    Modifier.clearAndSetSemantics {
                        contentDescription = resolvedA11y
                        if (onToggle != null) {
                            role = Role.Button
                            if (expanded != null) {
                                stateDescription = if (expanded) "已展开" else "已折叠"
                            }
                            onClick { onToggle(); true }
                        } else {
                            heading()
                        }
                    }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = textColor,
                maxLines = 1,
                style = StickyHeaderTitleStyle,
            )
            if (count != null) {
                Text(
                    text = count.toString(),
                    color = textColor.copy(alpha = 0.85f),
                    maxLines = 1,
                    style = SummaryLineStyle,
                )
            }
        }
        SectionActions(rightText, trailing, onToggle, expanded)
    }
}

/** 原型 `.grp-t`：菜单分组标题，12.5sp / 500 / ink3，上方留 36dp 呼吸空间。 */
@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    topPadding: Dp = 36.dp,
    horizontalPadding: Dp = 4.dp,
) {
    Text(
        text = text,
        color = AppTheme.colors.ink3,
        style = SectionCaptionStyle,
        modifier = modifier
            .padding(start = horizontalPadding, end = horizontalPadding, top = topPadding, bottom = 4.dp)
            .semantics { heading() },
    )
}

/**
 * 原型 `.radio`：20dp 圆环（2dp，ink3 ↔ primary），选中时中间出现 10dp 实心点。单节点绘制。
 */
@Composable
fun RadioDot(
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val progress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = Motion.enterTween(Motion.Medium),
        label = "radio_dot",
    )
    Box(
        modifier = modifier
            .size(20.dp)
            .drawBehind {
                val p = progress
                val stroke = 2.dp.toPx()
                val ring = lerp(colors.ink3, colors.primary, p)
                drawCircle(color = ring, radius = size.minDimension / 2f - stroke / 2f, style = Stroke(stroke))
                if (p > 0f) drawCircle(color = colors.primary, radius = 5.dp.toPx() * p)
            },
    )
}

/**
 * 列表行增删、折叠、重排时的过渡：旧行 t1 淡出，新行在其后 t2 淡入，位移 t3 EaseEmphasized。
 * 列表首次布局不会触发入场（首屏由 [staggerIn] 负责），纯滑动也不做任何事。
 */
fun Modifier.animateListItem(scope: LazyItemScope, footer: Boolean = false): Modifier = with(scope) {
    this@animateListItem.animateItem(
        fadeInSpec = Motion.itemFadeIn,
        placementSpec = if (footer) Motion.footerPlacement else Motion.itemPlacement,
        fadeOutSpec = Motion.itemFadeOut,
    )
}

@Composable
private fun SectionActions(
    rightText: String?,
    trailing: (@Composable () -> Unit)?,
    onToggle: (() -> Unit)?,
    expanded: Boolean?,
) {
    val colors = AppTheme.colors
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded == false) -90f else 0f,
        animationSpec = Motion.moveTween(Motion.Slow),
        label = "section_header_chevron",
    )
    if (rightText != null || trailing != null || onToggle != null) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!rightText.isNullOrBlank()) {
                Text(
                    text = rightText,
                    color = colors.ink3,
                    maxLines = 1,
                    style = SummaryLineStyle,
                )
            }
            trailing?.invoke()
            if (onToggle != null) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = colors.ink3,
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer { rotationZ = chevronRotation },
                )
            }
        }
    }
}
