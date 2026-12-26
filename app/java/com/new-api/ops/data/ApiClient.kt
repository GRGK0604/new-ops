package com.newapi.ops.data

import com.newapi.ops.data.model.LoginResult
import com.newapi.ops.data.model.Site
import com.newapi.ops.util.CLEARTEXT_REJECTED_MESSAGE
import com.newapi.ops.util.isAllowedSiteUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

class ApiClient private constructor(
    private val httpClient: OkHttpClient,
    private val noRedirectClient: OkHttpClient,
    private val siteStore: SiteStore,
    val json: Json,
    private val refreshMutex: Mutex,
    private val _authExpiredEvents: MutableSharedFlow<String>,
    private val boundSiteId: String?,
    private val boundSessionVersion: Long,
) {
    constructor(
        httpClient: OkHttpClient,
        siteStore: SiteStore,
        json: Json = AppJson,
    ) : this(
        // 公开接口允许重定向，每一跳都在发送前重新检查明文地址。
        httpClient = httpClient.newBuilder().addNetworkInterceptor { chain ->
            if (!isAllowedSiteUrl(chain.request().url.toString())) throw CleartextRejected()
            chain.proceed(chain.request())
        }.build(),
        noRedirectClient = httpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build(),
        siteStore = siteStore,
        json = json,
        refreshMutex = Mutex(),
        _authExpiredEvents = MutableSharedFlow(extraBufferCapacity = 4),
        boundSiteId = null,
        boundSessionVersion = 0L,
    )

    val authExpiredEvents: SharedFlow<String> = _authExpiredEvents.asSharedFlow()

    fun forSite(siteId: String, sessionVersion: Long): ApiClient = ApiClient(
        httpClient = httpClient,
        noRedirectClient = noRedirectClient,
        siteStore = siteStore,
        json = json,
        refreshMutex = refreshMutex,
        _authExpiredEvents = _authExpiredEvents,
        boundSiteId = siteId,
        boundSessionVersion = sessionVersion,
    )

    suspend inline fun <reified T> get(
        path: String,
        query: Map<String, String?> = emptyMap(),
        baseUrl: String? = null,
        authenticated: Boolean = true,
    ): T = request("GET", path, query, null, baseUrl, authenticated, emptyMap(), json.serializersModule.serializer<T>()).data

    suspend inline fun <reified Req, reified Res> post(
        path: String,
        body: Req,
        query: Map<String, String?> = emptyMap(),
        baseUrl: String? = null,
        authenticated: Boolean = true,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Res = postRaw<Req, Res>(path, body, query, baseUrl, authenticated, extraHeaders).data

    suspend inline fun <reified Res> post(
        path: String,
        query: Map<String, String?> = emptyMap(),
        baseUrl: String? = null,
        authenticated: Boolean = true,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Res = request("POST", path, query, "", baseUrl, authenticated, extraHeaders, json.serializersModule.serializer<Res>()).data

    suspend inline fun <reified Req, reified Res> put(
        path: String,
        body: Req,
        query: Map<String, String?> = emptyMap(),
        baseUrl: String? = null,
        authenticated: Boolean = true,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Res = request(
        method = "PUT",
        path = path,
        query = query,
        bodyText = json.encodeToString(json.serializersModule.serializer<Req>(), body),
        baseUrl = baseUrl,
        authenticated = authenticated,
        extraHeaders = extraHeaders,
        deserializer = json.serializersModule.serializer<Res>(),
    ).data

    suspend inline fun <reified Res> delete(
        path: String,
        query: Map<String, String?> = emptyMap(),
        baseUrl: String? = null,
        authenticated: Boolean = true,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Res = request("DELETE", path, query, null, baseUrl, authenticated, extraHeaders, json.serializersModule.serializer<Res>()).data

    suspend inline fun <reified Req, reified Res> postRaw(
        path: String,
        body: Req,
        query: Map<String, String?> = emptyMap(),
        baseUrl: String? = null,
        authenticated: Boolean = false,
        extraHeaders: Map<String, String> = emptyMap(),
    ): RawApiResponse<Res> = request(
        method = "POST",
        path = path,
        query = query,
        bodyText = json.encodeToString(json.serializersModule.serializer<Req>(), body),
        baseUrl = baseUrl,
        authenticated = authenticated,
        extraHeaders = extraHeaders,
        deserializer = json.serializersModule.serializer<Res>(),
    )

    suspend fun postLogout(site: Site) {
        if (!isAllowedSiteUrl(site.baseUrl)) return
        val req = buildSessionRequest(site, "/api/user/auth/logout", includeBearer = true)
        try {
            noRedirectClient.executeCall(req) { Unit }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best-effort server revoke; local credentials are already cleared.
        }
    }

    private fun buildSessionRequest(
        site: Site,
        path: String,
        includeBearer: Boolean,
    ): Request {
        val builder = Request.Builder()
            .url(buildUrl(site.baseUrl, path, emptyMap()))
            .post(EMPTY_BODY)
        if (includeBearer && site.accessToken.isNotBlank()) {
            builder.header("Authorization", "Bearer ${site.accessToken}")
        }
        if (site.refreshCookie.isNotBlank()) {
            builder.header("Cookie", "$REFRESH_COOKIE_NAME=${site.refreshCookie}")
        }
        if (site.sessionSid.isNotBlank()) {
            builder.header("X-Auth-Session", site.sessionSid)
        }
        originOf(site.baseUrl)?.let { builder.header("Origin", it) }
        return builder.build()
    }

    /** 检查和取凭证使用同一个快照，旧外壳不得借用同站点下一次登录的令牌。 */
    private fun checkActiveSite(): Site? {
        val active = siteStore.currentSite.value
        if (boundSiteId == null) return active
        if (active == null || active.id != boundSiteId || !SiteStore.isSameSession(active, boundSessionVersion)) {
            throw CancellationException("站点或登录状态已切换")
        }
        return active
    }

    suspend fun <T> request(
        method: String,
        path: String,
        query: Map<String, String?> = emptyMap(),
        bodyText: String? = null,
        baseUrl: String? = null,
        authenticated: Boolean = true,
        extraHeaders: Map<String, String> = emptyMap(),
        deserializer: DeserializationStrategy<T>,
    ): RawApiResponse<T> {
        val site = checkActiveSite()
        if (authenticated && site?.isLoggedIn != true) {
            throw ApiException("未登录站点", "AUTH_UNAUTHORIZED", 401)
        }
        val resolvedBaseUrl = baseUrl ?: site?.baseUrl ?: throw ApiException("未配置站点地址")
        if (authenticated && resolvedBaseUrl != site?.baseUrl) throw ApiException("请求地址与登录站点不匹配")

        if (!isAllowedSiteUrl(resolvedBaseUrl)) {
            throw ApiException(CLEARTEXT_REJECTED_MESSAGE)
        }

        val allowRedirects = !authenticated &&
            !path.startsWith("/api/user/login") &&
            !path.startsWith("/api/user/auth/")

        suspend fun attempt(bearer: String?): Result<RawApiResponse<T>> {
            val res = executeAndParse(
                method = method,
                baseUrl = resolvedBaseUrl,
                path = path,
                query = query,
                bodyText = bodyText,
                bearerToken = bearer,
                extraHeaders = extraHeaders,
                allowRedirects = allowRedirects,
                deserializer = deserializer,
            )
            checkActiveSite()
            return res
        }

        val token = if (authenticated && site != null) ensureFreshToken(site) else null
        checkActiveSite()

        val firstAttempt = attempt(token)
        if (firstAttempt.isSuccess) return firstAttempt.getOrThrow()

        val err = firstAttempt.exceptionOrNull() as? ApiException
            ?: throw firstAttempt.exceptionOrNull()!!

        if (authenticated && site != null && err.httpStatus == 401) {
            val shouldRefresh = err.code == "AUTH_TOKEN_EXPIRED" ||
                (err.code == null && siteStore.getSite(site.id)?.refreshCookie?.isNotBlank() == true)
            if (shouldRefresh) {
                val refreshedToken = refreshAccessToken(site, failedToken = token)
                checkActiveSite()
                val retryAttempt = attempt(refreshedToken)
                if (retryAttempt.isSuccess) return retryAttempt.getOrThrow()
                val retryErr = retryAttempt.exceptionOrNull() as? ApiException
                    ?: throw retryAttempt.exceptionOrNull()!!
                if (retryErr.httpStatus == 401 && isTerminalAuthError(retryErr.code)) {
                    expireSession(site, expectedAccessToken = refreshedToken)
                }
                throw retryErr
            }
            if (isTerminalAuthError(err.code)) {
                expireSession(site, expectedAccessToken = token)
            }
        }
        throw err
    }

    private suspend fun ensureFreshToken(site: Site): String {
        val nowSec = System.currentTimeMillis() / 1000L
        val needsRefresh = site.accessToken.isBlank() ||
            (site.accessExpiresAt > 0L && nowSec >= site.accessExpiresAt - REFRESH_LEEWAY_SEC)
        if (!needsRefresh) {
            return site.accessToken
        }
        return refreshAccessToken(site, failedToken = site.accessToken)
    }

    private suspend fun refreshAccessToken(site: Site, failedToken: String?): String {
        return refreshMutex.withLock {
            val latest = checkActiveSite()
            if (latest == null || latest.id != site.id || !SiteStore.isSameSession(latest, site.sessionVersion)) {
                throw CancellationException("续期前登录状态已变更")
            }
            val nowSec = System.currentTimeMillis() / 1000L
            if (latest.accessToken.isNotBlank() &&
                latest.accessToken != failedToken &&
                (latest.accessExpiresAt == 0L || nowSec < latest.accessExpiresAt - REFRESH_LEEWAY_SEC)
            ) {
                return@withLock latest.accessToken
            }

            if (latest.refreshCookie.isBlank()) {
                expireSession(latest)
                throw ApiException("登录已过期，请重新登录", "AUTH_UNAUTHORIZED", 401)
            }

            if (!isAllowedSiteUrl(latest.baseUrl)) {
                throw ApiException(CLEARTEXT_REJECTED_MESSAGE)
            }

            val result = executeAndParse(
                request = buildSessionRequest(
                    site = latest,
                    path = "/api/user/auth/refresh",
                    includeBearer = false,
                ),
                allowRedirects = false,
                deserializer = LoginResult.serializer(),
            )

            if (result.isSuccess) {
                val raw = result.getOrThrow()
                val loginData = raw.data
                val rotatedCookie = extractRefreshCookie(raw.headers)
                if (loginData.accessToken.isBlank()) {
                    expireSession(latest)
                    throw ApiException("会话续期失败，请重新登录", "AUTH_UNAUTHORIZED", 401)
                }
                val updated = siteStore.updateSession(
                    expected = latest,
                    accessToken = loginData.accessToken,
                    accessExpiresAt = loginData.accessExpiresAt,
                    refreshCookie = rotatedCookie,
                    sessionSid = loginData.session?.sid,
                    sessionExpiresAt = loginData.session?.expiresAt,
                    user = loginData.user,
                ) ?: throw ApiException("登录状态已变更", "AUTH_UNAUTHORIZED", 401)
                return@withLock updated.accessToken
            }

            val err = result.exceptionOrNull() as? ApiException
                ?: throw result.exceptionOrNull()!!

            if (err.code == "AUTH_REFRESH_RACE") {
                val rechecked = siteStore.getSite(site.id)
                if (rechecked != null && SiteStore.isSameSession(rechecked, site.sessionVersion) &&
                    rechecked.accessToken.isNotBlank() &&
                    rechecked.accessToken != failedToken
                ) {
                    return@withLock rechecked.accessToken
                }
            }

            if (err.httpStatus == 401 || err.httpStatus == 403 || err.httpStatus == 409) {
                expireSession(latest)
                throw ApiException(
                    message = err.message.ifBlank { "登录已过期，请重新登录" },
                    code = err.code ?: "AUTH_SESSION_REVOKED",
                    httpStatus = err.httpStatus,
                )
            }
            throw err
        }
    }

    private fun expireSession(site: Site, expectedAccessToken: String? = site.accessToken) {
        val cleared = siteStore.clearSession(
            siteId = site.id,
            sessionVersion = site.sessionVersion,
            expectedRefreshCookie = site.refreshCookie.takeIf { expectedAccessToken == site.accessToken },
            expectedAccessToken = expectedAccessToken,
        )
        if (cleared) {
            _authExpiredEvents.tryEmit(site.id)
        }
    }

    private suspend fun <T> executeAndParse(
        method: String,
        baseUrl: String,
        path: String,
        query: Map<String, String?>,
        bodyText: String?,
        bearerToken: String?,
        extraHeaders: Map<String, String>,
        allowRedirects: Boolean,
        deserializer: DeserializationStrategy<T>,
    ): Result<RawApiResponse<T>> {
        val url = try {
            buildUrl(baseUrl, path, query)
        } catch (e: ApiException) {
            return Result.failure(e)
        }

        val reqBody: RequestBody? = when (method) {
            "POST", "PUT", "PATCH" -> {
                if (bodyText.isNullOrEmpty()) EMPTY_BODY
                else bodyText.toRequestBody(JSON_MEDIA_TYPE)
            }
            else -> null
        }

        val builder = Request.Builder()
            .url(url)
            .method(method, reqBody)
            .header("Accept", "application/json")

        if (!bearerToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $bearerToken")
        }
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }

        return executeAndParse(builder.build(), allowRedirects, deserializer)
    }

    private suspend fun <T> executeAndParse(
        request: Request,
        allowRedirects: Boolean,
        deserializer: DeserializationStrategy<T>,
    ): Result<RawApiResponse<T>> {
        return try {
            val client = if (allowRedirects) httpClient else noRedirectClient
            client.executeCall(request) { res ->
                json.parseApiResponse(res, allowRedirects, deserializer)
            }
        } catch (e: ApiException) {
            Result.failure(e)
        }
    }

    private fun buildUrl(baseUrl: String, path: String, query: Map<String, String?>): String {
        val cleanBase = baseUrl.trimEnd('/')
        val cleanPath = if (path.startsWith("/")) path else "/$path"
        val parsed = (cleanBase + cleanPath).toHttpUrlOrNull()
            ?: throw ApiException("站点地址格式无效")
        val builder = parsed.newBuilder()
        query.forEach { (k, v) ->
            if (v != null) builder.addQueryParameter(k, v)
        }
        return builder.build().toString()
    }

    private fun originOf(baseUrl: String): String? {
        val url = baseUrl.toHttpUrlOrNull() ?: return null
        if (!url.scheme.equals("https", ignoreCase = true)) return null
        val defaultPort = okhttp3.HttpUrl.defaultPort(url.scheme)
        return if (url.port != defaultPort) {
            "${url.scheme}://${url.host}:${url.port}"
        } else {
            "${url.scheme}://${url.host}"
        }
    }

    private fun isTerminalAuthError(code: String?): Boolean =
        code == null || code in TERMINAL_AUTH_CODES

    companion object {
        const val REFRESH_COOKIE_NAME = "new_api_refresh"
        private const val REFRESH_LEEWAY_SEC = 60L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val EMPTY_BODY = ByteArray(0).toRequestBody(null)

        private val TERMINAL_AUTH_CODES = setOf(
            "AUTH_UNAUTHORIZED",
            "AUTH_SESSION_REVOKED",
            "AUTH_USER_DISABLED",
            "AUTH_USER_INVALID",
            "ACCESS_TOKEN_EXPIRED",
            "ACCESS_TOKEN_LEGACY_RETIRED",
        )

        fun extractRefreshCookie(headers: Headers): String? {
            for (header in headers.values("Set-Cookie")) {
                val firstPair = header.substringBefore(';').trim()
                val idx = firstPair.indexOf('=')
                if (idx <= 0) continue
                val name = firstPair.substring(0, idx).trim()
                val value = firstPair.substring(idx + 1).trim()
                if (name == REFRESH_COOKIE_NAME && value.isNotEmpty()) {
                    return value
                }
            }
            return null
        }
    }
}
