package com.newapi.ops.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.RowIdStyle
import com.newapi.ops.ui.theme.RowValueStyle
import com.newapi.ops.ui.theme.SectionCaptionStyle
import com.newapi.ops.ui.theme.SummaryLineStyle

private val StickyHeaderTitleStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 12.5.sp,
    lineHeight = 18.sp,
    letterSpacing = 0.sp,
)

@Composable
fun StatusDot(
    level: StatusLevel,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val dotModifier = when (level) {
        StatusLevel.Good -> modifier.size(8.dp).background(colors.good, CircleShape)
        StatusLevel.Warn -> modifier.size(8.dp).background(colors.warn, CircleShape)
        StatusLevel.Slow -> modifier.size(8.dp).background(colors.slow, CircleShape)
        StatusLevel.Crit -> modifier.size(8.dp).background(colors.crit, CircleShape)
        StatusLevel.Off -> modifier.size(8.dp).border(1.5.dp, colors.off, CircleShape)
        StatusLevel.None -> modifier.size(8.dp).border(1.5.dp, colors.lineStrong, CircleShape)
    }
    Box(modifier = dotModifier)
}

@Composable
fun StatusBadge(
    text: String,
    level: StatusLevel,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val (bg, fg) = when (level) {
        StatusLevel.Good -> colors.good.copy(alpha = 0.16f) to if (colors.isDark) {
            colors.good
        } else {
            lerp(colors.good, colors.ink, 0.22f)
        }
        StatusLevel.Warn -> colors.warn.copy(alpha = 0.16f) to colors.warn
        StatusLevel.Slow -> colors.slow.copy(alpha = 0.16f) to colors.slow
        StatusLevel.Crit -> colors.critSoft to colors.crit
        StatusLevel.Off, StatusLevel.None -> colors.bg2 to colors.ink2
    }
    Row(
        modifier = modifier
            .height(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(horizontal = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(level = level)
        Text(
            text = text,
            color = fg,
            maxLines = 1,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppListRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    titleStyle: TextStyle = MaterialTheme.typography.titleSmall,
    idLabel: String? = null,
    subtitle: String? = null,
    subtitleIsError: Boolean = false,
    trailingPrimary: String? = null,
    trailingPrimaryColor: Color? = null,
    trailingSecondary: String? = null,
    status: StatusLevel? = null,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    leading: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val bg = if (selected) colors.primarySoft else Color.Transparent

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .defaultMinSize(minHeight = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
        } else if (status != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Top)
                    .padding(top = 7.dp),
            ) {
                StatusDot(level = status)
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = titleStyle,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!idLabel.isNullOrBlank()) {
                    Text(
                        text = idLabel,
                        color = colors.ink3,
                        maxLines = 1,
                        style = RowIdStyle,
                    )
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = if (subtitleIsError) colors.crit else colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        if (!trailingPrimary.isNullOrBlank() || !trailingSecondary.isNullOrBlank()) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (!trailingPrimary.isNullOrBlank()) {
                    Text(
                        text = trailingPrimary,
                        color = trailingPrimaryColor ?: colors.ink,
                        maxLines = 1,
                        textAlign = TextAlign.End,
                        style = RowValueStyle,
                    )
                }
                if (!trailingSecondary.isNullOrBlank()) {
                    Text(
                        text = trailingSecondary,
                        color = colors.ink3,
                        maxLines = 1,
                        textAlign = TextAlign.End,
                        style = RowIdStyle,
                    )
                }
            }
        }
    }
}

/**
 * 菜单行向两侧外扩的距离：原型 `.menu { margin: 0 -12px }`、`.sheet .menu { margin: 0 -8px }`，
 * 让图标 / 文字与上方标题左缘对齐。[AppBottomSheet] 内自动为 8dp。
 */
val LocalMenuBleed = staticCompositionLocalOf { 0.dp }

@Composable
fun MenuRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    trailingText: String? = null,
    showChevron: Boolean = false,
    danger: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val contentColor = if (danger) colors.crit else colors.ink
    val iconColor = if (danger) colors.crit else colors.ink2
    val bleed = LocalMenuBleed.current
    val description = remember(title, subtitle, trailingText) {
        listOfNotNull(title, subtitle?.takeIf { it.isNotBlank() }, trailingText?.takeIf { it.isNotBlank() })
            .joinToString("，")
    }

    Row(
        modifier = modifier
            .bleedHorizontally(bleed)
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(if (bleed in 1.dp..8.dp) 12.dp else 16.dp))
            .clickable(onClick = onClick)
            .then(
                if (trailing == null) {
                    Modifier.clearAndSetSemantics {
                        contentDescription = description
                        role = Role.Button
                        onClick { onClick(); true }
                    }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = if (bleed > 0.dp) bleed else 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = colors.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        if (trailing != null) {
            trailing()
        } else if (!trailingText.isNullOrBlank() || showChevron) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!trailingText.isNullOrBlank()) {
                    Text(
                        text = trailingText,
                        color = colors.ink3,
                        maxLines = 1,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (showChevron) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = colors.ink3,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/** 向左右各外扩 [bleed]（负外边距），宽度不受父级内边距限制。 */
fun Modifier.bleedHorizontally(bleed: Dp): Modifier =
    if (bleed <= 0.dp) {
        this
    } else {
        layout { measurable, constraints ->
            val extra = (bleed * 2).roundToPx()
            val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth
            val placeable = measurable.measure(
                constraints.copy(
                    minWidth = (constraints.minWidth + extra).coerceAtMost(maxW),
                    maxWidth = maxW,
                ),
            )
            val w = (placeable.width - extra).coerceAtLeast(0)
            layout(w, placeable.height) { placeable.place(-bleed.roundToPx(), 0) }
        }
    }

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
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded == false) -90f else 0f,
        animationSpec = Motion.moveTween(Motion.Slow),
        label = "section_header_chevron",
    )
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
