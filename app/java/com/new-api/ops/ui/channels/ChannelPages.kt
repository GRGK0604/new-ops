package com.newapi.ops.ui.channels

import com.newapi.ops.AppContainer
import com.newapi.ops.ChannelGroupFilterRequest
import com.newapi.ops.SiteSession
import com.newapi.ops.data.ApiException
import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.ChannelPage
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.state.paging.ListSearch
import com.newapi.ops.ui.state.paging.PageBatch
import com.newapi.ops.ui.state.paging.PageSession
import com.newapi.ops.ui.state.reconcileSelection
import com.newapi.ops.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class ChannelPages(
    private val container: AppContainer,
    private val session: SiteSession,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<ChannelsState>,
) {
    private val siteId: String = session.siteId
    private val apis = session.apis
    private val pager = PageSession<ChannelQuery, Channel>(scope)
    val search = ListSearch(
        scope = scope,
        query = { state.value.query },
        update = { open, text -> state.update { it.copy(isSearching = open, query = text) } },
        reload = { reload(showSkeleton = false) },
    )
    private var countsJob: Job? = null
    private var lastObservedRevision = -1L
    private var initialized = false

    val shownQuery: ChannelQuery? get() = pager.shownQuery

    fun notifySelfChannelChange() {
        session.notifyChannelsChanged()
        lastObservedRevision = session.channelRevision.value
    }

    fun applyPendingGroupFilter(request: ChannelGroupFilterRequest) {
        session.consumeChannelGroupFilter(request.id)
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn || !site.isAdmin) return
        search.cancelPending()
        initialized = true
        lastObservedRevision = session.channelRevision.value
        state.update {
            it.copy(
                isSearching = false,
                query = "",
                statusFilter = ChannelStatusFilter.All,
                selectedGroup = request.group,
                selectedType = null,
                selectedIds = emptySet(),
            )
        }
        loadGroups()
        reload(showSkeleton = true)
    }

    /** 首次进入时加载；之后渠道版本变化（别处修改了渠道）时静默刷新。 */
    fun onRevision(revision: Long) {
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn || !site.isAdmin) return
        val revChanged = lastObservedRevision >= 0L && lastObservedRevision != revision
        lastObservedRevision = revision
        if (!initialized) {
            initialized = true
            loadGroups()
            reload(showSkeleton = true)
        } else if (revChanged) {
            reload(showSkeleton = false)
        }
    }

    fun refresh() {
        loadGroups()
        reload(showSkeleton = false, showRefreshIndicator = true)
    }

    fun resetFilters() {
        search.cancelPending()
        state.update {
            it.copy(
                isSearching = false,
                query = "",
                statusFilter = ChannelStatusFilter.All,
                selectedGroup = null,
                selectedType = null,
                selectedIds = emptySet(),
            )
        }
        reload(showSkeleton = false)
    }

    fun setStatusFilter(filter: ChannelStatusFilter) {
        if (state.value.statusFilter == filter) return
        state.update { it.copy(statusFilter = filter, selectedIds = emptySet()) }
        reload(showSkeleton = false)
    }

    fun setGroupFilter(group: String?) {
        if (state.value.selectedGroup == group) return
        state.update { it.copy(selectedGroup = group, selectedIds = emptySet()) }
        reload(showSkeleton = false)
    }

    fun setTypeFilter(type: Int?) {
        if (state.value.selectedType == type) return
        state.update { it.copy(selectedType = type, selectedIds = emptySet()) }
        reload(showSkeleton = false)
    }

    fun setSort(sort: ChannelSort) {
        if (state.value.sort == sort) return
        container.uiPreferences.setChannelSort(sort.name)
        state.update { it.copy(sort = sort) }
        reload(showSkeleton = false)
    }

    fun reload(showSkeleton: Boolean = false, showRefreshIndicator: Boolean = false) {
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn || !site.isAdmin) return
        val snapshot = state.value
        var counts: Map<Int, Int> = emptyMap()

        pager.reload(
            query = snapshot.toQuery(),
            showSkeleton = showSkeleton,
            showRefreshIndicator = showRefreshIndicator,
            hasExistingItems = snapshot.channels.isNotEmpty(),
            updatePaging = { transform -> state.update { it.copy(paging = transform(it.paging)) } },
            fetchPage = { query, page ->
                val data = fetchPage(page, query)
                if (data.typeCounts.isNotEmpty()) {
                    counts = parseTypeCounts(data.typeCounts)
                }
                PageBatch(
                    items = filterClientStatus(data.items, query.status),
                    total = data.total,
                    rawCount = data.items.size,
                )
            },
            onLoaded = { loaded ->
                val query = loaded.query
                val deduped = loaded.items.distinctBy { it.id }
                val exactCounts = if (query.status == ChannelStatusFilter.All && !loaded.paging.hasMore) {
                    val en = deduped.count { it.isEnabled }
                    listOf(deduped.size, en, deduped.size - en)
                } else {
                    null
                }
                // 首屏语义：整体替换原始列表；测速中集合和会话测速结果取提交时的最新值，后台结果过期就重算。
                val prepared = prepareProjection(deduped, state.value)
                state.commitProjection(
                    prepared = prepared,
                    next = { st -> ChannelProjectionInput(deduped, st.testingIds, st.testResults) },
                ) { st, projection ->
                    st.copy(
                        paging = loaded.paging,
                        selectedIds = reconcileSelection(
                            st.selectedIds,
                            projection.input.channels.mapTo(HashSet()) { it.id },
                            loaded.queryChanged,
                        ),
                        statusCounts = exactCounts ?: st.statusCounts,
                        typeCounts = if (counts.isNotEmpty() || st.selectedType == null) counts else st.typeCounts,
                    )
                }
                if (exactCounts == null) {
                    refreshStatusCounts(query)
                } else {
                    countsJob?.cancel()
                }
            },
            onError = { msg, sk ->
                state.update {
                    it.copy(
                        paging = it.paging.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = if (sk || it.channels.isEmpty()) msg else it.paging.error,
                        ),
                        message = if (!sk && it.channels.isNotEmpty()) UiMessage(msg) else null,
                    )
                }
            },
            fallbackError = "加载渠道列表失败",
        )
    }

    fun loadNextPage(retry: Boolean = false) {
        pager.loadMore(
            paging = state.value.paging,
            retry = retry,
            updatePaging = { transform -> state.update { it.copy(paging = transform(it.paging)) } },
            fetchPage = { query, page ->
                val data = fetchPage(page, query)
                PageBatch(
                    items = filterClientStatus(data.items, query.status),
                    total = data.total,
                    rawCount = data.items.size,
                )
            },
            onAppended = { loaded ->
                // 追加语义：以提交时的最新列表为前缀合并，期间已有渠道的修改不会被旧快照覆盖。
                val base = state.value
                val prepared = prepareProjection(mergeChannels(base.channels, loaded.items), base)
                state.commitProjection(
                    prepared = prepared,
                    next = { st ->
                        ChannelProjectionInput(mergeChannels(st.channels, loaded.items), st.testingIds, st.testResults)
                    },
                ) { st, _ ->
                    st.copy(paging = loaded.paging)
                }
            },
            fallbackError = "加载更多渠道失败",
        )
    }

    /** 后台 prepare：按 [channels] 与 [base] 的测速/错误快照先算一遍，提交时再与最新输入核对。 */
    private suspend fun prepareProjection(channels: List<Channel>, base: ChannelsState): ChannelProjection =
        withContext(Dispatchers.Default) {
            ChannelProjection.rebuild(
                previous = base.projection(),
                target = ChannelProjectionInput(channels, base.testingIds, base.testResults),
            )
        }

    /** 追加合并：与最新列表按 id 去重，保留期间已发生的渠道修改。 */
    private fun mergeChannels(existing: List<Channel>, added: List<Channel>): List<Channel> {
        if (added.isEmpty()) return existing
        val known = existing.mapTo(HashSet(existing.size * 2)) { it.id }
        val unique = added.filter { known.add(it.id) }
        return if (unique.isEmpty()) existing else existing + unique
    }

    /** 刷新未完成、刷新失败或搜索尚在防抖时，旧列表只能展示。撤销使用操作记录，不依赖列表。 */
    fun canUseCurrentPage(): Boolean {
        if (pager.hasCurrentPage && pager.shownQuery == state.value.toQuery()) return true
        state.update { it.copy(message = UiMessage("渠道列表尚未更新，请刷新成功后再操作")) }
        return false
    }

    private fun loadGroups() {
        val isRoot = container.siteStore.getSite(siteId)?.user?.isRoot == true
        scope.launch {
            val loaded = runSuspendCatching { apis.groupApi.getGroups(isRoot) }.getOrNull()
            if (loaded != null) {
                state.update { it.copy(groups = loaded) }
            }
        }
    }

    fun refreshStatusCounts(query: ChannelQuery) {
        countsJob?.cancel()
        countsJob = scope.launch {
            val counts = runSuspendCatching {
                coroutineScope {
                    val enDef = async {
                        fetchPage(1, query.copy(status = ChannelStatusFilter.Enabled), pageSize = 1).total.toInt()
                    }
                    val disDef = async {
                        fetchPage(1, query.copy(status = ChannelStatusFilter.Disabled), pageSize = 1).total.toInt()
                    }
                    val en = enDef.await().coerceAtLeast(0)
                    val dis = disDef.await().coerceAtLeast(0)
                    listOf(en + dis, en, dis)
                }
            }.getOrNull() ?: return@launch
            state.update { cur ->
                val now = cur.toQuery()
                if (now.keyword == query.keyword && now.group == query.group && now.type == query.type) {
                    cur.copy(statusCounts = counts)
                } else {
                    cur
                }
            }
        }
    }

    private suspend fun fetchPage(page: Int, q: ChannelQuery, pageSize: Int = PAGE_SIZE): ChannelPage {
        if (q.keyword.isNotEmpty()) {
            val idMatch = ID_QUERY_REGEX.matchEntire(q.keyword)
            if (idMatch != null) {
                if (page > 1) return ChannelPage()
                val targetId = idMatch.groupValues[1].toLongOrNull() ?: return ChannelPage()
                // 只有服务端明确的「不存在」才当作零结果；超时、鉴权、解析错误照常报错，保留重试入口。
                val ch = try {
                    apis.channelApi.getById(targetId)
                } catch (e: ApiException) {
                    if (ChannelsViewModel.isNotFoundError(e)) return ChannelPage() else throw e
                }
                val matchesType = q.type == null || ch.type == q.type
                val matchesGroup = q.group == null || q.group in ch.groupList
                val matchesStatus = filterClientStatus(listOf(ch), q.status).isNotEmpty()
                return if (matchesType && matchesGroup && matchesStatus) {
                    ChannelPage(items = listOf(ch), total = 1L)
                } else {
                    ChannelPage()
                }
            }
            return searchPage(page, q, pageSize)
        }
        return apis.channelApi.list(
            page = page,
            pageSize = pageSize,
            status = q.status.serverParam,
            type = q.type,
            group = q.group,
            sortBy = q.sort.sortBy,
            sortOrder = q.sort.sortOrder,
        )
    }

    /**
     * The API has separate keyword and model filters, while the app exposes one search field.
     * Keeping keyword first preserves existing name, URL and key searches; model is the fallback
     * for a query with no keyword match, so the two server filters are never combined as an AND.
     */
    private suspend fun searchPage(page: Int, q: ChannelQuery, pageSize: Int): ChannelPage {
        val keywordPage = apis.channelApi.search(
            keyword = q.keyword,
            page = page,
            pageSize = pageSize,
            status = q.status.serverParam,
            type = q.type,
            group = q.group,
            sortBy = q.sort.sortBy,
            sortOrder = q.sort.sortOrder,
        )
        if (keywordPage.total > 0L || keywordPage.items.isNotEmpty()) return keywordPage
        return apis.channelApi.search(
            model = q.keyword,
            page = page,
            pageSize = pageSize,
            status = q.status.serverParam,
            type = q.type,
            group = q.group,
            sortBy = q.sort.sortBy,
            sortOrder = q.sort.sortOrder,
        )
    }

    fun filterClientStatus(items: List<Channel>, filter: ChannelStatusFilter): List<Channel> =
        when (filter) {
            ChannelStatusFilter.All -> items
            ChannelStatusFilter.Enabled -> items.filter { it.isEnabled }
            ChannelStatusFilter.Disabled -> items.filter { !it.isEnabled }
        }

    private fun parseTypeCounts(raw: Map<String, Int>): Map<Int, Int> = buildMap {
        for ((k, v) in raw) {
            val id = k.toIntOrNull()
            if (id != null && v > 0) put(id, v)
        }
    }

    companion object {
        private const val PAGE_SIZE = 20
        private val ID_QUERY_REGEX = Regex("^[#＃](\\d+)$")

    }
}
