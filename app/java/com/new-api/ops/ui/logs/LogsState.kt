package com.newapi.ops.ui.logs

import com.newapi.ops.data.model.AuditCategory
import com.newapi.ops.data.model.AuditResult
import com.newapi.ops.data.model.LogStat
import com.newapi.ops.data.model.LogType
import com.newapi.ops.ui.common.PagingState
import com.newapi.ops.ui.common.TimeRange
import com.newapi.ops.ui.common.collapsedLabel
import com.newapi.ops.ui.common.UiMessage

data class LogsState(
    val paging: PagingState = PagingState(),
    val isAdmin: Boolean = false,
    val sections: List<LogDaySection> = emptyList(),
    val sectionsVersion: Long = 0L,
    val collapsedSections: Set<String> = emptySet(),
    val stat: LogStat? = null,
    // 服务端返回的「近 60 秒」实时速率；本地兜底统计（Request ID 搜索）没有真实值，这时为 null。
    val liveRate: LiveRate? = null,
    /** 缺少全量错误统计且当前列表不完整时为 null。零条和不适用的筛选不显示错误段。 */
    val errorCount: Long? = 0L,
    // Filters
    val timeRange: TimeRange = TimeRange.OneDay,
    val defaultTimeRange: TimeRange = TimeRange.OneDay,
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
    // Picker suggestions (token names only feed the search box's token detection; the filter sheet has no token field)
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
        get() = timeRange != defaultTimeRange
}

/** `/api/log/stat` 的 rpm / tpm：固定统计最近 60 秒的消费日志，套用当前筛选但与所选时间范围无关。 */
data class LiveRate(
    val rpm: Long,
    val tpm: Long,
)
