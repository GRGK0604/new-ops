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
    fun modelShareKeepsTopFiveAndFoldsTheRestIntoOther() {
        val rows = (1..7).map { i ->
            QuotaData(createdAt = 3600L, modelName = "m$i", quota = i * 100L, tokenUsed = 10L, count = 1L)
        }
        val shares = UsageAggregator.aggregateModelShare(rows)
        assertEquals(6, shares.size)
        assertEquals("m7", shares.first().model)
        assertTrue(shares.last().isOther)
        assertEquals(300L, shares.last().quota)
    }
}
