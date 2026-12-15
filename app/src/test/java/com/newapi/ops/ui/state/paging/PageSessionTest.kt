package com.newapi.ops.ui.state.paging

import com.newapi.ops.ui.common.PagingState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 用 Unconfined 调度器和手动完成的 Deferred 控制返回顺序：协程在 await 处挂起，
 * complete() 时在调用线程上原地继续，整个测试是确定性的。
 */
class PageSessionTest {

    private data class Item(val id: Int)

    private lateinit var scope: CoroutineScope
    private lateinit var session: PageSession<String, Item>
    private var paging = PagingState()

    /** 每个 (查询, 页码) 一个待完成的请求。 */
    private val pending = LinkedHashMap<Pair<String, Int>, CompletableDeferred<PageBatch<Item>>>()
    private val fetched = mutableListOf<Pair<String, Int>>()
    private val loaded = mutableListOf<PageLoaded<String, Item>>()
    private val appended = mutableListOf<PageLoaded<String, Item>>()
    private val errors = mutableListOf<String>()

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        session = PageSession(scope)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private suspend fun fetch(query: String, page: Int): PageBatch<Item> {
        fetched += query to page
        val d = CompletableDeferred<PageBatch<Item>>()
        pending[query to page] = d
        return d.await()
    }

    private fun reload(query: String) = session.reload(
        query = query,
        showSkeleton = false,
        showRefreshIndicator = false,
        hasExistingItems = loaded.isNotEmpty(),
        updatePaging = { paging = it(paging) },
        fetchPage = ::fetch,
        onLoaded = { loaded += it; paging = it.paging },
        onError = { msg, _ -> errors += msg; paging = paging.copy(isLoading = false, isRefreshing = false) },
    )

    private fun loadMore() = session.loadMore(
        paging = paging,
        updatePaging = { paging = it(paging) },
        fetchPage = ::fetch,
        onAppended = { appended += it; paging = it.paging },
    )

    private fun complete(query: String, page: Int, ids: List<Int>, total: Long) {
        pending.remove(query to page)!!.complete(PageBatch(ids.map(::Item), total))
    }

    private fun fail(query: String, page: Int, message: String) {
        pending.remove(query to page)!!.completeExceptionally(RuntimeException(message))
    }

    @Test
    fun laterQueryWinsWhenResponsesArriveOutOfOrder() {
        reload("A")
        reload("B")
        complete("B", 1, listOf(3, 4), total = 2)
        // A 的请求已随新的提交取消；它的结果到达也不会提交。
        pending["A" to 1]?.complete(PageBatch(listOf(Item(1)), 1))

        assertEquals(listOf("B"), loaded.map { it.query })
        assertEquals("B", session.shownQuery)
        assertTrue(loaded.single().queryChanged)
    }

    @Test
    fun firstPageFailureKeepsOldResultsButBlocksAppendingToThem() {
        reload("A")
        complete("A", 1, listOf(1, 2), total = 10)
        assertTrue(session.canAppend)

        reload("B")
        fail("B", 1, "超时")

        assertEquals(listOf("超时"), errors)
        assertEquals("A", session.shownQuery)
        assertEquals("B", session.requestedQuery)
        assertFalse(session.canAppend)

        fetched.clear()
        loadMore()
        // 不会把 B 的第 2 页追加到 A 的结果上，也不会继续给 A 追加。
        assertTrue(fetched.isEmpty())

        // 只重试新查询的首屏。
        reload("B")
        complete("B", 1, listOf(7), total = 1)
        assertEquals("B", session.shownQuery)
        assertTrue(loaded.last().queryChanged)
    }

    @Test
    fun appendUsesFirstPageQueryAndCursor() {
        reload("A")
        complete("A", 1, listOf(1, 2), total = 4)
        fetched.clear()

        loadMore()
        assertEquals(listOf("A" to 2), fetched)
        complete("A", 2, listOf(3, 4), total = 4)

        assertEquals("A", appended.single().query)
        assertFalse(appended.single().queryChanged)
        assertFalse(paging.hasMore)
        assertFalse(session.canAppend)
    }

    @Test
    fun appendInFlightIsDroppedWhenNewQueryIsSubmitted() {
        reload("A")
        complete("A", 1, listOf(1, 2), total = 4)
        loadMore()
        reload("B")
        pending["A" to 2]?.complete(PageBatch(listOf(Item(3)), 4))
        complete("B", 1, listOf(9), total = 1)

        assertTrue(appended.isEmpty())
        assertEquals("B", session.shownQuery)
    }

    @Test
    fun duplicateIdsDoNotChangeServerSideEnd() {
        reload("A")
        complete("A", 1, listOf(1, 2), total = 4)
        loadMore()
        // 第 2 页与第 1 页重复（服务端列表在翻页间变化）：原始条数已够，结束由原始条数决定。
        complete("A", 2, listOf(2, 2), total = 4)

        assertEquals(listOf(2, 2), appended.single().items.map { it.id })
        assertFalse(appended.single().paging.hasMore)
    }

    @Test
    fun emptyLastPageEndsPaging() {
        reload("A")
        complete("A", 1, listOf(1, 2), total = 5)
        assertTrue(paging.hasMore)
        loadMore()
        complete("A", 2, emptyList(), total = 5)

        assertFalse(paging.hasMore)
        assertFalse(session.canAppend)
    }

    @Test
    fun refreshingSameQueryIsNotAQueryChange() {
        reload("A")
        complete("A", 1, listOf(1), total = 1)
        reload("A")
        complete("A", 1, listOf(1), total = 1)

        assertEquals(listOf(true, false), loaded.map { it.queryChanged })
    }

    @Test
    fun appendRefusedBeforeFirstPage() {
        assertNull(session.shownQuery)
        loadMore()
        assertTrue(fetched.isEmpty())
    }

    @Test
    fun hasMorePagesUsesRawCounts() {
        assertTrue(hasMorePages(lastRawCount = 20, loadedRaw = 20, total = 21))
        assertFalse(hasMorePages(lastRawCount = 20, loadedRaw = 21, total = 21))
        assertFalse(hasMorePages(lastRawCount = 0, loadedRaw = 20, total = 100))
    }

    @Test
    fun cancelDropsInFlightFirstPageAndBlocksAppend() {
        reload("a")
        complete("a", 1, listOf(1, 2), total = 4)
        assertTrue(session.canAppend)

        // 另一个会话接管列表：在途首屏的结果不再提交，已展示的游标作废。
        reload("b")
        session.cancel()
        complete("b", 1, listOf(9), total = 1)
        assertEquals(1, loaded.size)
        assertFalse(session.canAppend)
        assertNull(session.shownQuery)

        loadMore()
        assertFalse(fetched.contains("a" to 2))

        // 之后重新提交查询照常工作。
        reload("a")
        complete("a", 1, listOf(1), total = 1)
        assertEquals(2, loaded.size)
        assertEquals("a", session.shownQuery)
    }
}
