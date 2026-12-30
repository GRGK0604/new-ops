package com.newapi.ops.util

import com.newapi.ops.data.model.SiteStatus
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
private val dateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US)
private val fullDateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
private val fullDateTimeSecondsFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
private val clockSecondsFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
private val monthDayFormatter = DateTimeFormatter.ofPattern("M月d日", Locale.US)
private val usDecimalSymbols = java.text.DecimalFormatSymbols(Locale.US)
private val decimalFormatCache = ThreadLocal.withInitial { HashMap<Int, DecimalFormat>() }
private val integerFormatCache = ThreadLocal.withInitial { NumberFormat.getIntegerInstance(Locale.US) }

private fun cachedDecimalFormat(decimals: Int): DecimalFormat {
    val map = decimalFormatCache.get()!!
    return map.getOrPut(decimals) {
        val pattern = if (decimals <= 0) "#,##0" else "#,##0." + "0".repeat(decimals)
        DecimalFormat(pattern, usDecimalSymbols)
    }
}

private fun formatCurrency(symbol: String, amount: Double, decimals: Int): String {
    val formatted = cachedDecimalFormat(decimals).format(abs(amount))
    return if (amount < 0) "-$symbol$formatted" else "$symbol$formatted"
}

fun formatQuota(
    quota: Long,
    status: SiteStatus? = null,
    decimals: Int = 2,
): String {
    if (isTokensQuotaDisplay(status)) return "${formatCompact(quota)} tokens"
    return formatCurrency(quotaCurrencySymbol(status), quotaDisplayValue(quota, status), decimals)
}

fun formatPriceNumber(value: Double): String =
    when {
        value == value.toLong().toDouble() -> value.toLong().toString()
        abs(value) < 0.0001 -> BigDecimal.valueOf(value).round(java.math.MathContext(4))
            .stripTrailingZeros().let { if (it.scale() <= 10) it.toPlainString() else it.toString() }
        else -> String.format(Locale.US, "%.4f", value).trimEnd('0').trimEnd('.')
    }

/** 展示值可能已四舍五入，编辑回填需保留能还原原值的精度。 */
fun Double.asPricingInput(): String =
    if (isFinite()) BigDecimal.valueOf(this).stripTrailingZeros().toPlainString() else toString()

fun String.parsePricingInput(): Double? {
    val decimal = trim().toBigDecimalOrNull() ?: return null
    if (decimal.signum() < 0) return null
    return decimal.toDouble().takeIf { it.isFinite() && (it != 0.0 || decimal.signum() == 0) }
}

fun formatUsd(amount: Double, decimals: Int = 2): String =
    formatCurrency("$", amount, decimals)

/**
 * 延迟格式化：单位始终为 s，固定显示 3 位数字（<10s 两位小数，10–99.9s 一位小数，>=100s 整数秒）。
 * 四舍五入进位跨档时直接升档（9995ms -> 10.0s，99950ms -> 100s）；`ms <= 0` 视为未测速。
 */
fun formatLatency(ms: Int): String {
    if (ms <= 0) return "未测速"
    val msLong = ms.toLong()
    val centis = (msLong + 5L) / 10L
    if (centis < 1_000L) {
        val whole = centis / 100L
        val frac = centis % 100L
        return if (frac < 10L) "${whole}.0${frac}s" else "${whole}.${frac}s"
    }
    val decis = (msLong + 50L) / 100L
    if (decis < 1_000L) {
        return "${decis / 10L}.${decis % 10L}s"
    }
    val secs = (msLong + 500L) / 1000L
    return "${secs}s"
}

fun formatRatio(ratio: Double): String = "${formatPriceNumber(ratio)}x"

fun formatNumber(value: Long): String =
    integerFormatCache.get()!!.format(value)

fun formatCompact(value: Long): String {
    val neg = value < 0
    val v = abs(value).toDouble()
    val formatted = when {
        v >= 1_000_000_000 -> String.format(Locale.US, "%.1fB", v / 1_000_000_000.0)
        v >= 1_000_000 -> String.format(Locale.US, "%.1fM", v / 1_000_000.0)
        v >= 1_000 -> String.format(Locale.US, "%.1fK", v / 1_000.0)
        else -> abs(value).toString()
    }
    return if (neg) "-$formatted" else formatted
}

/**
 * Compact token formatter matching prototype `kt`: >=10K rounds to whole K (`28K`), 1K..9.9K keeps 1 decimal (`1.8K`).
 */
