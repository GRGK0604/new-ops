package com.newapi.ops.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Site(
    val id: String,
    val name: String,
    val baseUrl: String,
    val version: String = "",
    val accessToken: String = "",
    val accessExpiresAt: Long = 0L,
    val refreshCookie: String = "",
    val sessionSid: String = "",
    val sessionExpiresAt: Long = 0L,
    val user: SelfUser? = null,
    val sessionVersion: Long = 0L,
) {
    val isLoggedIn: Boolean
        get() = accessToken.isNotBlank() || refreshCookie.isNotBlank()

    val isAdmin: Boolean
        get() = (user?.role ?: 0) >= 10

    val hostLabel: String
        get() = baseUrl
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')

    val initial: String
        get() = name.firstOrNull()?.uppercase() ?: hostLabel.firstOrNull()?.uppercase() ?: "N"
}

@Serializable
data class Session(
    val sid: String = "",
    val current: Boolean = false,
    @SerialName("login_method") val loginMethod: String = "",
    val ip: String = "",
    @SerialName("user_agent") val userAgent: String = "",
    @SerialName("created_at") val createdAt: Long = 0L,
    @SerialName("last_active_at") val lastActiveAt: Long = 0L,
    @SerialName("expires_at") val expiresAt: Long = 0L,
)

@Serializable
data class EncryptionKeyData(
    val enabled: Boolean = false,
    val kid: String = "",
    @SerialName("public_key") val publicKey: String = "",
)

@Serializable
data class LoginRequest(
    val username: String,
    val password: String? = null,
    @SerialName("password_encrypted") val passwordEncrypted: String? = null,
    @SerialName("encryption_key_id") val encryptionKeyId: String? = null,
)

@Serializable
data class VerificationMethod(
    val method: String = "",
    val available: Boolean = false,
    val reason: String? = null,
)

@Serializable
data class LoginResult(
    @SerialName("require_verification") val requireVerification: Boolean = false,
    @SerialName("flow_token") val flowToken: String? = null,
    @SerialName("expires_at") val expiresAt: Long = 0L,
    val methods: List<VerificationMethod> = emptyList(),
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("token_type") val tokenType: String = "Bearer",
    @SerialName("access_expires_at") val accessExpiresAt: Long = 0L,
    val user: SelfUser? = null,
    val session: Session? = null,
)

@Serializable
data class Verify2FaRequest(
    @SerialName("flow_token") val flowToken: String,
    val method: String = "2fa",
    val code: String,
)

@Serializable
data class LogoutResult(
    @SerialName("revoked_sid") val revokedSid: String = "",
    @SerialName("cookie_cleared") val cookieCleared: Boolean = false,
)
