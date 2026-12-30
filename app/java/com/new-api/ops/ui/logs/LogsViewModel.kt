package com.newapi.ops.ui.logs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.LogFilterRequest
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.AuditCategory
import com.newapi.ops.data.model.AuditResult
import com.newapi.ops.data.model.LogType
import com.newapi.ops.ui.common.TimeRange
import com.newapi.ops.ui.state.paging.QueryDebouncer
import com.newapi.ops.util.runSuspendCatching
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class LogsViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis

    private val _state = MutableStateFlow(
        TimeRange.fromStoredLogDefault(container.uiPreferences.defaultLogRange.value).let { initial ->
            LogsState(timeRange = initial, defaultTimeRange = initial)
        },
    )
    val state: StateFlow<LogsState> = _state.asStateFlow()

    val statuses = container.statuses
    val pendingLogFilter = session.pendingLogFilter

    private val pages = LogPages(container, session, _state, viewModelScope, ::updateState, ::enterLegacyManage)
    fun findEntry(key: String) = pages.findEntry(key)
    fun findAuditEntry(key: String) = pages.findAuditEntry(key)
    fun reload(showSkeleton: Boolean = false, showRefreshIndicator: Boolean = false) =
        pages.reload(showSkeleton, showRefreshIndicator)

    fun loadNextPage(retry: Boolean = false) = pages.loadNextPage(retry)

    private val debouncer = QueryDebouncer(viewModelScope, SEARCH_DEBOUNCE_MS)
    private var initialized = false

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
        if (initialized) return
        initialized = true
        updateState {
            it.copy(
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

        val resolvedChannelName = request.channelId?.let { id ->
            _state.value.channelOptions.firstOrNull { it.id == id }?.name.orEmpty()
        }.orEmpty()

        val needsInit = !initialized
        initialized = true
        updateState { st ->
            val base = if (needsInit) {
                st.copy(isAdmin = site.isAdmin, manageLegacy = session.auditApiMissing)
            } else {
                st
            }
            base.copy(
                logType = LogType.All,
                auditMode = false,
                tokenName = request.tokenName.orEmpty(),
                channelId = if (site.isAdmin) request.channelId else null,
                channelName = if (site.isAdmin) resolvedChannelName else "",
                modelName = "",
                username = "",
                searchQuery = "",
                searchField = LogSearchField.Model,
                auditSearchField = AuditSearchField.Username,
                isSearching = false,
            )
        }
        if (needsInit) {
            loadFilterSuggestions(site.isAdmin)
        }
        reload(showSkeleton = needsInit || _state.value.isListEmpty)
    }

    fun refresh() {
        val isAdmin = container.siteStore.getSite(siteId)?.isAdmin == true
        // 权限可能已被调整：下拉刷新时重新尝试全站审计。
        pages.retryAllSite()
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

    /** 「管理」下搜索框匹配的字段（与首屏提交时的重算共用同一套规则）。 */
    private fun auditSearchFieldFor(st: LogsState, query: String): AuditSearchField =
        auditSearchFieldForState(st, query)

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

    /** 筛选弹层的「查看结果」。令牌筛选不在弹层里，保持原样（见 [LogFilterSheet]）。 */
    fun applyFilterSheet(
        logType: LogType,
        modelName: String,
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
                    timeRange = it.defaultTimeRange,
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
                timeRange = it.defaultTimeRange,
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
        private const val SEARCH_DEBOUNCE_MS = 280L

        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { LogsViewModel(container, session) }
        }
    }
}
