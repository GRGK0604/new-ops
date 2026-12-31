package com.newapi.ops.ui.logs

import com.newapi.ops.data.ApiException
import com.newapi.ops.data.model.AuditPage
import com.newapi.ops.data.model.AuditQueryFilter
import com.newapi.ops.data.model.AuditResult
import com.newapi.ops.util.runSuspendCatching

/** 一次审计请求实际使用的范围：`/api/audit`（全站）或 `/api/audit/self`（仅自己）。 */
internal enum class AuditScope(val allUsers: Boolean) {
    All(allUsers = true),
    Self(allUsers = false),
}

/** 主列表的一页和它的实际范围。追加时用它核对与首屏范围一致，不能把 Self 页拼进 All 结果。 */
internal data class AuditPageLoad(
    val page: AuditPage,
    val scope: AuditScope,
)

/** 审计首屏：主列表、实际范围，以及同一范围下的失败条数（辅助统计失败时为 null）。 */
internal data class AuditFirstPage(
    val page: AuditPage,
    val scope: AuditScope,
    val failureCount: Long?,
)

/**
 * 审计列表请求协调（不含界面状态）。
 *
 * 管理员先请求全站；`/api/audit` 返回 403 时本会话改走 `/api/audit/self`，由 [retryAllSite]（下拉刷新）重新尝试全站。
 * 实际范围随结果返回，界面只在首屏成功提交时同步，请求本身不直接改 UI 状态。
 */
internal class AuditLogLoader(
    private val request: suspend (allUsers: Boolean, page: Int, pageSize: Int, filter: AuditQueryFilter) -> AuditPage,
) {

    /** `/api/audit` 返回过 403：本会话内主列表直接走 `/api/audit/self`，下拉刷新时重新尝试。 */
    var forcedSelf: Boolean = false
        private set

    /** 下拉刷新：权限可能已被调整，重新尝试全站。 */
    fun retryAllSite() {
        forcedSelf = false
    }

    /**
     * 主列表的一页。管理员先走全站，403 时记住并退回 self（self 会忽略 username）。
     * 返回实际范围，供首屏提交和追加核对。
     */
    suspend fun loadPage(
        wantAll: Boolean,
        page: Int,
        pageSize: Int,
        filter: AuditQueryFilter,
    ): AuditPageLoad {
        if (wantAll && !forcedSelf) {
            try {
                return AuditPageLoad(
                    page = request(true, page, pageSize, filter),
                    scope = AuditScope.All,
                )
            } catch (e: ApiException) {
                if (e.httpStatus != 403) throw e
                forcedSelf = true
            }
        }
        return AuditPageLoad(
            page = request(false, page, pageSize, filter.copy(username = null)),
            scope = AuditScope.Self,
        )
    }

    /**
     * 首屏：先取主列表确定实际范围，再按同一范围取失败条数。
     *
     * 串行而不是并行：并行时辅助请求必须在主列表返回前就决定范围，主列表 403 降级后会混入两次不同身份的结果。
     * 辅助请求直接走 [request]，不经过 403 降级：失败（含 403）只丢计数，不改主列表范围，也不改 [forcedSelf]。
     */
    suspend fun loadFirstPage(
        wantAll: Boolean,
        pageSize: Int,
        filter: AuditQueryFilter,
    ): AuditFirstPage {
        val main = loadPage(wantAll = wantAll, page = 1, pageSize = pageSize, filter = filter)
        val failureCount = when (filter.result) {
            AuditResult.Failure -> main.page.total
            AuditResult.Success -> 0L
            AuditResult.All -> loadFailureCount(main.scope, filter)
        }
        return AuditFirstPage(page = main.page, scope = main.scope, failureCount = failureCount)
    }

    private suspend fun loadFailureCount(scope: AuditScope, filter: AuditQueryFilter): Long? {
        val sameScopeFilter = filter.copy(
            result = AuditResult.Failure,
            username = if (scope == AuditScope.Self) null else filter.username,
        )
        return runSuspendCatching {
            request(scope.allUsers, 1, 1, sameScopeFilter).total
        }.getOrNull()
    }
}

/** 只在首屏成功后切换实际范围，Self 下清掉用户名并重新推断搜索字段。 */
internal fun LogsState.withAuditScope(scope: AuditScope): LogsState {
    val selfOnly = scope == AuditScope.Self && isAdmin
    val next = copy(
        auditSelfOnly = selfOnly,
        auditUsername = if (selfOnly) "" else auditUsername,
    )
    return next.copy(auditSearchField = auditSearchFieldForState(next, next.searchQuery))
}

/** 「管理」下搜索框匹配的字段。旧版接口只能按用户名查（管理日志没有 Request ID）。 */
internal fun auditSearchFieldForState(state: LogsState, query: String): AuditSearchField =
    if (state.manageLegacy) AuditSearchField.Username else LogQueryResolver.detectAuditSearchField(query, state.canFilterAuditUser)
