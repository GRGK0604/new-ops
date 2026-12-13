package com.newapi.ops.ui.logs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.max
import kotlin.math.min
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.RowIdStyle
import com.newapi.ops.ui.theme.SummaryLineStyle

private val LogModelTitleStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 17.sp,
    lineHeight = 24.sp,
    letterSpacing = 0.sp,
)

private val LogValueStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 15.sp,
    lineHeight = 24.sp,
    letterSpacing = 0.sp,
    fontFeatureSettings = "tnum",
)

@Composable
internal fun LogRow(
    item: LogListItem,
    promptPainter: Painter,
    completionPainter: Painter,
    cachePainter: Painter,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entry = item.entry
    val colors = AppTheme.colors
    val iconTint = colors.ink3.copy(alpha = 0.85f)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .defaultMinSize(minHeight = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = item.accessibilityText
                role = Role.Button
                onClick(label = "查看日志详情") { onClick(); true }
            }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 不留状态点列：模型名与小时分段标题左对齐；失败由右侧红色「失败」和红色错误摘要表达。
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            TitleWithChannel(
                title = {
                    Text(
                        text = item.titleText,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = LogModelTitleStyle,
                    )
                },
                channel = if (item.channelText.isEmpty()) {
                    null
                } else {
                    {
                        Text(
                            text = item.channelText,
                            color = colors.ink3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = RowIdStyle,
                        )
                    }
                },
            )

            if (entry.isError) {
                Text(
                    text = item.subtitleText,
                    color = colors.crit,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else if (entry.isConsume) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = promptPainter,
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = item.promptTokensText,
                            color = colors.ink3,
                            maxLines = 1,
                            style = SummaryLineStyle,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = completionPainter,
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = item.completionTokensText,
                            color = colors.ink3,
                            maxLines = 1,
                            style = SummaryLineStyle,
                        )
                    }
                    if (item.cacheTokensText.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = cachePainter,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = item.cacheTokensText,
                                color = colors.ink3,
                                maxLines = 1,
                                style = SummaryLineStyle,
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = item.subtitleText,
                    color = colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        Column(
            modifier = Modifier.widthIn(min = 56.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            val primaryColor = when {
                entry.isError -> colors.crit
                entry.quota > 0L || entry.isConsume -> colors.ink
                else -> colors.ink2
            }
            Text(
                text = item.primaryValueText,
                color = primaryColor,
                maxLines = 1,
                textAlign = TextAlign.End,
                style = LogValueStyle,
            )
            Text(
                text = item.clockText,
                color = colors.ink3,
                maxLines = 1,
                textAlign = TextAlign.End,
                style = RowIdStyle,
            )
        }
    }
}

/** 渠道名至少留出的宽度（约 3 个字加省略号），以及最多占这一行的比例。 */
private val ChannelMinWidth = 40.dp
private const val ChannelMaxFraction = 0.45f
private val TitleChannelGap = 6.dp

/**
 * 模型名优先：先按「整行减去渠道最小宽度」量模型名，渠道名只拿剩下的空间（且不超过行宽的 [ChannelMaxFraction]），
 * 放不下就截断。两者按首行基线对齐。
 */
@Composable
private fun TitleWithChannel(
    title: @Composable () -> Unit,
    channel: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Layout(
        contents = listOf(title, channel ?: {}),
        modifier = modifier,
    ) { (titleMeasurables, channelMeasurables), constraints ->
        val maxWidth = constraints.maxWidth
        val gap = TitleChannelGap.roundToPx()
        val hasChannel = channelMeasurables.isNotEmpty()
        val reserve = if (hasChannel) min(ChannelMinWidth.roundToPx() + gap, maxWidth / 2) else 0
        val titlePlaceable = titleMeasurables.first().measure(
            Constraints(maxWidth = (maxWidth - reserve).coerceAtLeast(0)),
        )
        val channelPlaceable = if (hasChannel) {
            val room = maxWidth - titlePlaceable.width - gap
            val cap = (maxWidth * ChannelMaxFraction).toInt()
            channelMeasurables.first().measure(Constraints(maxWidth = min(room, cap).coerceAtLeast(0)))
        } else {
            null
        }
        val titleBaseline = titlePlaceable[FirstBaseline].takeIf { it != androidx.compose.ui.layout.AlignmentLine.Unspecified } ?: 0
        val channelBaseline = channelPlaceable?.get(FirstBaseline)
            ?.takeIf { it != androidx.compose.ui.layout.AlignmentLine.Unspecified } ?: 0
        val baseline = max(titleBaseline, channelBaseline)
        val titleY = baseline - titleBaseline
        val channelY = baseline - channelBaseline
        val width = if (channelPlaceable != null && channelPlaceable.width > 0) {
            titlePlaceable.width + gap + channelPlaceable.width
        } else {
            titlePlaceable.width
        }
        val height = max(titleY + titlePlaceable.height, channelPlaceable?.let { channelY + it.height } ?: 0)
        layout(width.coerceAtMost(maxWidth), height) {
            titlePlaceable.place(0, titleY)
            if (channelPlaceable != null && channelPlaceable.width > 0) {
                channelPlaceable.place(titlePlaceable.width + gap, channelY)
            }
        }
    }
}
