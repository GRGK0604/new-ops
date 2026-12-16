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
import com.newapi.ops.ui.state.paging.PageBatch
import com.newapi.ops.ui.state.paging.PageSession
import com.newapi.ops.ui.state.paging.QueryDebouncer
import com.newapi.ops.ui.state.reconcileSelection
import com.newapi.ops.ui.state.resolveFrozenTargets
import com.newapi.ops.ui.state.toggleSelectAll
import com.newapi.ops.util.formatExpiryUntil
import com.newapi.ops.util.formatQuota
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
    val statuses = container.statuses
    val tokenRevision = session.tokenRevision
    val tokenHighlight = session.tokenHighlight

    /** 分页会话的查询只有搜索词；状态筛选和排序是本地投影。 */
    private val pager = PageSession<String, Token>(viewModelScope)
    private val debouncer = QueryDebouncer(viewModelScope)
    private var lastObservedRevision = -1L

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
                        if (cur.tokens === st.tokens) cur.copy(items = rebuilt) else cur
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
        debouncer.cancel()
        _state.update {
            it.copy(
                isSearching = false,
                query = "",
                statusFilter = TokenStatusFilter.All,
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

    fun setStatusFilter(filter: TokenStatusFilter) {
        if (_state.value.statusFilter == filter) return
        val nowSec = System.currentTimeMillis() / 1000L
        val zone = ZoneId.systemDefault()
        val siteStatus = container.statuses.value[siteId]
        _state.update { st ->
            val filtered = applyFilterAndSort(st.rawTokens, filter, st.sort, nowSec)
            st.copy(
                statusFilter = filter,
                tokens = filtered,
                items = buildTokenItems(filtered, siteStatus, nowSec, zone),
                statusCounts = computeStatusCounts(st.rawTokens, st.paging.totalCount, st.paging.hasMore, nowSec),
                snapshotNowSec = nowSec,
                selectedIds = emptySet(),
            )
        }
        topUpIfNeeded()
    }

    /** 本地状态筛选后不足一屏且服务端还有下一页时补页。补页绑定发起时的筛选，筛选一变就停。 */
    private fun topUpIfNeeded() {
        val st = _state.value
        if (st.statusFilter != TokenStatusFilter.All && st.tokens.size < PAGE_SIZE && st.paging.hasMore && st.paging.loadMoreError == null) {
            loadNextPage()
        }
    }

    fun setSort(sort: TokenSort) {
        if (_state.value.sort == sort) return
        val nowSec = System.currentTimeMillis() / 1000L
        val zone = ZoneId.systemDefault()
        val siteStatus = container.statuses.value[siteId]
        _state.update { st ->
            val sorted = applyFilterAndSort(st.rawTokens, st.statusFilter, sort, nowSec)
            st.copy(
                sort = sort,
                tokens = sorted,
                items = buildTokenItems(sorted, siteStatus, nowSec, zone),
                snapshotNowSec = nowSec,
            )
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
                val raw = loaded.items.distinctBy { it.id }
                commitProjection(raw, nowSec) { st, projection ->
                    st.copy(
                        paging = loaded.paging,
                        loadedSiteId = site.id,
                        rawTokens = raw,
                        tokens = projection.tokens,
                        items = projection.items,
                        selectedIds = reconcileSelection(
                            st.selectedIds,
                            projection.tokens.mapTo(HashSet()) { it.id },
                            loaded.queryChanged,
                        ),
                        statusCounts = computeStatusCounts(raw, loaded.paging.totalCount, loaded.paging.hasMore, nowSec),
                        snapshotNowSec = nowSec,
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
        val nowSec = cur.snapshotNowSec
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
                    filterByStatus(added, boundFilter, nowSec).isEmpty()
            },
            onAppended = { loaded ->
                val baseRaw = _state.value.rawTokens
                val raw = (baseRaw + loaded.items).distinctBy { it.id }
                commitProjection(raw, nowSec, requireRaw = baseRaw) { st, projection ->
                    st.copy(
                        paging = loaded.paging,
                        rawTokens = raw,
                        tokens = projection.tokens,
                        items = projection.items,
                        statusCounts = computeStatusCounts(raw, loaded.paging.totalCount, loaded.paging.hasMore, nowSec),
                    )
                }
            },
            fallbackError = "加载更多令牌失败",
        )
    }

    /** 展示投影的完整输入键：原始列表、筛选、排序、站点显示配置、时间基准。 */
    private data class TokenProjection(
        val raw: List<Token>,
        val filter: TokenStatusFilter,
        val sort: TokenSort,
        val siteStatus: SiteStatus?,
        val nowSec: Long,
        val tokens: List<Token>,
        val items: List<TokenListItem>,
    )

    private fun project(
        raw: List<Token>,
        filter: TokenStatusFilter,
        sort: TokenSort,
        siteStatus: SiteStatus?,
        nowSec: Long,
    ): TokenProjection {
        val list = applyFilterAndSort(raw, filter, sort, nowSec)
        val items = buildTokenItems(list, siteStatus, nowSec, ZoneId.systemDefault())
        return TokenProjection(raw, filter, sort, siteStatus, nowSec, list, items)
    }

    /**
     * 在后台按当前输入算投影，回到主线程后按完整输入键提交：期间筛选、排序或站点配置变了，
     * 后台结果作废，按最新输入重新算一次再提交。[requireRaw] 不为 null 时，原始列表在期间被别处替换则整个放弃。
     */
    private suspend fun commitProjection(
        raw: List<Token>,
        nowSec: Long,
        requireRaw: List<Token>? = null,
        apply: (TokensState, TokenProjection) -> TokensState,
    ) {
        val start = _state.value
        val siteStatus = container.statuses.value[siteId]
        val computed = withContext(Dispatchers.Default) {
            project(raw, start.statusFilter, start.sort, siteStatus, nowSec)
        }
        val latestStatus = container.statuses.value[siteId]
        _state.update { st ->
            if (requireRaw != null && st.rawTokens !== requireRaw) return@update st
            val projection = if (st.statusFilter == computed.filter && st.sort == computed.sort && latestStatus == computed.siteStatus) {
                computed
            } else {
                project(raw, st.statusFilter, st.sort, latestStatus, nowSec)
            }
            apply(st, projection)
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

    fun batchSetStatus(targetStatus: Int) {
        val selectedTokens = _state.value.tokens.filter { it.id in _state.value.selectedIds }
        if (selectedTokens.isEmpty() || _state.value.isBatchBusy) return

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

            val nowSec = System.currentTimeMillis() / 1000L
            val zone = ZoneId.systemDefault()
            val siteStatus = container.statuses.value[siteId]
            _state.update { st ->
                val nextRaw = st.rawTokens.map { updatedMap[it.id] ?: it }
                val nextTokens = applyFilterAndSort(nextRaw, st.statusFilter, st.sort, nowSec)
                st.copy(
                    isBatchBusy = false,
                    selectedIds = emptySet(),
                    rawTokens = nextRaw,
                    tokens = nextTokens,
                    items = buildTokenItems(nextTokens, siteStatus, nowSec, zone),
                    statusCounts = computeStatusCounts(nextRaw, st.paging.totalCount, st.paging.hasMore, nowSec),
                    snapshotNowSec = nowSec,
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
        val selectedTokens = _state.value.tokens.filter { it.id in _state.value.selectedIds }
        val ids = selectedTokens.map { it.id }
        if (ids.isEmpty() || _state.value.isBatchBusy) return

        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            val keys = HashMap<Long, String>(ids.size * 2)
            var failedBatches = 0
            var firstError: String? = null
            for (chunk in ids.chunked(COPY_BATCH_SIZE)) {
                try {
                    keys.putAll(apis.tokenApi.revealKeysBatch(chunk))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failedBatches++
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
        if (targets.isEmpty() || _state.value.isBatchBusy) return
        val resolved = resolveFrozenTargets(targets, _state.value.tokens.mapTo(HashSet()) { it.id })
        val ids = resolved.valid
        if (ids.isEmpty()) {
            _state.update { it.copy(selectedIds = emptySet(), message = UiMessage("所选令牌已不在当前列表，未删除")) }
            return
        }
        val skippedNote = if (resolved.stale > 0) "，${resolved.stale} 个已不在列表中，已跳过" else ""

        viewModelScope.launch {
            _state.update { it.copy(isBatchBusy = true) }
            try {
                val deleted = apis.tokenApi.deleteBatch(ids)
                notifySelfTokenChange()
                val removedCount = if (deleted > 0) deleted else ids.size
                _state.update { st ->
                    val nextRaw = st.rawTokens.filterNot { it.id in ids }
                    val nowSec = st.snapshotNowSec
                    val nextTokens = applyFilterAndSort(nextRaw, st.statusFilter, st.sort, nowSec)
                    st.copy(
                        isBatchBusy = false,
                        selectedIds = emptySet(),
                        rawTokens = nextRaw,
                        tokens = nextTokens,
                        items = buildTokenItems(nextTokens, container.statuses.value[siteId], nowSec, ZoneId.systemDefault()),
                        statusCounts = computeStatusCounts(nextRaw, (st.paging.totalCount - removedCount).coerceAtLeast(0L), st.paging.hasMore, nowSec),
                        message = UiMessage("已删除 $removedCount 个令牌$skippedNote"),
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
