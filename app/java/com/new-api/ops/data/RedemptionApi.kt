package com.newapi.ops.data

import com.newapi.ops.data.model.BatchRedemptionIdsRequest
import com.newapi.ops.data.model.CreateRedemptionRequest
import com.newapi.ops.data.model.GeneratedCodesResult
import com.newapi.ops.data.model.Redemption
import com.newapi.ops.data.model.RedemptionPage
import com.newapi.ops.data.model.UpdateRedemptionStatusRequest
import com.newapi.ops.util.shortenServerMessage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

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
    ): GeneratedCodesResult {
        val request = CreateRedemptionRequest(name.trim(), count, quota, expiredTime)
        var failure: ApiException? = null
        val data = try {
            client.post<CreateRedemptionRequest, JsonArray?>(path = "/api/redemption/", body = request)
        } catch (e: ApiException) {
            // 批量生成中断时，服务端会把已生成的兑换码放在失败响应的 data 中。
            if (e.httpStatus == 401 || e.httpStatus == 403) throw e
            failure = e
            e.errorData as? JsonArray ?: throw e
        }
        if (data.isNullOrEmpty() || data.any { it !is JsonPrimitive || !it.isString || it.content.isBlank() }) {
            throw failure ?: ApiException("未收到有效兑换码，请刷新列表核对生成结果")
        }
        val warning = when {
            failure != null -> shortenServerMessage(failure.message)
            data.size != count -> "返回数量与申请数量不一致"
            else -> null
        }
        return GeneratedCodesResult(request.name, quota, count, data.map { (it as JsonPrimitive).content }, warning)
    }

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
