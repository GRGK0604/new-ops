package com.newapi.ops.ui.logs

import com.newapi.ops.data.model.LogQueryFilter
import com.newapi.ops.data.model.LogType
import com.newapi.ops.ui.common.TimeRange

enum class LogSearchField(val label: String) {
    Model("模型"),
    Token("令牌"),
    Channel("渠道"),
    RequestId("Request ID"),
}

/** 「管理」（审计日志）下搜索框匹配的字段：服务端只支持用户名与 Request ID 两种精确匹配。 */
enum class AuditSearchField(val label: String) {
    Username("用户名"),
    RequestId("Request ID"),
}

data class ChannelOption(
    val id: Long,
    val name: String,
)

/**
 * 日志查询解析与筛选条件构造（纯函数）。
 * 负责自动识别搜索字段、解析时间窗、拼装服务端 [LogQueryFilter] 以及生成空态文案。
 */
object LogQueryResolver {

    const val DEFAULT_EMPTY_DESCRIPTION = "该时间范围内还没有调用记录"
    const val FILTERED_EMPTY_DESCRIPTION = "试试放宽时间范围或清除部分筛选条件"

    private val CHANNEL_HASH_REGEX = Regex("^#[1-9]\\d*$")
    private val HEX_REQUEST_ID_REGEX = Regex("^[0-9a-fA-F-]{20,}$")
    private val TIMESTAMP_REQUEST_ID_REGEX = Regex("^\\d{14,}[0-9A-Za-z-]{6,}$")

    /**
     * What a search query is matched against. The server has no OR, so exactly one field is picked:
     * 1. `#12` (admin only) -> channel id;
     * 2. request-id shaped (long hex / timestamp-prefixed id) -> request id, exact;
     * 3. equals a known token name, ignoring case -> token, exact. Known = the token list fetched for the filter
     *    sheet plus token names seen in loaded rows; a name that is also a known model name stays a model search;
     * 4. anything else -> model name, substring (LIKE) match.
     */
    fun detectSearchField(
        query: String,
        isAdmin: Boolean,
        tokenNames: List<String> = emptyList(),
        modelNames: List<String> = emptyList(),
    ): LogSearchField {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return LogSearchField.Model
        if (isAdmin && CHANNEL_HASH_REGEX.matches(trimmed) && trimmed.substring(1).toLongOrNull() != null) {
            return LogSearchField.Channel
        }
        if (isLikelyRequestId(trimmed)) {
            return LogSearchField.RequestId
        }
        if (tokenNames.any { it.equals(trimmed, ignoreCase = true) } &&
            modelNames.none { it.equals(trimmed, ignoreCase = true) }
        ) {
            return LogSearchField.Token
        }
        return LogSearchField.Model
    }

    /**
     * 审计日志的搜索字段：形如 Request ID 的按 Request ID；否则能按用户筛选（管理员全站视角）时按用户名，
     * 不能时（只看自己的记录）仍按 Request ID 精确查找。
     */
    fun detectAuditSearchField(query: String, canFilterUsername: Boolean): AuditSearchField {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return if (canFilterUsername) AuditSearchField.Username else AuditSearchField.RequestId
        if (!canFilterUsername || isLikelyRequestId(trimmed)) return AuditSearchField.RequestId
        return AuditSearchField.Username
    }

    fun buildAuditMatchHint(searchQuery: String, field: AuditSearchField): String? =
        if (searchQuery.isBlank()) null else "按${field.label}匹配"

    fun buildAuditEmptyDescription(
        trimmedQuery: String,
        field: AuditSearchField,
        hasAnyFilter: Boolean,
    ): String = when {
        trimmedQuery.isNotEmpty() && field == AuditSearchField.Username ->
            "未找到用户「$trimmedQuery」的审计记录（精确匹配用户名），可放宽时间范围或换个关键词"
        trimmedQuery.isNotEmpty() ->
            "未找到 Request ID 为「$trimmedQuery」的审计记录（精确匹配），可放宽时间范围或换个关键词"
        hasAnyFilter -> FILTERED_EMPTY_DESCRIPTION
        else -> AUDIT_EMPTY_DESCRIPTION
    }

    const val AUDIT_EMPTY_DESCRIPTION = "该时间范围内没有登录、安全或管理操作记录"

    const val LEGACY_MANAGE_EMPTY_DESCRIPTION = "该时间范围内没有管理或安全操作记录"
    const val LEGACY_LOGIN_EMPTY_DESCRIPTION = "该时间范围内没有登录记录"

    /** 旧版服务端「管理」（`/api/log/?type=3`，登录 `type=7`）的空态：只能按用户名精确筛选。 */
    fun buildLegacyManageEmptyDescription(trimmedQuery: String, hasAnyFilter: Boolean, login: Boolean = false): String = when {
        trimmedQuery.isNotEmpty() ->
            "未找到用户「$trimmedQuery」的${if (login) "登录" else "管理"}记录（精确匹配用户名），可放宽时间范围或换个关键词"
        login -> LEGACY_LOGIN_EMPTY_DESCRIPTION
        hasAnyFilter -> FILTERED_EMPTY_DESCRIPTION
        else -> LEGACY_MANAGE_EMPTY_DESCRIPTION
    }

