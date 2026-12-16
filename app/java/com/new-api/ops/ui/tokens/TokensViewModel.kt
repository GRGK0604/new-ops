package com.newapi.ops.ui.tokens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.ApiException
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.data.model.Token
import com.newapi.ops.data.model.TokenPage
import com.newapi.ops.ui.common.ClipboardCopy
import com.newapi.ops.ui.common.PagingState
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.state.batchDeleteMessage
import com.newapi.ops.ui.state.paging.PageBatch
import com.newapi.ops.ui.state.paging.PageSession
import com.newapi.ops.ui.state.paging.ListSearch
import com.newapi.ops.ui.state.reconcileSelection
import com.newapi.ops.ui.state.resolveFrozenTargets
import com.newapi.ops.ui.state.toggleSelectAll
import com.newapi.ops.util.formatExpiryUntil
import com.newapi.ops.util.formatQuota
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.Locale

enum class TokenStatusFilter(val label: String) {
    All("全部"),
    Available("可用"),
    Attention("需注意"),
    Inactive("已停用"),
}

enum class TokenSort(val label: String) {
    Recent("最近使用"),
    Created("创建时间（新→旧）"),
    Remain("剩余额度（少→多）"),
    Used("已用额度（多→少）"),
    Name("名称"),
}

data class TokenListItem(
    val token: Token,
    val displayName: String,
    val subtitleText: String,
    val quotaText: String,
    val isZeroQuota: Boolean,
    val usedFraction: Float?,
    val level: StatusLevel,
    val accessibilityText: String,
)

data class TokensState(
    val paging: PagingState = PagingState(),
    val isBatchBusy: Boolean = false,
    val loadedSiteId: String? = null,
    val rawTokens: List<Token> = emptyList(),
    val tokens: List<Token> = emptyList(),
    val items: List<TokenListItem> = emptyList(),
    val statusCounts: List<Int>? = null,
    val snapshotNowSec: Long = System.currentTimeMillis() / 1000L,
    val query: String = "",
    val isSearching: Boolean = false,
    val statusFilter: TokenStatusFilter = TokenStatusFilter.All,
    val sort: TokenSort = TokenSort.Created,
    val selectedIds: Set<Long> = emptySet(),
    val message: UiMessage? = null,
    val clipboardCopy: ClipboardCopy? = null,
) {
    val isSelecting: Boolean
        get() = selectedIds.isNotEmpty()

    val hasNonDefaultSort: Boolean
        get() = sort != TokenSort.Created
}

class TokensViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis

    private val _state = MutableStateFlow(TokensState())
    val state: StateFlow<TokensState> = _state.asStateFlow()

    val currentSite = container.siteStore.siteFlow(siteId, viewModelScope)
    val tokenRevision = session.tokenRevision
    val tokenHighlight = session.tokenHighlight

    /** 分页会话的查询只有搜索词；状态筛选和排序是本地投影。 */
    private val pager = PageSession<String, Token>(viewModelScope)
    val search = ListSearch(
        scope = viewModelScope,
        query = { _state.value.query },
        update = { open, text -> _state.update { it.copy(isSearching = open, query = text) } },
        reload = { reload(showSkeleton = false) },
    )
    private var lastObservedRevision = -1L
    private var filterJob: Job? = null
    private var sortJob: Job? = null

    init {
        viewModelScope.launch {
            container.statuses
                .map { it[siteId] }
                .distinctUntilChanged()
                .drop(1)
                .collect { siteStatus ->
                    val st = _state.value
                    if (st.tokens.isEmpty()) return@collect
                    val nowSec = st.snapshotNowSec
                    val zone = ZoneId.systemDefault()
                    val rebuilt = withContext(Dispatchers.Default) {
                        buildTokenItems(st.tokens, siteStatus, nowSec, zone)
                    }
                    _state.update { cur ->
                        if (cur.tokens === st.tokens && cur.snapshotNowSec == nowSec &&
                            container.statuses.value[siteId] == siteStatus
                        ) cur.copy(items = rebuilt) else cur
                    }
                }
        }
    }


    private fun notifySelfTokenChange() {
        session.notifyTokensChanged()
        lastObservedRevision = session.tokenRevision.value
    }

    /** 首次进入时加载；之后令牌版本变化（别处修改了令牌）时静默刷新。 */
    fun onRevision(revision: Long) {
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn) return
        val siteChanged = _state.value.loadedSiteId != site.id
        val revChanged = lastObservedRevision >= 0L && lastObservedRevision != revision
        lastObservedRevision = revision
        if (siteChanged) {
            _state.update { TokensState(loadedSiteId = site.id) }
            reload(showSkeleton = true)
        } else if (revChanged) {
            reload(showSkeleton = false)
        }
    }

    fun refresh() {
        session.tokenHighlight.value?.let { session.consumeTokenHighlight(it.id) }
        reload(showSkeleton = false, showRefreshIndicator = true)
    }

    fun clearHighlight(requestId: Long) {
        session.consumeTokenHighlight(requestId)
    }

    fun resetFilters() {
        search.cancelPending()
        _state.update {
            it.copy(
                isSearching = false,
                query = "",
                selectedIds = emptySet(),
            )
        }
        setStatusFilter(TokenStatusFilter.All)
        reload(showSkeleton = false)
    }

    fun setStatusFilter(filter: TokenStatusFilter) {
        filterJob?.cancel()
        if (_state.value.statusFilter == filter) return
        filterJob = viewModelScope.launch {
            commitProjection { st ->
                st.copy(statusFilter = filter, snapshotNowSec = System.currentTimeMillis() / 1000L, selectedIds = emptySet())
            }
            topUpIfNeeded()
        }
    }

    /** 本地状态筛选后不足一屏且服务端还有下一页时补页。补页绑定发起时的筛选，筛选一变就停。 */
    private fun topUpIfNeeded() {
        val st = _state.value
        if (st.statusFilter != TokenStatusFilter.All && st.tokens.size < PAGE_SIZE && st.paging.hasMore && st.paging.loadMoreError == null) {
            loadNextPage()
        }
    }

    fun setSort(sort: TokenSort) {
        sortJob?.cancel()
        if (_state.value.sort == sort) return
        sortJob = viewModelScope.launch {
            commitProjection { st -> st.copy(sort = sort, snapshotNowSec = System.currentTimeMillis() / 1000L) }
            topUpIfNeeded()
        }
    }

    fun reload(showSkeleton: Boolean = false, showRefreshIndicator: Boolean = false) {
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn) return
        val cur = _state.value
        val boundFilter = cur.statusFilter
        val nowSec = System.currentTimeMillis() / 1000L

        pager.reload(
            query = cur.query,
            showSkeleton = showSkeleton,
            showRefreshIndicator = showRefreshIndicator,
            hasExistingItems = cur.rawTokens.isNotEmpty(),
            updatePaging = { transform -> _state.update { it.copy(paging = transform(it.paging)) } },
            fetchPage = { query, page ->
                val data = fetchPage(page, query)
                PageBatch(data.items, data.total)
            },
            needMore = { collected ->
                // 补页绑定发起时的筛选：筛选变了就停下，由新筛选自己决定要不要补。
                boundFilter != TokenStatusFilter.All &&
                    _state.value.statusFilter == boundFilter &&
                    filterByStatus(collected, boundFilter, nowSec).size < PAGE_SIZE
            },
            onLoaded = { loaded ->
                commitProjection { st ->
                    st.copy(
                        paging = loaded.paging,
                        loadedSiteId = site.id,
                        rawTokens = loaded.items.distinctBy { it.id },
                        selectedIds = if (loaded.queryChanged) emptySet() else st.selectedIds,
                        snapshotNowSec = System.currentTimeMillis() / 1000L,
                    )
                }
            },
            // 首屏的补页循环若因筛选变化提前停下，由新筛选在提交后补一次。追加之后不再连锁补页。
            onCommitted = ::topUpIfNeeded,
            onError = { msg, sk ->
                _state.update {
                    it.copy(
                        paging = it.paging.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = if (sk || it.rawTokens.isEmpty()) msg else it.paging.error,
                        ),
                        message = if (!sk && it.rawTokens.isNotEmpty()) UiMessage(msg) else null,
                    )
                }
            },
            fallbackError = "加载令牌列表失败",
        )
    }

    fun loadNextPage(retry: Boolean = false) {
        val cur = _state.value
        val boundFilter = cur.statusFilter

        pager.loadMore(
            paging = cur.paging,
            retry = retry,
            updatePaging = { transform -> _state.update { it.copy(paging = transform(it.paging)) } },
            fetchPage = { query, page ->
                val data = fetchPage(page, query)
                PageBatch(data.items, data.total)
            },
            needMore = { added ->
                boundFilter != TokenStatusFilter.All &&
                    _state.value.statusFilter == boundFilter &&
                    filterByStatus(added, boundFilter, _state.value.snapshotNowSec).isEmpty()
            },
            onAppended = { loaded ->
                commitProjection { st ->
                    st.copy(paging = loaded.paging, rawTokens = (st.rawTokens + loaded.items).distinctBy { it.id })
                }
            },
            fallbackError = "加载更多令牌失败",
        )
    }

    /** 后台从同一快照计算行、选中项和计数。期间有其他提交时，按最新快照重新应用本次变更。 */
    private suspend fun commitProjection(transform: (TokensState) -> TokensState) {
        while (true) {
            val start = _state.value
            val siteStatus = container.statuses.value[siteId]
            val projected = withContext(Dispatchers.Default) {
                val next = transform(start)
                val raw = next.rawTokens
                val nowSec = next.snapshotNowSec
                val tokens = applyFilterAndSort(raw, next.statusFilter, next.sort, nowSec)
                next.copy(
                    tokens = tokens,
                    items = buildTokenItems(tokens, siteStatus, nowSec, ZoneId.systemDefault()),
                    statusCounts = computeStatusCounts(raw, next.paging.totalCount, next.paging.hasMore, nowSec),
                    selectedIds = if (next.selectedIds.isEmpty()) emptySet() else {
                        reconcileSelection(next.selectedIds, tokens.mapTo(HashSet()) { it.id }, false)
                    },
                )
            }
            if (container.statuses.value[siteId] == siteStatus && _state.compareAndSet(start, projected)) return
        }
    }

    // ---- Multi-select ----

    fun startSelection(tokenId: Long) {
        _state.update {
            it.copy(
                selectedIds = setOf(tokenId),
                isSearching = false,
            )
        }
    }

    fun toggleSelection(tokenId: Long) {
        _state.update { st ->
            val next = if (tokenId in st.selectedIds) st.selectedIds - tokenId else st.selectedIds + tokenId
            st.copy(selectedIds = next)
        }
    }

    fun selectAllVisible() {
        _state.update { st ->
            st.copy(selectedIds = toggleSelectAll(st.selectedIds, st.tokens.mapTo(HashSet()) { it.id }))
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selectedIds = emptySet()) }
    }

    private fun actionableTokens(): TokensState? {
        val st = _state.value
        if (st.isBatchBusy) return null
        if (!pager.hasCurrentPage || pager.shownQuery != st.query || filterJob?.isActive == true || sortJob?.isActive == true) {
            _state.update { it.copy(message = UiMessage("令牌列表尚未更新，请刷新成功后再操作")) }
            return null
        }
        return st
    }

    fun batchSetStatus(targetStatus: Int) {
        val current = actionableTokens() ?: return
        val selectedTokens = current.tokens.filter { it.id in current.selectedIds }
        if (selectedTokens.isEmpty()) return

        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            val updatedMap = HashMap<Long, Token>()
            var failedCount = 0
            var firstFailureReason: String? = null

            for (tk in selectedTokens) {
                try {
                    val updated = apis.tokenApi.setStatus(tk.id, targetStatus)
                    updatedMap[tk.id] = updated
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failedCount++
                    if (firstFailureReason == null) {
                        firstFailureReason = translateTokenToggleError(
                            raw = e.message.orEmpty(),
                            name = tk.name.ifBlank { "#${tk.id}" },
                        ).first
                    }
                }
            }

            if (updatedMap.isNotEmpty()) {
                notifySelfTokenChange()
            }

            val okCount = updatedMap.size
            val verb = if (targetStatus == Token.STATUS_ENABLED) "启用" else "禁用"
            val summary = when {
                failedCount == 0 -> "已$verb $okCount 个令牌"
                okCount == 0 -> "批量${verb}失败：失败 $failedCount 个${firstFailureReason?.let { "（$it）" }.orEmpty()}"
                else -> "批量${verb}完成：成功 $okCount 个，失败 $failedCount 个"
            }

            commitProjection { st ->
                st.copy(
                    isBatchBusy = false,
                    selectedIds = emptySet(),
                    rawTokens = st.rawTokens.map { updatedMap[it.id] ?: it },
                    snapshotNowSec = System.currentTimeMillis() / 1000L,
                    message = UiMessage(summary),
                )
            }
            if (updatedMap.isNotEmpty()) {
                reload(showSkeleton = false)
            }
        }
    }

    /** 按每批 [COPY_BATCH_SIZE] 个请求，全部成功才复制；部分失败时保留选择并提示缺了几个。 */
    fun batchCopyKeys() {
        val current = actionableTokens() ?: return
        val ids = current.tokens.filter { it.id in current.selectedIds }.map { it.id }
        if (ids.isEmpty()) return

        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            val keys = HashMap<Long, String>(ids.size * 2)
            var firstError: String? = null
            for (chunk in ids.chunked(COPY_BATCH_SIZE)) {
                try {
                    keys.putAll(apis.tokenApi.revealKeysBatch(chunk))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (firstError == null) firstError = shortenServerMessage(e.message ?: "批量获取 Key 失败")
                }
            }
            val ordered = ids.mapNotNull { keys[it] }
            val missing = ids.size - ordered.size
            if (missing > 0) {
                val reason = firstError?.let { "（$it）" }.orEmpty()
                _state.update {
                    it.copy(
                        isBatchBusy = false,
                        message = UiMessage(
                            if (ordered.isEmpty()) "未获取到任何可用 Key$reason"
                            else "有 $missing 个令牌的 Key 未获取到，未复制$reason",
                        ),
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    isBatchBusy = false,
                    selectedIds = emptySet(),
                    clipboardCopy = ClipboardCopy(
                        label = "令牌 Keys",
                        text = ordered.joinToString("\n"),
                        message = "已复制 ${ordered.size} 个令牌的 Key（换行分隔）",
                        sensitive = true,
                    ),
                )
            }
        }
    }

    /** [targets] 是确认弹窗打开时冻结的选择；执行前与当前列表比对，已不在列表里的跳过并提示。 */
    fun batchDelete(targets: Set<Long>) {
        if (targets.isEmpty()) return
        val current = actionableTokens() ?: return
        val resolved = resolveFrozenTargets(targets, current.tokens.mapTo(HashSet()) { it.id })
        val ids = resolved.valid
        if (ids.isEmpty()) {
            _state.update { it.copy(selectedIds = emptySet(), message = UiMessage("所选令牌已不在当前列表，未删除")) }
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            try {
                val deleted = apis.tokenApi.deleteBatch(ids)
                if (deleted > 0) notifySelfTokenChange()
                val message = UiMessage(batchDeleteMessage("令牌", ids.size, deleted, resolved.stale))
                val removed = if (deleted == ids.size) ids.toSet() else emptySet()
                commitProjection { st ->
                    val done = st.copy(isBatchBusy = false, selectedIds = emptySet(), message = message)
                    // 服务端只返回数量，部分删除时等重载确认实际被删除的令牌。
                    if (removed.isEmpty()) return@commitProjection done
                    val nextRaw = st.rawTokens.filterNot { it.id in removed }
                    val removedCount = st.rawTokens.size - nextRaw.size
                    val total = (st.paging.totalCount - removedCount).coerceAtLeast(nextRaw.size.toLong())
                    done.copy(
                        paging = st.paging.copy(totalCount = total),
                        rawTokens = nextRaw,
                    )
                }
                reload(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isBatchBusy = false,
                        message = UiMessage(shortenServerMessage(e.message ?: "批量删除失败")),
                    )
                }
            }
        }
    }

    fun clearMessage(id: Long) {
        _state.update { if (it.message?.id == id) it.copy(message = null) else it }
    }

    fun clearClipboardCopy(id: Long) {
        _state.update { if (it.clipboardCopy?.id == id) it.copy(clipboardCopy = null) else it }
    }

    private suspend fun fetchPage(page: Int, query: String): TokenPage {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return apis.tokenApi.list(page = page, pageSize = PAGE_SIZE)
        }
        val looksLikeKey = trimmed.startsWith("sk-", ignoreCase = true)
        if (looksLikeKey) {
            val rawKey = trimmed.substring(3).trim()
            if (rawKey.isEmpty()) {
                return apis.tokenApi.list(page = page, pageSize = PAGE_SIZE)
            }
            val tokenPattern = if ('%' in rawKey) rawKey else "$rawKey%"
            return try {
                apis.tokenApi.search(
                    token = tokenPattern,
                    page = page,
                    pageSize = PAGE_SIZE,
                )
            } catch (e: ApiException) {
                if ('%' in tokenPattern && ("exact" in e.message.lowercase(Locale.US) || "%" in e.message)) {
                    apis.tokenApi.search(token = rawKey, page = page, pageSize = PAGE_SIZE)
                } else {
                    throw e
                }
            }
        }
        val keywordPattern = if ('%' in trimmed) trimmed else "%$trimmed%"
        return try {
            apis.tokenApi.search(
                keyword = keywordPattern,
                page = page,
                pageSize = PAGE_SIZE,
            )
        } catch (e: ApiException) {
            if ('%' in keywordPattern && ("exact" in e.message.lowercase(Locale.US) || "%" in e.message)) {
                apis.tokenApi.search(keyword = trimmed, page = page, pageSize = PAGE_SIZE)
            } else {
                throw e
            }
        }
    }

    private fun computeStatusCounts(
        raw: List<Token>,
        totalCount: Long,
        hasMore: Boolean,
        nowSec: Long,
    ): List<Int> {
        val all = if (hasMore) maxOf(totalCount.toInt(), raw.size) else raw.size
        val avail = raw.count { it.isEffectivelyEnabled(nowSec) }
        val attn = raw.count { it.needsAttention(nowSec) }
        val inact = raw.size - avail
        return listOf(all, avail, attn, inact)
    }

    private fun filterByStatus(list: List<Token>, filter: TokenStatusFilter, nowSec: Long): List<Token> =
        when (filter) {
            TokenStatusFilter.All -> list
            TokenStatusFilter.Available -> list.filter { it.isEffectivelyEnabled(nowSec) }
            TokenStatusFilter.Attention -> list.filter { it.needsAttention(nowSec) }
            TokenStatusFilter.Inactive -> list.filter { !it.isEffectivelyEnabled(nowSec) }
        }

    private fun applyFilterAndSort(
        list: List<Token>,
        filter: TokenStatusFilter,
        sort: TokenSort,
        nowSec: Long,
    ): List<Token> {
        val filtered = filterByStatus(list, filter, nowSec)
        return when (sort) {
            TokenSort.Recent -> filtered.sortedWith(
                compareByDescending<Token> { it.accessedTime }.thenByDescending { it.id },
            )
            TokenSort.Created -> filtered.sortedWith(
                compareByDescending<Token> { it.createdTime }.thenByDescending { it.id },
            )
            TokenSort.Remain -> filtered.sortedWith(
                compareBy<Token> { if (it.unlimitedQuota) Long.MAX_VALUE else it.remainQuota }
                    .thenByDescending { it.id },
            )
            TokenSort.Used -> filtered.sortedWith(
                compareByDescending<Token> { it.usedQuota }.thenByDescending { it.id },
            )
            TokenSort.Name -> filtered.sortedWith(
                compareBy<Token> { it.name.lowercase(Locale.getDefault()) }.thenByDescending { it.id },
            )
        }
    }

    private fun buildTokenItems(
        tokens: List<Token>,
        siteStatus: SiteStatus?,
        nowSec: Long,
        zone: ZoneId,
    ): List<TokenListItem> = tokens.map { tk ->
        val displayName = tk.name.ifBlank { "未命名令牌" }
        val expired = tk.isEffectivelyExpired(nowSec)
        val exhausted = tk.isEffectivelyExhausted(nowSec)
        val level = tokenStatusLevel(tk, nowSec)
        val subtitleText = when {
            expired -> "已过期"
            exhausted -> "额度用尽"
            tk.isDisabled -> "已禁用"
            else -> formatExpiryUntil(tk.expiredTime, nowSec, zone)
        }
        val quotaText = if (tk.unlimitedQuota) {
            "无限"
        } else {
            formatQuota(tk.remainQuota.coerceAtLeast(0L), siteStatus)
        }
        val isZeroQuota = !tk.unlimitedQuota && tk.remainQuota <= 0L
        val usedFraction = if (tk.unlimitedQuota) null else tk.usedFraction
        val statusWord = when (level) {
            StatusLevel.Good -> "可用"
            StatusLevel.Warn -> "需注意"
            StatusLevel.Off -> "已禁用"
            StatusLevel.Crit -> if (expired) "已过期" else "额度用尽"
            else -> tk.statusLabel
        }
        val a11y = buildString {
            append(displayName)
            append("，")
            append(statusWord)
            append("，")
            if (tk.unlimitedQuota) {
                append("无限额度")
            } else {
                append("剩余 ")
                append(quotaText)
            }
            if (subtitleText != statusWord) {
                append("，")
                append(subtitleText)
            }
        }
        TokenListItem(
            token = tk,
            displayName = displayName,
            subtitleText = subtitleText,
            quotaText = quotaText,
            isZeroQuota = isZeroQuota,
            usedFraction = usedFraction,
            level = level,
            accessibilityText = a11y,
        )
    }

    companion object {
        private const val PAGE_SIZE = 30
        /** 服务端 `/api/token/batch/keys` 单次上限，见 docs/api.md。 */
        private const val COPY_BATCH_SIZE = 100

        fun translateTokenToggleError(raw: String, name: String): Pair<String, Boolean> {
            val lower = raw.lowercase(Locale.US)
            return when {
                "expired" in lower || "过期" in raw ->
                    "「$name」已过期，需修改有效期后才能启用" to true
                "exhausted" in lower || "耗尽" in raw || "用尽" in raw ->
                    "「$name」额度已耗尽，需补充额度或设为无限后再启用" to true
                raw.isBlank() ->
                    "切换令牌状态失败" to false
                else ->
                    shortenServerMessage(raw) to false
            }
        }

        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { TokensViewModel(container, session) }
        }
    }
}
