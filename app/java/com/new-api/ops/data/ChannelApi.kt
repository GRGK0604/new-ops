package com.newapi.ops.data

import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.ChannelBalanceResult
import com.newapi.ops.data.model.ChannelBatchIdsRequest
import com.newapi.ops.data.model.ChannelBatchStatusRequest
import com.newapi.ops.data.model.ChannelBuiltinModel
import com.newapi.ops.data.model.ChannelCopyRequest
import com.newapi.ops.data.model.ChannelCopyResult
import com.newapi.ops.data.model.ChannelCreateRequest
import com.newapi.ops.data.model.ChannelCreateResult
import com.newapi.ops.data.model.ChannelPage
import com.newapi.ops.data.model.ChannelStatusRequest
import com.newapi.ops.data.model.ChannelTestResult
import com.newapi.ops.data.model.ChannelUpdateRequest
import com.newapi.ops.data.model.FetchModelsRequest

class ChannelApi(private val client: ApiClient) {

    suspend fun list(
        page: Int = 1,
        pageSize: Int = 20,
        status: String? = null,
        type: Int? = null,
        group: String? = null,
        sortBy: String? = null,
        sortOrder: String? = null,
    ): ChannelPage = client.get<ChannelPage?>(
        path = "/api/channel/",
        query = buildFilterQuery(page, pageSize, status, type, group, sortBy, sortOrder),
    ) ?: ChannelPage()

    suspend fun search(
        keyword: String? = null,
        model: String? = null,
        page: Int = 1,
        pageSize: Int = 20,
        status: String? = null,
        type: Int? = null,
        group: String? = null,
        sortBy: String? = null,
        sortOrder: String? = null,
    ): ChannelPage = client.get<ChannelPage?>(
        path = "/api/channel/search",
        query = buildFilterQuery(page, pageSize, status, type, group, sortBy, sortOrder) +
            buildMap {
                keyword?.trim()?.takeIf { it.isNotEmpty() }?.let { put("keyword", it) }
                model?.trim()?.takeIf { it.isNotEmpty() }?.let { put("model", it) }
            },
    ) ?: ChannelPage()

    suspend fun getById(id: Long): Channel =
        client.get("/api/channel/$id")

    suspend fun create(request: ChannelCreateRequest): ChannelCreateResult =
        client.post("/api/channel/", request)

    suspend fun update(request: ChannelUpdateRequest): Channel =
        client.put("/api/channel/", request)

    suspend fun setStatus(id: Long, status: Int): Boolean =
        client.post<ChannelStatusRequest, Boolean?>(
            path = "/api/channel/$id/status",
            body = ChannelStatusRequest(status),
        ) ?: true

    suspend fun batchSetStatus(ids: List<Long>, status: Int): Int =
        client.post<ChannelBatchStatusRequest, Int?>(
            path = "/api/channel/status/batch",
            body = ChannelBatchStatusRequest(ids = ids, status = status),
        ) ?: 0

    suspend fun delete(id: Long) {
        client.delete<Unit>("/api/channel/$id")
    }

    suspend fun deleteBatch(ids: List<Long>): Int =
        client.post<ChannelBatchIdsRequest, Int?>(
            path = "/api/channel/batch",
            body = ChannelBatchIdsRequest(ids),
        ) ?: 0

    suspend fun deleteDisabled(): Int =
        client.delete<Int?>("/api/channel/disabled") ?: 0

    suspend fun copy(
        id: Long,
        suffix: String = "_copy",
        resetBalance: Boolean = true,
    ): ChannelCopyResult = client.post(
        path = "/api/channel/copy/$id",
        body = ChannelCopyRequest(suffix = suffix, resetBalance = resetBalance),
    )

    suspend fun test(
        id: Long,
        model: String? = null,
        endpointType: String? = null,
    ): ChannelTestResult = client.get(
        path = "/api/channel/test/$id",
        query = buildTestQuery(model = model, endpointType = endpointType),
    )

    suspend fun updateBalance(id: Long): ChannelBalanceResult =
        client.get("/api/channel/update_balance/$id")

    suspend fun fetchModels(id: Long): List<String> =
        client.get<List<String>?>("/api/channel/fetch_models/$id").orEmpty()

    suspend fun fetchModels(request: FetchModelsRequest): List<String> =
        client.post<FetchModelsRequest, List<String>?>(
            path = "/api/channel/fetch_models",
            body = request,
        ).orEmpty()

    suspend fun getDefaultBaseUrls(): Map<Int, String> {
        val raw = client.get<Map<String, String>?>("/api/channel/default_base_urls").orEmpty()
        return buildMap {
            for ((k, v) in raw) {
                val id = k.toIntOrNull()
                if (id != null && v.isNotBlank()) {
                    put(id, v)
                }
            }
        }
    }

    suspend fun getBuiltinModels(): List<ChannelBuiltinModel> =
        client.get<List<ChannelBuiltinModel>?>("/api/channel/models").orEmpty()

    suspend fun getEnabledModels(): List<String> =
        client.get<List<String>?>("/api/channel/models_enabled").orEmpty()

    private fun buildFilterQuery(
        page: Int,
        pageSize: Int,
        status: String?,
        type: Int?,
        group: String?,
        sortBy: String?,
        sortOrder: String?,
    ): Map<String, String?> = buildMap {
        put("p", page.toString())
        put("page_size", pageSize.toString())
        if (!status.isNullOrBlank()) put("status", status)
        if (type != null) put("type", type.toString())
        if (!group.isNullOrBlank()) put("group", group)
        if (!sortBy.isNullOrBlank()) put("sort_by", sortBy)
        if (!sortOrder.isNullOrBlank()) put("sort_order", sortOrder)
    }

    companion object {
        internal fun buildTestQuery(
            model: String?,
            endpointType: String?,
        ): Map<String, String> = buildMap {
            model?.trim()?.takeIf { it.isNotEmpty() }?.let { put("model", it) }
            endpointType?.trim()?.takeIf { it.isNotEmpty() }?.let { put("endpoint_type", it) }
        }
    }
}
