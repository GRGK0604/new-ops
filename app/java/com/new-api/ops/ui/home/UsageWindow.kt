package com.newapi.ops.ui.home

import com.newapi.ops.ui.common.TimeRange
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** 趋势图一根柱子代表的时长。 */
sealed class BucketUnit(val caption: String) {
    data object Hour : BucketUnit("按小时")
    data object Day : BucketUnit("按天")

    /** 从时间窗第一天起每 3 天一根：「90 天」正好 30 根整段，柱数与「30 天」相同，没有残缺的首段。 */
    data object ThreeDays : BucketUnit("每 3 天")
    data object Week : BucketUnit("按周")
    data class Months(val count: Long) : BucketUnit(if (count == 1L) "按月" else "每 $count 个月")
}

/**
 * 概览页的一次统计时间窗（两端都含，Unix 秒）。
 *
 * 服务端的 `QuotaData` 只有「整点小时」一级（`created_at` 是该小时的起点），所以时间窗的起点
 * 都对齐到整点 / 零点，终点是「现在」或某个小时的最后一秒，消耗、请求数、Tokens、
 * 趋势与模型占比全部从同一份按小时预聚合数据算出。概览页因此不提供「1 小时」。
 *
 * @property unit 趋势图粒度。
 * @property bucketStarts 每根柱子的起点（升序，第一根等于 [startSec]）。
 */
data class UsageWindow(
    val startSec: Long,
    val endSec: Long,
    val unit: BucketUnit,
    val bucketStarts: List<Long>,
)

object UsageWindowResolver {

    /** 趋势图最多的柱数：手机宽度下每根柱子还能看清、点得中。 */
    const val MaxBars = 31

    private const val HourSec = 3600L

    fun floorHour(epochSec: Long): Long = epochSec - Math.floorMod(epochSec, HourSec)

    /**
     * 自定义区间向外取整到整点：起点退到所在小时的开头，终点进到所在小时的最后一秒。
     * 概览页只能按小时数据拆分，取整后各项数字才对得上；取整后的区间会回显在选择条上，不会悄悄改口径。
     */
    fun snapCustom(fromSec: Long, toSec: Long): Pair<Long, Long> {
        val from = floorHour(fromSec)
        val to = floorHour(toSec) + HourSec - 1
        return from to maxOf(to, from + HourSec - 1)
    }

    fun resolve(
        range: TimeRange,
        customFromSec: Long?,
        customToSec: Long?,
        nowSec: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): UsageWindow {
        val today = Instant.ofEpochSecond(nowSec).atZone(zone).toLocalDate()
        return when (range) {
            // 概览页的选项里没有「1 小时」（见 [TimeRange.HomePresets]）；万一传进来按默认「1 天」处理。
            TimeRange.OneHour -> resolve(TimeRange.OneDay, null, null, nowSec, zone)
            TimeRange.OneDay -> {
                // 24 根小时柱：当前（进行中的）小时 + 之前 23 个整点小时。
                val start = floorHour(nowSec) - 23 * HourSec
                build(start, nowSec, unit = BucketUnit.Hour, zone = zone)
            }
            TimeRange.SevenDays -> {
                val start = today.minusDays(6).atStartOfDay(zone).toEpochSecond()
                build(start, nowSec, unit = BucketUnit.Day, zone = zone)
            }
            TimeRange.ThirtyDays -> {
                val start = today.minusDays(29).atStartOfDay(zone).toEpochSecond()
                build(start, nowSec, unit = BucketUnit.Day, zone = zone)
            }
            TimeRange.NinetyDays -> {
                // 今天往前 89 天的零点起，30 根「每 3 天」柱，最后一根是含今天在内的 3 天。
                val start = today.minusDays(89).atStartOfDay(zone).toEpochSecond()
                build(start, nowSec, unit = BucketUnit.ThreeDays, zone = zone)
            }
            TimeRange.Custom -> {
                val (from, to) = if (customFromSec != null && customToSec != null) {
                    snapCustom(customFromSec, customToSec)
                } else {
                    // 没有自定义值时按默认「1 天」处理（正常流程不会出现）。
                    return resolve(TimeRange.OneDay, null, null, nowSec, zone)
                }
                val endsNow = to >= nowSec
                val end = if (endsNow) maxOf(nowSec, from) else to
                build(from, end, unit = pickUnit(from, end, zone), zone = zone)
            }
        }
    }

