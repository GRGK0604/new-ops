package com.newapi.ops.ui.logs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.LogFilterRequest
import com.newapi.ops.SiteSession
import com.newapi.ops.data.ApiException
import com.newapi.ops.data.AuditApiMissingException
import com.newapi.ops.data.model.AuditCategory
import com.newapi.ops.data.model.AuditLogEntry
import com.newapi.ops.data.model.AuditPage
import com.newapi.ops.data.model.AuditQueryFilter
import com.newapi.ops.data.model.AuditResult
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
    // 「管理」：审计日志（登录、账户安全、管理员操作、访问令牌）。选中时 [logType] 与消费日志的筛选暂不生效。
    val auditMode: Boolean = false,
    val auditCategory: AuditCategory? = null,
    val auditResult: AuditResult = AuditResult.All,
    val auditUsername: String = "",
    val auditSearchField: AuditSearchField = AuditSearchField.Username,
    /** 列表当前展示的是审计记录。只在首屏提交时切换，切换期间旧内容保持（占位过渡）。 */
    val showingAudit: Boolean = false,
    val auditSections: List<AuditSection> = emptyList(),
    /** 当前查询下失败的条数；没取到时为 null。 */
    val auditFailureCount: Long? = null,
    /** 管理员没有 `audit:read` 权限（`/api/audit` 返回 403），退回只看自己的记录。 */
    val auditSelfOnly: Boolean = false,
    /**
     * 服务端没有审计接口（旧版，`/api/audit` 返回 NoRoute 的 404）：「管理」改看普通日志里的 `type = 3`
     * （分类选「登录」时 `type = 7`），用普通日志的行与详情。结果筛选不可用，管理员可按用户名筛选。
     */
    val manageLegacy: Boolean = false,
    /** 列表当前展示的是旧版管理日志（`type = 3`）。和 [showingAudit] 一样只在首屏提交时切换。 */
    val showingLegacyManage: Boolean = false,
) {
    /** 「管理」走旧版普通日志接口。 */
    val legacyManageMode: Boolean
        get() = auditMode && manageLegacy

    /** 「管理」下能否按用户名筛选：管理员的全站审计视角，或旧版接口下的管理员。 */
    val canFilterAuditUser: Boolean
        get() = isAdmin && (manageLegacy || !auditSelfOnly)

    /** 旧版接口下普通用户的「管理」没有可搜的字段（管理日志没有有用的 Request ID）：不显示搜索。 */
    val canSearch: Boolean
        get() = !(legacyManageMode && !isAdmin)

    val hasExtraFilters: Boolean
        get() = if (legacyManageMode) {
            auditCategory == AuditCategory.Login || (canFilterAuditUser && auditUsername.isNotBlank())
        } else if (auditMode) {
            auditCategory != null || auditResult != AuditResult.All || (canFilterAuditUser && auditUsername.isNotBlank())
        } else {
            modelName.isNotBlank() ||
                tokenName.isNotBlank() ||
                channelId != null ||
                username.isNotBlank() ||
                logType in LogType.ExtraOptions
        }

    val hasAnyFilter: Boolean
        get() = isNonDefaultRange ||
            (!auditMode && logType != LogType.All) ||
            hasExtraFilters ||
            searchQuery.isNotBlank()

    /** 列表当前展示的内容是否为空（消费日志或审计记录，取决于 [showingAudit]）。 */
    val isListEmpty: Boolean
        get() = if (showingAudit) auditSections.isEmpty() else sections.isEmpty()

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
    /** 旧版服务端的「管理」（`type = 3`）：不取消耗统计与错误数。 */
    val legacyManage: Boolean = false,
)

