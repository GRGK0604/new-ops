package com.newapi.ops.data

import com.newapi.ops.data.model.AuditPage
import com.newapi.ops.data.model.AuditQueryFilter
import com.newapi.ops.data.model.LogPage
import com.newapi.ops.data.model.LogQueryFilter
import com.newapi.ops.data.model.LogStat

class LogApi(
    private val client: ApiClient,
    private val dashboardApi: DashboardApi,
) {
    suspend fun list(
        isAdmin: Boolean,
        page: Int = 1,
        pageSize: Int = 25,
        filter: LogQueryFilter = LogQueryFilter(),
    ): LogPage {
        val path = if (isAdmin) "/api/log/" else "/api/log/self"
        val resolvedModel = formatModelNameParam(filter.modelName, filter.modelNameFuzzy)
        return client.get<LogPage?>(
            path = path,
            query = buildMap {
                put("p", page.toString())
                put("page_size", pageSize.toString())
                if (filter.type > 0) put("type", filter.type.toString())
                filter.startTimestamp?.takeIf { it > 0L }?.let { put("start_timestamp", it.toString()) }
                filter.endTimestamp?.takeIf { it > 0L }?.let { put("end_timestamp", it.toString()) }
                resolvedModel?.let { put("model_name", it) }
                filter.tokenName?.trim()?.takeIf { it.isNotEmpty() }?.let { put("token_name", it) }
                filter.group?.trim()?.takeIf { it.isNotEmpty() }?.let { put("group", it) }
                filter.requestId?.trim()?.takeIf { it.isNotEmpty() }?.let { put("request_id", it) }
                if (isAdmin) {
                    filter.channel?.takeIf { it > 0L }?.let { put("channel", it.toString()) }
                    filter.username?.trim()?.takeIf { it.isNotEmpty() }?.let { put("username", it) }
                }
            },
        ) ?: LogPage(page = page, pageSize = pageSize)
    }

    /**
     * 审计日志：[allUsers] 为 true 走 `GET /api/audit`（管理员，需要 `audit:read` 权限，否则 403），
     * 否则走 `GET /api/audit/self`（只返回自己的记录）。
     *
     * 服务端没有审计接口（`v1.0.0-rc.34` 之前的版本，包括稳定版 `v0.13.x`、`v1.0.0-alpha.1`）时抛
     * [AuditApiMissingException]，调用方改走 `GET /api/log/?type=3`（见 [list]）。
     */
    suspend fun listAudit(
        allUsers: Boolean,
        page: Int = 1,
        pageSize: Int = 25,
        filter: AuditQueryFilter = AuditQueryFilter(),
    ): AuditPage {
        val path = if (allUsers) AUDIT_PATH else AUDIT_SELF_PATH
        return try {
            requestAudit(path, allUsers, page, pageSize, filter)
        } catch (e: ApiException) {
            // 列表接口本身没有「资源不存在」这种业务 404；反向代理返回的非 JSON 404 页也算接口不存在。
            if (isMissingRouteError(e, path) || e.httpStatus == 404) throw AuditApiMissingException(e)
            throw e
        }
    }

    private suspend fun requestAudit(
        path: String,
        allUsers: Boolean,
        page: Int,
        pageSize: Int,
        filter: AuditQueryFilter,
    ): AuditPage {
        return client.get<AuditPage?>(
            path = path,
            query = buildMap {
                put("p", page.toString())
                put("page_size", pageSize.toString())
                filter.startTimestamp?.takeIf { it > 0L }?.let { put("start_timestamp", it.toString()) }
                filter.endTimestamp?.takeIf { it > 0L }?.let { put("end_timestamp", it.toString()) }
                filter.category?.let { put("category", it.code) }
                filter.result.param?.let { put("success", it) }
                filter.requestId?.trim()?.takeIf { it.isNotEmpty() }?.let { put("request_id", it) }
                if (allUsers) {
                    filter.username?.trim()?.takeIf { it.isNotEmpty() }?.let { put("username", it) }
                }
            },
        ) ?: AuditPage(page = page, pageSize = pageSize)
    }

    suspend fun getStat(
        isAdmin: Boolean,
        filter: LogQueryFilter = LogQueryFilter(),
    ): LogStat = dashboardApi.getLogStat(
        isAdmin = isAdmin,
        startTimestamp = filter.startTimestamp,
        endTimestamp = filter.endTimestamp,
        type = filter.type,
        modelName = formatModelNameParam(filter.modelName, filter.modelNameFuzzy),
        tokenName = filter.tokenName,
        channel = if (isAdmin) filter.channel else null,
        group = filter.group,
        username = filter.username,
    )

    companion object {
        const val AUDIT_PATH = "/api/audit"
        const val AUDIT_SELF_PATH = "/api/audit/self"

        /**
         * Formats `model_name` for New-API's `applyExplicitLogTextFilter` / `sanitizeLikePattern`:
         * - Server treats values containing `%` as `LIKE` and automatically escapes `!` and `_`.
         * - Server rejects consecutive `%%`, more than two `%`, or fuzzy payloads shorter than 2 UTF-8 bytes.
         */
        fun formatModelNameParam(modelName: String?, fuzzy: Boolean): String? {
            val trimmed = modelName?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            if (!fuzzy) return trimmed
            val cleaned = trimmed.replace("%", "")
            if (cleaned.isEmpty()) return null
            return if (cleaned.toByteArray(Charsets.UTF_8).size >= 2) "%$cleaned%" else cleaned
        }
    }
}

/**
 * 服务端没有审计日志接口（`/api/audit` 返回 NoRoute 的 404，见 [isMissingRouteError]）。
 * 旧版服务端把管理员操作写在普通日志表里（`type = 3`），日志页「管理」据此改走 `/api/log/?type=3`。
 */
class AuditApiMissingException(cause: ApiException) : ApiException(
    message = cause.message,
    code = cause.code,
    httpStatus = cause.httpStatus,
    errorMessage = cause.errorMessage,
)
