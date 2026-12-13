package com.newapi.ops.data

import com.newapi.ops.data.model.LogCountPage
import com.newapi.ops.data.model.LogStat
import com.newapi.ops.data.model.QuotaData

class DashboardApi(private val client: ApiClient) {

    suspend fun getNotice(): String =
        client.get<String?>(
            path = "/api/notice",
            authenticated = false,
        ).orEmpty()

    suspend fun getQuotaData(
        isAdmin: Boolean,
        startTimestamp: Long,
        endTimestamp: Long,
    ): List<QuotaData> {
        val path = if (isAdmin) "/api/data/" else "/api/data/self"
        return client.get<List<QuotaData>?>(
            path = path,
            query = mapOf(
                "start_timestamp" to startTimestamp.toString(),
                "end_timestamp" to endTimestamp.toString(),
            ),
        ).orEmpty()
    }

    suspend fun getLogStat(
        isAdmin: Boolean,
        startTimestamp: Long? = null,
        endTimestamp: Long? = null,
        type: Int = 0,
        modelName: String? = null,
        tokenName: String? = null,
        channel: Long? = null,
        group: String? = null,
        username: String? = null,
    ): LogStat {
        val path = if (isAdmin) "/api/log/stat" else "/api/log/self/stat"
        return client.get<LogStat?>(
            path = path,
            query = buildMap {
                if (type > 0) put("type", type.toString())
                if (startTimestamp != null && startTimestamp > 0L) put("start_timestamp", startTimestamp.toString())
                if (endTimestamp != null && endTimestamp > 0L) put("end_timestamp", endTimestamp.toString())
                modelName?.trim()?.takeIf { it.isNotEmpty() }?.let { put("model_name", it) }
                tokenName?.trim()?.takeIf { it.isNotEmpty() }?.let { put("token_name", it) }
                if (channel != null && channel > 0L) put("channel", channel.toString())
                group?.trim()?.takeIf { it.isNotEmpty() }?.let { put("group", it) }
                if (isAdmin) {
                    username?.trim()?.takeIf { it.isNotEmpty() }?.let { put("username", it) }
                }
            },
        ) ?: LogStat()
    }

    suspend fun getLogCount(
        isAdmin: Boolean,
        type: Int,
        startTimestamp: Long,
        endTimestamp: Long,
    ): Long {
        val path = if (isAdmin) "/api/log/" else "/api/log/self"
        val page = client.get<LogCountPage?>(
            path = path,
            query = mapOf(
                "p" to "1",
                "page_size" to "1",
                "type" to type.toString(),
                "start_timestamp" to startTimestamp.toString(),
                "end_timestamp" to endTimestamp.toString(),
            ),
        )
        return page?.total ?: 0L
    }
}
