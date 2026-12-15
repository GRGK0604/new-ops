package com.newapi.ops.ui.home

import com.newapi.ops.data.model.QuotaData
import com.newapi.ops.ui.common.TimeRange
import com.newapi.ops.ui.common.collapsedLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class UsageWindowTest {

    private val utc = ZoneOffset.UTC
    private val shanghai = ZoneId.of("Asia/Shanghai")

    private fun sec(y: Int, mo: Int, d: Int, h: Int = 0, mi: Int = 0, s: Int = 0, zone: ZoneId = utc): Long =
        LocalDateTime.of(y, mo, d, h, mi, s).atZone(zone).toEpochSecond()

    private val now = sec(2026, 4, 10, 10, 24, 30)

    @Test
    fun homeOffersNinetyDaysInsteadOfOneHourWhileLogsKeepTheirPresets() {
        assertEquals(
            listOf(TimeRange.OneDay, TimeRange.SevenDays, TimeRange.ThirtyDays, TimeRange.NinetyDays, TimeRange.Custom),
            TimeRange.HomePresets,
        )
        assertEquals(
            listOf(TimeRange.OneHour, TimeRange.OneDay, TimeRange.SevenDays, TimeRange.ThirtyDays, TimeRange.Custom),
            TimeRange.LogPresets,
        )
        assertEquals("90 天", TimeRange.NinetyDays.shortLabel)
        assertEquals("近 90 天", TimeRange.NinetyDays.collapsedLabel(null, null))
    }

    @Test
    fun oneHourIsNotAHomeRangeAndFallsBackToOneDay() {
        val w = UsageWindowResolver.resolve(TimeRange.OneHour, null, null, now, utc)
        val day = UsageWindowResolver.resolve(TimeRange.OneDay, null, null, now, utc)
        assertEquals(day, w)
    }

    @Test
    fun ninetyDaysIsThirtyFullThreeDayBucketsEndingToday() {
        val nowSh = sec(2026, 4, 10, 10, 24, zone = shanghai)
        val w = UsageWindowResolver.resolve(TimeRange.NinetyDays, null, null, nowSh, shanghai)
        // 4/10 往前 89 天：1/11 零点。
        assertEquals(sec(2026, 1, 11, zone = shanghai), w.startSec)
        assertEquals(nowSh, w.endSec)
        assertTrue(w.endsNow)
        assertEquals(BucketUnit.ThreeDays, w.unit)
        assertEquals(30, w.bucketStarts.size)
        assertTrue(w.bucketStarts.size <= UsageWindowResolver.MaxBars)
        assertEquals(w.startSec, w.bucketStarts.first())
        // 每根正好 3 天，最后一根是 4/8–4/10（含今天）。
        w.bucketStarts.zipWithNext { a, b -> assertEquals(3 * 86_400L, b - a) }
        assertEquals(sec(2026, 4, 8, zone = shanghai), w.bucketStarts.last())
    }

    @Test
    fun ninetyDaysBucketsSumRowsAndLabelTheirDateSpan() {
        val w = UsageWindowResolver.resolve(TimeRange.NinetyDays, null, null, now, utc)
        val rows = listOf(
            QuotaData(createdAt = sec(2026, 1, 11, 0), modelName = "a", quota = 10, tokenUsed = 100, count = 1),
            QuotaData(createdAt = sec(2026, 1, 13, 23), modelName = "a", quota = 5, tokenUsed = 50, count = 1),
            // 1/14 是第二根柱子的第一天。
            QuotaData(createdAt = sec(2026, 1, 14, 0), modelName = "b", quota = 7, tokenUsed = 70, count = 1),
            QuotaData(createdAt = sec(2026, 4, 10, 10), modelName = "b", quota = 3, tokenUsed = 30, count = 2),
            // 窗口起点之前：不计入。
            QuotaData(createdAt = sec(2026, 1, 10, 23), modelName = "a", quota = 999, tokenUsed = 999, count = 9),
        )
        val buckets = UsageAggregator.aggregate(rows, w, now, utc)
        assertEquals(30, buckets.size)
        assertEquals(15L, buckets[0].quota)
        assertEquals(7L, buckets[1].quota)
        assertEquals(3L, buckets.last().quota)
        assertEquals(2L, buckets.last().requests)
        assertEquals("1/11", buckets.first().axisLabel)
        assertEquals("1/11 – 1/13", buckets.first().title)
        assertEquals("4/8 – 今天", buckets.last().title)
    }

    @Test
    fun oneDayIsTwentyFourWholeHourBucketsEndingNow() {
        val w = UsageWindowResolver.resolve(TimeRange.OneDay, null, null, now, utc)
        assertEquals(sec(2026, 4, 9, 11), w.startSec)
        assertEquals(now, w.endSec)
        assertEquals(BucketUnit.Hour, w.unit)
        assertEquals(24, w.bucketStarts.size)
        assertEquals(w.startSec, w.bucketStarts.first())
        assertEquals(sec(2026, 4, 10, 10), w.bucketStarts.last())
    }

    @Test
    fun sevenAndThirtyDaysStartAtLocalMidnight() {
        val nowSh = sec(2026, 4, 10, 10, 24, zone = shanghai)
        val seven = UsageWindowResolver.resolve(TimeRange.SevenDays, null, null, nowSh, shanghai)
        assertEquals(sec(2026, 4, 4, zone = shanghai), seven.startSec)
        assertEquals(BucketUnit.Day, seven.unit)
        assertEquals(7, seven.bucketStarts.size)
        assertEquals(sec(2026, 4, 10, zone = shanghai), seven.bucketStarts.last())

        val thirty = UsageWindowResolver.resolve(TimeRange.ThirtyDays, null, null, nowSh, shanghai)
        assertEquals(30, thirty.bucketStarts.size)
        assertEquals(sec(2026, 3, 12, zone = shanghai), thirty.startSec)
    }

    @Test
    fun customRangeSnapsOutwardToWholeHours() {
        val (from, to) = UsageWindowResolver.snapCustom(sec(2026, 4, 1, 10, 30), sec(2026, 4, 1, 15, 45, 59))
        assertEquals(sec(2026, 4, 1, 10), from)
        assertEquals(sec(2026, 4, 1, 15, 59, 59), to)
        // 已经对齐的整天区间保持不变。
        val day = UsageWindowResolver.snapCustom(sec(2026, 4, 1), sec(2026, 4, 1, 23, 59, 59))
        assertEquals(sec(2026, 4, 1) to sec(2026, 4, 1, 23, 59, 59), day)
    }

    @Test
    fun customRangePicksTheFinestUnitThatFitsThePhone() {
        fun unitOf(from: Long, to: Long) = UsageWindowResolver.resolve(TimeRange.Custom, from, to, now, utc)

        val oneDay = unitOf(sec(2026, 4, 1), sec(2026, 4, 1, 23, 59, 59))
        assertEquals(BucketUnit.Hour, oneDay.unit)
        assertEquals(24, oneDay.bucketStarts.size)
        assertFalse(oneDay.endsNow)

        val threeDays = unitOf(sec(2026, 4, 1), sec(2026, 4, 3, 23, 59, 59))
        assertEquals(BucketUnit.Day, threeDays.unit)
        assertEquals(3, threeDays.bucketStarts.size)

        // 自定义 90 天与「90 天」预设一样每 3 天一根。
        val ninetyDays = unitOf(sec(2026, 1, 1), sec(2026, 3, 31, 23, 59, 59))
        assertEquals(BucketUnit.ThreeDays, ninetyDays.unit)
        assertEquals(30, ninetyDays.bucketStarts.size)
        assertEquals(sec(2026, 1, 1), ninetyDays.bucketStarts.first())

        // 超过 93 天放不下 31 根「每 3 天」，退到按周（周一对齐，首根从区间起点算）。
        val hundredDays = unitOf(sec(2025, 12, 1), sec(2026, 3, 10, 23, 59, 59))
        assertEquals(BucketUnit.Week, hundredDays.unit)
        assertTrue(hundredDays.bucketStarts.size <= UsageWindowResolver.MaxBars)
        assertEquals(sec(2025, 12, 1), hundredDays.bucketStarts.first())

        val twoYears = UsageWindowResolver.resolve(TimeRange.Custom, sec(2024, 4, 1), sec(2026, 4, 1), now, utc)
        assertEquals(BucketUnit.Month, twoYears.unit)
    }

    @Test
    fun customRangeReachingIntoTheFutureEndsNow() {
        val w = UsageWindowResolver.resolve(TimeRange.Custom, sec(2026, 4, 10), sec(2026, 4, 10, 23, 59, 59), now, utc)
        assertTrue(w.endsNow)
        assertEquals(now, w.endSec)
        assertEquals(BucketUnit.Hour, w.unit)
        assertEquals(11, w.bucketStarts.size)
    }

    @Test
    fun aggregateDropsRowsIntoTheirHourAndIgnoresRowsOutsideTheWindow() {
        val w = UsageWindowResolver.resolve(TimeRange.OneDay, null, null, now, utc)
        val rows = listOf(
            QuotaData(createdAt = sec(2026, 4, 9, 11), modelName = "a", quota = 10, tokenUsed = 100, count = 1),
            QuotaData(createdAt = sec(2026, 4, 10, 10), modelName = "a", quota = 20, tokenUsed = 200, count = 2),
            QuotaData(createdAt = sec(2026, 4, 10, 10), modelName = "b", quota = 5, tokenUsed = 50, count = 1),
            // 窗口之前一小时：不计入。
            QuotaData(createdAt = sec(2026, 4, 9, 10), modelName = "a", quota = 999, tokenUsed = 999, count = 9),
        )
        val buckets = UsageAggregator.aggregate(rows, w, now, utc)
        assertEquals(24, buckets.size)
        assertEquals(10L, buckets.first().quota)
        assertEquals(25L, buckets.last().quota)
        assertEquals(250L, buckets.last().tokens)
        assertEquals("10:00", buckets.last().axisLabel)
        assertEquals("今天 10:00–11:00", buckets.last().title)
        assertEquals("昨天 11:00–12:00", buckets.first().title)
    }

    @Test
    fun dailyBucketsUseLocalDatesAndRelativeTitles() {
        val nowSh = sec(2026, 4, 10, 10, 24, zone = shanghai)
        val w = UsageWindowResolver.resolve(TimeRange.SevenDays, null, null, nowSh, shanghai)
        val rows = listOf(
            // 上海 4/9 23:00 → 落在 4/9；4/10 00:00 → 落在今天。
            QuotaData(createdAt = sec(2026, 4, 9, 23, zone = shanghai), quota = 7, count = 1),
            QuotaData(createdAt = sec(2026, 4, 10, 0, zone = shanghai), quota = 3, count = 1),
        )
        val buckets = UsageAggregator.aggregate(rows, w, nowSh, shanghai)
        assertEquals(7, buckets.size)
        assertEquals(3L, buckets.last().quota)
        assertEquals(7L, buckets[5].quota)
        assertEquals("今天", buckets.last().axisLabel)
        assertEquals("昨天", buckets[5].title)
        assertEquals("4/4 周六", buckets.first().title)
    }

    @Test
    fun bucketIndexFindsTheLastStartNotAfterTheTimestamp() {
        val starts = listOf(10L, 20L, 30L)
        assertEquals(-1, UsageAggregator.bucketIndexOf(starts, 5L))
        assertEquals(0, UsageAggregator.bucketIndexOf(starts, 10L))
        assertEquals(1, UsageAggregator.bucketIndexOf(starts, 29L))
        assertEquals(2, UsageAggregator.bucketIndexOf(starts, 99L))
    }

    @Test
    fun summaryForLongerRangesComputesAllTotalsFromQuotaDataInWindow() {
        val w = UsageWindowResolver.resolve(TimeRange.ThirtyDays, null, null, now, utc)
        val rows = listOf(
            QuotaData(createdAt = sec(2026, 3, 12, 0), modelName = "m1", quota = 120, tokenUsed = 1000, count = 3),
            QuotaData(createdAt = sec(2026, 4, 10, 10), modelName = "m2", quota = 80, tokenUsed = 500, count = 2),
            // 窗口起点之前的小时行不计入。
            QuotaData(createdAt = sec(2026, 3, 11, 23), modelName = "m1", quota = 9999, tokenUsed = 9999, count = 99),
        )
        val summary = UsageAggregator.summarize(
            window = w,
            rows = rows,
            dataExportEnabled = true,
            nowSec = now,
            zone = utc,
        )
        assertEquals(Breakdown.Available, summary.breakdown)
        assertEquals(200L, summary.spendQuota)
        assertEquals(5L, summary.requests)
        assertEquals(1500L, summary.tokens)
        assertEquals(30, summary.buckets.size)
        assertEquals(200L, summary.buckets.sumOf { it.quota })
        assertEquals(5L, summary.buckets.sumOf { it.requests })
        assertEquals(1500L, summary.buckets.sumOf { it.tokens })
        assertEquals(2, summary.modelShares.getValue(TrendMetric.Spend).size)
        assertEquals(200L, summary.modelShares.getValue(TrendMetric.Spend).sumOf { it.value })
    }

    @Test
    fun summaryReturnsZerosWhenDataExportIsEnabledAndNoTraffic() {
        val w = UsageWindowResolver.resolve(TimeRange.SevenDays, null, null, now, utc)
        val summary = UsageAggregator.summarize(
            window = w,
            rows = emptyList(),
            dataExportEnabled = true,
            nowSec = now,
            zone = utc,
        )
        assertEquals(Breakdown.Available, summary.breakdown)
        assertEquals(0L, summary.spendQuota)
        assertEquals(0L, summary.requests)
        assertEquals(0L, summary.tokens)
        assertEquals(7, summary.buckets.size)
        assertTrue(summary.modelShares.values.all { it.isEmpty() })
    }

    @Test
    fun summaryReportsDataExportOffInsteadOfZeros() {
        val w = UsageWindowResolver.resolve(TimeRange.SevenDays, null, null, now, utc)
        val summary = UsageAggregator.summarize(
            window = w,
            rows = emptyList(),
            dataExportEnabled = false,
            nowSec = now,
            zone = utc,
        )
        assertEquals(Breakdown.DataExportOff, summary.breakdown)
        assertNull(summary.spendQuota)
        assertNull(summary.requests)
        assertNull(summary.tokens)
        assertTrue(summary.buckets.isEmpty())
        assertTrue(summary.modelShares.isEmpty())
    }

    @Test
    fun windowTextUsesAbsoluteDatesAndDropsTheRepeatedDate() {
        fun text(range: TimeRange, from: Long? = null, to: Long? = null) =
            UsageWindowResolver.formatWindowText(UsageWindowResolver.resolve(range, from, to, now, utc), now, utc)

        assertEquals("4/9 11:00 – 4/10 10:24", text(TimeRange.OneDay))
        assertEquals("4/4 00:00 – 4/10 10:24", text(TimeRange.SevenDays))
        assertEquals("1/11 00:00 – 4/10 10:24", text(TimeRange.NinetyDays))
        assertEquals("4/1 00:00 – 4/3 23:59", text(TimeRange.Custom, sec(2026, 4, 1), sec(2026, 4, 3, 23, 59, 59)))
        assertEquals("4/1 00:00 – 23:59", text(TimeRange.Custom, sec(2026, 4, 1), sec(2026, 4, 1, 23, 59, 59)))
        assertEquals("4/1 10:00 – 15:59", text(TimeRange.Custom, sec(2026, 4, 1, 10, 30), sec(2026, 4, 1, 15, 10)))
        // 不在今年的日期带年份。
        assertEquals("2025/12/30 00:00 – 2025/12/31 23:59", text(TimeRange.Custom, sec(2025, 12, 30), sec(2025, 12, 31, 23, 59, 59)))
    }

    @Test
    fun sharedRangeLabelsMatchTheLogsPage() {
        assertEquals("近 1 天", TimeRange.OneDay.collapsedLabel(null, null))
        assertEquals("自定义", TimeRange.Custom.collapsedLabel(null, null))
        val from = sec(2026, 4, 1, zone = ZoneId.systemDefault())
        val to = sec(2026, 4, 3, 23, 59, zone = ZoneId.systemDefault())
        assertEquals("4/1 – 4/3", TimeRange.Custom.collapsedLabel(from, to))
    }
}
