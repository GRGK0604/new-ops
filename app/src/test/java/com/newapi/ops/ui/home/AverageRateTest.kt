package com.newapi.ops.ui.home

import com.newapi.ops.data.model.QuotaData
import com.newapi.ops.ui.common.TimeRange
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class AverageRateTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun averagesDivideTotalsByElapsedMinutes() {
        // 1 天档：起点是 23 个整点小时之前，终点是现在；这里「现在」正好是某个整点后 30 分钟。
        val now = 1_765_000_000L - Math.floorMod(1_765_000_000L, 3600L) + 1800L
        val window = UsageWindowResolver.resolve(TimeRange.OneDay, null, null, now, zone)
        val rows = listOf(
            QuotaData(modelName = "a", createdAt = window.startSec, count = 600, quota = 1, tokenUsed = 60_000),
            QuotaData(modelName = "b", createdAt = UsageWindowResolver.floorHour(now), count = 810, quota = 1, tokenUsed = 21_000),
        )
        val summary = UsageAggregator.summarize(window, rows, dataExportEnabled = true, nowSec = now, zone = zone)
        val minutes = UsageAggregator.windowMinutes(window, now)
        assertEquals((now - window.startSec + 1) / 60.0, minutes, 1e-9)
        assertEquals(1410 / minutes, summary.avgRpm!!, 1e-9)
        assertEquals(81_000 / minutes, summary.avgTpm!!, 1e-9)
    }

    @Test
    fun pastWindowUsesItsOwnEndAndAtLeastOneMinute() {
        val now = 1_765_000_000L
        val past = UsageWindowResolver.resolve(TimeRange.Custom, now - 10 * 86_400L, now - 9 * 86_400L, now, zone)
        assertEquals((past.endSec - past.startSec + 1) / 60.0, UsageAggregator.windowMinutes(past, now), 1e-9)
        val justStarted = past.copy(startSec = now, endSec = now)
        assertEquals(1.0, UsageAggregator.windowMinutes(justStarted, now), 1e-9)
    }

    @Test
    fun formatsAverageRates() {
        assertEquals("0", formatAverageRate(0.0))
        assertEquals("2.3", formatAverageRate(2.34))
        assertEquals("10", formatAverageRate(9.97))
        assertEquals("1,235", formatAverageRate(1234.6))
    }
}
