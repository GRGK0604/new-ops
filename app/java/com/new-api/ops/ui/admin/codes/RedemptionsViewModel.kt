package com.newapi.ops.ui.admin.codes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.Redemption
import com.newapi.ops.ui.common.PagingState
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.state.batchDeleteMessage
import com.newapi.ops.ui.state.paging.ListSearch
import com.newapi.ops.ui.state.paging.PageBatch
import com.newapi.ops.ui.state.paging.PageSession
import com.newapi.ops.ui.state.reconcileSelection
import com.newapi.ops.ui.state.resolveFrozenTargets
import com.newapi.ops.ui.state.toggleSelectAll
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class RedemptionStatusFilter(val label: String, val param: String?) {
    All("全部", null),
    Unused("未使用", "1"),
    Disabled("已禁用", "2"),
    Used("已使用", "3"),
    Expired("已过期", "expired");

    fun matches(item: Redemption): Boolean = when (this) {
        All -> true
        Unused -> item.isUnused()
        Disabled -> item.status == 2
        Used -> item.status == 3
        Expired -> item.isExpired()
    }
}

/** 已提交给服务端的查询条件。分页会话按它比对首屏与追加。 */
private data class RedemptionQuery(
    val keyword: String,
    val status: RedemptionStatusFilter,
)

data class GeneratedCodesResult(
    val name: String,
    val quota: Long,
    val codes: List<String>,
)

data class RedemptionsState(
    val paging: PagingState = PagingState(),
    val createSheet: SheetSubmitState = SheetSubmitState(),
    val codeDraft: CodeDraft? = null,
    val detailSheet: SheetSubmitState = SheetSubmitState(),
    val isBatchBusy: Boolean = false,
    val items: List<Redemption> = emptyList(),
    val query: String = "",
    val isSearching: Boolean = false,
    val statusFilter: RedemptionStatusFilter = RedemptionStatusFilter.All,
    val selectedIds: Set<Long> = emptySet(),
    val togglingIds: Set<Long> = emptySet(),
    val generatedResult: GeneratedCodesResult? = null,
    val pendingPushResult: Boolean = false,
    val message: UiMessage? = null,
) {
    val isCreating: Boolean
        get() = createSheet.isSubmitting

    val isSelecting: Boolean
        get() = selectedIds.isNotEmpty()

    val hasActiveFilters: Boolean
        get() = query.isNotBlank() || statusFilter != RedemptionStatusFilter.All
}

class RedemptionsViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
) : ViewModel() {

    private val apis = session.apis

    private val _state = MutableStateFlow(RedemptionsState())
    val state: StateFlow<RedemptionsState> = _state.asStateFlow()

    val statuses = container.statuses

    private val pager = PageSession<RedemptionQuery, Redemption>(viewModelScope)
    val search = ListSearch(
        scope = viewModelScope,
        query = { _state.value.query },
        update = { open, text -> _state.update { it.copy(isSearching = open, query = text) } },
        reload = { reload(showSkeleton = false) },
    )

    init {
        reload(showSkeleton = true)
    }

    fun refresh() = reload(showSkeleton = false, showRefreshIndicator = true)

    fun setStatusFilter(filter: RedemptionStatusFilter) {
        if (_state.value.statusFilter == filter) return
        _state.update { it.copy(statusFilter = filter, selectedIds = emptySet()) }
        reload(showSkeleton = false)
    }

    fun resetFilters() {
        search.cancelPending()
        _state.update {
            it.copy(
                isSearching = false,
                query = "",
                statusFilter = RedemptionStatusFilter.All,
                selectedIds = emptySet(),
            )
        }
        reload(showSkeleton = false)
    }

    private fun actionableIds(): Set<Long>? {
        val current = _state.value
        if (current.isBatchBusy) return null
        if (!pager.hasCurrentPage || pager.shownQuery != RedemptionQuery(current.query, current.statusFilter)) {
            emitMessage("兑换码列表尚未更新，请刷新成功后再操作")
            return null
        }
        return current.items.asSequence()
            .filter { it.id > 0 && it.id !in current.togglingIds && current.statusFilter.matches(it) }
            .mapTo(HashSet()) { it.id }
    }

    fun toggleSelection(id: Long) {
        val ids = actionableIds() ?: return
        if (id !in ids && id !in _state.value.selectedIds) return
        _state.update { cur ->
            val next = if (id in cur.selectedIds) cur.selectedIds - id else cur.selectedIds + id
            cur.copy(selectedIds = next)
        }
    }

    fun selectAllLoaded() {
        val ids = actionableIds() ?: return
        _state.update { cur ->
            cur.copy(selectedIds = toggleSelectAll(cur.selectedIds, ids))
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selectedIds = emptySet()) }
    }

    fun reload(showSkeleton: Boolean = false, showRefreshIndicator: Boolean = false) {
        val snapshot = _state.value
        val requested = RedemptionQuery(keyword = snapshot.query, status = snapshot.statusFilter)
        pager.reload(
            query = requested,
            showSkeleton = showSkeleton,
            showRefreshIndicator = showRefreshIndicator,
            hasExistingItems = snapshot.items.isNotEmpty(),
            updatePaging = { transform -> _state.update { it.copy(paging = transform(it.paging)) } },
            fetchPage = { query, page -> fetchPage(page, query) },
            needMore = { it.isEmpty() },
            onLoaded = { loaded ->
                val items = loaded.items.distinctBy { it.id }
                val ids = items.mapTo(HashSet()) { it.id }
                _state.update {
                    it.copy(
                        paging = loaded.paging,
                        items = items,
                        selectedIds = reconcileSelection(it.selectedIds, ids, loaded.queryChanged),
                    )
                }
            },
            onError = { msg, _ ->
                val queryChanged = pager.shownQuery != requested
                _state.update {
                    val keepItems = !queryChanged && it.items.isNotEmpty()
                    it.copy(
                        paging = if (keepItems) {
                            it.paging.copy(isLoading = false, isRefreshing = false)
                        } else {
                            PagingState(isLoading = false, error = msg)
                        },
                        items = if (keepItems) it.items else emptyList(),
                        selectedIds = emptySet(),
                        message = if (keepItems) UiMessage("$msg，请下拉刷新后再操作") else null,
                    )
                }
            },
            fallbackError = "加载兑换码失败",
        )
    }

    fun loadNextPage(retry: Boolean = false) {
        pager.loadMore(
            paging = _state.value.paging,
            retry = retry,
            updatePaging = { transform -> _state.update { it.copy(paging = transform(it.paging)) } },
            fetchPage = { query, page -> fetchPage(page, query) },
            needMore = { it.isEmpty() },
            onAppended = { loaded ->
                _state.update { st ->
                    // 去重只影响展示；是否还有下一页由会话按服务端原始条数决定。
                    st.copy(
                        paging = loaded.paging,
                        items = (st.items + loaded.items).distinctBy { it.id },
                    )
                }
            },
            fallbackError = "加载更多兑换码失败",
        )
    }

    fun createCodes(
        name: String,
        count: Int,
        quota: Long,
        expiredTime: Long,
    ) {
        if (_state.value.isCreating) return
        _state.update { it.copy(createSheet = it.createSheet.started()) }
        viewModelScope.launch {
            try {
                val codes = apis.redemptionApi.createRedemptions(
                    name = name,
                    count = count,
                    quota = quota,
                    expiredTime = expiredTime,
                )
                _state.update {
                    it.copy(
                        createSheet = it.createSheet.succeeded(),
                        generatedResult = GeneratedCodesResult(
                            name = name.trim(),
                            quota = quota,
                            codes = codes,
                        ),
                        pendingPushResult = true,
                    )
                }
                reload(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(createSheet = it.createSheet.failed(shortenServerMessage(e.message ?: "生成兑换码失败"))) }
            } finally {
                _state.update { it.copy(createSheet = it.createSheet.idle()) }
            }
        }
    }

    fun setCodeDraft(draft: CodeDraft?) {
        _state.update {
            if (it.createSheet.isSubmitting) it else it.copy(codeDraft = draft, createSheet = it.createSheet.clearedError())
        }
    }

    fun toggleStatus(item: Redemption) {
        val ids = actionableIds() ?: return
        if (item.status !in 1..2 || item.id !in ids || _state.value.items.none { it == item }) return
        val nextStatus = if (item.status == 1) 2 else 1
        _state.update { it.copy(togglingIds = it.togglingIds + item.id) }
        viewModelScope.launch {
            try {
                val updated = apis.redemptionApi.updateStatus(item.id, nextStatus)
                _state.update { cur ->
                    // 先从当前筛选和选择中移除已不匹配的记录，即使后续回读失败也不展示错误状态。
                    val items = cur.items.mapNotNull { row ->
                        if (row.id != item.id) row else updated.takeIf { cur.statusFilter.matches(it) }
                    }
                    val removed = cur.items.size - items.size
                    cur.copy(
                        items = items,
                        paging = cur.paging.copy(totalCount = (cur.paging.totalCount - removed).coerceAtLeast(0L)),
                        selectedIds = cur.selectedIds - item.id,
                        detailSheet = cur.detailSheet.succeeded(),
                    )
                }
                emitMessage(if (nextStatus == 1) "已启用兑换码「${item.name}」" else "已禁用兑换码「${item.name}」")
                // 新首屏作废写入前的首屏与追加请求，并重新定位变动后的分页游标。
                reload(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(shortenServerMessage(e.message ?: "更新状态失败"))
            } finally {
                _state.update { it.copy(togglingIds = it.togglingIds - item.id) }
            }
        }
    }

    fun deleteOne(item: Redemption) {
        val ids = actionableIds() ?: return
        if (item.id !in ids || item !in _state.value.items) {
            emitMessage("兑换码已变化，请重新确认后删除")
            return
        }
        _state.update { it.copy(isBatchBusy = true) }
        viewModelScope.launch {
            try {
                apis.redemptionApi.deleteRedemption(item.id)
                _state.update { cur ->
                    cur.copy(
                        items = cur.items.filterNot { it.id == item.id },
                        paging = cur.paging.copy(totalCount = (cur.paging.totalCount - 1L).coerceAtLeast(0L)),
                        selectedIds = cur.selectedIds - item.id,
                    )
                }
                emitMessage("已删除兑换码「${item.name}」")
                reload(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(shortenServerMessage(e.message ?: "删除失败"))
            } finally {
                _state.update { it.copy(isBatchBusy = false) }
            }
        }
    }

    fun deleteInvalid() {
        if (_state.value.isBatchBusy || _state.value.togglingIds.isNotEmpty()) return
        _state.update { it.copy(isBatchBusy = true) }
        viewModelScope.launch {
            try {
                val removed = apis.redemptionApi.deleteInvalid()
                emitMessage(
                    if (removed > 0) "已清理 $removed 个失效兑换码"
                    else "没有需要清理的失效兑换码",
                )
                if (removed > 0) reload(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(shortenServerMessage(e.message ?: "清理失效兑换码失败"))
            } finally {
                _state.update { it.copy(isBatchBusy = false) }
            }
        }
    }

    /** [targets] 是确认弹窗打开时冻结的选择；执行前与当前列表比对，已不在列表里的跳过并提示。 */
    fun batchDelete(targets: Set<Long>) {
        if (targets.isEmpty()) return
        val resolved = resolveFrozenTargets(targets, actionableIds() ?: return)
        val ids = resolved.valid
        if (ids.isEmpty()) {
            _state.update { it.copy(selectedIds = emptySet()) }
            emitMessage("所选兑换码已不在当前列表，未删除")
            return
        }
        if (ids.size > MAX_BATCH_DELETE_IDS) {
            emitMessage("每次最多删除 $MAX_BATCH_DELETE_IDS 个兑换码，请减少选择后分批删除")
            return
        }
        _state.update { it.copy(isBatchBusy = true) }
        viewModelScope.launch {
            try {
                val removed = apis.redemptionApi.batchDelete(ids)
                _state.update { it.copy(selectedIds = emptySet()) }
                emitMessage(batchDeleteMessage("兑换码", ids.size, removed, resolved.stale))
                reload(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(shortenServerMessage(e.message ?: "批量删除失败"))
            } finally {
                _state.update { it.copy(isBatchBusy = false) }
            }
        }
    }

    fun consumePushResult() {
        _state.update { it.copy(pendingPushResult = false) }
    }

    fun clearMessage(id: Long) {
        _state.update { cur -> if (cur.message?.id == id) cur.copy(message = null) else cur }
    }

    private suspend fun fetchPage(page: Int, q: RedemptionQuery): PageBatch<Redemption> {
        val useSearch = q.keyword.isNotBlank() || q.status.param != null
        val data = if (useSearch) {
            apis.redemptionApi.searchRedemptions(
                keyword = q.keyword,
                status = q.status.param,
                page = page,
                pageSize = PAGE_SIZE,
            )
        } else {
            apis.redemptionApi.listRedemptions(page = page, pageSize = PAGE_SIZE)
        }
        val raw = data.safeItems
        return PageBatch(raw.filter { q.status.matches(it) }, data.total, rawCount = raw.size)
    }

    private fun emitMessage(text: String) {
        _state.update { it.copy(message = UiMessage(text)) }
    }

    companion object {
        private const val PAGE_SIZE = 20
        private const val MAX_BATCH_DELETE_IDS = 1000

        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { RedemptionsViewModel(container, session) }
        }
    }
}
