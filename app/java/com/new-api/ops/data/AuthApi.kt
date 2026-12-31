package com.newapi.ops.data

import android.util.Base64
import com.newapi.ops.data.model.EncryptionKeyData
import com.newapi.ops.data.model.LoginRequest
import com.newapi.ops.data.model.LoginResult
import com.newapi.ops.data.model.SelfUser
import com.newapi.ops.data.model.Site
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.data.model.Verify2FaRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.KeyFactory
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

data class AuthResponse(
    val result: LoginResult,
    val refreshCookie: String?,
)

class AuthApi(private val api: ApiClient) {

    suspend fun getStatus(baseUrl: String): SiteStatus =
        api.get(path = "/api/status", baseUrl = baseUrl, authenticated = false)

    internal suspend fun getEncryptionKey(baseUrl: String?, required: Boolean): EncryptionKeyData? {
        val key = try {
            api.get<EncryptionKeyData>("/api/user/login/encryption-key", baseUrl = baseUrl, authenticated = false)
        } catch (e: ApiException) {
            if (!required) return null
            throw ApiException("获取登录加密公钥失败：${e.message}", e.code, e.httpStatus)
        }
        if (!key.enabled && !required) return null
        if (!key.enabled || key.publicKey.isBlank() || key.kid.isBlank()) {
            throw ApiException("站点要求加密密码，但未返回有效公钥或密钥 ID，请刷新后重试")
        }
        return key
    }

    suspend fun login(
        baseUrl: String,
        username: String,
        password: String,
        encryptionRequired: Boolean,
    ): AuthResponse {
        val encryptionKey = getEncryptionKey(baseUrl, encryptionRequired)
        val request = if (encryptionKey != null) {
            val encrypted = encryptPassword(password, encryptionKey.publicKey)
            LoginRequest(
                username = username,
                passwordEncrypted = encrypted,
                encryptionKeyId = encryptionKey.kid,
            )
        } else {
            LoginRequest(username = username, password = password)
        }
        val raw = api.postRaw<LoginRequest, LoginResult>(
            path = "/api/user/login",
            body = request,
            baseUrl = baseUrl,
            authenticated = false,
        )
        return AuthResponse(raw.data, ApiClient.extractRefreshCookie(raw.headers))
    }

    suspend fun verify2Fa(
        baseUrl: String,
        flowToken: String,
        code: String,
    ): AuthResponse {
        val raw = api.postRaw<Verify2FaRequest, LoginResult>(
            path = "/api/user/login/2fa",
            body = Verify2FaRequest(flowToken = flowToken, method = "2fa", code = code),
            baseUrl = baseUrl,
            authenticated = false,
        )
        return AuthResponse(raw.data, ApiClient.extractRefreshCookie(raw.headers))
    }

    suspend fun getSelf(): SelfUser =
        api.get(path = "/api/user/self", authenticated = true)

    suspend fun logout(site: Site) {
        api.postLogout(site)
    }

    suspend fun encryptPassword(password: String, publicKeyPem: String): String =
        withContext(Dispatchers.Default) {
            encryptPasswordRsaOaep(password, publicKeyPem)
        }

    private fun encryptPasswordRsaOaep(password: String, publicKeyPem: String): String {
        val stripped = publicKeyPem
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace("\\s".toRegex(), "")
        val keyBytes = Base64.decode(stripped, Base64.DEFAULT)
        val publicKey = KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(keyBytes))
        val cipher = Cipher.getInstance("RSA/ECB/OAEPPadding")
        val oaepSpec = OAEPParameterSpec(
            "SHA-256",
            "MGF1",
            MGF1ParameterSpec.SHA256,
            PSource.PSpecified.DEFAULT,
        )
        cipher.init(Cipher.ENCRYPT_MODE, publicKey, oaepSpec)
        val encrypted = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }
}
