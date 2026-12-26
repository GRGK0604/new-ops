package com.newapi.ops.ui.channels

import com.newapi.ops.ChannelTestOutcome
import com.newapi.ops.data.model.Channel
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.util.formatLatency

data class ChannelListItem(
    val channel: Channel,
    val displayName: String,
    val idText: String,
    val subtitleText: String,
    val latencyText: String,
    val isFailed: Boolean,
    val isUntested: Boolean,
    val isTesting: Boolean,
    /** 圆点：只表达启用状态。 */
    val level: StatusLevel,
    /** 延迟数字的颜色档位。 */
    val latencyLevel: StatusLevel,
    val accessibilityText: String,
)

/**
 * 渠道列表行的纯展示投影。不含任何可变状态或协程，
 * 支持单行 / 局部 ID 重建，避免批量测速每完成一条就全量重建 O(N) 行。
 *
 * 延迟文字、是否未测速和延迟颜色档位全部由本次运行内的 [ChannelTestOutcome] 决定，
 * 不读取服务端持久化的 `channel.responseTime`。
 */
object ChannelRowPresenter {

    fun present(
        channel: Channel,
        isTesting: Boolean,
        testOutcome: ChannelTestOutcome?,
    ): ChannelListItem {
        val displayName = channel.name.ifBlank { "未命名渠道" }
        val idText = "#${channel.id}"
        // 测速进行中隐藏本次旧结果，避免旧失败原因继续挂在副标题上。
        val activeOutcome = if (isTesting) null else testOutcome
        val inlineError = (activeOutcome as? ChannelTestOutcome.Failed)?.error
        val passedLatencyMs = (activeOutcome as? ChannelTestOutcome.Passed)?.latencyMs?.takeIf { it > 0 }
        val isFailed = !isTesting && (inlineError != null || (passedLatencyMs == null && channel.isAutoDisabled))
        val subtitleText = when {
            inlineError != null -> inlineError.ifBlank { "测速失败" }
            channel.isAutoDisabled -> channel.cleanDisableReason ?: "自动禁用"
            else -> channel.typeName
        }
        val isUntested = !isTesting && !isFailed && passedLatencyMs == null
        val latencyText = when {
            isTesting -> "测速中"
            isFailed -> "失败"
            passedLatencyMs != null -> formatLatency(passedLatencyMs)
            else -> "未测速"
        }
        val latencyLevel = when {
            isTesting -> StatusLevel.None
            isFailed -> StatusLevel.Crit
            passedLatencyMs != null -> channelLatencyLevel(passedLatencyMs)
            else -> StatusLevel.None
        }
        val level = channelStatusLevel(channel)
        val statusWord = when {
            channel.isAutoDisabled -> "自动禁用"
            channel.isManualDisabled -> "手动禁用"
            else -> "启用"
        }
        val a11y = buildString {
            append(displayName)
            append("，编号 ")
            append(channel.id)
            append("，")
            append(channel.typeName)
            append("，")
            append(statusWord)
            when {
                isTesting -> append("，测速中")
                isFailed -> {
                    append("，失败")
                    if (subtitleText.isNotBlank() && subtitleText != channel.typeName) {
                        append("，")
                        append(subtitleText)
                    }
                }
                else -> {
                    append("，")
                    append(latencyText)
                }
            }
        }
        return ChannelListItem(
            channel = channel,
            displayName = displayName,
            idText = idText,
            subtitleText = subtitleText,
            latencyText = latencyText,
            isFailed = isFailed,
            isUntested = isUntested,
            isTesting = isTesting,
            level = level,
            latencyLevel = latencyLevel,
            accessibilityText = a11y,
        )
    }

    fun presentAll(
        channels: List<Channel>,
        testingIds: Set<Long>,
        testResults: Map<Long, ChannelTestOutcome>,
    ): List<ChannelListItem> = channels.map { ch ->
        present(ch, isTesting = ch.id in testingIds, testOutcome = testResults[ch.id])
    }

    /**
     * 只重建 [affectedIds] 对应的行，其余行直接复用原有 [ChannelListItem] 实例。
     * 当已有行列表与 [channels] 长度不一致时回退到全量重建。
     */
    fun rebuildAffected(
        currentItems: List<ChannelListItem>,
        channels: List<Channel>,
        affectedIds: Set<Long>,
        testingIds: Set<Long>,
        testResults: Map<Long, ChannelTestOutcome>,
    ): List<ChannelListItem> {
        if (affectedIds.isEmpty() && currentItems.size == channels.size) return currentItems
        if (currentItems.size != channels.size) {
            return presentAll(channels, testingIds, testResults)
        }
        var changed = false
        val out = ArrayList<ChannelListItem>(channels.size)
        for (i in channels.indices) {
            val ch = channels[i]
            val existing = currentItems[i]
            if (ch.id in affectedIds || existing.channel.id != ch.id) {
                out.add(present(ch, isTesting = ch.id in testingIds, testOutcome = testResults[ch.id]))
                changed = true
            } else {
                out.add(existing)
            }
        }
        return if (changed) out else currentItems
    }
}
