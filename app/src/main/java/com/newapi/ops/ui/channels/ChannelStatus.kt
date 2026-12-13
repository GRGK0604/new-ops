package com.newapi.ops.ui.channels

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.newapi.ops.data.model.Channel
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.theme.AppTheme

/** 延迟达到这个值算「较慢」：数字用 warn 色，概览页列入「响应较慢的启用渠道」。 */
const val ChannelSlowLatencyMs = 1000
private const val ChannelVerySlowLatencyMs = 2000

/** 渠道状态圆点只表达启用状态：启用实心 good，手动禁用空心 off，自动禁用实心 crit。 */
fun channelStatusLevel(ch: Channel): StatusLevel = when {
    ch.isAutoDisabled -> StatusLevel.Crit
    ch.isManualDisabled -> StatusLevel.Off
    else -> StatusLevel.Good
}

/** 延迟快慢：未测速 None，小于 1s Good，1–2s Warn，2s 以上 Slow。 */
fun channelLatencyLevel(responseTimeMs: Int): StatusLevel = when {
    responseTimeMs <= 0 -> StatusLevel.None
    responseTimeMs < ChannelSlowLatencyMs -> StatusLevel.Good
    responseTimeMs < ChannelVerySlowLatencyMs -> StatusLevel.Warn
    else -> StatusLevel.Slow
}

/** 延迟数字的颜色：正常用 ink，偏慢 warn，很慢 slow，失败 crit，未测速 ink3。 */
@Composable
fun latencyColor(level: StatusLevel): Color {
    val colors = AppTheme.colors
    return when (level) {
        StatusLevel.Good -> colors.ink
        StatusLevel.Warn -> colors.warn
        StatusLevel.Slow -> colors.slow
        StatusLevel.Crit -> colors.crit
        StatusLevel.Off, StatusLevel.None -> colors.ink3
    }
}
