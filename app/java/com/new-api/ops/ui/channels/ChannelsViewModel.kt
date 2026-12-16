package com.newapi.ops.ui.channels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.ChannelGroupFilterRequest
import com.newapi.ops.SiteSession
import com.newapi.ops.data.ApiException
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.ChannelPage
import com.newapi.ops.ui.common.PagingState
import com.newapi.ops.ui.common.UiAction
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.state.batchDeleteMessage
import com.newapi.ops.ui.state.paging.PageBatch
import com.newapi.ops.ui.state.paging.PageSession
import com.newapi.ops.ui.state.paging.ListSearch
import com.newapi.ops.ui.state.reconcileSelection
import com.newapi.ops.ui.state.resolveFrozenTargets
import com.newapi.ops.ui.state.toggleSelectAll
import com.newapi.ops.util.runSuspendCatching
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ChannelStatusFilter(val label: String, val serverParam: String?) {
    All("全部", null),
    Enabled("启用", "enabled"),
    Disabled("已禁用", "disabled"),
}

enum class ChannelSort(
    val label: String,
    val sortBy: String?,
    val sortOrder: String?,
) {
    Priority("默认（优先级）", null, null),
    Id("ID", "id", "desc"),
    Name("名称", "name", "asc"),
    Balance("余额", "balance", "desc"),
    ResponseTime("响应时间", "response_time", "desc"),
    TestTime("测试时间", "test_time", "desc"),
}

enum class TriGroupState {
    All,
    Some,
    None,
}

/** 已提交给服务端的查询条件。分页会话按它比对首屏与追加。 */
private data class ChannelQuery(
    val keyword: String,
    val status: ChannelStatusFilter,
    val type: Int?,
    val group: String?,
    val sort: ChannelSort,
)

private fun ChannelsState.toQuery() = ChannelQuery(
    keyword = query.trim(),
    status = statusFilter,
    type = selectedType,
    group = selectedGroup,
    sort = sort,
)

/** 当前状态对应的投影：channels / testingIds / inlineTestErrors 与 items 由同一个提交入口写入，总是自洽。 */
private fun ChannelsState.projection() = ChannelProjection(
    input = ChannelProjectionInput(channels, testingIds, inlineTestErrors),
    items = items,
)

/** 本地移除行时同步搜索结果总数，服务端分页游标在随后重载时重建。 */
private fun ChannelsState.pagingAfterRemoval(projection: ChannelProjection): PagingState {
    val remaining = projection.input.channels.size
    val removed = channels.size - remaining
    return paging.copy(totalCount = (paging.totalCount - removed).coerceAtLeast(remaining.toLong()))
}

data class ChannelsState(
    val paging: PagingState = PagingState(),
    val isBatchBusy: Boolean = false,
    val loadedSiteId: String? = null,
    val channels: List<Channel> = emptyList(),
    val items: List<ChannelListItem> = emptyList(),
    val statusCounts: List<Int>? = null,
    val typeCounts: Map<Int, Int> = emptyMap(),
    val groups: List<GroupInfo> = emptyList(),
    val query: String = "",
    val isSearching: Boolean = false,
    val statusFilter: ChannelStatusFilter = ChannelStatusFilter.All,
    val selectedType: Int? = null,
    val selectedGroup: String? = null,
    val sort: ChannelSort = ChannelSort.Priority,
    val testingIds: Set<Long> = emptySet(),
    val inlineTestErrors: Map<Long, String> = emptyMap(),
    val selectedIds: Set<Long> = emptySet(),
    val message: UiMessage? = null,
) {
    val isSelecting: Boolean
        get() = selectedIds.isNotEmpty()

    val hasNonDefaultSortOrType: Boolean
        get() = sort != ChannelSort.Priority || selectedType != null

    val enabledCount: Int
        get() = channels.count { it.isEnabled }
}

/** 提示按钮对应的动作（纯数据）。 */
private sealed interface ChannelsAction : UiAction {
    data class UndoBatchStatus(val ids: List<Long>, val previousStatus: Int) : ChannelsAction
    data class UndoBulkGroups(val records: List<GroupChangeRecord>) : ChannelsAction
}

class ChannelsViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis
    private val testRunner = ChannelTestRunner(apis.channelApi)
    private val batchEditor = ChannelBatchEditor(apis.channelApi)

    private val _state = MutableStateFlow(ChannelsState())
    val state: StateFlow<ChannelsState> = _state.asStateFlow()

    val currentSite = container.siteStore.siteFlow(siteId, viewModelScope)
    val channelRevision = session.channelRevision
    val pendingChannelGroup = session.pendingChannelGroup

    private val pager = PageSession<ChannelQuery, Channel>(viewModelScope)
    val search = ListSearch(
        scope = viewModelScope,
        query = { _state.value.query },
        update = { open, text -> _state.update { it.copy(isSearching = open, query = text) } },
        reload = { reload(showSkeleton = false) },
    )
    private var countsJob: Job? = null
    private var lastObservedRevision = -1L

    private fun notifySelfChannelChange() {
        session.notifyChannelsChanged()
        lastObservedRevision = session.channelRevision.value
    }

    fun applyPendingGroupFilter(request: ChannelGroupFilterRequest) {
        session.consumeChannelGroupFilter(request.id)
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn || !site.isAdmin) return
        search.cancelPending()
        lastObservedRevision = session.channelRevision.value
        _state.update {
            it.copy(
                loadedSiteId = site.id,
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
        val siteChanged = _state.value.loadedSiteId != site.id
        val revChanged = lastObservedRevision >= 0L && lastObservedRevision != revision
        lastObservedRevision = revision
        if (siteChanged) {
            _state.update { ChannelsState(loadedSiteId = site.id) }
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
        _state.update {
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
        if (_state.value.statusFilter == filter) return
        _state.update { it.copy(statusFilter = filter, selectedIds = emptySet()) }
        reload(showSkeleton = false)
    }

    fun setGroupFilter(group: String?) {
        if (_state.value.selectedGroup == group) return
        _state.update { it.copy(selectedGroup = group, selectedIds = emptySet()) }
        reload(showSkeleton = false)
    }

    fun setTypeFilter(type: Int?) {
        if (_state.value.selectedType == type) return
        _state.update { it.copy(selectedType = type, selectedIds = emptySet()) }
        reload(showSkeleton = false)
    }

    fun setSort(sort: ChannelSort) {
        if (_state.value.sort == sort) return
        _state.update { it.copy(sort = sort) }
        reload(showSkeleton = false)
    }

    fun reload(showSkeleton: Boolean = false, showRefreshIndicator: Boolean = false) {
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn || !site.isAdmin) return
        val snapshot = _state.value
        var counts: Map<Int, Int> = emptyMap()

        pager.reload(
            query = snapshot.toQuery(),
            showSkeleton = showSkeleton,
            showRefreshIndicator = showRefreshIndicator,
            hasExistingItems = snapshot.channels.isNotEmpty(),
            updatePaging = { transform -> _state.update { it.copy(paging = transform(it.paging)) } },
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
                // 首屏语义：整体替换原始列表；测速中集合和行内错误取提交时的最新值，后台结果过期就重算。
                val prepared = prepareProjection(deduped, _state.value)
                commitProjection(
                    prepared = prepared,
                    next = { st -> ChannelProjectionInput(deduped, st.testingIds, st.inlineTestErrors) },
                ) { st, projection ->
                    st.copy(
                        paging = loaded.paging,
                        loadedSiteId = site.id,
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
                _state.update {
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
            paging = _state.value.paging,
            retry = retry,
            updatePaging = { transform -> _state.update { it.copy(paging = transform(it.paging)) } },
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
                val base = _state.value
                val prepared = prepareProjection(mergeChannels(base.channels, loaded.items), base)
                commitProjection(
                    prepared = prepared,
                    next = { st ->
                        ChannelProjectionInput(mergeChannels(st.channels, loaded.items), st.testingIds, st.inlineTestErrors)
                    },
                ) { st, _ ->
                    st.copy(paging = loaded.paging)
                }
            },
            fallbackError = "加载更多渠道失败",
        )
    }

    // ---- 投影提交 ----

    /**
     * 渠道列表投影的唯一提交入口。所有会改动原始列表、测速中集合或行内错误的路径都必须经过这里：
     *
     * - [next] 在最新状态上求值，给出本次操作想要的完整投影输入：首屏是整体替换，追加是与最新列表合并，
     *   局部操作是在最新列表上改写；测速中集合与行内错误一律取最新值。
     * - [prepared] 是提前在后台按某个快照算好的结果，只在输入与 [next] 完全一致时才采用；
     *   期间有新的测速结果、错误或渠道修改，就按最新输入在现有行上增量重算。
     * - [apply] 只负责其他字段（分页、选择、提示），三个投影字段统一由这里写回。
     */
    private fun commitProjection(
        prepared: ChannelProjection? = null,
        next: (ChannelsState) -> ChannelProjectionInput,
        apply: (ChannelsState, ChannelProjection) -> ChannelsState = { st, _ -> st },
    ) {
        _state.update { st ->
            val target = next(st)
            val projection = ChannelProjection.resolve(prepared, st.projection(), target)
            apply(st, projection).copy(
                channels = projection.input.channels,
                items = projection.items,
                testingIds = projection.input.testingIds,
                inlineTestErrors = projection.input.inlineTestErrors,
            )
        }
    }

    /** 后台 prepare：按 [channels] 与 [base] 的测速/错误快照先算一遍，提交时再与最新输入核对。 */
    private suspend fun prepareProjection(channels: List<Channel>, base: ChannelsState): ChannelProjection =
        withContext(Dispatchers.Default) {
            ChannelProjection.rebuild(
                previous = base.projection(),
                target = ChannelProjectionInput(channels, base.testingIds, base.inlineTestErrors),
            )
        }

    /** 追加合并：与最新列表按 id 去重，保留期间已发生的渠道修改。 */
    private fun mergeChannels(existing: List<Channel>, added: List<Channel>): List<Channel> {
        if (added.isEmpty()) return existing
        val known = existing.mapTo(HashSet(existing.size * 2)) { it.id }
        val unique = added.filter { known.add(it.id) }
        return if (unique.isEmpty()) existing else existing + unique
    }

    // ---- Test runner ----

    fun testAllEnabled() {
        if (!canUseCurrentPage()) return
        val targets = _state.value.channels.filter { it.isEnabled && it.id !in _state.value.testingIds }
        if (targets.isEmpty()) {
            _state.update { it.copy(message = UiMessage("当前列表没有可测速的启用渠道")) }
            return
        }
        runChannelTests(
            targetIds = targets.map { it.id },
            clearSelection = false,
            formatSummary = { summary ->
                if (summary.failed == 0) {
                    "全部 ${summary.passed} 个渠道测速通过"
                } else {
                    "测速完成：通过 ${summary.passed} 个，失败 ${summary.failed} 个"
                }
            },
        )
    }

    fun batchTestSelected() {
        val selected = selectedChannels()
        if (selected.isEmpty() || _state.value.isBatchBusy) return
        val targets = selected.filter { it.id !in _state.value.testingIds }
        if (targets.isEmpty()) {
            _state.update { it.copy(selectedIds = emptySet()) }
            return
        }
        runChannelTests(
            targetIds = targets.map { it.id },
            clearSelection = true,
            formatSummary = { summary ->
                when {
                    summary.failed == 0 -> "测速完成：${summary.passed} 个渠道全部通过"
                    summary.passed == 0 -> "测速完成：${summary.failed} 个渠道全部失败"
                    else -> "测速完成：通过 ${summary.passed} 个，失败 ${summary.failed} 个"
                }
            },
        )
    }

    private fun runChannelTests(
        targetIds: List<Long>,
        clearSelection: Boolean,
        formatSummary: (ChannelTestSummary) -> String,
    ) {
        val targetIdSet = targetIds.toSet()
        viewModelScope.launch {
            // 局部语义：原始列表不动，只把目标渠道标成测速中并清掉上一次的行内错误。
            commitProjection(
                next = { st ->
                    ChannelProjectionInput(
                        channels = st.channels,
                        testingIds = st.testingIds + targetIdSet,
                        inlineTestErrors = st.inlineTestErrors - targetIdSet,
                    )
                },
            ) { st, _ ->
                st.copy(selectedIds = if (clearSelection) emptySet() else st.selectedIds)
            }
            try {
                val summary = testRunner.run(targetIds) { outcome ->
                    applyTestOutcome(outcome)
                }
                notifySelfChannelChange()
                _state.update { it.copy(message = UiMessage(formatSummary(summary))) }
            } catch (e: CancellationException) {
                // 取消（切站/离开页面）：只撤掉本批的测速中标记，期间收到的测速结果保留。
                commitProjection(
                    next = { st ->
                        ChannelProjectionInput(st.channels, st.testingIds - targetIdSet, st.inlineTestErrors)
                    },
                )
                throw e
            }
        }
    }

    private fun applyTestOutcome(outcome: ChannelTestOutcome) {
        commitProjection(
            next = { st ->
                when (outcome) {
                    is ChannelTestOutcome.Passed -> ChannelProjectionInput(
                        channels = st.channels.map { c ->
                            if (c.id == outcome.channelId) {
                                c.copy(responseTime = outcome.latencyMs, testTime = outcome.testedAtSec)
                            } else {
                                c
                            }
                        },
                        testingIds = st.testingIds - outcome.channelId,
                        inlineTestErrors = st.inlineTestErrors,
                    )
                    is ChannelTestOutcome.Failed -> ChannelProjectionInput(
                        channels = st.channels,
                        testingIds = st.testingIds - outcome.channelId,
                        inlineTestErrors = st.inlineTestErrors + (outcome.channelId to outcome.error),
                    )
                }
            },
        )
    }

    // ---- Multi-select & batch editing ----

    /** 刷新未完成、刷新失败或搜索尚在防抖时，旧列表只能展示。撤销使用操作记录，不依赖列表。 */
    private fun canUseCurrentPage(): Boolean {
        if (pager.hasCurrentPage && pager.shownQuery == _state.value.toQuery()) return true
        _state.update { it.copy(message = UiMessage("渠道列表尚未更新，请刷新成功后再操作")) }
        return false
    }

    fun startSelection(channelId: Long) {
        if (!canUseCurrentPage()) return
        _state.update {
            it.copy(
                selectedIds = setOf(channelId),
                isSearching = false,
            )
        }
    }

    fun toggleSelection(channelId: Long) {
        if (!canUseCurrentPage()) return
        _state.update { st ->
            val next = if (channelId in st.selectedIds) st.selectedIds - channelId else st.selectedIds + channelId
            st.copy(selectedIds = next)
        }
    }

    fun selectAllVisible() {
        if (!canUseCurrentPage()) return
        _state.update { st ->
            st.copy(selectedIds = toggleSelectAll(st.selectedIds, st.channels.mapTo(HashSet()) { it.id }))
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selectedIds = emptySet()) }
    }

    fun batchSetStatus(targetStatus: Int) {
        val selected = selectedChannels()
        if (selected.isEmpty() || _state.value.isBatchBusy) return
        val verb = if (targetStatus == Channel.STATUS_ENABLED) "启用" else "禁用"
        val targets = selected.filter { it.status != targetStatus }
        if (targets.isEmpty()) {
            _state.update { it.copy(selectedIds = emptySet(), message = UiMessage("所选渠道均已$verb")) }
            return
        }
        val ids = targets.map { it.id }
        val previousStatus = if (targetStatus == Channel.STATUS_ENABLED) Channel.STATUS_MANUAL_DISABLED else Channel.STATUS_ENABLED

        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            try {
                val changed = batchEditor.setStatus(ids, targetStatus)
                if (changed > 0) notifySelfChannelChange()
                val complete = changed == ids.size
                // 接口只能恢复启用或手动禁用，且部分成功时无法确定具体改了哪些渠道。
                val canUndo = complete && targets.all { it.status == previousStatus }
                val query = pager.shownQuery ?: _state.value.toQuery()
                val changedIds = if (complete) ids.toSet() else emptySet()
                commitProjection(
                    next = { st ->
                        val channels = if (complete) {
                            val updated = st.channels.map { c ->
                                if (c.id in changedIds) c.copy(status = targetStatus) else c
                            }
                            filterClientStatus(updated, query.status)
                        } else {
                            st.channels
                        }
                        ChannelProjectionInput(channels, st.testingIds, st.inlineTestErrors)
                    },
                ) { st, projection ->
                    st.copy(
                        isBatchBusy = false,
                        selectedIds = emptySet(),
                        paging = st.pagingAfterRemoval(projection),
                        message = UiMessage(
                            text = if (complete) "已$verb $changed 个渠道" else "批量${verb}：${ids.size} 个渠道中有 $changed 个状态变化",
                            actionLabel = if (canUndo) "撤销" else null,
                            action = if (canUndo) ChannelsAction.UndoBatchStatus(ids, previousStatus) else null,
                        ),
                    )
                }
                val current = _state.value
                if (!complete || query.status != ChannelStatusFilter.All || query != current.toQuery() || current.paging.isRefreshing) {
                    reload(showSkeleton = false)
                } else {
                    refreshStatusCounts(query)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isBatchBusy = false,
                        message = UiMessage(text = shortenServerMessage(e.message ?: "批量更新状态失败")),
                    )
                }
            }
        }
    }

    fun onMessageAction(action: UiAction) {
        when (action) {
            is ChannelsAction.UndoBatchStatus -> restoreBatchStatus(action.ids, action.previousStatus)
            is ChannelsAction.UndoBulkGroups -> restoreBulkGroups(action.records)
        }
    }

    private fun restoreBatchStatus(ids: List<Long>, previousStatus: Int) {
        if (_state.value.isBatchBusy) return
        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            try {
                val restored = batchEditor.setStatus(ids, previousStatus)
                if (restored > 0) notifySelfChannelChange()
                val text = if (restored == ids.size) {
                    "已撤销 $restored 个渠道的状态修改"
                } else {
                    "撤销状态修改：${ids.size} 个渠道中有 $restored 个状态变化"
                }
                _state.update { it.copy(isBatchBusy = false, message = UiMessage(text)) }
                reload(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(isBatchBusy = false, message = UiMessage(text = shortenServerMessage(e.message ?: "撤销失败")))
                }
            }
        }
    }

    /** [targets] 是确认弹窗打开时冻结的选择；执行前与当前列表比对，已不在列表里的跳过并提示。 */
    fun batchDelete(targets: Set<Long>) {
        if (targets.isEmpty() || _state.value.isBatchBusy || !canUseCurrentPage()) return
        val resolved = resolveFrozenTargets(targets, _state.value.channels.mapTo(HashSet()) { it.id })
        val ids = resolved.valid
        if (ids.isEmpty()) {
            _state.update { it.copy(selectedIds = emptySet(), message = UiMessage("所选渠道已不在当前列表，未删除")) }
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            try {
                val deleted = batchEditor.deleteBatch(ids)
                if (deleted > 0) notifySelfChannelChange()
                // 只有全量删除才知道哪些行可以立即移除，其他情况等重载确认。
                val removed = if (deleted == ids.size) ids.toSet() else emptySet()
                commitProjection(
                    next = { st ->
                        val remaining = if (removed.isEmpty()) st.channels else st.channels.filterNot { it.id in removed }
                        ChannelProjectionInput(remaining, st.testingIds, st.inlineTestErrors)
                    },
                ) { st, projection ->
                    st.copy(
                        isBatchBusy = false,
                        selectedIds = emptySet(),
                        paging = st.pagingAfterRemoval(projection),
                        message = UiMessage(batchDeleteMessage("渠道", ids.size, deleted, resolved.stale)),
                    )
                }
                reload(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isBatchBusy = false,
                        message = UiMessage(text = shortenServerMessage(e.message ?: "批量删除失败")),
                    )
                }
            }
        }
    }

    fun deleteAllDisabled() {
        if (_state.value.isBatchBusy) return
        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            try {
                val count = batchEditor.deleteDisabled()
                notifySelfChannelChange()
                _state.update {
                    it.copy(
                        isBatchBusy = false,
                        message = UiMessage(
                            text = if (count > 0) "已清理 $count 个已禁用渠道" else "没有已禁用的渠道",
                        ),
                    )
                }
                if (count > 0) reload(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isBatchBusy = false,
                        message = UiMessage(text = shortenServerMessage(e.message ?: "清理失败")),
                    )
                }
            }
        }
    }

    /** [targets] 是弹层打开时冻结的渠道。 */
    fun applyBulkGroups(targets: List<Channel>, triStates: Map<String, TriGroupState>) {
        if (targets.isEmpty() || _state.value.isBatchBusy || !canUseCurrentPage()) return
        val plan = ChannelBatchEditor.planBulkGroups(targets, triStates)
        val changed = when (plan) {
            BulkGroupPlan.EmptyGroupNotAllowed -> {
                _state.update { it.copy(message = UiMessage(text = "每个渠道至少要留一个分组")) }
                return
            }
            BulkGroupPlan.NoChanges -> {
                _state.update { it.copy(selectedIds = emptySet()) }
                return
            }
            is BulkGroupPlan.Ready -> plan.changedChannels
        }

        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            val result = batchEditor.applyBulkGroups(changed, triStates)
            if (result.succeeded.isNotEmpty()) {
                notifySelfChannelChange()
            }
            val updatedMap = result.succeeded.associate { it.channelId to it.appliedGroup }
            val shownGroup = pager.shownQuery?.group
            commitProjection(
                next = { st ->
                    val updatedList = st.channels.map { c ->
                        val nextG = updatedMap[c.id]
                        if (nextG != null) c.copy(group = nextG) else c
                    }.let { list ->
                        if (shownGroup != null) list.filter { shownGroup in it.groupList } else list
                    }
                    ChannelProjectionInput(updatedList, st.testingIds, st.inlineTestErrors)
                },
            ) { st, projection ->
                st.copy(
                    isBatchBusy = false,
                    selectedIds = emptySet(),
                    paging = st.pagingAfterRemoval(projection),
                    message = UiMessage(
                        text = result.formatSummary(),
                        actionLabel = if (result.succeeded.isNotEmpty()) "撤销" else null,
                        action = if (result.succeeded.isNotEmpty()) ChannelsAction.UndoBulkGroups(result.succeeded) else null,
                    ),
                )
            }
            if (updatedMap.isNotEmpty() && (shownGroup != null || _state.value.selectedGroup != null)) {
                reload(showSkeleton = false)
            }
        }
    }

    private fun restoreBulkGroups(records: List<GroupChangeRecord>) {
        if (records.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            val result = batchEditor.undoBulkGroups(records)
            if (result.restored > 0) {
                notifySelfChannelChange()
                reload(showSkeleton = false)
            }
            _state.update {
                it.copy(
                    isBatchBusy = false,
                    message = UiMessage(text = result.formatSummary()),
                )
            }
        }
    }

    fun selectedChannels(): List<Channel> {
        if (!canUseCurrentPage()) return emptyList()
        val current = _state.value
        return current.channels.filter { it.id in current.selectedIds }
    }

    fun allKnownGroups(): List<GroupInfo> {
        val fromApi = _state.value.groups
        val knownNames = fromApi.map { it.name }.toSet()
        val extraFromChannels = _state.value.channels
            .flatMap { it.groupList }
            .filter { it !in knownNames }
            .distinct()
            .sorted()
            .map { GroupInfo(name = it) }
        return fromApi + extraFromChannels
    }

    fun clearMessage(id: Long) {
        _state.update { if (it.message?.id == id) it.copy(message = null) else it }
    }

    private fun loadGroups() {
        val isRoot = container.siteStore.getSite(siteId)?.user?.isRoot == true
        viewModelScope.launch {
            val loaded = runSuspendCatching { apis.groupApi.getGroups(isRoot) }.getOrNull()
            if (loaded != null) {
                _state.update { it.copy(groups = loaded) }
            }
        }
    }

    private fun refreshStatusCounts(query: ChannelQuery) {
        countsJob?.cancel()
        countsJob = viewModelScope.launch {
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
            _state.update { cur ->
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
                if (page > 1) return ChannelPage(page = page, pageSize = pageSize)
                val targetId = idMatch.groupValues[1].toLongOrNull() ?: return ChannelPage()
                // 只有服务端明确的「不存在」才当作零结果；超时、鉴权、解析错误照常报错，保留重试入口。
                val ch = try {
                    apis.channelApi.getById(targetId)
                } catch (e: ApiException) {
                    if (isNotFoundError(e)) return ChannelPage(page = 1, pageSize = pageSize) else throw e
                }
                val matchesType = q.type == null || ch.type == q.type
                val matchesGroup = q.group == null || q.group in ch.groupList
                val matchesStatus = filterClientStatus(listOf(ch), q.status).isNotEmpty()
                return if (matchesType && matchesGroup && matchesStatus) {
                    ChannelPage(items = listOf(ch), total = 1L, page = 1, pageSize = pageSize)
                } else {
                    ChannelPage(page = 1, pageSize = pageSize)
                }
            }
            return apis.channelApi.search(
                keyword = q.keyword,
                page = page,
                pageSize = pageSize,
                status = q.status.serverParam,
                type = q.type,
                group = q.group,
                sortBy = q.sort.sortBy,
                sortOrder = q.sort.sortOrder,
            )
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

    private fun filterClientStatus(items: List<Channel>, filter: ChannelStatusFilter): List<Channel> =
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

        /** 服务端对不存在的渠道返回 success=false + GORM 的 "record not found"（HTTP 200），或 404。 */
        fun isNotFoundError(e: ApiException): Boolean =
            e.httpStatus == 404 || "record not found" in e.message.lowercase()

        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { ChannelsViewModel(container, session) }
        }
    }
}