    /** 能让柱数不超过 [MaxBars] 的最细粒度。 */
    private fun pickUnit(startSec: Long, endSec: Long, zone: ZoneId): BucketUnit {
        if ((endSec - startSec) / HourSec < MaxBars) return BucketUnit.Hour
        val start = Instant.ofEpochSecond(startSec).atZone(zone).toLocalDate()
        val end = Instant.ofEpochSecond(endSec).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(start, end)
        if (days < MaxBars) return BucketUnit.Day
        if (days / 3 < MaxBars) return BucketUnit.ThreeDays
        val monday = start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        if (ChronoUnit.WEEKS.between(monday, end) < MaxBars) return BucketUnit.Week
        val months = ChronoUnit.MONTHS.between(start.withDayOfMonth(1), end.withDayOfMonth(1))
        return BucketUnit.Months(months / MaxBars + 1)
    }

    private fun bucketStarts(startSec: Long, endSec: Long, unit: BucketUnit, zone: ZoneId): List<Long> {
        if (endSec < startSec) return listOf(startSec)
        if (unit == BucketUnit.Hour) {
            val first = floorHour(startSec)
            val count = ((endSec - first) / HourSec + 1).toInt()
            return List(count) { i -> maxOf(startSec, first + i * HourSec) }
        }
        val startDate = Instant.ofEpochSecond(startSec).atZone(zone).toLocalDate()
        val endDate = Instant.ofEpochSecond(endSec).atZone(zone).toLocalDate()
        // 「每 3 天」从时间窗第一天起算，其余按日历（周一 / 每月 1 日）对齐。
        val firstPeriod = when (unit) {
            BucketUnit.Week -> startDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            is BucketUnit.Months -> startDate.withDayOfMonth(1)
            else -> startDate
        }
        val starts = ArrayList<Long>()
        var period = firstPeriod
        while (!period.isAfter(endDate)) {
            starts.add(maxOf(startSec, period.atStartOfDay(zone).toEpochSecond()))
            period = when (unit) {
                BucketUnit.ThreeDays -> period.plusDays(3)
                BucketUnit.Week -> period.plusWeeks(1)
                is BucketUnit.Months -> period.plusMonths(unit.count)
                else -> period.plusDays(1)
            }
        }
        return starts
    }

    private fun build(
        start: Long,
        end: Long,
        unit: BucketUnit,
        zone: ZoneId,
    ): UsageWindow =
        UsageWindow(
            startSec = start,
            endSec = end,
            unit = unit,
            bucketStarts = bucketStarts(start, end, unit, zone),
        )

    /**
     * 时间窗的说明文字，只用日期和时间、不用「今天」这类相对词：「12/6 00:00 – 12/12 14:20」；
     * 两端在同一天时省掉后面的日期：「12/12 13:20 – 14:20」。不在今年的日期带上年份。
     * 进行中的时间窗终点就是本次数据的取数时间。
     */
    fun formatWindowText(window: UsageWindow, nowSec: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val thisYear = Instant.ofEpochSecond(nowSec).atZone(zone).year
        val start = Instant.ofEpochSecond(window.startSec).atZone(zone).toLocalDateTime()
        val end = Instant.ofEpochSecond(window.endSec).atZone(zone).toLocalDateTime()
        val startText = "${date(start.toLocalDate(), thisYear)} ${hm(start)}"
        val endText = if (end.toLocalDate() == start.toLocalDate()) hm(end) else "${date(end.toLocalDate(), thisYear)} ${hm(end)}"
        return "$startText – $endText"
    }

    private fun date(date: LocalDate, thisYear: Int): String =
        if (date.year == thisYear) "${date.monthValue}/${date.dayOfMonth}" else "${date.year}/${date.monthValue}/${date.dayOfMonth}"

    fun dayWord(date: LocalDate, today: LocalDate): String = when {
        date == today -> "今天"
        date == today.minusDays(1) -> "昨天"
        date.year == today.year -> "${date.monthValue}/${date.dayOfMonth}"
        else -> "${date.year}/${date.monthValue}/${date.dayOfMonth}"
    }

    private fun hm(dt: LocalDateTime): String =
        String.format(Locale.US, "%02d:%02d", dt.hour, dt.minute)
}
