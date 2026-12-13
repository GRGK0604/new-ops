package com.newapi.ops.data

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
