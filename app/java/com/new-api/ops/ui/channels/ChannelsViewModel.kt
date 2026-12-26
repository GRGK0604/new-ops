package com.newapi.ops.ui.channels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.ChannelTestOutcome
import com.newapi.ops.SiteSession
import com.newapi.ops.data.ApiException
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.data.model.Channel
import com.newapi.ops.ui.common.PagingState
import com.newapi.ops.ui.common.UiAction
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.state.batchDeleteMessage
import com.newapi.ops.ui.state.resolveFrozenTargets
import com.newapi.ops.ui.state.toggleSelectAll
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 本地移除行时同步搜索结果总数，服务端分页游标在随后重载时重建。 */
private fun ChannelsState.pagingAfterRemoval(projection: ChannelProjection): PagingState {
    val remaining = projection.input.channels.size
    val removed = channels.size - remaining
    return paging.copy(totalCount = (paging.totalCount - removed).coerceAtLeast(remaining.toLong()))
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

    private val apis = session.apis
    private val testRunner = ChannelTestRunner(apis.channelApi)
    private val batchEditor = ChannelBatchEditor(apis.channelApi)

    private val _state = MutableStateFlow(ChannelsState(sort = ChannelSort.fromStoredName(container.uiPreferences.channelSort.value)))
    val state: StateFlow<ChannelsState> = _state.asStateFlow()

    val channelRevision = session.channelRevision
    val pendingChannelGroup = session.pendingChannelGroup

    internal val pages = ChannelPages(container, session, viewModelScope, _state)

    init {
        viewModelScope.launch {
            session.channelTestResults.collect {
                _state.commitProjection(next = { st ->
                    ChannelProjectionInput(st.channels, st.testingIds, session.channelTestResults.value)
                })
            }
        }
    }

    // ---- Test runner ----

    fun testChannel(channelId: Long) {
        if (!pages.canUseCurrentPage()) return
        if (channelId in _state.value.testingIds) return
        runChannelTests(
            targetIds = listOf(channelId),
            clearSelection = false,
            formatSummary = { summary, failedErrors ->
                if (summary.failed > 0) {
                    "#$channelId 测速失败：${failedErrors[channelId] ?: "测速失败"}"
                } else {
                    null
                }
            },
        )
    }

    fun testAllEnabled() {
        if (!pages.canUseCurrentPage()) return
        val targets = _state.value.channels.filter { it.isEnabled && it.id !in _state.value.testingIds }
        if (targets.isEmpty()) {
            _state.update { it.copy(message = UiMessage("当前列表没有可测速的启用渠道")) }
            return
        }
        runChannelTests(
            targetIds = targets.map { it.id },
            clearSelection = false,
            formatSummary = { summary, _ ->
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
            formatSummary = { summary, _ ->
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
        formatSummary: (ChannelTestSummary, Map<Long, String>) -> String?,
    ) {
        val targets = targetIds.toSet()
        _state.commitProjection(
            next = { st -> ChannelProjectionInput(st.channels, st.testingIds + targets, st.testResults) },
        ) { st, _ ->
            st.copy(selectedIds = if (clearSelection) emptySet() else st.selectedIds)
        }
        viewModelScope.launch {
            try {
                val failures = mutableMapOf<Long, String>()
                val summary = testRunner.run(targetIds) { outcome ->
                    if (outcome is ChannelTestOutcome.Failed) failures[outcome.channelId] = outcome.error
                    session.recordChannelTestOutcome(outcome)
                    _state.commitProjection(next = { st ->
                        ChannelProjectionInput(
                            channels = st.channels,
                            testingIds = st.testingIds - outcome.channelId,
                            testResults = session.channelTestResults.value,
                        )
                    })
                }
                pages.notifySelfChannelChange()
                formatSummary(summary, failures)?.let { text ->
                    _state.update { it.copy(message = UiMessage(text)) }
                }
                if (_state.value.sort.affectedByTest) pages.reload()
            } catch (e: CancellationException) {
                _state.commitProjection(next = { st ->
                    ChannelProjectionInput(st.channels, st.testingIds - targets, st.testResults)
                })
                throw e
            }
        }
    }

    // ---- Multi-select & batch editing ----

    fun startSelection(channelId: Long) {
        if (!pages.canUseCurrentPage()) return
        _state.update {
            it.copy(
                selectedIds = setOf(channelId),
                isSearching = false,
            )
        }
    }

    fun toggleSelection(channelId: Long) {
        if (!pages.canUseCurrentPage()) return
        _state.update { st ->
            val next = if (channelId in st.selectedIds) st.selectedIds - channelId else st.selectedIds + channelId
            st.copy(selectedIds = next)
        }
    }

    fun selectAllVisible() {
        if (!pages.canUseCurrentPage()) return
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
                if (changed > 0) pages.notifySelfChannelChange()
                val complete = changed == ids.size
                // 接口只能恢复启用或手动禁用，且部分成功时无法确定具体改了哪些渠道。
                val canUndo = complete && targets.all { it.status == previousStatus }
                val query = pages.shownQuery ?: _state.value.toQuery()
                val changedIds = if (complete) ids.toSet() else emptySet()
                _state.commitProjection(
                    next = { st ->
                        val channels = if (complete) {
                            val updated = st.channels.map { c ->
                                if (c.id in changedIds) c.copy(status = targetStatus) else c
                            }
                            pages.filterClientStatus(updated, query.status)
                        } else {
                            st.channels
                        }
                        ChannelProjectionInput(channels, st.testingIds, st.testResults)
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
                    pages.reload(showSkeleton = false)
                } else {
                    pages.refreshStatusCounts(query)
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
                if (restored > 0) pages.notifySelfChannelChange()
                val text = if (restored == ids.size) {
                    "已撤销 $restored 个渠道的状态修改"
                } else {
                    "撤销状态修改：${ids.size} 个渠道中有 $restored 个状态变化"
                }
                _state.update { it.copy(isBatchBusy = false, message = UiMessage(text)) }
                pages.reload(showSkeleton = false)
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
        if (targets.isEmpty() || _state.value.isBatchBusy || !pages.canUseCurrentPage()) return
        val resolved = resolveFrozenTargets(targets, _state.value.channels.mapTo(HashSet()) { it.id })
        val ids = resolved.valid
        if (ids.isEmpty()) {
            _state.update { it.copy(selectedIds = emptySet(), message = UiMessage("所选渠道已不在当前列表，未删除")) }
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            try {
                val deleted = apis.channelApi.deleteBatch(ids)
                if (deleted > 0) pages.notifySelfChannelChange()
                // 只有全量删除才知道哪些行可以立即移除，其他情况等重载确认。
                val removed = if (deleted == ids.size) ids.toSet() else emptySet()
                _state.commitProjection(
                    next = { st ->
                        val remaining = if (removed.isEmpty()) st.channels else st.channels.filterNot { it.id in removed }
                        ChannelProjectionInput(remaining, st.testingIds, st.testResults)
                    },
                ) { st, projection ->
                    st.copy(
                        isBatchBusy = false,
                        selectedIds = emptySet(),
                        paging = st.pagingAfterRemoval(projection),
                        message = UiMessage(batchDeleteMessage("渠道", ids.size, deleted, resolved.stale)),
                    )
                }
                pages.reload(showSkeleton = false)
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
                val count = apis.channelApi.deleteDisabled()
                pages.notifySelfChannelChange()
                _state.update {
                    it.copy(
                        isBatchBusy = false,
                        message = UiMessage(
                            text = if (count > 0) "已清理 $count 个已禁用渠道" else "没有已禁用的渠道",
                        ),
                    )
                }
                if (count > 0) pages.reload(showSkeleton = false)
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
        if (targets.isEmpty() || _state.value.isBatchBusy || !pages.canUseCurrentPage()) return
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
                pages.notifySelfChannelChange()
            }
            val updatedMap = result.succeeded.associate { it.channelId to it.appliedGroup }
            val shownGroup = pages.shownQuery?.group
            _state.commitProjection(
                next = { st ->
                    val updatedList = st.channels.map { c ->
                        val nextG = updatedMap[c.id]
                        if (nextG != null) c.copy(group = nextG) else c
                    }.let { list ->
                        if (shownGroup != null) list.filter { shownGroup in it.groupList } else list
                    }
                    ChannelProjectionInput(updatedList, st.testingIds, st.testResults)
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
                pages.reload(showSkeleton = false)
            }
        }
    }

    private fun restoreBulkGroups(records: List<GroupChangeRecord>) {
        if (records.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            val result = batchEditor.undoBulkGroups(records)
            if (result.restored > 0) {
                pages.notifySelfChannelChange()
                pages.reload(showSkeleton = false)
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
        if (!pages.canUseCurrentPage()) return emptyList()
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

    companion object {
        /** 服务端对不存在的渠道返回 success=false + GORM 的 "record not found"（HTTP 200），或 404。 */
        fun isNotFoundError(e: ApiException): Boolean =
            e.httpStatus == 404 || "record not found" in e.message.lowercase()

        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { ChannelsViewModel(container, session) }
        }
    }
}
