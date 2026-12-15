package com.newapi.ops.ui.home

import com.newapi.ops.data.model.QuotaData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeHelpersTest {

    @Test
    fun noticeParserParsesHeadingsBulletsCodeAndInline() {
        val blocks = NoticeParser.parse(
            """
            # 维护通知
            - 支持 **新模型** 和 `gpt-5`
            ```
            code line
            ```
            普通段落 [链接](https://example.com)
            """.trimIndent(),
        )
        assertEquals(4, blocks.size)
        assertEquals(NoticeBlock.Heading("维护通知", 1), blocks[0])
        assertTrue(blocks[1] is NoticeBlock.Bullet)
        assertEquals(NoticeBlock.Code("code line"), blocks[2])
        assertEquals(NoticeBlock.Paragraph(listOf(NoticeSegment("普通段落 链接"))), blocks[3])
    }

    @Test
    fun modelShareKeepsTopSixAndFoldsTheRestIntoOther() {
        val rows = (1..8).map { i ->
            QuotaData(createdAt = 3600L, modelName = "m$i", quota = i * 100L, tokenUsed = 10L, count = 1L)
        }
        val shares = UsageAggregator.aggregateModelShare(rows)
        assertEquals(7, shares.size)
        assertEquals(listOf("m8", "m7", "m6", "m5", "m4", "m3"), shares.take(6).map { it.model })
        assertTrue(shares.take(6).none { it.isOther })
        assertTrue(shares.last().isOther)
        assertEquals("其他", shares.last().model)
        assertEquals(300L, shares.last().value) // m1 + m2
        assertEquals(100f, shares.sumOf { it.percent.toDouble() }.toFloat(), 0.01f)
    }

    @Test
    fun modelShareWithSixOrFewerModelsHasNoOther() {
        val rows = (1..6).map { i ->
            QuotaData(createdAt = 3600L, modelName = "m$i", quota = i * 100L, tokenUsed = 10L, count = 1L)
        } + QuotaData(createdAt = 7200L, modelName = "m1", quota = 50L, tokenUsed = 10L, count = 1L)
        val shares = UsageAggregator.aggregateModelShare(rows)
        assertEquals(6, shares.size)
        assertTrue(shares.none { it.isOther })
        assertEquals(150L, shares.first { it.model == "m1" }.value)
    }

    @Test
    fun modelShareRanksByTheSelectedMetric() {
        val rows = listOf(
            QuotaData(createdAt = 3600L, modelName = "pricey", quota = 900L, tokenUsed = 100L, count = 1L),
            QuotaData(createdAt = 3600L, modelName = "chatty", quota = 100L, tokenUsed = 5_000L, count = 2L),
            QuotaData(createdAt = 3600L, modelName = "busy", quota = 0L, tokenUsed = 50L, count = 40L),
        )
        assertEquals(listOf("pricey", "chatty"), UsageAggregator.aggregateModelShare(rows, TrendMetric.Spend).map { it.model })
        assertEquals(listOf("chatty", "pricey", "busy"), UsageAggregator.aggregateModelShare(rows, TrendMetric.Tokens).map { it.model })
        val byRequests = UsageAggregator.aggregateModelShare(rows, TrendMetric.Requests)
        assertEquals(listOf("busy", "chatty", "pricey"), byRequests.map { it.model })
        assertEquals(40L, byRequests.first().value)
    }
}
