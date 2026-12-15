package com.newapi.ops.ui.home

/**
 * 普通用户查询跨度上限（站点设置 `log_max_range_days`，状态接口里的同名字段）。
 *
 * 服务端 `/api/data/self` 按 `min(现在, 终点) - 起点` 与上限比较，超出时直接报错
 * （「The time range cannot exceed N days」），不会截断。概览页在发请求前按已知上限先拦一次，
 * 服务端仍然拒绝时（上限刚改过、本地状态还没刷新）再把那句英文换成看得懂的说明。管理员走 `/api/data/`，不受这个限制。
 */
internal class RangeLimitException(val maxDays: Long?) : Exception(UsageRangeLimit.message(maxDays))

internal object UsageRangeLimit {

    private const val DaySec = 86_400L

    private val serverPatterns = listOf(
        Regex("""time range cannot exceed\s*(\d+)\s*days?""", RegexOption.IGNORE_CASE),
        Regex("""(?:时间)?范围不能超过\s*(\d+)\s*天"""),
    )

    /** [maxDays] 为 0 或未知时不拦；与服务端口径一致：只看起点到 `min(现在, 终点)` 的跨度。 */
    fun exceeds(window: UsageWindow, maxDays: Long?, nowSec: Long): Boolean {
        if (maxDays == null || maxDays <= 0L) return false
        val end = minOf(nowSec, window.endSec)
        return end - window.startSec > maxDays * DaySec
    }

    fun message(maxDays: Long?): String =
        if (maxDays != null && maxDays > 0L) {
            "站点限制普通用户最多查看 $maxDays 天内的用量，请选择更短的时间范围"
        } else {
            "所选时段超出站点允许的查询跨度，请选择更短的时间范围"
        }

    /** 服务端「跨度超限」的报错换成 [message]；其他报错返回 null，照原样显示。 */
    fun friendlyServerError(serverMessage: String?): String? {
        if (serverMessage.isNullOrBlank()) return null
        for (pattern in serverPatterns) {
            val match = pattern.find(serverMessage) ?: continue
            return message(match.groupValues[1].toLongOrNull())
        }
        return null
    }
}
