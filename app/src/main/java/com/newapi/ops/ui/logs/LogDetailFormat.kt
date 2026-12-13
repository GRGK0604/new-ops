package com.newapi.ops.ui.logs

import com.newapi.ops.data.model.LogEntry
import com.newapi.ops.data.model.LogOther
import com.newapi.ops.util.formatRatio
import com.newapi.ops.util.modelRatioToUsdPerMillion
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

/** 日志列表与详情共用的纯文本规则，便于 JVM 单测。 */
object LogDetailFormat {

    /**
     * 列表行与详情里的渠道文字：有渠道名就用名字；没有名字（渠道已删除）时退回 `#ID`，
     * 因为 ID 仍能用来搜索和定位。普通用户接口不返回渠道信息，[isAdmin] 为 false 时不显示。
     */
    fun channelLabel(entry: LogEntry, isAdmin: Boolean): String = when {
        !isAdmin || entry.channel <= 0L -> ""
        entry.channelName.isNotBlank() -> entry.channelName.trim()
        else -> "#${entry.channel}"
    }

    /** 读屏用：名字原样读，`#12` 读作「12」。 */
    fun channelSpoken(entry: LogEntry, isAdmin: Boolean): String {
        val label = channelLabel(entry, isAdmin)
        return if (label.startsWith("#") && entry.channelName.isBlank()) entry.channel.toString() else label
    }

    /** 模型名右侧的流式标记；条件沿用原「流式」行：消费日志或流式请求才显示。 */
    fun streamLabel(entry: LogEntry): String? = when {
        entry.isStream -> "流式"
        entry.isConsume -> "非流"
        else -> null
    }

    /**
     * 秒数：小于 10 保留两位小数，大于等于 10 保留一位。先按两位小数取整再判断，
     * 避免 9.996 显示成 `10.00 s`。大于 0 但不足 0.01 秒时写 `< 0.01 s`，不显示 `0.00 s`。
     */
    fun formatSeconds(seconds: Double): String {
        if (seconds.isNaN() || seconds <= 0.0) return "0 s"
        val roundedTo2 = BigDecimal.valueOf(seconds).setScale(2, RoundingMode.HALF_UP)
        if (roundedTo2.signum() == 0) return "< 0.01 s"
        return if (roundedTo2 < BigDecimal.TEN) {
            "${roundedTo2.toPlainString()} s"
        } else {
            "${BigDecimal.valueOf(seconds).setScale(1, RoundingMode.HALF_UP).toPlainString()} s"
        }
    }

    /** 首字时间：`other.frt` 是毫秒，换成秒后按 [formatSeconds] 显示。非正数返回 null。 */
    fun formatFirstResponse(frtMs: Double?): String? =
        frtMs?.takeIf { !it.isNaN() && it > 0.0 }?.let { formatSeconds(it / 1000.0) }

    /** 总耗时：服务端 `use_time` 是两个 Unix 秒相减的整数，只按整数秒显示，不补小数。 */
    fun formatUseTime(useTimeSec: Int): String =
        if (useTimeSec > 0) "$useTimeSec s" else "< 1 s"

    private val priceFormatCache = ThreadLocal.withInitial {
        DecimalFormat("#,##0.##########", DecimalFormatSymbols(Locale.US)).apply {
            roundingMode = RoundingMode.HALF_UP
        }
    }

    /**
     * 美元单价，小数位按数值大小取：≥ 1 时最多 4 位小数，< 1 时保留 4 位有效数字；去掉尾零。
     * 例：15 → `$15`，2.5 → `$2.5`，0.15 → `$0.15`，0.0375 → `$0.0375`，0.6666… → `$0.6667`。
     */
    fun formatUsdPrice(usd: Double): String {
        if (usd.isNaN() || usd.isInfinite()) return "-"
        if (usd == 0.0) return "$0"
        val absValue = BigDecimal.valueOf(abs(usd))
        val rounded = if (absValue >= BigDecimal.ONE) {
            absValue.setScale(4, RoundingMode.HALF_UP)
        } else {
            absValue.round(MathContext(4, RoundingMode.HALF_UP))
        }.stripTrailingZeros()
        val text = priceFormatCache.get()!!.format(rounded)
        return if (usd < 0) "-$$text" else "$$text"
    }

    fun formatUsdPerMillion(usd: Double): String = "${formatUsdPrice(usd)} / 1M tokens"

    /**
     * 「价格与路由」小节：按量计费把模型 / 补全 / 缓存 / 缓存写入倍率换成服务端配置的美元单价；
     * 按次计费显示每次价格；分档表达式计费的倍率不对应固定单价，只标出计费方式与命中档位。
     * 分组倍率、用户分组倍率是乘数，保持倍率显示。
     */
    fun pricingRows(other: LogOther): List<Pair<String, String>> = buildList {
        other.upstreamModelName?.takeIf { it.isNotBlank() }?.let { add("上游模型映射" to it) }
        // 服务端按量计费时 model_price 记为 -1（GetModelPrice 未配置返回 -1）；按次计费时 model_ratio 不赋值、为 0。
        // 所以 > 0 一定是按次；= 0 只有在没有模型倍率时才算「按次且免费」，否则仍按量显示。
        val perCallPrice = other.validModelPrice?.takeIf { it > 0.0 || (other.modelRatio ?: 0.0) == 0.0 }
        when {
            other.isTieredBilling -> {
                add("计费方式" to "分档计费")
                other.matchedTier?.takeIf { it.isNotBlank() }?.let { add("命中档位" to it) }
            }
            perCallPrice != null -> add("按次价格" to "${formatUsdPrice(perCallPrice)} / 次")
            else -> other.modelRatio?.let { ratio ->
                val input = modelRatioToUsdPerMillion(ratio)
                add("输入价格" to formatUsdPerMillion(input))
                other.completionRatio?.let { add("输出价格" to formatUsdPerMillion(input * it)) }
                other.cacheRatio?.let { add("缓存读取价格" to formatUsdPerMillion(input * it)) }
                other.createCacheRatio?.let { add("缓存写入价格" to formatUsdPerMillion(input * it)) }
            }
        }
        other.groupRatio?.let { add("分组倍率" to formatRatio(it)) }
        other.validUserGroupRatio?.let { add("用户分组倍率" to formatRatio(it)) }
        other.requestPath?.takeIf { it.isNotBlank() }?.let { add("请求路径" to it) }
    }

    /**
     * 把放不下一行的 ID 均匀切成 [lines] 段（前面的段不短于后面的段），避免第二行只剩几个字符。
     */
    fun balancedChunks(value: String, lines: Int): List<String> {
        if (lines <= 1 || value.length <= 1) return listOf(value)
        val n = lines.coerceAtMost(value.length)
        val base = value.length / n
        val extra = value.length % n
        val out = ArrayList<String>(n)
        var start = 0
        for (i in 0 until n) {
            val len = base + if (i < extra) 1 else 0
            out.add(value.substring(start, start + len))
            start += len
        }
        return out
    }

    /** 单行宽 [textWidth] 在 [available] 里需要几行（至少 1）。 */
    fun linesNeeded(textWidth: Float, available: Float): Int =
        if (available <= 0f || textWidth <= available) 1 else ceil(textWidth / available).toInt()
}
