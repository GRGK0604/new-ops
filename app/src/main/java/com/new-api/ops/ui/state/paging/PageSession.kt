package com.newapi.ops.ui.state.paging

import com.newapi.ops.ui.common.PagingState
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 一页的服务端结果。[rawCount] 是服务端这一页的原始条数，决定是否还有下一页；[items] 可以是本地筛过的。 */
data class PageBatch<T>(
    val items: List<T>,
    val total: Long,
    val rawCount: Int = items.size,
)

/**
 * 一次加载（首屏或追加）的结果。
 * [queryChanged] 为 true 表示这次首屏换了查询（结果整体替换），为 false 表示同一查询的刷新或追加。
 */
class PageLoaded<Q, T>(
    val paging: PagingState,
    val items: List<T>,
    val query: Q,
    val queryChanged: Boolean,
)

/** 还有没有下一页只看服务端的原始条数：空页即结束；去重只影响展示。 */
fun hasMorePages(lastRawCount: Int, loadedRaw: Long, total: Long): Boolean =
    lastRawCount > 0 && loadedRaw < total

/**
 * 分页会话：已提交的查询、游标（页码、原始条数）和当前展示的结果属于同一个快照。
 *
 * - [reload] 提交新查询。首屏成功之前旧结果保持不动，并且不再允许给旧结果追加；首屏成功后原子替换。
 *   首屏失败时旧结果（带着旧查询）留着展示，但同样不能追加，只能重试新查询的首屏。
 * - [loadMore] 只使用当前展示结果那次首屏的查询，不读界面上的最新条件。
 * - 回调 [PageLoaded] 可以挂起（比如切到后台线程做投影）；新的加载会取消旧的，旧回调不会提交。
 * - `onCommitted` 在游标提交之后调用，此时可以接着追加（比如本地筛选后不足一屏时补页）。
 *
 * 只在一个线程（主线程）上调用。
 */
class PageSession<Q : Any, T>(private val scope: CoroutineScope) {

    private class Cursor<Q>(
        val query: Q,
        val page: Int,
        val rawLoaded: Long,
        val hasMore: Boolean,
    )

    private var generation = 0L
    private var shown: Cursor<Q>? = null
    private var committedGeneration = 0L
    private var loadJob: Job? = null
    private var appendJob: Job? = null

    /** 当前展示结果对应的查询；首屏成功之前为 null。 */
    val shownQuery: Q? get() = shown?.query

    /** 刷新期间或失败后，即使查询相同也不能用旧结果追加或确认批量操作。 */
    val hasCurrentPage: Boolean get() = shown != null && committedGeneration == generation

    val canAppend: Boolean get() = hasCurrentPage && shown?.hasMore == true

