package com.newapi.ops.data

import com.newapi.ops.data.model.CheckinResult
import com.newapi.ops.data.model.CheckinStatus
import com.newapi.ops.data.model.RevokeOthersResult
import com.newapi.ops.data.model.RevokeSessionResult
import com.newapi.ops.data.model.SecurityProof
import com.newapi.ops.data.model.SecurityVerifyMethods
import com.newapi.ops.data.model.SecurityVerifyRequest
import com.newapi.ops.data.model.Session
import com.newapi.ops.data.model.TopupRequest
import com.newapi.ops.data.model.TwoFaStatus
import com.newapi.ops.data.model.UpdateSelfRequest
import kotlinx.serialization.json.JsonObject

class SelfApi(
    private val client: ApiClient,
    private val authApi: AuthApi,
    private val siteStore: SiteStore,
    private val siteId: String? = null,
) {
    suspend fun topup(key: String): Long =
        client.post(
            path = "/api/user/topup",
            body = TopupRequest(key = key.trim()),
        )

    suspend fun getCheckin(month: String? = null): CheckinStatus =
        client.get(
            path = "/api/user/checkin",
            query = buildMap {
                if (!month.isNullOrBlank()) put("month", month)
            },
        )

    suspend fun doCheckin(): CheckinResult =
        client.post(path = "/api/user/checkin")

    suspend fun getAffCode(): String =
        client.get<String?>("/api/user/aff").orEmpty()

    suspend fun updateDisplayName(username: String, displayName: String) {
        client.put<UpdateSelfRequest, Unit>(
            path = "/api/user/self",
            body = UpdateSelfRequest(
                username = username,
                displayName = displayName.trim(),
            ),
        )
    }

    suspend fun getTwoFaStatus(): TwoFaStatus =
        client.get(path = "/api/user/2fa/status")

    suspend fun getSessions(): List<Session> =
        client.get<List<Session>?>("/api/user/sessions").orEmpty()

    suspend fun revokeSession(sid: String): RevokeSessionResult =
        client.delete(path = "/api/user/sessions/$sid")

    suspend fun revokeOtherSessions(): RevokeOthersResult =
        client.post(path = "/api/user/sessions/revoke-others")

    suspend fun getVerifyMethods(scope: String): SecurityVerifyMethods =
        client.get(
            path = VERIFY_METHODS_PATH,
            query = mapOf("scope" to scope),
        )

    suspend fun verifySecurity(
        scope: String,
        method: String,
        context: JsonObject? = null,
        password: String? = null,
        code: String? = null,
        encryptPassword: Boolean = false,
    ): SecurityProof {
        val body = if (method == "password" && encryptPassword && !password.isNullOrEmpty()) {
            val baseUrl = (siteId?.let { siteStore.getSite(it) } ?: siteStore.currentSite.value)?.baseUrl
                ?: throw ApiException("未登录站点")
            val encKey = authApi.getEncryptionKey(baseUrl)
            if (encKey.enabled && encKey.publicKey.isNotBlank()) {
                val encrypted = authApi.encryptPassword(password, encKey.publicKey)
                SecurityVerifyRequest(
                    method = method,
                    scope = scope,
                    context = context,
                    passwordEncrypted = encrypted,
                    encryptionKeyId = encKey.kid,
                )
            } else {
                SecurityVerifyRequest(
                    method = method,
                    scope = scope,
                    context = context,
                    password = password,
                )
            }
        } else {
            SecurityVerifyRequest(
                method = method,
                scope = scope,
                context = context,
                password = password,
                code = code,
            )
        }
        return client.post(path = "/api/verify", body = body)
    }

    companion object {
        const val VERIFY_METHODS_PATH = "/api/verify/methods"
    }
}
