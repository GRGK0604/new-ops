package com.newapi.ops.ui.logs

import com.newapi.ops.data.model.LogEntry
import com.newapi.ops.data.model.LogType
import com.newapi.ops.data.model.SiteStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class LogResolverAndPresenterTest {

    @Test
    fun detectSearchFieldRecognizesChannelRequestIdTokenAndModel() {
        assertEquals(LogSearchField.Channel, LogQueryResolver.detectSearchField("#12", isAdmin = true))
        assertEquals(LogSearchField.Model, LogQueryResolver.detectSearchField("#12", isAdmin = false))
        assertEquals(
            LogSearchField.RequestId,
            LogQueryResolver.detectSearchField("20260401120000123456abcdef", isAdmin = false),
        )
        assertEquals(
            LogSearchField.Token,
            LogQueryResolver.detectSearchField("my-key", isAdmin = false, tokenNames = listOf("My-Key")),
        )
        assertEquals(
            LogSearchField.Model,
            LogQueryResolver.detectSearchField(
                "gpt-4",
                isAdmin = false,
                tokenNames = listOf("gpt-4"),
                modelNames = listOf("gpt-4"),
            ),
        )
    }

    @Test
    fun buildQueryFilterTrimsWildcardAndPreservesCanonicalTokenCase() {
        val filter = LogQueryResolver.buildQueryFilter(
            logType = LogType.All,
            modelNameFilter = "",
            tokenNameFilter = "",
            channelIdFilter = null,
            usernameFilter = "",
            searchQuery = "my-key",
            searchField = LogSearchField.Token,
            tokenOptions = listOf("My-Key"),
            startSec = 100L,
            endSec = 200L,
            isAdmin = false,
        )
        assertEquals("My-Key", filter.tokenName)
        assertNull(filter.modelName)
        assertTrue(LogQueryResolver.isEmptyWildcardModelSearch("%%%", LogSearchField.Model))
    }

    @Test
    fun presenterReformatsFromSingleRawSnapshotPreservingKeys() {
        val entry = LogEntry(
            id = 42L,
            createdAt = 1_700_000_000L,
            type = LogType.Consume.code,
            modelName = "gpt-5",
            quota = 500_000L,
            promptTokens = 1000L,
            completionTokens = 500L,
        )
        val batch = LogSectionPresenter.indexBatch(listOf(entry), startSeq = 10L)
        val snapshot = RawLogSnapshot(version = 1L, isAdmin = true, entries = batch.entries, entryByKey = batch.entryByKey)

        val usdSections = LogSectionPresenter.presentAll(
            snapshot = snapshot,
            siteStatus = SiteStatus(quotaDisplayType = "USD", quotaPerUnit = 500_000.0),
            zone = ZoneOffset.UTC,
        )
        val cnySections = LogSectionPresenter.presentAll(
            snapshot = snapshot,
            siteStatus = SiteStatus(quotaDisplayType = "CNY", quotaPerUnit = 500_000.0, usdExchangeRate = 7.0),
            zone = ZoneOffset.UTC,
        )

        assertEquals(1, usdSections.size)
        assertEquals(usdSections[0].items[0].uniqueKey, cnySections[0].items[0].uniqueKey)
        assertTrue(usdSections[0].items[0].primaryValueText.startsWith("$"))
        assertTrue(cnySections[0].items[0].primaryValueText.startsWith("¥"))
    }
}
