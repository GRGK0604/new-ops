package com.newapi.ops.ui.common

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/**
 * 日志页与概览页共用的时间范围。两页各取其中五个作为选择条的选项：
 * 日志页 [LogPresets]（1 小时 / 1 天 / 7 天 / 30 天 / 自定义），概览页 [HomePresets]（1 天 / 7 天 / 30 天 / 90 天 / 自定义）。
 */
enum class TimeRange(
    val shortLabel: String,
    val chipLabel: String,
    val durationSec: Long?,
) {
    OneHour("1 小时", "近 1 小时", 3600L),
    OneDay("1 天", "近 1 天", 86_400L),
    SevenDays("7 天", "近 7 天", 7L * 86_400L),
    ThirtyDays("30 天", "近 30 天", 30L * 86_400L),
    NinetyDays("90 天", "近 90 天", 90L * 86_400L),
    Custom("自定义", "自定义", null),
    ;

    companion object {
        /** 日志页选择条的选项。 */
        val LogPresets: List<TimeRange> = listOf(OneHour, OneDay, SevenDays, ThirtyDays, Custom)

        /** 概览页选择条的选项：按小时预聚合的数据拆不出滚动 1 小时，所以没有「1 小时」，多一个「90 天」。 */
        val HomePresets: List<TimeRange> = listOf(OneDay, SevenDays, ThirtyDays, NinetyDays, Custom)

        /** 设置页可选的概览默认时段（不含自定义）。 */
        val HomeDefaultPresets: List<TimeRange> = HomePresets.filter { it != Custom }

        /** 设置页可选的日志默认时段（不含自定义）。 */
        val LogDefaultPresets: List<TimeRange> = LogPresets.filter { it != Custom }

        fun fromStoredHomeDefault(raw: String?): TimeRange =
            HomeDefaultPresets.firstOrNull { it.name == raw } ?: OneDay

        fun fromStoredLogDefault(raw: String?): TimeRange =
            LogDefaultPresets.firstOrNull { it.name == raw } ?: OneDay
    }
}

/** 选择条收起时显示的当前值：预设用「近 X」，自定义显示具体区间。 */
fun TimeRange.collapsedLabel(customFromSec: Long?, customToSec: Long?): String =
    if (this == TimeRange.Custom) formatCustomRangeText(customFromSec, customToSec) else chipLabel

fun formatCustomRangeText(
    fromEpochSec: Long?,
    toEpochSec: Long?,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    if (fromEpochSec == null || toEpochSec == null) return "自定义"
    val from = Instant.ofEpochSecond(fromEpochSec).atZone(zone).toLocalDateTime()
    val to = Instant.ofEpochSecond(toEpochSec).atZone(zone).toLocalDateTime()
    return formatCustomRangeText(from, to)
}

fun formatCustomRangeText(from: LocalDateTime, to: LocalDateTime): String {
    val wholeDay = from.hour == 0 && from.minute == 0 && to.hour == 23 && to.minute == 59
    val fromMd = "${from.monthValue}/${from.dayOfMonth}"
    val toMd = "${to.monthValue}/${to.dayOfMonth}"
    val fromHm = String.format(Locale.US, "%02d:%02d", from.hour, from.minute)
    val toHm = String.format(Locale.US, "%02d:%02d", to.hour, to.minute)
    return if (from.toLocalDate() == to.toLocalDate()) {
        if (wholeDay) fromMd else "$fromMd $fromHm–$toHm"
    } else {
        if (wholeDay) "$fromMd – $toMd" else "$fromMd $fromHm – $toMd $toHm"
    }
}
