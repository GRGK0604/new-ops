package com.newapi.ops.ui.channels

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.components.StatusSelectSlot
import com.newapi.ops.ui.components.flashBackground
import com.newapi.ops.ui.components.rememberLastNonNull
import com.newapi.ops.ui.theme.AppColors
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.RowIdStyle

private val LatencyValueStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 14.sp,
    lineHeight = 20.sp,
    letterSpacing = 0.sp,
    fontFeatureSettings = "tnum",
)

private val LatencyValueDimStyle = TextStyle(
    fontWeight = FontWeight.Normal,
    fontSize = 14.sp,
    lineHeight = 20.sp,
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
    onTest: () -> Unit,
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
            // 整行是一个节点（读整行摘要）；右侧测速按钮是它之后的独立节点，左侧文字不再重复朗读。
            .semantics {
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
            modifier = Modifier
                .align(Alignment.Top)
                .clearAndSetSemantics {},
        )

        ChannelDescription(item)

        LatencyTestButton(
            item = item,
            isSelecting = isSelecting,
            onTest = onTest,
            onLongClick = onLongClick,
        )
    }
}

/**
 * 行尾的测速按钮：bg-2 胶囊（与「编辑」等次级按钮同一种按钮底）+ 闪电图标，内容就是上次结果——
 * 延迟数值按档位着色，未测速时直接写「测速」，失败时是红色「失败」；测速中闪电换成转圈、文字为「测速中」。
 * 多选时整行是选择语义：胶囊底和闪电淡出、退回纯数值，点按落到整行（切换勾选）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LatencyTestButton(
    item: ChannelListItem,
    isSelecting: Boolean,
    onTest: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val chrome by animateFloatAsState(
        targetValue = if (isSelecting) 0f else 1f,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "ch_test_chrome",
    )
    val cell = latencyCell(item, colors, isSelecting)
    val description = when {
        item.isTesting -> "正在测速"
        item.isFailed -> "测速，上次失败"
        item.isUntested -> "测速，尚未测速"
        else -> "测速，上次 ${item.latencyText}"
    }
    val bg = colors.bg2
    val interaction = remember { MutableInteractionSource() }
    // 触控区是行内容区的整高（40dp），看得见的胶囊是其中 30dp 高的一段；按压波纹画在胶囊上。
    // 长按和整行一样进入多选，免得按在按钮上长按没反应。
    Box(
        modifier = Modifier
            .height(TouchHeight)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = !isSelecting,
                onClick = onTest,
                onLongClick = onLongClick,
            )
            .then(
                if (isSelecting) {
                    Modifier.clearAndSetSemantics {}
                } else {
                    Modifier.clearAndSetSemantics {
                        contentDescription = description
                        role = Role.Button
                        onClick(label = "测速") { onTest(); true }
                    }
                },
            ),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            modifier = Modifier
                .height(ChipHeight)
                .widthIn(min = 64.dp)
                .clip(RoundedCornerShape(ChipHeight / 2))
                .drawBehind { drawRect(bg, alpha = chrome) }
                .indication(interaction, LocalIndication.current)
                .padding(start = 8.dp, end = 10.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            LatencyResult(cell, chrome)
        }
    }
}

private val ChipHeight = 30.dp
private val TouchHeight = 40.dp

/** 渠道行右侧测速按钮的一帧内容；淡出中的旧内容保留自己的文字和颜色。 */
private data class LatencyCell(
    val isTesting: Boolean,
    val text: String,
    val color: Color,
    val dim: Boolean,
)

@Composable
private fun RowScope.ChannelDescription(item: ChannelListItem) {
    val colors = AppTheme.colors
    Column(
        modifier = Modifier
            .weight(1f)
            .clearAndSetSemantics {},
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
}

@Composable
private fun LatencyResult(cell: LatencyCell, chrome: Float) {
    val colors = AppTheme.colors
    // 测速中 ↔ 结果：旧的 t1 淡出、新的 t2 淡入。只在这一行的状态或数值变化时播放。
    AnimatedContent(
        targetState = cell,
        transitionSpec = { Motion.contentSwap() },
        contentAlignment = Alignment.CenterEnd,
        label = "ch_latency",
    ) { shown ->
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .graphicsLayer { alpha = if (shown.isTesting) 1f else chrome },
                contentAlignment = Alignment.Center,
            ) {
                if (shown.isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.8.dp,
                        color = colors.ink3,
                        trackColor = Color.Transparent,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = null,
                        tint = colors.ink3,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Text(
                text = shown.text,
                color = shown.color,
                maxLines = 1,
                textAlign = TextAlign.End,
                style = if (shown.dim) LatencyValueDimStyle else LatencyValueStyle,
            )
        }
    }
}

@Composable
private fun latencyCell(item: ChannelListItem, colors: AppColors, isSelecting: Boolean): LatencyCell {
    return LatencyCell(
        isTesting = item.isTesting,
        // 没测过时按钮直接写动作「测速」；多选时它只是信息，回到「未测速」。
        text = if (item.isUntested && !isSelecting) "测速" else item.latencyText,
        color = when {
            item.isTesting -> colors.ink3
            item.isFailed -> colors.crit
            item.isUntested -> colors.ink2
            else -> latencyColor(item.latencyLevel)
        },
        dim = item.isTesting || item.isUntested,
    )
}
