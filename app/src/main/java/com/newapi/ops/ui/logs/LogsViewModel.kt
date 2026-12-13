package com.newapi.ops.ui.logs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.LogFilterRequest
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.LogEntry
import com.newapi.ops.data.model.LogQueryFilter
import com.newapi.ops.data.model.LogStat
import com.newapi.ops.data.model.LogType
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.common.PagingState
import com.newapi.ops.ui.common.TimeRange
import com.newapi.ops.ui.common.collapsedLabel
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.state.paging.PageBatch
import com.newapi.ops.ui.state.paging.PageSession
import com.newapi.ops.ui.state.paging.QueryDebouncer
import com.newapi.ops.util.runSuspendCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LogsState(
    val paging: PagingState = PagingState(),
    val loadedSiteId: String? = null,
    val isAdmin: Boolean = false,
    val sections: List<LogDaySection> = emptyList(),
    val sectionsVersion: Long = 0L,
    val collapsedSections: Set<String> = emptySet(),
    val stat: LogStat? = null,
    // 服务端返回的「近 60 秒」实时速率；本地兜底统计（Request ID 搜索）没有真实值，这时为 null。
    val liveRate: LiveRate? = null,
    val errorCount: Long = 0L,
    // Filters
    val timeRange: TimeRange = TimeRange.OneDay,
    val customFromSec: Long? = null,
    val customToSec: Long? = null,
    val logType: LogType = LogType.All,
    val modelName: String = "",
    val tokenName: String = "",
    val channelId: Long? = null,
    val channelName: String = "",
    val username: String = "",
    val searchQuery: String = "",
    // Resolved from the query (see [LogQueryResolver.detectSearchField]); there is no manual override.
    val searchField: LogSearchField = LogSearchField.Model,
    val emptyDescription: String = LogQueryResolver.DEFAULT_EMPTY_DESCRIPTION,
    // How the rows currently shown were matched ("按令牌匹配"); null when they were not searched.
    val resultMatchHint: String? = null,
    val isSearching: Boolean = false,
    // Picker suggestions
    val modelOptions: List<String> = emptyList(),
    val tokenOptions: List<String> = emptyList(),
    val channelOptions: List<ChannelOption> = emptyList(),
    val message: UiMessage? = null,
) {
    val hasExtraFilters: Boolean
        get() = modelName.isNotBlank() ||
            tokenName.isNotBlank() ||
            channelId != null ||
            username.isNotBlank() ||
            logType in LogType.ExtraOptions

    val hasAnyFilter: Boolean
        get() = isNonDefaultRange ||
            logType != LogType.All ||
            hasExtraFilters ||
            searchQuery.isNotBlank()

    val rangeChipLabel: String
        get() = timeRange.collapsedLabel(customFromSec, customToSec)

    val isNonDefaultRange: Boolean
        get() = timeRange != TimeRange.OneDay
}

/** `/api/log/stat` 的 rpm / tpm：固定统计最近 60 秒的消费日志，套用当前筛选但与所选时间范围无关。 */
data class LiveRate(
    val rpm: Long,
    val tpm: Long,
)

/**
 * 已提交的日志查询：服务端过滤条件（含解析好的时间窗）和身份。追加只用首屏这一份，
 * 不会再按界面上的最新条件或上一次成功的时间窗重建。
 */
private data class LogPageQuery(
    val filter: LogQueryFilter,
    val isAdmin: Boolean,
    val emptyWildcardOnly: Boolean,
    val matchHint: String?,
)

class LogsViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis

    private val _state = MutableStateFlow(LogsState())
    val state: StateFlow<LogsState> = _state.asStateFlow()

    val currentSite = container.siteStore.siteFlow(siteId, viewModelScope)
    val statuses = container.statuses
    val pendingLogFilter = session.pendingLogFilter

    private val pager = PageSession<LogPageQuery, LogEntry>(viewModelScope)
    private val debouncer = QueryDebouncer(viewModelScope, SEARCH_DEBOUNCE_MS)

    /** 唯一原始分页快照（含版本号与详情索引）；sections 由它与最新站点显示配置共同投影得出。 */
    private var rawSnapshot = RawLogSnapshot()
    private var rawVersion = 0L
    private var nextItemSeq = 0L
    private var presentedStatus: SiteStatus? = null
    private var reprojectJob: Job? = null

    init {
        viewModelScope.launch {
            container.statuses
                .map { it[siteId] }
                .distinctUntilChanged()
                .drop(1)
                .collect { siteStatus ->
                    scheduleReproject(siteStatus)
                }
        }
    }

    fun findEntry(key: String): LogEntry? = rawSnapshot.entryByKey[key]

    private fun scheduleReproject(siteStatus: SiteStatus?) {
        reprojectJob?.cancel()
        val snapshot = rawSnapshot
        if (snapshot.isEmpty) {
            presentedStatus = siteStatus
            return
        }
        reprojectJob = viewModelScope.launch {
            val rebuilt = withContext(Dispatchers.Default) {
                LogSectionPresenter.presentAll(snapshot, siteStatus)
            }
            if (rawSnapshot.version != snapshot.version || container.statuses.value[siteId] != siteStatus) {
                return@launch
            }
            presentedStatus = siteStatus
            _state.update { cur ->
                if (cur.sectionsVersion == snapshot.version) {
                    cur.copy(sections = rebuilt)
                } else {
                    cur
                }
            }
        }
    }

    private fun updateState(transform: (LogsState) -> LogsState) {
        _state.update { prev ->
            val next = transform(prev)
            if (
                next.searchQuery == prev.searchQuery &&
                next.searchField == prev.searchField &&
                next.isAdmin == prev.isAdmin &&
                next.hasAnyFilter == prev.hasAnyFilter &&
                next.emptyDescription == prev.emptyDescription
            ) {
                next
            } else {
                next.copy(
                    emptyDescription = LogQueryResolver.buildEmptyDescription(
                        trimmedQuery = next.searchQuery.trim(),
                        activeField = next.searchField,
                        hasAnyFilter = next.hasAnyFilter,
                    ),
                )
            }
        }
    }

    /** 首次进入：初始化本站点的筛选与首屏。已加载过则什么都不做。 */
    fun ensureLoaded() {
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn) return
        if (_state.value.loadedSiteId == site.id) return
        updateState {
            LogsState(
                loadedSiteId = site.id,
                isAdmin = site.isAdmin,
            )
        }
        loadFilterSuggestions(site.isAdmin)
        reload(showSkeleton = true)
    }

    fun applyPendingFilter(request: LogFilterRequest) {
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn) return
        session.consumeLogFilter(request.id)
        debouncer.cancel()

        val resolvedChannelName = request.channelName?.takeIf { it.isNotBlank() }
            ?: request.channelId?.let { id ->
                _state.value.channelOptions.firstOrNull { it.id == id }?.name.orEmpty()
            }.orEmpty()

        val siteNeedsInit = _state.value.loadedSiteId != site.id
        updateState { st ->
            val base = if (siteNeedsInit) LogsState(loadedSiteId = site.id, isAdmin = site.isAdmin) else st
            base.copy(
                logType = LogType.All,
                tokenName = request.tokenName.orEmpty(),
                channelId = if (site.isAdmin) request.channelId else null,
                channelName = if (site.isAdmin) resolvedChannelName else "",
                modelName = request.modelName.orEmpty(),
                username = "",
                searchQuery = "",
                searchField = LogSearchField.Model,
                isSearching = false,
            )
        }
        if (siteNeedsInit) {
            loadFilterSuggestions(site.isAdmin)
        }
        reload(showSkeleton = siteNeedsInit || rawSnapshot.isEmpty)
    }

    fun refresh() {
        val isAdmin = container.siteStore.getSite(siteId)?.isAdmin == true
        loadFilterSuggestions(isAdmin)
        reload(showSkeleton = false, showRefreshIndicator = true)
    }

    fun setSearching(open: Boolean) {
        if (!open) {
            val hadQuery = _state.value.searchQuery.isNotBlank()
            val hadPendingSearch = debouncer.isPending
            debouncer.cancel()
            updateState {
                it.copy(
                    isSearching = false,
                    searchQuery = "",
                    searchField = LogSearchField.Model,
                )
            }
            if (hadQuery || hadPendingSearch) {
                reload(showSkeleton = false)
            }
        } else {
            updateState { it.copy(isSearching = true) }
        }
    }

    fun updateSearchQuery(query: String) {
        updateState { st ->
            st.copy(
                searchQuery = query,
                searchField = LogQueryResolver.detectSearchField(query, st.isAdmin, st.tokenOptions, st.modelOptions),
            )
        }
        debouncer.schedule { reload(showSkeleton = false) }
    }

    fun toggleSection(key: String) {
        _state.update { st ->
            val next = if (key in st.collapsedSections) st.collapsedSections - key else st.collapsedSections + key
            st.copy(collapsedSections = next)
        }
    }

    fun submitSearch() {
        debouncer.commitNow {
            // Token names may have arrived since the last keystroke: resolve again before querying.
            updateState {
                it.copy(
                    searchField = LogQueryResolver.detectSearchField(
                        it.searchQuery,
                        it.isAdmin,
                        it.tokenOptions,
                        it.modelOptions,
                    ),
                )
            }
            reload(showSkeleton = false)
        }
    }

    fun selectTimeRange(range: TimeRange) {
        if (range == TimeRange.Custom) return
        if (_state.value.timeRange == range) return
        updateState { it.copy(timeRange = range) }
        reload(showSkeleton = false)
    }

    fun applyCustomRange(fromSec: Long, toSec: Long) {
        updateState {
            it.copy(
                timeRange = TimeRange.Custom,
                customFromSec = fromSec,
                customToSec = toSec,
            )
        }
        reload(showSkeleton = false)
    }

    fun setLogType(type: LogType) {
        if (_state.value.logType == type) return
        updateState { it.copy(logType = type) }
        reload(showSkeleton = false)
    }

    fun clearTokenFilter() {
        if (_state.value.tokenName.isEmpty()) return
        updateState { it.copy(tokenName = "") }
        reload(showSkeleton = false)
    }

    fun clearModelFilter() {
        if (_state.value.modelName.isEmpty()) return
        updateState { it.copy(modelName = "") }
        reload(showSkeleton = false)
    }

    fun clearChannelFilter() {
        if (_state.value.channelId == null) return
        updateState { it.copy(channelId = null, channelName = "") }
        reload(showSkeleton = false)
    }

    fun clearUsernameFilter() {
        if (_state.value.username.isEmpty()) return
        updateState { it.copy(username = "") }
        reload(showSkeleton = false)
    }

    fun applyFilterSheet(
        logType: LogType,
        modelName: String,
        tokenName: String,
        channelId: Long?,
        username: String,
    ) {
        val chName = channelId?.let { id ->
            _state.value.channelOptions.firstOrNull { it.id == id }?.name.orEmpty()
        }.orEmpty()
        updateState {
            it.copy(
                logType = logType,
                modelName = modelName.trim(),
                tokenName = tokenName.trim(),
                channelId = if (it.isAdmin) channelId else null,
                channelName = if (it.isAdmin) chName else "",
                username = if (it.isAdmin) username.trim() else "",
            )
        }
        reload(showSkeleton = false)
    }

    fun resetFilters() {
        debouncer.cancel()
        updateState {
            it.copy(
                timeRange = TimeRange.OneDay,
                customFromSec = null,
                customToSec = null,
                logType = LogType.All,
                modelName = "",
                tokenName = "",
                channelId = null,
                channelName = "",
                username = "",
                searchQuery = "",
                searchField = LogSearchField.Model,
                isSearching = false,
                collapsedSections = emptySet(),
            )
        }
        reload(showSkeleton = false)
    }

    fun reload(showSkeleton: Boolean = false, showRefreshIndicator: Boolean = false) {
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn) return
        val isAdmin = site.isAdmin
        val cur = _state.value
        val (startSec, endSec) = LogQueryResolver.resolveTimeWindow(cur.timeRange, cur.customFromSec, cur.customToSec)
        val pageQuery = LogPageQuery(
            filter = LogQueryResolver.buildQueryFilter(
                logType = cur.logType,
                modelNameFilter = cur.modelName,
                tokenNameFilter = cur.tokenName,
                channelIdFilter = cur.channelId,
                usernameFilter = cur.username,
                searchQuery = cur.searchQuery,
                searchField = cur.searchField,
                tokenOptions = cur.tokenOptions,
                startSec = startSec,
                endSec = endSec,
                isAdmin = isAdmin,
            ),
            isAdmin = isAdmin,
            emptyWildcardOnly = LogQueryResolver.isEmptyWildcardModelSearch(cur.searchQuery, cur.searchField),
            matchHint = LogQueryResolver.buildMatchHint(cur.searchQuery, cur.searchField),
        )
        var fetchedStat: LogStat? = null
        var fetchedErrorCount = 0L

        pager.reload(
            query = pageQuery,
            showSkeleton = showSkeleton,
            showRefreshIndicator = showRefreshIndicator,
            hasExistingItems = rawSnapshot.isNotEmpty,
            updatePaging = { transform ->
                updateState { it.copy(paging = transform(it.paging), isAdmin = isAdmin) }
            },
            fetchPage = { q, page ->
                if (q.emptyWildcardOnly) {
                    fetchedStat = null
                    fetchedErrorCount = 0L
                    return@reload PageBatch(emptyList(), 0L)
                }
                val filter = q.filter
                val (pageData, stat, errCount) = coroutineScope {
                    val pageDef = async {
                        apis.logApi.list(isAdmin = q.isAdmin, page = page, pageSize = PAGE_SIZE, filter = filter)
                    }
                    val statDef = async {
                        if (filter.requestId != null) null
                        else runSuspendCatching { apis.logApi.getStat(isAdmin = q.isAdmin, filter = filter) }.getOrNull()
                    }
                    val errDef = async {
                        when {
                            filter.type == LogType.Error.code -> null
                            filter.type == LogType.All.code && filter.requestId == null ->
                                runSuspendCatching {
                                    apis.logApi.list(
                                        isAdmin = q.isAdmin,
                                        page = 1,
                                        pageSize = 1,
                                        filter = filter.copy(type = LogType.Error.code),
                                    ).total
                                }.getOrNull()
                            else -> 0L
                        }
                    }
                    Triple(pageDef.await(), statDef.await(), errDef.await())
                }
                fetchedStat = stat
                fetchedErrorCount = when {
                    filter.type == LogType.Error.code -> pageData.total
                    errCount != null -> errCount
                    else -> pageData.items.count { it.isError }.toLong()
                }
                PageBatch(pageData.items, pageData.total)
            },
            onLoaded = { loaded ->
                val q = loaded.query
                val items = loaded.items
                val siteStatus = container.statuses.value[siteId]
                val startSeq = nextItemSeq
                val nextVersion = ++rawVersion
                val (snapshot, nextSeq, sections) = withContext(Dispatchers.Default) {
                    val batch = LogSectionPresenter.indexBatch(items, startSeq)
                    val snap = RawLogSnapshot(
                        version = nextVersion,
                        isAdmin = q.isAdmin,
                        entries = batch.entries,
                        entryByKey = batch.entryByKey,
                    )
                    Triple(snap, batch.nextSeq, LogSectionPresenter.presentAll(snap, siteStatus))
                }
                reprojectJob?.cancel()
                rawSnapshot = snapshot
                nextItemSeq = nextSeq
                presentedStatus = siteStatus

                val effectiveStat = fetchedStat ?: if (q.filter.requestId != null && !loaded.paging.hasMore) {
                    LogStat(quota = items.sumOf { if (it.isError) 0L else it.quota }, rpm = 0L, tpm = 0L)
                } else {
                    null
                }
                _state.update { st ->
                    val mergedModels = (st.modelOptions + items.map { it.modelName }.filter { it.isNotBlank() }).distinct().sorted()
                    val mergedTokens = (st.tokenOptions + items.map { it.tokenName }.filter { it.isNotBlank() }).distinct().sorted()
                    st.copy(
                        paging = loaded.paging,
                        loadedSiteId = site.id,
                        sections = sections,
                        sectionsVersion = snapshot.version,
                        stat = effectiveStat,
                        liveRate = fetchedStat?.let { LiveRate(rpm = it.rpm, tpm = it.tpm) },
                        errorCount = fetchedErrorCount,
                        resultMatchHint = q.matchHint,
                        modelOptions = mergedModels,
                        tokenOptions = mergedTokens,
                    )
                }
                val latestStatus = container.statuses.value[siteId]
                if (latestStatus != siteStatus) {
                    scheduleReproject(latestStatus)
                }
            },
            onError = { msg, sk ->
                _state.update {
                    it.copy(
                        paging = it.paging.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = if (sk || it.sections.isEmpty()) msg else it.paging.error,
                        ),
                        message = if (!sk && it.sections.isNotEmpty()) UiMessage(msg) else null,
                    )
                }
            },
            fallbackError = "加载日志失败",
        )
    }

    fun loadNextPage(retry: Boolean = false) {
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn) return

        pager.loadMore(
            paging = _state.value.paging,
            retry = retry,
            updatePaging = { transform -> _state.update { it.copy(paging = transform(it.paging)) } },
            fetchPage = { q, page ->
                // 用首屏那次查询（含当时解析的时间窗），不按界面上的最新条件重建。
                val pageData = apis.logApi.list(isAdmin = q.isAdmin, page = page, pageSize = PAGE_SIZE, filter = q.filter)
                PageBatch(pageData.items, pageData.total)
            },
            onAppended = { loaded ->
                val baseSnapshot = rawSnapshot
                val baseSections = _state.value.sections
                val baseSectionsVersion = _state.value.sectionsVersion
                val baseStatus = presentedStatus
                val startSeq = nextItemSeq
                val siteStatus = container.statuses.value[siteId]

                val (batch, mergedSections) = withContext(Dispatchers.Default) {
                    val b = LogSectionPresenter.indexBatch(loaded.items, startSeq)
                    val secs = if (baseStatus == siteStatus && baseSectionsVersion == baseSnapshot.version) {
                        LogSectionPresenter.mergeIndexed(
                            existing = baseSections,
                            incoming = b.entries,
                            isAdmin = loaded.query.isAdmin,
                            siteStatus = siteStatus,
                        )
                    } else {
                        LogSectionPresenter.presentAll(
                            snapshot = RawLogSnapshot(
                                version = baseSnapshot.version,
                                isAdmin = loaded.query.isAdmin,
                                entries = baseSnapshot.entries + b.entries,
                                entryByKey = emptyMap(),
                            ),
                            siteStatus = siteStatus,
                        )
                    }
                    b to secs
                }

                // 期间如果原始快照已经被新一轮 reload 替换，直接丢弃这次过期追加。
                if (rawSnapshot.version != baseSnapshot.version) return@loadMore
                reprojectJob?.cancel()
                val nextSnapshot = RawLogSnapshot(
                    version = ++rawVersion,
                    isAdmin = loaded.query.isAdmin,
                    entries = baseSnapshot.entries + batch.entries,
                    entryByKey = baseSnapshot.entryByKey + batch.entryByKey,
                )
                rawSnapshot = nextSnapshot
                nextItemSeq = batch.nextSeq
                presentedStatus = siteStatus
                _state.update { st ->
                    st.copy(
                        paging = loaded.paging,
                        sections = mergedSections,
                        sectionsVersion = nextSnapshot.version,
                    )
                }
                val latestStatus = container.statuses.value[siteId]
                if (latestStatus != siteStatus) {
                    scheduleReproject(latestStatus)
                }
            },
            fallbackError = "加载更多日志失败",
        )
    }

    fun clearMessage(id: Long) {
        _state.update { if (it.message?.id == id) it.copy(message = null) else it }
    }

    private fun loadFilterSuggestions(isAdmin: Boolean) {
        viewModelScope.launch {
            val (models, tokens, channels) = coroutineScope {
                val modelsDef = async {
                    val userModels = runSuspendCatching { apis.tokenApi.getUserModels() }.getOrDefault(emptyList())
                    val adminModels = if (isAdmin) {
                        runSuspendCatching { apis.channelApi.getEnabledModels() }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                    (userModels + adminModels).distinct().sorted()
                }
                val tokensDef = async {
                    runSuspendCatching { apis.tokenApi.list(page = 1, pageSize = 50).items }
                        .getOrDefault(emptyList())
                        .map { it.name }
                        .filter { it.isNotBlank() }
                        .distinct()
                        .sorted()
                }
                val channelsDef = async {
                    if (isAdmin) {
                        runSuspendCatching { apis.channelApi.list(page = 1, pageSize = 100).items }
                            .getOrDefault(emptyList())
                            .map { ChannelOption(id = it.id, name = it.name.ifBlank { "渠道 #${it.id}" }) }
                    } else {
                        emptyList()
                    }
                }
                Triple(modelsDef.await(), tokensDef.await(), channelsDef.await())
            }

            _state.update { st ->
                val resolvedName = if (st.channelId != null && st.channelName.isBlank()) {
                    channels.firstOrNull { it.id == st.channelId }?.name.orEmpty()
                } else {
                    st.channelName
                }
                st.copy(
                    modelOptions = (st.modelOptions + models).distinct().sorted(),
                    tokenOptions = (st.tokenOptions + tokens).distinct().sorted(),
                    channelOptions = channels,
                    channelName = resolvedName,
                )
            }
        }
    }

    companion object {
        /** Server maximum (`common/page_info.go` caps page_size at 100). */
        private const val PAGE_SIZE = 100
        private const val SEARCH_DEBOUNCE_MS = 280L

        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { LogsViewModel(container, session) }
        }
    }
}