/** 已提交的审计日志查询。[wantAll] 为管理员：先走 `/api/audit`，没有权限时退回 `/api/audit/self`。 */
private data class AuditPageQuery(
    val filter: AuditQueryFilter,
    val wantAll: Boolean,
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
    private val auditPager = PageSession<AuditPageQuery, AuditLogEntry>(viewModelScope)
    private val debouncer = QueryDebouncer(viewModelScope, SEARCH_DEBOUNCE_MS)

    /** 唯一原始分页快照（含版本号与详情索引）；sections 由它与最新站点显示配置共同投影得出。 */
    private var rawSnapshot = RawLogSnapshot()
    private var rawVersion = 0L
    private var nextItemSeq = 0L
    private var presentedStatus: SiteStatus? = null
    private var reprojectJob: Job? = null

    /** 审计记录的原始快照（详情反查用）与上一次投影所用的站点配置。 */
    private var auditSnapshot = AuditSnapshot()
    private var auditVersion = 0L
    private var auditPresentedStatus: SiteStatus? = null
    private var auditReprojectJob: Job? = null

    /** `/api/audit` 返回过 403：本会话内直接走 `/api/audit/self`，下拉刷新时重新尝试。 */
    private var auditForcedSelf = false

    init {
        viewModelScope.launch {
            container.statuses
                .map { it[siteId] }
                .distinctUntilChanged()
                .drop(1)
                .collect { siteStatus ->
                    scheduleReproject(siteStatus)
                    scheduleAuditReproject(siteStatus)
                }
        }
    }

    fun findEntry(key: String): LogEntry? = rawSnapshot.entryByKey[key]

    fun findAuditEntry(key: String): AuditLogEntry? = auditSnapshot.entryByKey[key]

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

    /** 站点显示配置变化时重新格式化审计行（额度调整类摘要里的金额随币种变化）。 */
    private fun scheduleAuditReproject(siteStatus: SiteStatus?) {
        auditReprojectJob?.cancel()
        val snapshot = auditSnapshot
        val version = auditVersion
        if (snapshot.entries.isEmpty()) {
            auditPresentedStatus = siteStatus
            return
        }
        auditReprojectJob = viewModelScope.launch {
            val rebuilt = withContext(Dispatchers.Default) {
                AuditSectionPresenter.merge(emptyList(), snapshot.entries, siteStatus)
            }
            if (auditVersion != version || container.statuses.value[siteId] != siteStatus) return@launch
            auditPresentedStatus = siteStatus
            _state.update { it.copy(auditSections = rebuilt) }
        }
    }

    private fun updateState(transform: (LogsState) -> LogsState) {
        _state.update { prev ->
            val next = transform(prev)
            if (
                next.searchQuery == prev.searchQuery &&
                next.searchField == prev.searchField &&
                next.auditSearchField == prev.auditSearchField &&
                next.auditMode == prev.auditMode &&
                next.manageLegacy == prev.manageLegacy &&
                next.auditCategory == prev.auditCategory &&
                next.isAdmin == prev.isAdmin &&
                next.hasAnyFilter == prev.hasAnyFilter &&
                next.emptyDescription == prev.emptyDescription
            ) {
                next
            } else {
                next.copy(
                    emptyDescription = if (next.legacyManageMode) {
                        LogQueryResolver.buildLegacyManageEmptyDescription(
                            trimmedQuery = next.searchQuery.trim(),
                            hasAnyFilter = next.hasAnyFilter,
                            login = next.auditCategory == AuditCategory.Login,
                        )
                    } else if (next.auditMode) {
                        LogQueryResolver.buildAuditEmptyDescription(
                            trimmedQuery = next.searchQuery.trim(),
                            field = next.auditSearchField,
                            hasAnyFilter = next.hasAnyFilter,
                        )
                    } else {
                        LogQueryResolver.buildEmptyDescription(
                            trimmedQuery = next.searchQuery.trim(),
                            activeField = next.searchField,
                            hasAnyFilter = next.hasAnyFilter,
                        )
                    },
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
                manageLegacy = session.auditApiMissing,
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
            val base = if (siteNeedsInit) {
                LogsState(loadedSiteId = site.id, isAdmin = site.isAdmin, manageLegacy = session.auditApiMissing)
            } else {
                st
            }
            base.copy(
                logType = LogType.All,
                auditMode = false,
                tokenName = request.tokenName.orEmpty(),
                channelId = if (site.isAdmin) request.channelId else null,
                channelName = if (site.isAdmin) resolvedChannelName else "",
                modelName = request.modelName.orEmpty(),
                username = "",
                searchQuery = "",
                searchField = LogSearchField.Model,
                auditSearchField = AuditSearchField.Username,
                isSearching = false,
            )
        }
        if (siteNeedsInit) {
            loadFilterSuggestions(site.isAdmin)
        }
        reload(showSkeleton = siteNeedsInit || _state.value.isListEmpty)
    }

    fun refresh() {
        val isAdmin = container.siteStore.getSite(siteId)?.isAdmin == true
        // 权限可能已被调整：下拉刷新时重新尝试全站审计。
        auditForcedSelf = false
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
                    auditSearchField = AuditSearchField.Username,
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
                auditSearchField = auditSearchFieldFor(st, query),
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
                    auditSearchField = auditSearchFieldFor(it, it.searchQuery),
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
        val cur = _state.value
        if (!cur.auditMode && cur.logType == type) return
        updateState { it.copy(logType = type, auditMode = false) }
        reload(showSkeleton = false)
    }

    /** 一级筛选「管理」：改看审计日志（旧版服务端改看 `type = 3` 的普通日志）。 */
    fun selectAudit() {
        if (_state.value.auditMode) return
        if (_state.value.manageLegacy && !_state.value.isAdmin) debouncer.cancel()
        updateState {
            withoutUnsupportedSearch(it.copy(auditMode = true)).let { st ->
                st.copy(auditSearchField = auditSearchFieldFor(st, st.searchQuery))
            }
        }
        reload(showSkeleton = false)
    }

    /** 旧版接口的分类只有两种：「登录」（`type = 7`）和其余操作（`null`，`type = 3`）。 */
    private fun legacyCategory(category: AuditCategory?): AuditCategory? =
        category.takeIf { it == AuditCategory.Login }

    /** 「管理」下搜索框匹配的字段。旧版接口只能按用户名查（管理日志没有 Request ID）。 */
    private fun auditSearchFieldFor(st: LogsState, query: String): AuditSearchField =
        if (st.manageLegacy) AuditSearchField.Username else LogQueryResolver.detectAuditSearchField(query, st.canFilterAuditUser)

    /** 旧版接口下普通用户的「管理」没有可搜的字段：收起搜索并清空搜索词。 */
    private fun withoutUnsupportedSearch(st: LogsState): LogsState =
        if (st.canSearch) st else st.copy(isSearching = false, searchQuery = "", searchField = LogSearchField.Model)

    /**
     * 首次发现服务端没有审计接口：本会话记住（[SiteSession.auditApiMissing]），清掉旧接口不支持的分类 / 结果筛选，
     * 按旧版接口重新加载「管理」。
     */
    private fun enterLegacyManage(showSkeleton: Boolean) {
        if (!_state.value.isAdmin) debouncer.cancel()
        updateState { cur ->
            withoutUnsupportedSearch(
                cur.copy(
                    manageLegacy = true,
                    auditCategory = legacyCategory(cur.auditCategory),
                    auditResult = AuditResult.All,
                    auditSelfOnly = false,
                    auditFailureCount = null,
                ),
            ).let { st -> st.copy(auditSearchField = auditSearchFieldFor(st, st.searchQuery)) }
        }
        reload(showSkeleton = showSkeleton)
    }

    fun clearAuditCategory() {
        if (_state.value.auditCategory == null) return
        updateState { it.copy(auditCategory = null) }
        reload(showSkeleton = false)
    }

    fun clearAuditResult() {
        if (_state.value.auditResult == AuditResult.All) return
        updateState { it.copy(auditResult = AuditResult.All) }
        reload(showSkeleton = false)
    }

    fun clearAuditUsername() {
        if (_state.value.auditUsername.isEmpty()) return
        updateState { it.copy(auditUsername = "") }
        reload(showSkeleton = false)
    }

    fun applyAuditFilterSheet(category: AuditCategory?, result: AuditResult, username: String) {
        updateState {
            it.copy(
                auditCategory = if (it.manageLegacy) legacyCategory(category) else category,
                auditResult = if (it.manageLegacy) AuditResult.All else result,
                auditUsername = if (it.canFilterAuditUser) username.trim() else "",
            )
        }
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
        if (_state.value.auditMode) {
            updateState {
                it.copy(
                    timeRange = TimeRange.OneDay,
                    customFromSec = null,
                    customToSec = null,
                    auditCategory = null,
                    auditResult = AuditResult.All,
                    auditUsername = "",
                    searchQuery = "",
                    searchField = LogSearchField.Model,
                    auditSearchField = auditSearchFieldFor(it, ""),
                    isSearching = false,
                    collapsedSections = emptySet(),
                )
            }
            reload(showSkeleton = false)
            return
        }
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
        if (_state.value.auditMode && !session.auditApiMissing) {
            reloadAudit(site.id, site.isAdmin, showSkeleton, showRefreshIndicator)
            return
        }
        // 列表交还给普通日志（含旧版服务端的「管理」）：审计那边在途的首屏 / 追加作废。
        auditPager.cancel()
        val isAdmin = site.isAdmin
        val cur = _state.value
        val (startSec, endSec) = LogQueryResolver.resolveTimeWindow(cur.timeRange, cur.customFromSec, cur.customToSec)
        val pageQuery = if (cur.auditMode) buildLegacyManageQuery(cur, isAdmin, startSec, endSec) else LogPageQuery(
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
            hasExistingItems = !cur.isListEmpty,
            updatePaging = { transform ->
                updateState { it.copy(paging = transform(it.paging), isAdmin = isAdmin) }
            },
            fetchPage = { q, page ->
                if (q.emptyWildcardOnly) {
                    fetchedStat = null
                    fetchedErrorCount = 0L
                    return@reload PageBatch(emptyList(), 0L)
                }
                if (q.legacyManage) {
                    // 管理日志没有消耗，RPM / TPM 与它无关，也没有错误记录：只取列表。
                    fetchedStat = null
                    fetchedErrorCount = 0L
                    val pageData = apis.logApi.list(isAdmin = q.isAdmin, page = page, pageSize = PAGE_SIZE, filter = q.filter)
                    return@reload PageBatch(pageData.items, pageData.total)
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
                clearAuditSnapshot()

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
                        showingAudit = false,
                        showingLegacyManage = q.legacyManage,
                        auditSections = emptyList(),
                        auditFailureCount = null,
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
                            error = if (sk || it.isListEmpty) msg else it.paging.error,
                        ),
                        message = if (!sk && !it.isListEmpty) UiMessage(msg) else null,
                    )
                }
            },
            fallbackError = "加载日志失败",
        )
    }

    fun loadNextPage(retry: Boolean = false) {
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn) return
        if (_state.value.showingAudit) {
            loadNextAuditPage(retry)
            return
        }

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

    /**
     * 旧版服务端的「管理」：`GET /api/log/?type=3`（普通用户 `/api/log/self?type=3`），分类选「登录」时 `type=7`。
     * 旧接口能用的条件只有类型、时间窗和用户名（管理员，`logs.username` 精确匹配：`rc.11` 起是操作者，更早是被操作的用户）；
     * 搜索框里的用户名优先于筛选面板里的。
     */
    private fun buildLegacyManageQuery(cur: LogsState, isAdmin: Boolean, startSec: Long?, endSec: Long?): LogPageQuery {
        val query = cur.searchQuery.trim()
        val username = if (isAdmin) query.ifEmpty { cur.auditUsername.trim() }.takeIf { it.isNotEmpty() } else null
        return LogPageQuery(
            filter = LogQueryFilter(
                type = if (cur.auditCategory == AuditCategory.Login) LogType.Login.code else LogType.Manage.code,
                startTimestamp = startSec,
                endTimestamp = endSec,
                username = username,
            ),
            isAdmin = isAdmin,
            emptyWildcardOnly = false,
            matchHint = if (isAdmin && query.isNotEmpty()) LogQueryResolver.buildAuditMatchHint(query, AuditSearchField.Username) else null,
            legacyManage = true,
        )
    }

    private fun clearAuditSnapshot() {
        auditReprojectJob?.cancel()
        auditSnapshot = AuditSnapshot()
        auditVersion++
    }

    private fun buildAuditQuery(cur: LogsState, isAdmin: Boolean): AuditPageQuery {
        val (startSec, endSec) = LogQueryResolver.resolveTimeWindow(cur.timeRange, cur.customFromSec, cur.customToSec)
        val query = cur.searchQuery.trim()
        val canFilterUser = isAdmin && !auditForcedSelf
        val field = LogQueryResolver.detectAuditSearchField(query, canFilterUser)
        val searchUser = query.takeIf { it.isNotEmpty() && field == AuditSearchField.Username }
        return AuditPageQuery(
            filter = AuditQueryFilter(
                startTimestamp = startSec,
                endTimestamp = endSec,
                category = cur.auditCategory,
                result = cur.auditResult,
                // 搜索框里的用户名优先于筛选面板里的用户名（服务端只能按一个用户名精确筛选）。
                username = if (canFilterUser) searchUser ?: cur.auditUsername.takeIf { it.isNotBlank() } else null,
                requestId = query.takeIf { it.isNotEmpty() && field == AuditSearchField.RequestId },
            ),
            wantAll = isAdmin,
            matchHint = LogQueryResolver.buildAuditMatchHint(query, field),
        )
    }

    /**
     * 管理员先走 `/api/audit`；没有 `audit:read` 权限时服务端返回 403（`router/api-router.go:330` 的
     * `RequirePermission(authz.AuditRead)`），这时退回 `/api/audit/self` 并记住，界面提示只显示自己的记录。
     */
    private suspend fun fetchAudit(q: AuditPageQuery, page: Int, pageSize: Int, filter: AuditQueryFilter = q.filter): AuditPage =
        try {
            fetchAuditOnce(q, page, pageSize, filter)
        } catch (e: AuditApiMissingException) {
            // 旧版服务端没有审计接口：本会话记住，首屏的 onError 改走 `/api/log/?type=3`。
            session.markAuditApiMissing()
            throw e
        }

    private suspend fun fetchAuditOnce(q: AuditPageQuery, page: Int, pageSize: Int, filter: AuditQueryFilter): AuditPage {
        if (q.wantAll && !auditForcedSelf) {
            try {
                return apis.logApi.listAudit(allUsers = true, page = page, pageSize = pageSize, filter = filter)
            } catch (e: ApiException) {
                if (e.httpStatus != 403) throw e
                auditForcedSelf = true
                updateState {
                    it.copy(
                        auditSelfOnly = true,
                        auditUsername = "",
                        auditSearchField = LogQueryResolver.detectAuditSearchField(it.searchQuery, canFilterUsername = false),
                    )
                }
            }
        }
        return apis.logApi.listAudit(allUsers = false, page = page, pageSize = pageSize, filter = filter.copy(username = null))
    }

    private fun reloadAudit(siteKey: String, isAdmin: Boolean, showSkeleton: Boolean, showRefreshIndicator: Boolean) {
        // 列表交给审计：消费日志那边在途的首屏 / 追加作废。
        pager.cancel()
        val cur = _state.value
        val pageQuery = buildAuditQuery(cur, isAdmin)
        var fetchedFailures: Long? = null

        auditPager.reload(
            query = pageQuery,
            showSkeleton = showSkeleton,
            showRefreshIndicator = showRefreshIndicator,
            hasExistingItems = !cur.isListEmpty,
            updatePaging = { transform ->
                updateState { it.copy(paging = transform(it.paging), isAdmin = isAdmin) }
            },
            fetchPage = { q, page ->
                val filter = q.filter
                val (pageData, failures) = coroutineScope {
                    val pageDef = async { fetchAudit(q, page, PAGE_SIZE) }
                    val failDef = async {
                        when (filter.result) {
                            AuditResult.Failure -> null
                            AuditResult.Success -> 0L
                            AuditResult.All -> runSuspendCatching {
                                fetchAudit(q, 1, 1, filter.copy(result = AuditResult.Failure)).total
                            }.getOrNull()
                        }
                    }
                    pageDef.await() to failDef.await()
                }
                fetchedFailures = if (filter.result == AuditResult.Failure) pageData.total else failures
                PageBatch(pageData.items, pageData.total)
            },
            onLoaded = { loaded ->
                val siteStatus = container.statuses.value[siteId]
                val startSeq = nextItemSeq
                val (snapshot, nextSeq, sections) = withContext(Dispatchers.Default) {
                    val (keyed, seq) = AuditSectionPresenter.index(loaded.items, startSeq)
                    val snap = AuditSnapshot(entries = keyed, entryByKey = keyed.toMap())
                    Triple(snap, seq, AuditSectionPresenter.merge(emptyList(), keyed, siteStatus))
                }
                auditReprojectJob?.cancel()
                auditSnapshot = snapshot
                auditVersion++
                nextItemSeq = nextSeq
                auditPresentedStatus = siteStatus
                // 消费日志的快照不再展示，详情索引一并释放。
                reprojectJob?.cancel()
                rawSnapshot = RawLogSnapshot(version = ++rawVersion)
                _state.update { st ->
                    st.copy(
                        paging = loaded.paging,
                        loadedSiteId = siteKey,
                        showingAudit = true,
                        auditSections = sections,
                        auditFailureCount = fetchedFailures,
                        sections = emptyList(),
                        sectionsVersion = rawSnapshot.version,
                        resultMatchHint = loaded.query.matchHint,
                    )
                }
                val latestStatus = container.statuses.value[siteId]
                if (latestStatus != siteStatus) scheduleAuditReproject(latestStatus)
            },
            onError = { msg, sk ->
                if (session.auditApiMissing && _state.value.auditMode) {
                    // 不是错误：服务端是旧版，改用普通日志接口重新加载「管理」。
                    enterLegacyManage(showSkeleton = sk)
                    return@reload
                }
                _state.update {
                    it.copy(
                        paging = it.paging.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = if (sk || it.isListEmpty) msg else it.paging.error,
                        ),
                        message = if (!sk && !it.isListEmpty) UiMessage(msg) else null,
                    )
                }
            },
            fallbackError = "加载审计日志失败",
            onCommitted = {
                // 这次按用户名筛选，但途中发现没有全站权限、退回了只看自己：按新的身份重新解析一次查询。
                if (pageQuery.filter.username != null && auditForcedSelf) reload(showSkeleton = false)
            },
        )
    }

    private fun loadNextAuditPage(retry: Boolean) {
        auditPager.loadMore(
            paging = _state.value.paging,
            retry = retry,
            updatePaging = { transform -> _state.update { it.copy(paging = transform(it.paging)) } },
            fetchPage = { q, page ->
                // 用首屏那次查询（含当时解析的时间窗）。
                val pageData = fetchAudit(q, page, PAGE_SIZE)
                PageBatch(pageData.items, pageData.total)
            },
            onAppended = { loaded ->
                val baseSnapshot = auditSnapshot
                val baseVersion = auditVersion
                val baseSections = _state.value.auditSections
                val baseStatus = auditPresentedStatus
                val siteStatus = container.statuses.value[siteId]
                val startSeq = nextItemSeq
                val (keyed, seq, merged) = withContext(Dispatchers.Default) {
                    val (k, s) = AuditSectionPresenter.index(loaded.items, startSeq)
                    val secs = if (baseStatus == siteStatus) {
                        AuditSectionPresenter.merge(baseSections, k, siteStatus)
                    } else {
                        AuditSectionPresenter.merge(emptyList(), baseSnapshot.entries + k, siteStatus)
                    }
                    Triple(k, s, secs)
                }
                // 期间快照被新一轮加载替换：丢弃这次过期追加。
                if (auditVersion != baseVersion) return@loadMore
                auditReprojectJob?.cancel()
                auditSnapshot = AuditSnapshot(
                    entries = baseSnapshot.entries + keyed,
                    entryByKey = baseSnapshot.entryByKey + keyed,
                )
                auditVersion++
                nextItemSeq = seq
                auditPresentedStatus = siteStatus
                _state.update { it.copy(paging = loaded.paging, auditSections = merged) }
                val latestStatus = container.statuses.value[siteId]
                if (latestStatus != siteStatus) scheduleAuditReproject(latestStatus)
            },
            fallbackError = "加载更多审计日志失败",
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