    fun reload(
        query: Q,
        showSkeleton: Boolean,
        showRefreshIndicator: Boolean,
        hasExistingItems: Boolean,
        updatePaging: ((PagingState) -> PagingState) -> Unit,
        fetchPage: suspend (query: Q, page: Int) -> PageBatch<T>,
        needMore: (List<T>) -> Boolean = { false },
        onLoaded: suspend (PageLoaded<Q, T>) -> Unit,
        onError: (message: String, showSkeleton: Boolean) -> Unit,
        fallbackError: String = "加载失败",
        onCommitted: () -> Unit = {},
    ) {
        val gen = ++generation
        loadJob?.cancel()
        appendJob?.cancel()
        loadJob = scope.launch {
            updatePaging {
                it.copy(
                    isLoading = showSkeleton || (!hasExistingItems && it.error != null),
                    isRefreshing = showRefreshIndicator && !showSkeleton,
                    isLoadingMore = false,
                    loadMoreError = null,
                    error = if (showSkeleton) null else it.error,
                )
            }
            try {
                val collected = mutableListOf<T>()
                var pageNum = 0
                var loadedRaw = 0L
                var total: Long
                var hasMore: Boolean
                do {
                    pageNum++
                    val batch = fetchPage(query, pageNum)
                    total = batch.total
                    loadedRaw += batch.rawCount
                    collected.addAll(batch.items)
                    hasMore = hasMorePages(batch.rawCount, loadedRaw, total)
                } while (hasMore && needMore(collected))

                if (gen != generation) return@launch
                val queryChanged = shown?.query != query
                onLoaded(PageLoaded(donePaging(total, hasMore), collected, query, queryChanged))
                // onLoaded 提交状态之后没有挂起点，游标与展示的结果同步替换。
                if (gen != generation) return@launch
                shown = Cursor(query, pageNum, loadedRaw, hasMore)
                committedGeneration = gen
                onCommitted()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != generation) return@launch
                onError(shortenServerMessage(e.message ?: fallbackError), showSkeleton)
            }
        }
    }

    /**
     * 另一个分页会话接管同一个列表时调用：取消在途的首屏与追加，旧回调不再提交；
     * 已展示的游标一并作废（列表上的内容已不归这个会话管），之后不能再追加，只能重新 [reload]。
     */
    fun cancel() {
        generation++
        loadJob?.cancel()
        appendJob?.cancel()
        loadJob = null
        appendJob = null
        shown = null
    }

    fun loadMore(
        paging: PagingState,
        retry: Boolean = false,
        updatePaging: ((PagingState) -> PagingState) -> Unit,
        fetchPage: suspend (query: Q, page: Int) -> PageBatch<T>,
        needMore: (List<T>) -> Boolean = { false },
        onAppended: suspend (PageLoaded<Q, T>) -> Unit,
        fallbackError: String = "加载更多失败",
        onCommitted: () -> Unit = {},
    ) {
        if (paging.isLoading || paging.isRefreshing || paging.isLoadingMore) return
        if (!retry && paging.loadMoreError != null) return
        if (!canAppend) return
        val start = shown ?: return

        val gen = generation
        appendJob?.cancel()
        appendJob = scope.launch {
            updatePaging { it.copy(isLoadingMore = true, loadMoreError = null) }
            try {
                val added = mutableListOf<T>()
                var pageNum = start.page
                var loadedRaw = start.rawLoaded
                var total: Long
                var hasMore: Boolean
                do {
                    pageNum++
                    val batch = fetchPage(start.query, pageNum)
                    total = batch.total
                    loadedRaw += batch.rawCount
                    added.addAll(batch.items)
                    hasMore = hasMorePages(batch.rawCount, loadedRaw, total)
                } while (hasMore && needMore(added))

                if (gen != generation || shown !== start) return@launch
                onAppended(PageLoaded(donePaging(total, hasMore), added, start.query, queryChanged = false))
                if (gen != generation || shown !== start) return@launch
                shown = Cursor(start.query, pageNum, loadedRaw, hasMore)
                onCommitted()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != generation || shown !== start) return@launch
                val msg = shortenServerMessage(e.message ?: fallbackError)
                updatePaging { it.copy(isLoadingMore = false, loadMoreError = msg) }
            }
        }
    }

    private fun donePaging(total: Long, hasMore: Boolean) = PagingState(
        isLoading = false,
        isRefreshing = false,
        isLoadingMore = false,
        error = null,
        loadMoreError = null,
        totalCount = total,
        hasMore = hasMore,
    )
}

/**
 * 搜索框的防抖与立即提交：输入时草稿立即变化，停顿 [delayMs] 后提交；回车或关闭搜索立即提交并取消待提交。
 */
class QueryDebouncer(
    private val scope: CoroutineScope,
    private val delayMs: Long = SEARCH_DEBOUNCE_MS,
) {
    private var job: Job? = null

    val isPending: Boolean get() = job?.isActive == true

    fun schedule(commit: () -> Unit) {
        job?.cancel()
        job = scope.launch {
            kotlinx.coroutines.delay(delayMs)
            commit()
        }
    }

    fun commitNow(commit: () -> Unit) {
        job?.cancel()
        commit()
    }

    fun cancel() {
        job?.cancel()
    }

    companion object {
        const val SEARCH_DEBOUNCE_MS = 280L
    }
}

/** 只管理搜索交互，草稿和已提交的分页查询仍分别由页面状态、PageSession 持有。 */
class ListSearch(
    scope: CoroutineScope,
    private val query: () -> String,
    private val update: (open: Boolean, query: String) -> Unit,
    private val reload: () -> Unit,
) {
    private val debouncer = QueryDebouncer(scope)

    fun open() = update(true, query())

    fun close() {
        val shouldReload = query().isNotEmpty() || debouncer.isPending
        update(false, "")
        if (shouldReload) submit()
    }

    fun change(text: String) {
        update(true, text)
        debouncer.schedule(reload)
    }

    fun submit() = debouncer.commitNow(reload)

    fun cancelPending() = debouncer.cancel()
}
