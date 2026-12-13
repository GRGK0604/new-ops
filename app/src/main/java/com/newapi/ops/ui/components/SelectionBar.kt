package com.newapi.ops.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion

private val SelectionTitleStyle = TextStyle(
    fontWeight = FontWeight.SemiBold,
    fontSize = 18.sp,
    lineHeight = 24.sp,
    letterSpacing = 0.sp,
    fontFeatureSettings = "tnum",
)

private val SelectionActionLabelStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 11.5.sp,
    lineHeight = 16.sp,
    letterSpacing = 0.sp,
)

/**
 * Single-row 56dp selection mode bar (`.bar.sel`: `primarySoft` container provided by `FloatingTopBar`,
 * `onPrimarySoft` icons & title).
 */
@Composable
fun SelectionTopBar(
    selectedCount: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    modifier: Modifier = Modifier,
    extraActions: @Composable RowScope.() -> Unit = {},
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(start = 4.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        SelectionBarIconButton(
            icon = Icons.Default.Close,
            contentDescription = "退出多选",
            tint = colors.onPrimarySoft,
            onClick = onClose,
        )
        Text(
            text = "已选 $selectedCount 项",
            color = colors.onPrimarySoft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = SelectionTitleStyle,
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp),
        )
        SelectionBarIconButton(
            icon = Icons.Outlined.SelectAll,
            contentDescription = "全选",
            tint = colors.onPrimarySoft,
            onClick = onSelectAll,
        )
        extraActions()
    }
}

@Composable
fun SelectionBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val colors = AppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .drawBehind {
                if (pressed && enabled) drawCircle(colors.bg3.copy(alpha = 0.45f))
            }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .clearAndSetSemantics {
                this.contentDescription = contentDescription
                role = Role.Button
                if (enabled) onClick { onClick(); true } else disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) tint else tint.copy(alpha = 0.35f),
            modifier = Modifier.size(22.dp),
        )
    }
}

data class SelectionAction(
    val icon: ImageVector,
    val label: String,
    val danger: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
fun SelectionActionBar(
    actions: List<SelectionAction>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    Surface(
        color = colors.bg2,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = colors.line)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                actions.forEach { action ->
                    val tint = when {
                        !enabled -> (if (action.danger) colors.crit else colors.ink).copy(alpha = 0.4f)
                        action.danger -> colors.crit
                        else -> colors.ink
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(60.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = enabled, onClick = action.onClick)
                            .clearAndSetSemantics {
                                contentDescription = action.label
                                role = Role.Button
                                if (enabled) onClick { action.onClick(); true }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    ) {
                        Icon(
                            imageVector = action.icon,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = action.label,
                            color = tint,
                            style = SelectionActionLabelStyle,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Prototype multi-select checkbox (`.ck`: 18dp rounded square, 4dp corner radius, 2dp ink3 border,
 * filled with primary + 12dp checkmark when selected). Drawn on a single node with zero vector allocations.
 */
@Composable
fun SelectionCheckCircle(
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val checkPath = remember { Path() }
    Box(
        modifier = modifier
            .size(18.dp)
            .drawBehind {
                val radiusPx = 4.dp.toPx()
                if (selected) {
                    drawRoundRect(
                        color = colors.primary,
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    )
                    // 12dp checkmark centered in 18dp box (exact prototype SVG path in 24x24 viewBox)
                    val iconSize = 12.dp.toPx()
                    val ox = (size.width - iconSize) / 2f
                    val oy = (size.height - iconSize) / 2f
                    val scale = iconSize / 24f
                    checkPath.reset()
                    checkPath.moveTo(ox + 9f * scale, oy + 16.17f * scale)
                    checkPath.lineTo(ox + 4.83f * scale, oy + 12f * scale)
                    checkPath.lineTo(ox + 3.41f * scale, oy + 13.41f * scale)
                    checkPath.lineTo(ox + 9f * scale, oy + 19f * scale)
                    checkPath.lineTo(ox + 21f * scale, oy + 7f * scale)
                    checkPath.lineTo(ox + 19.59f * scale, oy + 5.59f * scale)
                    checkPath.close()
                    drawPath(path = checkPath, color = colors.onPrimary)
                } else {
                    val strokePx = 2.dp.toPx()
                    val half = strokePx / 2f
                    val innerRadius = (radiusPx - half).coerceAtLeast(0f)
                    drawRoundRect(
                        color = colors.ink3,
                        topLeft = Offset(half, half),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = CornerRadius(innerRadius, innerRadius),
                        style = Stroke(width = strokePx),
                    )
                }
            },
    )
}

/**
 * 进出多选的进度（0 = 普通，1 = 多选）。整屏只有一个，进入 t3 EaseEmphasized、退出 t1 EaseStandard；
 * 行里只在 graphicsLayer 中读取，进出多选不会让每一行逐帧重组。只在 [isSelecting] 真正变化时播放。
 */
@Composable
fun rememberSelectProgress(isSelecting: Boolean): () -> Float {
    val progress = remember { Animatable(if (isSelecting) 1f else 0f) }
    LaunchedEffect(isSelecting) {
        val target = if (isSelecting) 1f else 0f
        if (progress.targetValue != target) {
            progress.animateTo(target, if (isSelecting) Motion.moveTween(Motion.Slow) else Motion.standardTween(Motion.Fast))
        }
    }
    return remember(progress) { { progress.value } }
}

/**
 * 状态圆点与多选框共用的 22dp 槽位：两者叠放、按 [selectProgress] 交叉淡变（框同时从 0.6 缩放到 1）。
 * 布局上只占圆点的 8dp 宽，槽位左右各探出 7dp 到行内边距里，所以进出多选时行的内边距、间距和标题位置都不变。
 */
@Composable
fun StatusSelectSlot(
    level: StatusLevel,
    selected: Boolean,
    selectProgress: () -> Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .width(8.dp)
            .wrapContentWidth(unbounded = true)
            .size(22.dp),
        contentAlignment = Alignment.Center,
    ) {
        StatusDot(level = level, modifier = Modifier.graphicsLayer { alpha = 1f - selectProgress() })
        SelectionCheckCircle(
            selected = selected,
            modifier = Modifier.graphicsLayer {
                val p = selectProgress()
                alpha = p
                val scale = 0.6f + 0.4f * p
                scaleX = scale
                scaleY = scale
            },
        )
    }
}
