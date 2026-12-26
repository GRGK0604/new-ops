package com.newapi.ops.ui.channels

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.TagMonoStyle
import com.newapi.ops.util.formatLatency
import com.newapi.ops.util.formatQuota
import com.newapi.ops.util.formatRelativeTime
import com.newapi.ops.util.formatUsd

/** 渠道详情页一次性算好的展示文案，避免每次重组都格式化时间 / 拼接字符串。 */
internal class ChannelDetailInfo(
    val title: String,
    val status: String,
    val level: StatusLevel,
    val note: Pair<String, String>?,
    val latency: String,
    val latencyLevel: StatusLevel,
    val lastTest: String,
    val priorityWeight: String,
    val balance: String,
    val used: String,
    val groups: String,
    val modelsCaption: String,
    val mappingCaption: String,
) {
    companion object {
        fun from(ch: Channel, siteStatus: SiteStatus?, testFailed: Boolean): ChannelDetailInfo {
            val level = channelStatusLevel(ch)
            val statusDesc = when {
                ch.isAutoDisabled -> "自动禁用"
                ch.isManualDisabled -> "已手动禁用"
                ch.responseTime > 0 -> "启用 · ${formatLatency(ch.responseTime)}"
                else -> "启用 · 未测速"
            }
            val timeEpoch = if (ch.disableTime > 0L) ch.disableTime else ch.testTime
            val timePrefix = if (timeEpoch > 0L) "${formatRelativeTime(timeEpoch)}。" else ""
            val rawReason = ch.disableReason
            val note = when {
                ch.isAutoDisabled ->
                    (rawReason ?: "渠道因上游错误被自动禁用") to "${timePrefix}测速通过后可以重新启用。"
                ch.isManualDisabled && !rawReason.isNullOrBlank() &&
                    !rawReason.equals("manual operation", ignoreCase = true) ->
                    "禁用原因：$rawReason" to "${timePrefix}当前不会承接请求。"
                else -> null
            }
            return ChannelDetailInfo(
                title = ch.name.ifBlank { "未命名渠道" },
                status = "$statusDesc · #${ch.id} · ${ch.typeName}",
                level = level,
                note = note,
                latency = when {
                    testFailed -> "失败"
                    ch.responseTime > 0 -> formatLatency(ch.responseTime)
                    else -> "—"
                },
                latencyLevel = if (testFailed) StatusLevel.Crit else channelLatencyLevel(ch.responseTime),
                lastTest = formatRelativeTime(ch.testTime),
                priorityWeight = "${ch.effectivePriority} / ${ch.effectiveWeight}",
                balance = if (ch.balanceUpdatedTime > 0L || ch.balance != 0.0) formatUsd(ch.balance) else "—",
                used = formatQuota(ch.usedQuota, siteStatus),
                groups = ch.groupList.joinToString("、").ifBlank { "default" },
                modelsCaption = "模型 · ${ch.modelList.size}",
                mappingCaption = "模型重定向 · ${ch.mappingEntries.size}",
            )
        }
    }
}

@Composable
internal fun BalanceRefreshAction(refreshing: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(enabled = !refreshing, onClick = onClick)
            .semantics { contentDescription = if (refreshing) "正在刷新余额" else "刷新余额" },
        contentAlignment = Alignment.Center,
    ) {
        if (refreshing) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.8.dp, color = colors.primary)
        } else {
            Icon(
                imageVector = Icons.Outlined.Refresh,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** `.map-v`：只读的模型重定向列表，请求模型 ink-2 → 目标模型 ink，等宽 12.5sp，占满剩余宽度后再换行。 */
@Composable
internal fun MappingListView(
    entries: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 24.dp)) {
        entries.forEach { (from, to) ->
            MappingEntryRow(from = from, to = to)
        }
    }
}

@Composable
private fun MappingEntryRow(from: String, to: String) {
    val colors = AppTheme.colors
    Layout(
        content = {
            Text(text = from, color = colors.ink2, style = TagMonoStyle)
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.ink3,
                modifier = Modifier.size(14.dp),
            )
            Text(text = to, color = colors.ink, style = TagMonoStyle)
        },
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 30.dp)
            .padding(vertical = 4.dp)
            .clearAndSetSemantics { contentDescription = "$from 重定向到 $to" },
    ) { measurables, constraints ->
        val gap = 6.dp.roundToPx()
        val arrow = measurables[1].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val available = if (constraints.hasBoundedWidth) {
            (constraints.maxWidth - arrow.width - gap * 2).coerceAtLeast(0)
        } else {
            Constraints.Infinity
        }
        val fromMax = if (available == Constraints.Infinity) {
            Constraints.Infinity
        } else {
            val fromNatural = measurables[0].maxIntrinsicWidth(Constraints.Infinity)
            val toNatural = measurables[2].maxIntrinsicWidth(Constraints.Infinity)
            allocateMappingWidths(available, fromNatural, toNatural).first
        }
        val fromPlaceable = measurables[0].measure(constraints.copy(minWidth = 0, maxWidth = fromMax, minHeight = 0))
        val toMax = if (available == Constraints.Infinity) {
            Constraints.Infinity
        } else {
            (available - fromPlaceable.width).coerceAtLeast(0)
        }
        val toPlaceable = measurables[2].measure(constraints.copy(minWidth = 0, maxWidth = toMax, minHeight = 0))
        val height = maxOf(fromPlaceable.height, arrow.height, toPlaceable.height, constraints.minHeight)
        val width = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            fromPlaceable.width + gap + arrow.width + gap + toPlaceable.width
        }
        layout(width, height) {
            fromPlaceable.placeRelative(0, (height - fromPlaceable.height) / 2)
            arrow.placeRelative(fromPlaceable.width + gap, (height - arrow.height) / 2)
            toPlaceable.placeRelative(fromPlaceable.width + gap + arrow.width + gap, (height - toPlaceable.height) / 2)
        }
    }
}

/**
 * 计算模型重定向行左右两段文本的最大可用宽度：
 * - 两边自然宽度之和放得下时各取自然宽度，都不换行；
 * - 放不下时，若一侧不超过一半，保持该侧完整显示并把剩余空间全部留给另一侧，
 *   避免 `weight(1f, fill = false)` 1:1 平分导致右侧留白却提前换行；
 * - 两侧都超过一半时平分。
 */
internal fun allocateMappingWidths(available: Int, fromNatural: Int, toNatural: Int): Pair<Int, Int> {
    if (available <= 0) return 0 to 0
    val from = fromNatural.coerceAtLeast(0)
    val to = toNatural.coerceAtLeast(0)
    if (from.toLong() + to.toLong() <= available.toLong()) return from to to
    val half = available / 2
    return when {
        from <= half -> from to (available - from)
        to <= half -> (available - to) to to
        else -> half to (available - half)
    }
}
