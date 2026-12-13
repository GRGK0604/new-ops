package com.newapi.ops.data

import com.newapi.ops.data.model.BatchRedemptionIdsRequest
import com.newapi.ops.data.model.CreateRedemptionRequest
import com.newapi.ops.data.model.Redemption
import com.newapi.ops.data.model.RedemptionPage
import com.newapi.ops.data.model.UpdateRedemptionStatusRequest

class RedemptionApi(private val client: ApiClient) {

    suspend fun listRedemptions(
        page: Int = 1,
        pageSize: Int = 20,
    ): RedemptionPage = client.get(
        path = "/api/redemption/",
        query = mapOf(
            "p" to page.toString(),
            "page_size" to pageSize.toString(),
        ),
    )

    suspend fun searchRedemptions(
        keyword: String = "",
        status: String? = null,
        page: Int = 1,
        pageSize: Int = 20,
    ): RedemptionPage = client.get(
        path = "/api/redemption/search",
        query = buildMap {
            put("p", page.toString())
            put("page_size", pageSize.toString())
            if (keyword.isNotBlank()) put("keyword", keyword.trim())
            if (!status.isNullOrBlank()) put("status", status)
        },
    )

    suspend fun createRedemptions(
        name: String,
        count: Int,
        quota: Long,
        expiredTime: Long = 0L,
    ): List<String> = client.post<CreateRedemptionRequest, List<String>?>(
        path = "/api/redemption/",
        body = CreateRedemptionRequest(
            name = name.trim(),
            count = count,
            quota = quota,
            expiredTime = expiredTime,
        ),
    ).orEmpty()

    suspend fun updateStatus(id: Long, status: Int): Redemption =
        client.put(
            path = "/api/redemption/",
            body = UpdateRedemptionStatusRequest(id = id, status = status),
            query = mapOf("status_only" to "true"),
        )

    suspend fun deleteRedemption(id: Long) {
        client.delete<Unit>(path = "/api/redemption/$id")
    }

    suspend fun deleteInvalid(): Int =
        client.delete<Int?>(path = "/api/redemption/invalid") ?: 0

    suspend fun batchDelete(ids: List<Long>): Int =
        client.post<BatchRedemptionIdsRequest, Int?>(
            path = "/api/redemption/batch",
            body = BatchRedemptionIdsRequest(ids = ids),
        ) ?: 0
}
