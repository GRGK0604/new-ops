package com.newapi.ops.data

import com.newapi.ops.data.model.AdminUser
import com.newapi.ops.data.model.AdminUserPage
import com.newapi.ops.data.model.CreateUserRequest
import com.newapi.ops.data.model.ManageUserRequest
import com.newapi.ops.data.model.UpdateUserRequest

class UserApi(private val client: ApiClient) {

    suspend fun listUsers(
        page: Int = 1,
        pageSize: Int = 20,
        sortBy: String? = null,
        sortOrder: String? = null,
    ): AdminUserPage = client.get(
        path = "/api/user/",
        query = buildMap {
            put("p", page.toString())
            put("page_size", pageSize.toString())
            if (!sortBy.isNullOrBlank()) put("sort_by", sortBy)
            if (!sortOrder.isNullOrBlank()) put("sort_order", sortOrder)
        },
    )

    suspend fun searchUsers(
        keyword: String = "",
        group: String? = null,
        role: Int? = null,
        status: Int? = null,
        page: Int = 1,
        pageSize: Int = 20,
        sortBy: String? = null,
        sortOrder: String? = null,
    ): AdminUserPage = client.get(
        path = "/api/user/search",
        query = buildMap {
            put("p", page.toString())
            put("page_size", pageSize.toString())
            if (keyword.isNotBlank()) put("keyword", keyword.trim())
            if (!group.isNullOrBlank()) put("group", group)
            if (role != null) put("role", role.toString())
            if (status != null) put("status", status.toString())
            if (!sortBy.isNullOrBlank()) put("sort_by", sortBy)
            if (!sortOrder.isNullOrBlank()) put("sort_order", sortOrder)
        },
    )

    suspend fun getUser(id: Long): AdminUser =
        client.get(path = "/api/user/$id")

    suspend fun createUser(
        username: String,
        password: String,
        displayName: String? = null,
        role: Int = 1,
        securityProof: String? = null,
    ) {
        client.post<CreateUserRequest, Unit>(
            path = "/api/user/",
            body = CreateUserRequest(
                username = username.trim(),
                password = password,
                displayName = displayName?.trim()?.ifBlank { null },
                role = role,
            ),
            extraHeaders = proofHeaders(securityProof),
        )
    }

    suspend fun updateUser(
        id: Long,
        username: String,
        displayName: String,
        group: String,
        remark: String,
        password: String? = null,
        securityProof: String? = null,
    ) {
        client.put<UpdateUserRequest, Unit>(
            path = "/api/user/",
            body = UpdateUserRequest(
                id = id,
                username = username.trim(),
                displayName = displayName.trim(),
                group = group.trim(),
                remark = remark.trim(),
                password = password?.takeIf { it.isNotEmpty() },
            ),
            extraHeaders = proofHeaders(securityProof),
        )
    }

    suspend fun adjustQuota(
        id: Long,
        mode: String,
        value: Long,
    ) {
        client.post<ManageUserRequest, Unit>(
            path = "/api/user/manage",
            body = ManageUserRequest(
                id = id,
                action = "add_quota",
                mode = mode,
                value = value,
            ),
        )
    }

    suspend fun manageUser(
        id: Long,
        action: String,
        securityProof: String? = null,
    ) {
        client.post<ManageUserRequest, Unit>(
            path = "/api/user/manage",
            body = ManageUserRequest(id = id, action = action),
            extraHeaders = proofHeaders(securityProof),
        )
    }

    suspend fun deleteUser(
        id: Long,
        securityProof: String? = null,
    ) {
        client.post<ManageUserRequest, Unit>(
            path = "/api/user/manage",
            body = ManageUserRequest(id = id, action = "delete"),
            extraHeaders = proofHeaders(securityProof),
        )
    }

    private fun proofHeaders(proof: String?): Map<String, String> =
        if (proof.isNullOrBlank()) emptyMap() else mapOf(HEADER_SECURITY_PROOF to proof)

    companion object {
        const val HEADER_SECURITY_PROOF = "X-Security-Proof"
    }
}