    private fun isLikelyRequestId(trimmed: String): Boolean {
        if (trimmed.length < 20 || trimmed.any { it.isWhitespace() }) return false
        if (HEX_REQUEST_ID_REGEX.matches(trimmed) && trimmed.any { it != '-' }) return true
        return TIMESTAMP_REQUEST_ID_REGEX.matches(trimmed)
    }

    fun parseChannelId(query: String): Long? {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return null
        val digits = if (trimmed.startsWith("#")) trimmed.substring(1) else trimmed
        if (digits.isEmpty() || !digits.all { it.isDigit() }) return null
        return digits.toLongOrNull()?.takeIf { it > 0L }
    }

    fun resolveTimeWindow(
        timeRange: TimeRange,
        customFromSec: Long?,
        customToSec: Long?,
        nowSec: Long = System.currentTimeMillis() / 1000L,
    ): Pair<Long?, Long?> {
        if (timeRange == TimeRange.Custom && customFromSec != null && customToSec != null) {
            return customFromSec to customToSec
        }
        val duration = timeRange.durationSec ?: 86_400L
        return (nowSec - duration) to (nowSec + 60L)
    }

    fun buildQueryFilter(
        logType: LogType,
        modelNameFilter: String,
        tokenNameFilter: String,
        channelIdFilter: Long?,
        usernameFilter: String,
        searchQuery: String,
        searchField: LogSearchField,
        tokenOptions: List<String>,
        startSec: Long?,
        endSec: Long?,
        isAdmin: Boolean,
    ): LogQueryFilter {
        val query = searchQuery.trim()
        var modelName: String? = modelNameFilter.takeIf { it.isNotBlank() }
        var modelNameFuzzy = false
        var tokenName: String? = tokenNameFilter.takeIf { it.isNotBlank() }
        var channel: Long? = if (isAdmin) channelIdFilter else null
        var requestId: String? = null

        if (query.isNotEmpty()) {
            when (searchField) {
                LogSearchField.Model -> {
                    val cleaned = query.replace("%", "")
                    if (cleaned.isNotEmpty()) {
                        modelName = cleaned
                        modelNameFuzzy = true
                    }
                }
                LogSearchField.Token -> {
                    // Exact match on the server: send the token's own spelling (matched ignoring case).
                    tokenName = tokenOptions.firstOrNull { it.equals(query, ignoreCase = true) } ?: query
                }
                LogSearchField.Channel -> {
                    if (isAdmin) {
                        parseChannelId(query)?.let { channel = it }
                    }
                }
                LogSearchField.RequestId -> {
                    requestId = query
                }
            }
        }

        return LogQueryFilter(
            type = logType.code,
            startTimestamp = startSec,
            endTimestamp = endSec,
            modelName = modelName,
            modelNameFuzzy = modelNameFuzzy,
            tokenName = tokenName,
            channel = channel,
            username = if (isAdmin) usernameFilter.takeIf { it.isNotBlank() } else null,
            requestId = requestId,
        )
    }

    fun isEmptyWildcardModelSearch(searchQuery: String, searchField: LogSearchField): Boolean {
        val query = searchQuery.trim()
        return query.isNotEmpty() && searchField == LogSearchField.Model && query.replace("%", "").isEmpty()
    }

    fun buildMatchHint(searchQuery: String, searchField: LogSearchField): String? = when {
        searchQuery.isBlank() -> null
        searchField == LogSearchField.RequestId -> "按 Request ID 匹配"
        else -> "按${searchField.label}匹配"
    }

    fun buildEmptyDescription(
        trimmedQuery: String,
        activeField: LogSearchField,
        hasAnyFilter: Boolean,
    ): String {
        if (trimmedQuery.isEmpty()) {
            return if (hasAnyFilter) FILTERED_EMPTY_DESCRIPTION else DEFAULT_EMPTY_DESCRIPTION
        }
        return when (activeField) {
            LogSearchField.Model -> {
                val keyword = trimmedQuery.replace("%", "")
                when {
                    keyword.isEmpty() -> "搜索词不能仅包含通配符 %，请换个关键词"
                    keyword.toByteArray(Charsets.UTF_8).size < 2 ->
                        "未找到模型名为「$keyword」的日志，输入至少 2 个字符可按子串模糊搜索"
                    else -> "未找到模型名包含「$keyword」的日志，可放宽时间范围或换个关键词"
                }
            }
            LogSearchField.Token ->
                "未找到令牌名为「$trimmedQuery」的日志（精确匹配），可放宽时间范围或换个关键词"
            LogSearchField.Channel -> {
                val chId = parseChannelId(trimmedQuery)
                if (chId != null) {
                    "未找到渠道 #$chId 的日志，可放宽时间范围或换个关键词"
                } else {
                    "渠道 ID 需为正整数（如 #12）"
                }
            }
            LogSearchField.RequestId ->
                "未找到 Request ID 为「$trimmedQuery」的日志（精确匹配），可放宽时间范围或换个关键词"
        }
    }
}
