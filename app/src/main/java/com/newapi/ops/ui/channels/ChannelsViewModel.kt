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
import com.newapi.ops.ui.state.paging.PageBatch
import com.newapi.ops.ui.state.paging.PageSession
import com.newapi.ops.ui.state.paging.QueryDebouncer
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
    data class UndoBatchStatus(val enableIds: List<Long>, val disableIds: List<Long>) : ChannelsAction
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
    private val debouncer = QueryDebouncer(viewModelScope)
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
        debouncer.cancel()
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
        debouncer.cancel()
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

    fun setSearching(open: Boolean) {
        if (!open && _state.value.query.isNotEmpty()) {
            _state.update { it.copy(isSearching = false, query = "") }
            debouncer.commitNow { reload(showSkeleton = false) }
        } else {
            _state.update { it.copy(isSearching = open) }
        }
    }

    fun updateQuery(newQuery: String) {
        _state.update { it.copy(query = newQuery) }
        debouncer.schedule { reload(showSkeleton = false) }
    }

    fun submitSearch() {
        debouncer.commitNow { reload(showSkeleton = false) }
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

    fun applySortAndType(sort: ChannelSort, type: Int?) {
        val cur = _state.value
        if (cur.sort == sort && cur.selectedType == type) return
        _state.update { it.copy(sort = sort, selectedType = type) }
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
                val base = _state.value
                val prepared = withContext(Dispatchers.Default) {
                    ChannelRowPresenter.presentAll(deduped, base.testingIds, base.inlineTestErrors)
                }
                _state.update { st ->
                    val items = if (st.testingIds == base.testingIds && st.inlineTestErrors == base.inlineTestErrors) {
                        prepared
                    } else {
                        ChannelRowPresenter.presentAll(deduped, st.testingIds, st.inlineTestErrors)
                    }
                    st.copy(
                        paging = loaded.paging,
                        loadedSiteId = site.id,
                        channels = deduped,
                        items = items,
                        selectedIds = reconcileSelection(
                            st.selectedIds,
                            deduped.mapTo(HashSet()) { it.id },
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
                val base = _state.value
                val existingIds = base.channels.mapTo(HashSet(base.channels.size * 2)) { it.id }
                val uniqueAdded = loaded.items.filter { existingIds.add(it.id) }
                val preparedAdded = withContext(Dispatchers.Default) {
                    ChannelRowPresenter.presentAll(uniqueAdded, base.testingIds, base.inlineTestErrors)
                }
                _state.update { st ->
                    if (st.channels === base.channels &&
                        st.testingIds == base.testingIds &&
                        st.inlineTestErrors == base.inlineTestErrors
                    ) {
                        st.copy(
                            paging = loaded.paging,
                            channels = st.channels + uniqueAdded,
                            items = st.items + preparedAdded,
                        )
                    } else {
                        val ids = st.channels.mapTo(HashSet(st.channels.size * 2)) { it.id }
                        val merged = st.channels + loaded.items.filter { ids.add(it.id) }
                        st.copy(
                            paging = loaded.paging,
                            channels = merged,
                            items = ChannelRowPresenter.presentAll(merged, st.testingIds, st.inlineTestErrors),
                        )
                    }
                }
            },
            fallbackError = "加载更多渠道失败",
        )
    }

    // ---- Test runner ----

    fun testAllEnabled() {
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
        val targets = selectedChannels().filter { it.id !in _state.value.testingIds }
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
            _state.update { st ->
                val nextTesting = st.testingIds + targetIdSet
                val nextErrors = st.inlineTestErrors - targetIdSet
                st.copy(
                    selectedIds = if (clearSelection) emptySet() else st.selectedIds,
                    testingIds = nextTesting,
                    inlineTestErrors = nextErrors,
                    items = ChannelRowPresenter.rebuildAffected(
                        currentItems = st.items,
                        channels = st.channels,
                        affectedIds = targetIdSet,
                        testingIds = nextTesting,
                        inlineTestErrors = nextErrors,
                    ),
                )
            }
            try {
                val summary = testRunner.run(targetIds) { outcome ->
                    applyTestOutcome(outcome)
                }
                notifySelfChannelChange()
                _state.update { it.copy(message = UiMessage(formatSummary(summary))) }
            } catch (e: CancellationException) {
                _state.update { st ->
                    val nextTesting = st.testingIds - targetIdSet
                    st.copy(
                        testingIds = nextTesting,
                        items = ChannelRowPresenter.rebuildAffected(
                            currentItems = st.items,
                            channels = st.channels,
                            affectedIds = targetIdSet,
                            testingIds = nextTesting,
                            inlineTestErrors = st.inlineTestErrors,
                        ),
                    )
                }
                throw e
            }
        }
    }

    private fun applyTestOutcome(outcome: ChannelTestOutcome) {
        val affected = setOf(outcome.channelId)
        _state.update { st ->
            val nextTesting = st.testingIds - outcome.channelId
            when (outcome) {
                is ChannelTestOutcome.Passed -> {
                    val nextChannels = st.channels.map { c ->
                        if (c.id == outcome.channelId) {
                            c.copy(responseTime = outcome.latencyMs, testTime = outcome.testedAtSec)
                        } else {
                            c
                        }
                    }
                    st.copy(
                        testingIds = nextTesting,
                        channels = nextChannels,
                        items = ChannelRowPresenter.rebuildAffected(
                            currentItems = st.items,
                            channels = nextChannels,
                            affectedIds = affected,
                            testingIds = nextTesting,
                            inlineTestErrors = st.inlineTestErrors,
                        ),
                    )
                }
                is ChannelTestOutcome.Failed -> {
                    val nextErrors = st.inlineTestErrors + (outcome.channelId to outcome.error)
                    st.copy(
                        testingIds = nextTesting,
                        inlineTestErrors = nextErrors,
                        items = ChannelRowPresenter.rebuildAffected(
                            currentItems = st.items,
                            channels = st.channels,
                            affectedIds = affected,
                            testingIds = nextTesting,
                            inlineTestErrors = nextErrors,
                        ),
                    )
                }
            }
        }
    }

    // ---- Multi-select & batch editing ----

    fun startSelection(channelId: Long) {
        _state.update {
            it.copy(
                selectedIds = setOf(channelId),
                isSearching = false,
            )
        }
    }

    fun toggleSelection(channelId: Long) {
        _state.update { st ->
            val next = if (channelId in st.selectedIds) st.selectedIds - channelId else st.selectedIds + channelId
            st.copy(selectedIds = next)
        }
    }

    fun selectAllVisible() {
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
        val ids = selected.map { it.id }
        val prevEnabledIds = selected.filter { it.isEnabled }.map { it.id }
        val prevManualDisabledIds = selected.filter { it.isManualDisabled }.map { it.id }

        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            try {
                batchEditor.setStatus(ids, targetStatus)
                notifySelfChannelChange()
                val verb = if (targetStatus == Channel.STATUS_ENABLED) "启用" else "禁用"
                val hasUndo = prevEnabledIds.isNotEmpty() || prevManualDisabledIds.isNotEmpty()
                _state.update { st ->
                    val updatedList = filterClientStatus(
                        st.channels.map { c ->
                            if (c.id in ids) c.copy(status = targetStatus) else c
                        },
                        st.statusFilter,
                    )
                    st.copy(
                        isBatchBusy = false,
                        selectedIds = emptySet(),
                        channels = updatedList,
                        items = ChannelRowPresenter.rebuildAffected(
                            currentItems = st.items,
                            channels = updatedList,
                            affectedIds = ids.toSet(),
                            testingIds = st.testingIds,
                            inlineTestErrors = st.inlineTestErrors,
                        ),
                        message = UiMessage(
                            text = "已$verb ${ids.size} 个渠道",
                            actionLabel = if (hasUndo) "撤销" else null,
                            action = if (hasUndo) ChannelsAction.UndoBatchStatus(prevEnabledIds, prevManualDisabledIds) else null,
                        ),
                    )
                }
                refreshStatusCounts(pager.shownQuery ?: _state.value.toQuery())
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
            is ChannelsAction.UndoBatchStatus -> restoreBatchStatus(action.enableIds, action.disableIds)
            is ChannelsAction.UndoBulkGroups -> restoreBulkGroups(action.records)
        }
    }

    private fun restoreBatchStatus(enableIds: List<Long>, disableIds: List<Long>) {
        viewModelScope.launch {
            try {
                batchEditor.restoreStatus(enableIds, disableIds)
                notifySelfChannelChange()
                reload(showSkeleton = false)
                _state.update {
                    it.copy(message = UiMessage(text = "已撤销批量状态修改"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(message = UiMessage(text = shortenServerMessage(e.message ?: "撤销失败")))
                }
            }
        }
    }

    /** [targets] 是确认弹窗打开时冻结的选择；执行前与当前列表比对，已不在列表里的跳过并提示。 */
    fun batchDelete(targets: Set<Long>) {
        if (targets.isEmpty() || _state.value.isBatchBusy) return
        val resolved = resolveFrozenTargets(targets, _state.value.channels.mapTo(HashSet()) { it.id })
        val ids = resolved.valid
        if (ids.isEmpty()) {
            _state.update { it.copy(selectedIds = emptySet(), message = UiMessage("所选渠道已不在当前列表，未删除")) }
            return
        }
        val skippedNote = if (resolved.stale > 0) "，${resolved.stale} 个已不在列表中，已跳过" else ""

        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            try {
                val deleted = batchEditor.deleteBatch(ids)
                notifySelfChannelChange()
                _state.update { st ->
                    val remaining = st.channels.filterNot { it.id in ids }
                    st.copy(
                        isBatchBusy = false,
                        selectedIds = emptySet(),
                        channels = remaining,
                        items = ChannelRowPresenter.presentAll(remaining, st.testingIds, st.inlineTestErrors),
                        message = UiMessage(text = "已删除 ${if (deleted > 0) deleted else ids.size} 个渠道$skippedNote"),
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
        if (targets.isEmpty() || _state.value.isBatchBusy) return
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
            _state.update { st ->
                val updatedList = st.channels.map { c ->
                    val nextG = updatedMap[c.id]
                    if (nextG != null) c.copy(group = nextG) else c
                }.let { list ->
                    val grp = st.selectedGroup
                    if (grp != null) list.filter { grp in it.groupList } else list
                }
                st.copy(
                    isBatchBusy = false,
                    selectedIds = emptySet(),
                    channels = updatedList,
                    items = ChannelRowPresenter.rebuildAffected(
                        currentItems = st.items,
                        channels = updatedList,
                        affectedIds = updatedMap.keys,
                        testingIds = st.testingIds,
                        inlineTestErrors = st.inlineTestErrors,
                    ),
                    message = UiMessage(
                        text = result.formatSummary(),
                        actionLabel = if (result.succeeded.isNotEmpty()) "撤销" else null,
                        action = if (result.succeeded.isNotEmpty()) ChannelsAction.UndoBulkGroups(result.succeeded) else null,
                    ),
                )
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
        val ids = _state.value.selectedIds
        return _state.value.channels.filter { it.id in ids }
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

        /** 按规范化后的分组集合比较两个逗号分隔的分组串（忽略顺序、空白和空项）。 */
        fun sameGroupSet(a: String, b: String): Boolean = ChannelBatchEditor.sameGroupSet(a, b)

        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { ChannelsViewModel(container, session) }
        }
    }
}
