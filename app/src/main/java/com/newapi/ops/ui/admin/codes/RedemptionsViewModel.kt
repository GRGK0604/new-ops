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
import com.newapi.ops.ui.state.paging.PageBatch
import com.newapi.ops.ui.state.paging.PageSession
import com.newapi.ops.ui.state.paging.QueryDebouncer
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
    Expired("已过期", "expired"),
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

    private val siteId: String = session.siteId
    private val apis = session.apis

    private val _state = MutableStateFlow(RedemptionsState())
    val state: StateFlow<RedemptionsState> = _state.asStateFlow()

    val currentSite = container.siteStore.siteFlow(siteId, viewModelScope)
    val statuses = container.statuses

    private val pager = PageSession<RedemptionQuery, Redemption>(viewModelScope)
    private val debouncer = QueryDebouncer(viewModelScope)

    init {
        reload(showSkeleton = true)
    }


    fun refresh() = reload(showSkeleton = false, showRefreshIndicator = true)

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

    fun setStatusFilter(filter: RedemptionStatusFilter) {
        if (_state.value.statusFilter == filter) return
        _state.update { it.copy(statusFilter = filter, selectedIds = emptySet()) }
        reload(showSkeleton = false)
    }

    fun resetFilters() {
        debouncer.cancel()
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

    fun toggleSelection(id: Long) {
        _state.update { cur ->
            val next = if (id in cur.selectedIds) cur.selectedIds - id else cur.selectedIds + id
            cur.copy(selectedIds = next)
        }
    }

    fun selectAllLoaded() {
        _state.update { cur ->
            cur.copy(selectedIds = toggleSelectAll(cur.selectedIds, cur.items.mapTo(HashSet()) { it.id }))
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selectedIds = emptySet()) }
    }

    fun reload(showSkeleton: Boolean = false, showRefreshIndicator: Boolean = false) {
        val snapshot = _state.value
        pager.reload(
            query = RedemptionQuery(keyword = snapshot.query, status = snapshot.statusFilter),
            showSkeleton = showSkeleton,
            showRefreshIndicator = showRefreshIndicator,
            hasExistingItems = snapshot.items.isNotEmpty(),
            updatePaging = { transform -> _state.update { it.copy(paging = transform(it.paging)) } },
            fetchPage = { query, page ->
                val data = fetchPage(page, query)
                PageBatch(data.safeItems, data.total)
            },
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
                _state.update {
                    it.copy(
                        paging = it.paging.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = if (it.items.isEmpty()) msg else null,
                        ),
                        message = if (it.items.isNotEmpty()) UiMessage(msg) else null,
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
            fetchPage = { query, page ->
                val data = fetchPage(page, query)
                PageBatch(data.safeItems, data.total)
            },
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
        viewModelScope.launch {
            _state.update { it.copy(createSheet = it.createSheet.started()) }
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

    fun clearCreateError() {
        _state.update { it.copy(createSheet = it.createSheet.clearedError()) }
    }

    fun toggleStatus(item: Redemption) {
        if (item.status == 3 || item.id in _state.value.togglingIds) return
        val nextStatus = if (item.status == 1) 2 else 1
        viewModelScope.launch {
            _state.update { it.copy(togglingIds = it.togglingIds + item.id) }
            try {
                val updated = apis.redemptionApi.updateStatus(item.id, nextStatus)
                _state.update { cur ->
                    cur.copy(
                        items = cur.items.map { if (it.id == item.id) updated else it },
                        detailSheet = cur.detailSheet.succeeded(),
                    )
                }
                emitMessage(if (nextStatus == 1) "已启用兑换码「${item.name}」" else "已禁用兑换码「${item.name}」")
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
        if (_state.value.isBatchBusy) return
        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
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
        if (_state.value.isBatchBusy) return
        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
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
        if (targets.isEmpty() || _state.value.isBatchBusy) return
        val resolved = resolveFrozenTargets(targets, _state.value.items.mapTo(HashSet()) { it.id })
        val ids = resolved.valid
        if (ids.isEmpty()) {
            _state.update { it.copy(selectedIds = emptySet()) }
            emitMessage("所选兑换码已不在当前列表，未删除")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            try {
                val removed = apis.redemptionApi.batchDelete(ids)
                _state.update { it.copy(selectedIds = emptySet()) }
                emitMessage(
                    if (resolved.stale > 0) "已删除 $removed 个兑换码，${resolved.stale} 个已不在列表中，已跳过"
                    else "已删除 $removed 个兑换码",
                )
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

    fun dismissGeneratedResult() {
        _state.update { it.copy(generatedResult = null, pendingPushResult = false) }
    }

    fun clearMessage(id: Long) {
        _state.update { cur -> if (cur.message?.id == id) cur.copy(message = null) else cur }
    }

    private suspend fun fetchPage(page: Int, q: RedemptionQuery) = run {
        val useSearch = q.keyword.isNotBlank() || q.status.param != null
        if (useSearch) {
            apis.redemptionApi.searchRedemptions(
                keyword = q.keyword,
                status = q.status.param,
                page = page,
                pageSize = PAGE_SIZE,
            )
        } else {
            apis.redemptionApi.listRedemptions(page = page, pageSize = PAGE_SIZE)
        }
    }

    private fun emitMessage(text: String) {
        _state.update { it.copy(message = UiMessage(text)) }
    }

    companion object {
        private const val PAGE_SIZE = 20

        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { RedemptionsViewModel(container, session) }
        }
    }
}