fun formatCompactTokens(value: Long): String {
    val v = value.coerceAtLeast(0L)
    return when {
        v >= 1_000_000L -> String.format(Locale.US, "%.1fM", v / 1_000_000.0)
        v >= 10_000L -> "${(v / 1_000.0).roundToLong()}K"
        v >= 1_000L -> String.format(Locale.US, "%.1fK", v / 1_000.0)
        else -> v.toString()
    }
}

fun formatRelativeTime(
    epochSec: Long,
    nowSec: Long = System.currentTimeMillis() / 1000L,
): String {
    if (epochSec <= 0L) return "从未"
    val diff = nowSec - epochSec
    if (diff < -10L) {
        val ahead = -diff
        return when {
            ahead < 60L -> "即将"
            ahead < 3600L -> "${ahead / 60} 分钟后"
            ahead < 86400L -> "${ahead / 3600} 小时后"
            else -> "${ahead / 86400} 天后"
        }
    }
    return when {
        diff < 60L -> "刚刚"
        diff < 3600L -> "${diff / 60} 分钟前"
        diff < 86400L -> "${diff / 3600} 小时前"
        diff < 86400L * 30L -> "${diff / 86400} 天前"
        else -> formatDate(epochSec)
    }
}

fun formatDate(epochSec: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    if (epochSec <= 0L) return "-"
    return Instant.ofEpochSecond(epochSec).atZone(zone).format(dateFormatter)
}

fun formatDateTime(
    epochSec: Long,
    includeYear: Boolean = false,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    if (epochSec <= 0L) return "-"
    val fmt = if (includeYear) fullDateTimeFormatter else dateTimeFormatter
    return Instant.ofEpochSecond(epochSec).atZone(zone).format(fmt)
}

fun formatClockSeconds(epochSec: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    if (epochSec <= 0L) return "-"
    return Instant.ofEpochSecond(epochSec).atZone(zone).format(clockSecondsFormatter)
}

fun formatDateTimeSeconds(epochSec: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    if (epochSec <= 0L) return "-"
    return Instant.ofEpochSecond(epochSec).atZone(zone).format(fullDateTimeSecondsFormatter)
}

fun formatExpiryUntil(
    expiredTimeSec: Long,
    nowSec: Long = System.currentTimeMillis() / 1000L,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    if (expiredTimeSec <= 0L) return "永不过期"
    val diff = expiredTimeSec - nowSec
    if (diff <= 0L) return "已过期"
    val days = diff / 86_400L
    return when {
        diff < 3600L -> "不足 1 小时到期"
        days < 1L -> "${(diff / 3600L).coerceAtLeast(1L)} 小时后到期"
        days <= 30L -> "${days} 天后到期"
        else -> {
            val dt = Instant.ofEpochSecond(expiredTimeSec).atZone(zone)
            val nowYear = Instant.ofEpochSecond(nowSec).atZone(zone).year
            if (dt.year == nowYear) "${dt.format(monthDayFormatter)}到期" else "${dt.format(dateFormatter)} 到期"
        }
    }
}

fun formatLogQuota(
    quota: Long,
    status: SiteStatus? = null,
    highPrecision: Boolean = false,
): String {
    if (isTokensQuotaDisplay(status)) {
        return "${formatNumber(quota)} tokens"
    }
    val value = abs(quotaDisplayValue(quota, status))
    val decimals = when {
        highPrecision -> 6
        value == 0.0 -> 2
        value < 1.0 -> 4
        else -> 2
    }
    return formatQuota(quota, status, decimals = decimals)
}

/**
 * Shortens verbose server/upstream error messages so snackbars and single-line inline errors stay readable.
 */
fun shortenServerMessage(raw: String, maxChars: Int = 64): String {
    val collapsed = raw.trim().replace(Regex("\\s+"), " ")
    if (collapsed.isEmpty()) return ""

    // Deduplicate repeated colon-separated segments (e.g. "do request failed: upstream error: do request failed")
    val segments = collapsed.split(": ").map { it.trim() }.filter { it.isNotEmpty() }
    val deduped = if (segments.size > 1) {
        val seen = LinkedHashSet<String>()
        val kept = mutableListOf<String>()
        for (seg in segments) {
            if (seen.add(seg.lowercase(Locale.US))) {
                kept.add(seg)
            }
        }
        kept.joinToString(": ")
    } else {
        collapsed
    }

    if (deduped.length <= maxChars) return deduped

    // Keep the first sentence when the server appends long setup instructions
    val sentenceCut = listOf(
        deduped.indexOf(". "),
        deduped.indexOf("。"),
    ).filter { it in 12..maxChars }.minOrNull()
    if (sentenceCut != null) {
        return deduped.substring(0, sentenceCut).trimEnd('.', '。', ' ')
    }

    return deduped.take((maxChars - 1).coerceAtLeast(1)).trimEnd() + "…"
}
