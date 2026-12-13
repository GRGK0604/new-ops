package com.newapi.ops.ui.logs

import com.newapi.ops.data.model.LogEntry
import com.newapi.ops.data.model.LogOther
import com.newapi.ops.data.model.LogType
import com.newapi.ops.util.modelRatioToUsdPerMillion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogDetailFormatTest {

    @Test
    fun secondsUseTwoDecimalsBelowTenAndOneAtOrAbove() {
        assertEquals("0.09 s", LogDetailFormat.formatSeconds(0.09))
        assertEquals("1.20 s", LogDetailFormat.formatSeconds(1.2))
        assertEquals("9.99 s", LogDetailFormat.formatSeconds(9.994))
        // 9.996 两位小数会进到 10.00，按 ≥10 的规则显示一位小数。
        assertEquals("10.0 s", LogDetailFormat.formatSeconds(9.996))
        assertEquals("10.0 s", LogDetailFormat.formatSeconds(10.0))
        assertEquals("23.5 s", LogDetailFormat.formatSeconds(23.45))
        assertEquals("< 0.01 s", LogDetailFormat.formatSeconds(0.004))
    }

    @Test
    fun firstResponseConvertsMillisecondsToSeconds() {
        assertEquals("0.09 s", LogDetailFormat.formatFirstResponse(90.0))
        assertEquals("1.23 s", LogDetailFormat.formatFirstResponse(1234.0))
        assertEquals("12.3 s", LogDetailFormat.formatFirstResponse(12_345.0))
        assertNull(LogDetailFormat.formatFirstResponse(0.0))
        assertNull(LogDetailFormat.formatFirstResponse(-5.0))
        assertNull(LogDetailFormat.formatFirstResponse(null))
    }

    @Test
    fun useTimeStaysWholeSeconds() {
        assertEquals("1 s", LogDetailFormat.formatUseTime(1))
        assertEquals("23 s", LogDetailFormat.formatUseTime(23))
        assertEquals("< 1 s", LogDetailFormat.formatUseTime(0))
    }

    @Test
    fun usdPriceDropsTrailingZerosAndKeepsSignificantDigits() {
        assertEquals("$0", LogDetailFormat.formatUsdPrice(0.0))
        assertEquals("$15", LogDetailFormat.formatUsdPrice(15.0))
        assertEquals("$2.5", LogDetailFormat.formatUsdPrice(2.5))
        assertEquals("$0.15", LogDetailFormat.formatUsdPrice(0.15))
        assertEquals("$0.0375", LogDetailFormat.formatUsdPrice(0.0375))
        assertEquals("$0.6667", LogDetailFormat.formatUsdPrice(2.0 / 3.0))
        assertEquals("$1,250", LogDetailFormat.formatUsdPrice(1250.0))
        assertEquals("$1.2346", LogDetailFormat.formatUsdPrice(1.23456))
        // 浮点误差不应带出一长串尾数。
        assertEquals("$0.3", LogDetailFormat.formatUsdPrice(0.1 * 3))
    }

    @Test
    fun ratioOneIsTwoDollarsPerMillionTokens() {
        assertEquals(2.0, modelRatioToUsdPerMillion(1.0), 1e-12)
        assertEquals(0.15, modelRatioToUsdPerMillion(0.075), 1e-12)
    }

    @Test
    fun perTokenPricingDerivesInputOutputAndCachePrices() {
        // gpt-4o-mini：输入 $0.15、输出 $0.6、缓存读取 $0.075 / 1M tokens。
        val other = LogOther(
            modelRatio = 0.075,
            completionRatio = 4.0,
            cacheRatio = 0.5,
            createCacheRatio = 1.25,
            groupRatio = 1.0,
            userGroupRatio = -1.0,
            modelPrice = -1.0,
        )
        val rows = LogDetailFormat.pricingRows(other).toMap()
        assertEquals("$0.15 / 1M tokens", rows["输入价格"])
        assertEquals("$0.6 / 1M tokens", rows["输出价格"])
        assertEquals("$0.075 / 1M tokens", rows["缓存读取价格"])
        assertEquals("$0.1875 / 1M tokens", rows["缓存写入价格"])
        assertEquals("1x", rows["分组倍率"])
        assertNull(rows["用户分组倍率"])
        assertNull(rows["按次价格"])
        assertTrue(rows.keys.none { it.contains("模型倍率") || it.contains("补全倍率") })
    }

    @Test
    fun perCallPricingShowsPricePerCallOnly() {
        val other = LogOther(modelRatio = 37.5, completionRatio = 1.0, modelPrice = 0.04, groupRatio = 0.8, userGroupRatio = 0.5)
        val rows = LogDetailFormat.pricingRows(other).toMap()
        assertEquals("$0.04 / 次", rows["按次价格"])
        assertNull(rows["输入价格"])
        assertEquals("0.8x", rows["分组倍率"])
        assertEquals("0.5x", rows["用户分组倍率"])
    }

    @Test
    fun zeroModelPriceWithRatioStaysPerToken() {
        val perToken = LogDetailFormat.pricingRows(LogOther(modelRatio = 1.0, modelPrice = 0.0)).toMap()
        assertEquals("$2 / 1M tokens", perToken["输入价格"])
        assertNull(perToken["按次价格"])
        val freePerCall = LogDetailFormat.pricingRows(LogOther(modelRatio = 0.0, modelPrice = 0.0)).toMap()
        assertEquals("$0 / 次", freePerCall["按次价格"])
    }

    @Test
    fun parsesCacheCreationRatioFromLogAndPricingKeys() {
        assertEquals(1.25, LogOther.parse("""{"cache_creation_ratio":1.25}""").createCacheRatio)
        assertEquals(2.0, LogOther.parse("""{"create_cache_ratio":2}""").createCacheRatio)
        val tiered = LogOther.parse("""{"billing_mode":"tiered_expr","matched_tier":"<=200K","model_ratio":1}""")
        val rows = LogDetailFormat.pricingRows(tiered).toMap()
        assertEquals("分档计费", rows["计费方式"])
        assertEquals("<=200K", rows["命中档位"])
        assertNull(rows["输入价格"])
    }

    @Test
    fun channelLabelPrefersNameThenIdAndHidesForUsers() {
        val named = LogEntry(channel = 7L, channelName = "OpenAI 主线路")
        val deleted = LogEntry(channel = 7L, channelName = "")
        assertEquals("OpenAI 主线路", LogDetailFormat.channelLabel(named, isAdmin = true))
        assertEquals("#7", LogDetailFormat.channelLabel(deleted, isAdmin = true))
        assertEquals("", LogDetailFormat.channelLabel(named, isAdmin = false))
        assertEquals("", LogDetailFormat.channelLabel(LogEntry(channel = 0L), isAdmin = true))
        assertEquals("OpenAI 主线路", LogDetailFormat.channelSpoken(named, isAdmin = true))
        assertEquals("7", LogDetailFormat.channelSpoken(deleted, isAdmin = true))
    }

    @Test
    fun streamLabelFollowsOriginalVisibilityRule() {
        assertEquals("流式", LogDetailFormat.streamLabel(LogEntry(type = LogType.Consume.code, isStream = true)))
        assertEquals("非流", LogDetailFormat.streamLabel(LogEntry(type = LogType.Consume.code, isStream = false)))
        assertEquals("流式", LogDetailFormat.streamLabel(LogEntry(type = LogType.Error.code, isStream = true)))
        assertNull(LogDetailFormat.streamLabel(LogEntry(type = LogType.Error.code, isStream = false)))
    }

    @Test
    fun balancedChunksSplitEvenly() {
        val id = "20261212083015123456789abcdef01ABCDEFGH" // 39 字符
        val two = LogDetailFormat.balancedChunks(id, 2)
        assertEquals(listOf(20, 19), two.map { it.length })
        assertEquals(id, two.joinToString(""))
        assertEquals(listOf(id), LogDetailFormat.balancedChunks(id, 1))
        assertEquals(1, LogDetailFormat.linesNeeded(100f, 120f))
        assertEquals(2, LogDetailFormat.linesNeeded(130f, 120f))
    }

    @Test
    fun presenterUsesChannelNameAndSpeaksIt() {
        val entry = LogEntry(
            id = 1L,
            createdAt = 1_700_000_000L,
            type = LogType.Consume.code,
            modelName = "gpt-5",
            channel = 3L,
            channelName = "Azure 东亚",
        )
        val batch = LogSectionPresenter.indexBatch(listOf(entry, entry.copy(id = 2L, channelName = "")), startSeq = 0L)
        val snapshot = RawLogSnapshot(version = 1L, isAdmin = true, entries = batch.entries, entryByKey = batch.entryByKey)
        val items = LogSectionPresenter.presentAll(snapshot, siteStatus = null, zone = java.time.ZoneOffset.UTC)[0].items
        assertEquals("Azure 东亚", items[0].channelText)
        assertTrue(items[0].accessibilityText.contains("渠道 Azure 东亚"))
        assertEquals("#3", items[1].channelText)
        assertTrue(items[1].accessibilityText.contains("渠道 3"))
    }
}
