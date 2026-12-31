package com.newapi.ops.data

import com.newapi.ops.data.model.Token
import com.newapi.ops.data.model.TokenAutoGroupsResponse
import com.newapi.ops.data.model.TokenBatchKeysResponse
import com.newapi.ops.data.model.TokenBatchRequest
import com.newapi.ops.data.model.TokenKeyResponse
import com.newapi.ops.data.model.TokenPage
import com.newapi.ops.data.model.TokenSaveRequest
import com.newapi.ops.data.model.TokenStatusRequest
import com.newapi.ops.data.model.UserGroupOption
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

class TokenApi(private val client: ApiClient) {

    suspend fun list(
        page: Int = 1,
        pageSize: Int = 30,
    ): TokenPage = client.get<TokenPage?>(
        path = "/api/token/",
        query = mapOf(
            "p" to page.toString(),
            "page_size" to pageSize.toString(),
        ),
    ) ?: TokenPage()

    suspend fun search(query: String, page: Int, pageSize: Int): TokenPage {
        val trimmed = query.trim()
        val byKey = trimmed.startsWith("sk-", ignoreCase = true)
        val value = if (byKey) trimmed.drop(3).trim() else trimmed
        if (value.isEmpty()) return list(page, pageSize)

        suspend fun request(pattern: String): TokenPage = client.get<TokenPage?>(
            path = "/api/token/search",
            query = mapOf(
                (if (byKey) "token" else "keyword") to pattern,
                "p" to page.toString(),
                "page_size" to pageSize.toString(),
            ),
        ) ?: TokenPage()

        // 仅自动添加的通配符可退回精确搜索，用户显式输入的模式原样请求一次。
        if ('%' in value) return request(value)
        return try {
            request(if (byKey) "$value%" else "%$value%")
        } catch (e: ApiException) {
            if (!e.message.contains("exact", ignoreCase = true) && '%' !in e.message) throw e
            request(value)
        }
    }

    suspend fun getById(id: Long): Token = client.get("/api/token/$id")

    suspend fun create(request: TokenSaveRequest) {
        client.post<TokenSaveRequest, Unit>(
            path = "/api/token/",
            body = request,
        )
    }

    suspend fun update(request: TokenSaveRequest): Token =
        client.put("/api/token/", request)

    suspend fun setStatus(id: Long, status: Int): Token =
        client.put(
            path = "/api/token/",
            body = TokenStatusRequest(id = id, status = status),
            query = mapOf("status_only" to "true"),
        )

    suspend fun delete(id: Long) {
        client.delete<Unit>("/api/token/$id")
    }

    suspend fun deleteBatch(ids: List<Long>): Int =
        client.post<TokenBatchRequest, Int?>(
            path = "/api/token/batch",
            body = TokenBatchRequest(ids = ids),
        ) ?: 0

    suspend fun revealKey(id: Long): String {
        val res = client.post<TokenKeyResponse>("/api/token/$id/key")
        return Token.formatFullTokenKey(res.key)
    }

    suspend fun revealKeysBatch(ids: List<Long>): Map<Long, String> {
        val res = client.post<TokenBatchRequest, TokenBatchKeysResponse?>(
            path = "/api/token/batch/keys",
            body = TokenBatchRequest(ids = ids),
        ) ?: return emptyMap()
        return buildMap {
            for ((k, v) in res.keys) {
                val id = k.toLongOrNull() ?: continue
                if (v.isNotBlank()) {
                    put(id, Token.formatFullTokenKey(v))
                }
            }
        }
    }

    suspend fun getSelfGroups(): List<UserGroupOption> {
        val obj = client.get<JsonObject?>("/api/user/self/groups") ?: return emptyList()
        return obj.entries.map { (name, elem) ->
            val groupObj = elem as? JsonObject
            val desc = groupObj?.get("desc")?.jsonPrimitive?.contentOrNull.orEmpty()
            val ratioPrim = groupObj?.get("ratio")?.jsonPrimitive
            val ratioNum = ratioPrim?.doubleOrNull
            val isAuto = name == "auto" || ratioPrim?.contentOrNull.equals("auto", ignoreCase = true)
            UserGroupOption(
                name = name,
                ratio = ratioNum,
                isAuto = isAuto,
                desc = desc,
            )
        }.sortedWith(
            compareBy<UserGroupOption>(
                { it.name != "auto" && it.name != "default" },
                { it.name != "default" },
                { it.name },
            ),
        )
    }

    suspend fun getUserModels(): List<String> =
        client.get<List<String>?>("/api/user/models").orEmpty().distinct().sorted()

    suspend fun getAutoGroups(): TokenAutoGroupsResponse =
        client.get<TokenAutoGroupsResponse?>("/api/token/auto-groups") ?: TokenAutoGroupsResponse()
}
