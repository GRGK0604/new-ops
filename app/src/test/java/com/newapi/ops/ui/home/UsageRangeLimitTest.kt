package com.newapi.ops.ui.home

import com.newapi.ops.ui.common.TimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class UsageRangeLimitTest {

    private val utc = ZoneOffset.UTC

    private fun sec(y: Int, mo: Int, d: Int, h: Int = 0, mi: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, mi).atZone(utc).toEpochSecond()

    private val now = sec(2026, 4, 10, 10, 24)

    private fun window(range: TimeRange, from: Long? = null, to: Long? = null) =
        UsageWindowResolver.resolve(range, from, to, now, utc)

    @Test
    fun ninetyDaysFitsTheDefaultLimitButNotAThirtyDayOne() {
        val ninety = window(TimeRange.NinetyDays)
        assertFalse(UsageRangeLimit.exceeds(ninety, 365, now))
        assertFalse(UsageRangeLimit.exceeds(ninety, 90, now))
        assertTrue(UsageRangeLimit.exceeds(ninety, 30, now))
        assertFalse(UsageRangeLimit.exceeds(window(TimeRange.ThirtyDays), 30, now))
    }

    @Test
    fun unknownOrZeroLimitNeverBlocks() {
        val long = window(TimeRange.Custom, sec(2024, 1, 1), sec(2026, 4, 1))
        assertFalse(UsageRangeLimit.exceeds(long, null, now))
        assertFalse(UsageRangeLimit.exceeds(long, 0, now))
        assertTrue(UsageRangeLimit.exceeds(long, 365, now))
    }

    @Test
    fun spanIsMeasuredUpToNowLikeTheServer() {
        // 自定义终点在未来：服务端按 min(现在, 终点) 计算跨度。
        val w = window(TimeRange.Custom, sec(2026, 3, 12), sec(2026, 6, 30))
        assertFalse(UsageRangeLimit.exceeds(w, 30, now))
        assertTrue(UsageRangeLimit.exceeds(w, 28, now))
    }

    @Test
    fun serverLimitErrorBecomesReadable() {
        assertEquals(
            "站点限制普通用户最多查看 30 天内的用量，请选择更短的时间范围",
            UsageRangeLimit.friendlyServerError("The time range cannot exceed 30 days"),
        )
        assertEquals(
            "站点限制普通用户最多查看 7 天内的用量，请选择更短的时间范围",
            UsageRangeLimit.friendlyServerError("时间范围不能超过 7 天"),
        )
        assertNull(UsageRangeLimit.friendlyServerError("网络请求失败：timeout"))
        assertNull(UsageRangeLimit.friendlyServerError(null))
        assertEquals(UsageRangeLimit.message(null), RangeLimitException(null).message)
    }
}
