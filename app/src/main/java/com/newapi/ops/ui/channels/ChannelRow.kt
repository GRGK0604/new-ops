package com.newapi.ops.ui.channels

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.components.StatusSelectSlot
import com.newapi.ops.ui.components.flashBackground
import com.newapi.ops.ui.components.rememberLastNonNull
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.RowIdStyle
import com.newapi.ops.ui.theme.RowValueStyle

private val RowValueDimStyle = TextStyle(
    fontWeight = FontWeight.Normal,
    fontSize = 15.sp,
    lineHeight = 22.sp,
    letterSpacing = 0.sp,
    fontFeatureSettings = "tnum",
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChannelRow(
    item: ChannelListItem,
    isSelecting: Boolean,
    isSelected: Boolean,
    selectProgress: () -> Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val rowBg = if (isSelecting) {
        animateColorAsState(
            targetValue = if (isSelected) colors.primarySoft else colors.primarySoft.copy(alpha = 0f),
            animationSpec = Motion.standardTween(Motion.Medium),
            label = "ch_row_bg",
        ).value
    } else {
        Color.Transparent
    }
    // 测速结果落定（且和上次落定的值不同）时闪一下；测速中的过渡态不算。
    val settledLatency = rememberLastNonNull(item.latencyText.takeIf { !item.isTesting }) ?: item.latencyText

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .defaultMinSize(minHeight = 64.dp)
            .flashBackground(flashKey = settledLatency, base = colors.primarySoft.copy(alpha = 0f), shapeRadius = 16.dp)
            .background(rowBg)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .clearAndSetSemantics {
                contentDescription = item.accessibilityText
                role = if (isSelecting) Role.Checkbox else Role.Button
                if (isSelecting) {
                    selected = isSelected
                }
                onClick(label = if (isSelecting) "选择渠道" else "查看渠道详情") { onClick(); true }
                if (!isSelecting) {
                    onLongClick(label = "进入多选") { onLongClick(); true }
                }
            }
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusSelectSlot(
            level = item.level,
            selected = isSelected,
            selectProgress = selectProgress,
            modifier = Modifier.align(Alignment.Top),
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.displayName,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .alignByBaseline(),
                )
                Text(
                    text = item.idText,
                    color = colors.ink3,
                    maxLines = 1,
                    style = RowIdStyle,
                    modifier = Modifier.alignByBaseline(),
                )
            }

            Text(
                text = item.subtitleText,
                color = colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        // 测速中 ↔ 结果：旧的 t1 淡出、新的 t2 淡入。只在这一行的状态或数值变化时播放。
        val cell = LatencyCell(
            isTesting = item.isTesting,
            text = item.latencyText,
            color = when {
                item.isFailed -> colors.crit
                item.isUntested -> colors.ink3
                else -> latencyColor(item.latencyLevel)
            },
            dim = item.isUntested,
        )
        AnimatedContent(
            targetState = cell,
            transitionSpec = { Motion.contentSwap() },
            contentAlignment = Alignment.CenterEnd,
            label = "ch_latency",
            modifier = Modifier.widthIn(min = 56.dp),
        ) { shown ->
            Box(contentAlignment = Alignment.CenterEnd) {
                if (shown.isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = colors.ink3,
                    )
                } else {
                    Text(
                        text = shown.text,
                        color = shown.color,
                        maxLines = 1,
                        textAlign = TextAlign.End,
                        style = if (shown.dim) RowValueDimStyle else RowValueStyle,
                    )
                }
            }
        }
    }
}

/** 渠道行右侧延迟槽的一帧内容；淡出中的旧内容保留自己的文字和颜色。 */
private data class LatencyCell(
    val isTesting: Boolean,
    val text: String,
    val color: Color,
    val dim: Boolean,
)
