package com.newapi.ops.ui.logs

import com.newapi.ops.data.LogApi
import com.newapi.ops.data.model.AuditCategory
import com.newapi.ops.data.model.AuditQueryFilter
import com.newapi.ops.data.model.LogEntry
import com.newapi.ops.data.model.LogQueryFilter
import com.newapi.ops.data.model.LogStat
import com.newapi.ops.data.model.LogType
import com.newapi.ops.ui.common.PagingState
import com.newapi.ops.ui.state.paging.PageBatch
import com.newapi.ops.util.runSuspendCatching
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * 已提交的日志查询：服务端过滤条件（含解析好的时间窗）和身份。追加只用首屏这一份，
 * 不会再按界面上的最新条件或上一次成功的时间窗重建。
 */
internal data class LogPageQuery(
    val filter: LogQueryFilter,
    val isAdmin: Boolean,
    val emptyWildcardOnly: Boolean,
    val matchHint: String?,
    /** 旧版服务端的「管理」（`type = 3`）：不取消耗统计与错误数。 */
    val legacyManage: Boolean = false,
)

/** 空页也会结束分页，必须同时核对实际条数，不能把部分结果当成全量。 */
internal fun RawLogSnapshot.resolveErrorCount(known: Long?, paging: PagingState): Long? {
    if (known != null) return known
    if (paging.hasMore || entries.size.toLong() != paging.totalCount) return null
    return entries.count { it.entry.isError }.toLong()
}

/** 已提交的审计日志查询。[wantAll] 为管理员：先走 `/api/audit`，没有权限时退回 `/api/audit/self`。 */
internal data class AuditPageQuery(
    val filter: AuditQueryFilter,
    val wantAll: Boolean,
    val matchHint: String?,
)

internal fun buildLogQuery(cur: LogsState, isAdmin: Boolean): LogPageQuery {
    val (startSec, endSec) = LogQueryResolver.resolveTimeWindow(cur.timeRange, cur.customFromSec, cur.customToSec)
    return if (cur.auditMode) buildLegacyManageQuery(cur, isAdmin, startSec, endSec) else LogPageQuery(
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
}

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

internal fun buildAuditQuery(cur: LogsState, isAdmin: Boolean, forcedSelf: Boolean): AuditPageQuery {
    val (startSec, endSec) = LogQueryResolver.resolveTimeWindow(cur.timeRange, cur.customFromSec, cur.customToSec)
    val query = cur.searchQuery.trim()
    val canFilterUser = isAdmin && !forcedSelf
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

internal data class LogSummary(val batch: PageBatch<LogEntry>, val stat: LogStat?, val errors: Long?)

internal suspend fun LogApi.loadLogSummary(q: LogPageQuery, page: Int, pageSize: Int): LogSummary {
    if (q.emptyWildcardOnly) return LogSummary(PageBatch(emptyList(), 0L), null, 0L)
    val filter = q.filter
    if (q.legacyManage) {
        val data = list(q.isAdmin, page, pageSize, filter)
        return LogSummary(PageBatch(data.items, data.total), null, 0L)
    }
    val (pageData, stat, errCount) = coroutineScope {
        val pageDef = async {
            list(isAdmin = q.isAdmin, page = page, pageSize = pageSize, filter = filter)
        }
        val statDef = async {
            if (filter.requestId != null) null
            else runSuspendCatching { getStat(isAdmin = q.isAdmin, filter = filter) }.getOrNull()
        }
        val errDef = async {
            if (filter.type != LogType.All.code) return@async 0L
            // Request ID 只能等分页完整后按本地结果统计。
            if (filter.requestId != null) return@async null
            runSuspendCatching {
                list(
                    isAdmin = q.isAdmin,
                    page = 1,
                    pageSize = 1,
                    filter = filter.copy(type = LogType.Error.code),
                ).total
            }.getOrNull()
        }
        Triple(pageDef.await(), statDef.await(), errDef.await())
    }
    val errors = if (filter.type == LogType.Error.code) pageData.total else errCount
    return LogSummary(PageBatch(pageData.items, pageData.total), stat, errors)
}
