package com.newapi.ops.ui.logs

import kotlinx.coroutines.CoroutineScope
import com.newapi.ops.ui.state.paging.PageLoaded
import androidx.lifecycle.viewModelScope
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.AuditApiMissingException
import com.newapi.ops.data.model.AuditLogEntry
import com.newapi.ops.data.model.LogEntry
import com.newapi.ops.data.model.LogStat
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.state.paging.PageBatch
import com.newapi.ops.ui.state.paging.PageSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class LogPages(
    private val container: AppContainer,
    private val session: SiteSession,
    private val _state: MutableStateFlow<LogsState>,
    private val viewModelScope: CoroutineScope,
    private val updateState: ((LogsState) -> LogsState) -> Unit,
    private val enterLegacyManage: (Boolean) -> Unit,
) {
    private val siteId = session.siteId
    private val apis = session.apis
    fun retryAllSite() = auditLoader.retryAllSite()

    private val pager = PageSession<LogPageQuery, LogEntry>(viewModelScope)
    private val auditPager = PageSession<AuditPageQuery, AuditLogEntry>(viewModelScope)
    /** 审计请求协调：实际范围随结果返回，只在首屏成功时提交到界面。 */
    private val auditLoader = AuditLogLoader { allUsers, page, pageSize, filter ->
        try {
            apis.logApi.listAudit(allUsers = allUsers, page = page, pageSize = pageSize, filter = filter)
        } catch (e: AuditApiMissingException) {
            // 旧版服务端没有审计接口：本会话记住，首屏的 onError 改走 /api/log/?type=3。
            session.markAuditApiMissing()
            throw e
        }
    }
    /** 唯一原始分页快照（含版本号与详情索引）；sections 由它与最新站点显示配置共同投影得出。 */
    private var rawSnapshot = RawLogSnapshot()
    private var presentedStatus: SiteStatus? = null
    private var reprojectJob: Job? = null

    /** 审计记录的原始快照（详情反查用）与上一次投影所用的站点配置。 */
    private var auditSnapshot = AuditSnapshot()
    private var auditVersion = 0L
    private var auditPresentedStatus: SiteStatus? = null
    private var auditReprojectJob: Job? = null

    /** 当前展示的审计列表（最近一次成功首屏）实际用的范围；追加前核对，失败不覆盖。 */
    private var auditShownScope: AuditScope? = null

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

    fun reload(showSkeleton: Boolean = false, showRefreshIndicator: Boolean = false) {
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn) return
        if (_state.value.auditMode && !session.auditApiMissing) {
            reloadAudit(site.isAdmin, showSkeleton, showRefreshIndicator)
            return
        }
        // 列表交还给普通日志（含旧版服务端的「管理」）：审计那边在途的首屏 / 追加作废。
        auditPager.cancel()
        auditShownScope = null
        val isAdmin = site.isAdmin
        val cur = _state.value
        val pageQuery = buildLogQuery(cur, isAdmin)
        var stat: LogStat? = null
        var errors: Long? = null

        pager.reload(
            query = pageQuery,
            showSkeleton = showSkeleton,
            showRefreshIndicator = showRefreshIndicator,
            hasExistingItems = !cur.isListEmpty,
            updatePaging = { transform ->
                updateState { it.copy(paging = transform(it.paging), isAdmin = isAdmin) }
            },
            fetchPage = { q, page ->
                val first = apis.logApi.loadLogSummary(q, page, PAGE_SIZE)
                stat = first.stat
                errors = first.errors
                first.batch
            },
            onLoaded = { loaded -> commitLogs(loaded, stat, errors) },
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

    private suspend fun commitLogs(
        loaded: PageLoaded<LogPageQuery, LogEntry>,
        fetchedStat: LogStat?,
        fetchedErrorCount: Long?,
    ) {
        val q = loaded.query
        val items = loaded.items
        val siteStatus = container.statuses.value[siteId]
        val nextVersion = rawSnapshot.version + 1
        val (snapshot, sections, errorCount) = withContext(Dispatchers.Default) {
            val batch = LogSectionPresenter.indexBatch(items, q.isAdmin)
            val snap = RawLogSnapshot(
                version = nextVersion,
                isAdmin = q.isAdmin,
                entries = batch.entries,
                entryByKey = batch.entryByKey,
            )
            val projected = LogSectionPresenter.presentAll(snap, siteStatus)
            Triple(snap, projected, snap.resolveErrorCount(fetchedErrorCount, loaded.paging))
        }
        reprojectJob?.cancel()
        rawSnapshot = snapshot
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
                sections = sections,
                sectionsVersion = snapshot.version,
                showingAudit = false,
                showingLegacyManage = q.legacyManage,
                auditSections = emptyList(),
                auditFailureCount = null,
                stat = effectiveStat,
                liveRate = fetchedStat?.let { LiveRate(rpm = it.rpm, tpm = it.tpm) },
                errorCount = errorCount,
                resultMatchHint = q.matchHint,
                modelOptions = mergedModels,
                tokenOptions = mergedTokens,
            )
        }
        val latestStatus = container.statuses.value[siteId]
        if (latestStatus != siteStatus) {
            scheduleReproject(latestStatus)
        }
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
                val knownErrorCount = _state.value.errorCount
                val siteStatus = container.statuses.value[siteId]

                val (nextSnapshot, mergedSections, errorCount) = withContext(Dispatchers.Default) {
                    val batch = LogSectionPresenter.indexBatch(loaded.items, loaded.query.isAdmin, baseSnapshot.entryByKey.keys)
                    val snapshot = baseSnapshot.copy(
                        version = baseSnapshot.version + 1,
                        entries = baseSnapshot.entries + batch.entries,
                        entryByKey = baseSnapshot.entryByKey + batch.entryByKey,
                    )
                    val secs = if (baseStatus == siteStatus && baseSectionsVersion == baseSnapshot.version) {
                        LogSectionPresenter.mergeIndexed(
                            existing = baseSections,
                            incoming = batch.entries,
                            isAdmin = loaded.query.isAdmin,
                            siteStatus = siteStatus,
                        )
                    } else {
                        LogSectionPresenter.presentAll(snapshot, siteStatus)
                    }
                    Triple(snapshot, secs, snapshot.resolveErrorCount(knownErrorCount, loaded.paging))
                }

                // 期间如果原始快照已经被新一轮 reload 替换，直接丢弃这次过期追加。
                if (rawSnapshot.version != baseSnapshot.version) return@loadMore
                reprojectJob?.cancel()
                rawSnapshot = nextSnapshot
                presentedStatus = siteStatus
                _state.update { st ->
                    st.copy(
                        paging = loaded.paging,
                        sections = mergedSections,
                        sectionsVersion = nextSnapshot.version,
                        errorCount = errorCount,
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
    private fun clearAuditSnapshot() {
        auditReprojectJob?.cancel()
        auditSnapshot = AuditSnapshot()
        auditVersion++
    }

    private fun reloadAudit(isAdmin: Boolean, showSkeleton: Boolean, showRefreshIndicator: Boolean) {
        // 列表交给审计：消费日志那边在途的首屏 / 追加作废。
        pager.cancel()
        val cur = _state.value
        val pageQuery = buildAuditQuery(cur, isAdmin, auditLoader.forcedSelf)
        // 首屏主列表的实际范围与失败条数；只有成功时才能在 onLoaded 提交。
        var firstPage: AuditFirstPage? = null

        auditPager.reload(
            query = pageQuery,
            showSkeleton = showSkeleton,
            showRefreshIndicator = showRefreshIndicator,
            hasExistingItems = !cur.isListEmpty,
            updatePaging = { transform ->
                updateState { it.copy(paging = transform(it.paging), isAdmin = isAdmin) }
            },
            fetchPage = { q, _ ->
                // 审计只取首屏一页（needMore 默认 false），失败计数也只跟首屏有关。
                val loaded = auditLoader.loadFirstPage(
                    wantAll = q.wantAll,
                    pageSize = PAGE_SIZE,
                    filter = q.filter,
                )
                firstPage = loaded
                PageBatch(loaded.page.items, loaded.page.total)
            },
            onLoaded = { loaded -> commitAuditPage(loaded, firstPage) },
            onError = { msg, sk -> handleAuditReloadError(msg, sk) },
            fallbackError = "加载审计日志失败",
            onCommitted = {
                // 这次查询带了用户名，但实际退回了只看自己：按新的身份重新解析一次查询。
                if (pageQuery.filter.username != null && firstPage?.scope == AuditScope.Self) {
                    reload(showSkeleton = false)
                }
            },
        )
    }

    private suspend fun commitAuditPage(
        loaded: PageLoaded<AuditPageQuery, AuditLogEntry>,
        firstPage: AuditFirstPage?,
    ) {
        val siteStatus = container.statuses.value[siteId]
        val actualScope = firstPage?.scope
        val (snapshot, sections) = withContext(Dispatchers.Default) {
            val keyed = AuditSectionPresenter.index(loaded.items)
            val snap = AuditSnapshot(entries = keyed, entryByKey = keyed.toMap())
            snap to AuditSectionPresenter.merge(emptyList(), keyed, siteStatus)
        }
        auditReprojectJob?.cancel()
        auditSnapshot = snapshot
        auditVersion++
        auditPresentedStatus = siteStatus
        auditShownScope = actualScope
        reprojectJob?.cancel()
        rawSnapshot = RawLogSnapshot(version = rawSnapshot.version + 1)
        updateState { st ->
            AuditScopeSync.apply(st, actualScope).copy(
                paging = loaded.paging,
                showingAudit = true,
                auditSections = sections,
                auditFailureCount = firstPage?.failureCount,
                sections = emptyList(),
                sectionsVersion = rawSnapshot.version,
                resultMatchHint = loaded.query.matchHint,
            )
        }
        val latestStatus = container.statuses.value[siteId]
        if (latestStatus != siteStatus) scheduleAuditReproject(latestStatus)
    }

    private fun handleAuditReloadError(message: String, showSkeleton: Boolean) {
        if (session.auditApiMissing && _state.value.auditMode) {
            enterLegacyManage(showSkeleton)
            return
        }
        _state.update {
            AuditScopeSync.apply(it, null).copy(
                paging = it.paging.copy(
                    isLoading = false,
                    isRefreshing = false,
                    error = if (showSkeleton || it.isListEmpty) message else it.paging.error,
                ),
                message = if (!showSkeleton && !it.isListEmpty) UiMessage(message) else null,
            )
        }
    }

    private fun loadNextAuditPage(retry: Boolean) {
        var scopeChanged = false
        auditPager.loadMore(
            paging = _state.value.paging,
            retry = retry,
            updatePaging = { transform -> _state.update { it.copy(paging = transform(it.paging)) } },
            fetchPage = { q, page ->
                // 用首屏那次查询（含当时解析的时间窗）；实际范围必须与首屏一致。
                val loaded = auditLoader.loadPage(q.wantAll, page, PAGE_SIZE, q.filter)
                if (auditLoader.canAppend(auditShownScope, loaded)) {
                    PageBatch(loaded.page.items, loaded.page.total)
                } else {
                    // 权限在翻页途中变化：这一页是另一范围，不能拼进当前列表。
                    scopeChanged = true
                    PageBatch(emptyList(), loaded.page.total)
                }
            },
            onAppended = { loaded ->
                if (scopeChanged) {
                    // 作废这次追加，按新的实际范围重载首屏，不能混合 All 与 Self 分页。
                    scopeChanged = false
                    reload(showSkeleton = false)
                    return@loadMore
                }
                val baseSnapshot = auditSnapshot
                val baseVersion = auditVersion
                val baseSections = _state.value.auditSections
                val baseStatus = auditPresentedStatus
                val siteStatus = container.statuses.value[siteId]
                val (nextSnapshot, merged) = withContext(Dispatchers.Default) {
                    val keyed = AuditSectionPresenter.index(loaded.items, baseSnapshot.entryByKey.keys)
                    val snapshot = AuditSnapshot(
                        entries = baseSnapshot.entries + keyed,
                        entryByKey = baseSnapshot.entryByKey + keyed,
                    )
                    val sections = if (baseStatus == siteStatus) {
                        AuditSectionPresenter.merge(baseSections, keyed, siteStatus)
                    } else {
                        AuditSectionPresenter.merge(emptyList(), snapshot.entries, siteStatus)
                    }
                    snapshot to sections
                }
                // 期间快照被新一轮加载替换：丢弃这次过期追加。
                if (auditVersion != baseVersion) return@loadMore
                auditReprojectJob?.cancel()
                auditSnapshot = nextSnapshot
                auditVersion++
                auditPresentedStatus = siteStatus
                _state.update { it.copy(paging = loaded.paging, auditSections = merged) }
                val latestStatus = container.statuses.value[siteId]
                if (latestStatus != siteStatus) scheduleAuditReproject(latestStatus)
            },
            fallbackError = "加载更多审计日志失败",
        )
    }

    private companion object {
        /** Server maximum (`common/page_info.go` caps page_size at 100). */
        private const val PAGE_SIZE = 100
    }
}
