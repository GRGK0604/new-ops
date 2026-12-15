package com.newapi.ops.data

import com.newapi.ops.data.model.LoginResult
import com.newapi.ops.data.model.Site
import com.newapi.ops.util.CLEARTEXT_REJECTED_MESSAGE
import com.newapi.ops.util.isAllowedSiteUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.serializer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.coroutines.resumeWithException

val AppJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    isLenient = true
}

/**
 * [errorMessage] 是响应体里 OpenAI 风格的嵌套错误 `{"error":{"message":…}}` 的原文（没有时为 null）。
 * New-API 对不存在的 `/api/…` 路由走 Gin 的 NoRoute → `controller.RelayNotFound`，返回 404 和
 * `{"error":{"message":"Invalid URL (GET /api/xxx)","type":"invalid_request_error"}}`，据此能把
 * 「接口不存在」与业务上的 404 区分开（见 [isMissingRouteError]）。
 */
open class ApiException(
    override val message: String,
    val code: String? = null,
    val httpStatus: Int = 0,
    val errorMessage: String? = null,
) : Exception(message)

/** 响应体里嵌套错误 `error.message` 的原文；`error` 不是对象或没有 message 时为 null。 */
internal fun nestedErrorMessage(root: JsonObject): String? =
    ((root["error"] as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull

/**
 * 服务端没有 [path] 这个路由（旧版服务端）：404，且嵌套错误是 NoRoute 写的 `Invalid URL (METHOD /…path)`。
 * 路径按结尾比较，站点挂在子路径下（反向代理不剥前缀）时同样成立；查询串不在其中（服务端用的是 `URL.Path`）。
 * 业务上的 404（资源不存在）不带这段文字，不会被误判。
 */
fun isMissingRouteError(e: Throwable, path: String): Boolean {
    if (e !is ApiException || e.httpStatus != 404) return false
    val msg = e.errorMessage?.trim() ?: return false
    if (!msg.startsWith("Invalid URL (") || !msg.endsWith(")")) return false
    val target = msg.removePrefix("Invalid URL (").removeSuffix(")").substringAfter(' ', "").trimEnd('/')
    return target.endsWith(path.trimEnd('/'))
}

data class RawApiResponse<T>(
    val data: T,
    val headers: Headers,
)

class ApiClient private constructor(
    private val httpClient: OkHttpClient,
    private val noRedirectClient: OkHttpClient,
    private val siteStore: SiteStore,
    val json: Json,
    private val refreshMutex: Mutex,
    private val _authExpiredEvents: MutableSharedFlow<String>,
    private val boundSiteId: String?,
) {
    constructor(
        httpClient: OkHttpClient,
        siteStore: SiteStore,
        json: Json = AppJson,
    ) : this(
        httpClient = httpClient,
        noRedirectClient = httpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build(),
        siteStore = siteStore,
        json = json,
        refreshMutex = Mutex(),
        _authExpiredEvents = MutableSharedFlow(extraBufferCapacity = 4),
        boundSiteId = null,
    )

    val authExpiredEvents: SharedFlow<String> = _authExpiredEvents.asSharedFlow()

    fun forSite(siteId: String): ApiClient = ApiClient(
        httpClient = httpClient,
        noRedirectClient = noRedirectClient,
        siteStore = siteStore,
        json = json,
        refreshMutex = refreshMutex,
        _authExpiredEvents = _authExpiredEvents,
        boundSiteId = siteId,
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
            executeCall(req, allowRedirects = false).use {}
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
        refreshCookie: String = site.refreshCookie,
    ): Request {
        val builder = Request.Builder()
            .url(buildUrl(site.baseUrl, path, emptyMap()))
            .post(EMPTY_BODY)
        if (includeBearer && site.accessToken.isNotBlank()) {
            builder.header("Authorization", "Bearer ${site.accessToken}")
        }
        if (refreshCookie.isNotBlank()) {
            builder.header("Cookie", "$REFRESH_COOKIE_NAME=$refreshCookie")
        }
        if (site.sessionSid.isNotBlank()) {
            builder.header("X-Auth-Session", site.sessionSid)
        }
        originOf(site.baseUrl)?.let { builder.header("Origin", it) }
        return builder.build()
    }

    private fun checkActiveSite() {
        if (boundSiteId != null && siteStore.currentSite.value?.id != boundSiteId) {
            throw CancellationException("站点已切换")
        }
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
        checkActiveSite()

        val site = when {
            boundSiteId != null -> siteStore.getSite(boundSiteId).also {
                if (authenticated && (it == null || !it.isLoggedIn)) {
                    throw ApiException("未登录站点", "AUTH_UNAUTHORIZED", 401)
                }
            }
            authenticated -> siteStore.currentSite.value
                ?: throw ApiException("未登录站点", "AUTH_UNAUTHORIZED", 401)
            else -> null
        }

        val resolvedBaseUrl: String = baseUrl
            ?: site?.baseUrl
            ?: (if (boundSiteId == null) siteStore.currentSite.value?.baseUrl else null)
            ?: throw ApiException("未配置站点地址")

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
                val refreshedToken = refreshAccessToken(site.id, failedToken = token)
                checkActiveSite()
                val retryAttempt = attempt(refreshedToken)
                if (retryAttempt.isSuccess) return retryAttempt.getOrThrow()
                val retryErr = retryAttempt.exceptionOrNull() as? ApiException
                    ?: throw retryAttempt.exceptionOrNull()!!
                if (retryErr.httpStatus == 401 && isTerminalAuthError(retryErr.code)) {
                    expireSession(site.id, expectedAccessToken = refreshedToken)
                }
                throw retryErr
            }
            if (isTerminalAuthError(err.code)) {
                expireSession(site.id, expectedRefreshCookie = site.refreshCookie, expectedAccessToken = token)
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
        return refreshAccessToken(site.id, failedToken = site.accessToken)
    }

    private suspend fun refreshAccessToken(siteId: String, failedToken: String?): String {
        return refreshMutex.withLock {
            val latest = siteStore.getSite(siteId)
                ?: throw ApiException("未找到站点信息", "AUTH_UNAUTHORIZED", 401)
            if (!latest.isLoggedIn) {
                throw ApiException("登录已过期，请重新登录", "AUTH_UNAUTHORIZED", 401)
            }
            val nowSec = System.currentTimeMillis() / 1000L
            if (latest.accessToken.isNotBlank() &&
                latest.accessToken != failedToken &&
                (latest.accessExpiresAt == 0L || nowSec < latest.accessExpiresAt - REFRESH_LEEWAY_SEC)
            ) {
                return@withLock latest.accessToken
            }

            val startedRefreshCookie = latest.refreshCookie
            val startedAccessToken = latest.accessToken

            if (startedRefreshCookie.isBlank()) {
                expireSession(
                    siteId = siteId,
                    expectedRefreshCookie = startedRefreshCookie,
                    expectedAccessToken = startedAccessToken,
                )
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
                    refreshCookie = startedRefreshCookie,
                ),
                allowRedirects = false,
                deserializer = LoginResult.serializer(),
            )

            if (result.isSuccess) {
                val raw = result.getOrThrow()
                val loginData = raw.data
                val rotatedCookie = extractRefreshCookie(raw.headers)
                if (loginData.accessToken.isBlank()) {
                    expireSession(
                        siteId = siteId,
                        expectedRefreshCookie = startedRefreshCookie,
                        expectedAccessToken = startedAccessToken,
                    )
                    throw ApiException("会话续期失败，请重新登录", "AUTH_UNAUTHORIZED", 401)
                }
                val updated = siteStore.updateSession(
                    siteId = siteId,
                    accessToken = loginData.accessToken,
                    accessExpiresAt = loginData.accessExpiresAt,
                    refreshCookie = rotatedCookie,
                    sessionSid = loginData.session?.sid,
                    sessionExpiresAt = loginData.session?.expiresAt,
                    user = loginData.user,
                    expectedRefreshCookie = startedRefreshCookie,
                    expectedAccessToken = startedAccessToken,
                ) ?: throw ApiException("登录状态已变更", "AUTH_UNAUTHORIZED", 401)
                return@withLock updated.accessToken
            }

            val err = result.exceptionOrNull() as? ApiException
                ?: throw result.exceptionOrNull()!!

            if (err.code == "AUTH_REFRESH_RACE") {
                val rechecked = siteStore.getSite(siteId)
                if (rechecked != null &&
                    rechecked.accessToken.isNotBlank() &&
                    rechecked.accessToken != failedToken
                ) {
                    return@withLock rechecked.accessToken
                }
            }

            if (err.httpStatus == 401 || err.httpStatus == 403 || err.httpStatus == 409) {
                expireSession(
                    siteId = siteId,
                    expectedRefreshCookie = startedRefreshCookie,
                    expectedAccessToken = startedAccessToken,
                )
                throw ApiException(
                    message = err.message.ifBlank { "登录已过期，请重新登录" },
                    code = err.code ?: "AUTH_SESSION_REVOKED",
                    httpStatus = err.httpStatus,
                )
            }
            throw err
        }
    }

    private fun expireSession(
        siteId: String,
        expectedRefreshCookie: String? = null,
        expectedAccessToken: String? = null,
    ) {
        val cleared = siteStore.clearSession(
            siteId = siteId,
            expectedRefreshCookie = expectedRefreshCookie,
            expectedAccessToken = expectedAccessToken,
        )
        if (cleared) {
            _authExpiredEvents.tryEmit(siteId)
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
        val response = try {
            executeCall(request, allowRedirects)
        } catch (e: ApiException) {
            return Result.failure(e)
        }

        // executeCall 恢复之后到这里之间没有挂起点：response 一定由这里的 use 关闭，
        // 包括 withContext 因取消而抛出的情况。
        return response.use { res ->
            withContext(Dispatchers.IO) {
                val httpStatus = res.code
                val headers = res.headers

                if (!allowRedirects && httpStatus in 300..399) {
                    return@withContext Result.failure(
                        ApiException("服务器返回重定向 ($httpStatus)，请检查站点地址是否准确", null, httpStatus),
                    )
                }

                val rawBody = res.body?.string().orEmpty()

                if (rawBody.isBlank()) {
                    if (!res.isSuccessful) {
                        return@withContext Result.failure(
                            ApiException(httpStatusMessage(httpStatus), null, httpStatus),
                        )
                    }
                    return@withContext decodeData(null, deserializer, headers)
                }

                val rootObj = try {
                    json.parseToJsonElement(rawBody).jsonObject
                } catch (_: Exception) {
                    val msg = if (!res.isSuccessful) {
                        httpStatusMessage(httpStatus)
                    } else {
                        "服务器返回格式异常"
                    }
                    return@withContext Result.failure(ApiException(msg, null, httpStatus))
                }

                val success = rootObj["success"]?.jsonPrimitive?.booleanOrNull
                val message = rootObj["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val code = rootObj["code"]?.jsonPrimitive?.contentOrNull

                if (!res.isSuccessful || success == false) {
                    val errMsg = knownErrorCodeMessage(code)
                        ?: message.ifBlank { httpStatusMessage(httpStatus) }
                    return@withContext Result.failure(
                        ApiException(errMsg, code, httpStatus, errorMessage = nestedErrorMessage(rootObj)),
                    )
                }

                val dataElement: JsonElement? = if ("data" in rootObj) rootObj["data"] else rootObj
                decodeData(dataElement, deserializer, headers)
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> decodeData(
        element: JsonElement?,
        deserializer: DeserializationStrategy<T>,
        headers: Headers,
    ): Result<RawApiResponse<T>> {
        if (deserializer.descriptor.serialName == "kotlin.Unit") {
            return Result.success(RawApiResponse(Unit as T, headers))
        }
        if (element == null || element is JsonNull) {
            if (deserializer.descriptor.isNullable) {
                return Result.success(RawApiResponse(null as T, headers))
            }
            return Result.failure(ApiException("服务器未返回数据"))
        }
        return try {
            val decoded = json.decodeFromJsonElement(deserializer, element)
            Result.success(RawApiResponse(decoded, headers))
        } catch (e: Exception) {
            Result.failure(ApiException("数据解析失败：${e.message ?: "格式不匹配"}"))
        }
    }

    /**
     * enqueue 本身不阻塞，所以不切 IO。响应用带取消清理的 resume 交付：恢复之后、调用方拿到之前
     * 被取消时，由 onCancellation 关闭 response；取消时同时 cancel 掉 OkHttp 的 call。
     */
    private suspend fun executeCall(request: Request, allowRedirects: Boolean): Response {
        val client = if (allowRedirects) httpClient else noRedirectClient
        return suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!cont.isActive) return
                    val msg = when (e) {
                        is SocketTimeoutException -> "请求超时，请稍后重试"
                        is UnknownHostException -> "无法解析服务器域名，请检查站点地址"
                        is ConnectException -> "无法连接到服务器，请检查网络或地址"
                        else -> "网络请求失败：${e.message ?: "请检查网络连接"}"
                    }
                    cont.resumeWithException(ApiException(msg))
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) {
                        cont.resume(response) { _, value, _ -> value.close() }
                    } else {
                        response.close()
                    }
                }
            })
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

    private fun knownErrorCodeMessage(code: String?): String? = when (code) {
        "AUTH_SESSION_LIMIT" -> "登录设备数已达上限，请在其他设备退出或在网页端管理登录会话"
        "AUTH_UNAUTHORIZED" -> "未登录或凭证无效，请重新登录"
        "AUTH_TOKEN_EXPIRED" -> "登录凭证已过期，请重新登录"
        "AUTH_SESSION_REVOKED" -> "当前登录会话已失效，请重新登录"
        "AUTH_USER_DISABLED" -> "该账号已被禁用，请联系管理员"
        "AUTH_USER_INVALID" -> "账号状态异常，请重新登录"
        "AUTH_INSUFFICIENT_PRIVILEGE" -> "权限不足，无法执行该操作"
        "AUTH_SESSION_REQUIRED" -> "该操作需要完整的登录会话"
        "AUTH_ORIGIN_FORBIDDEN" -> "请求来源不被允许，请检查站点配置"
        "AUTH_SESSION_MISMATCH" -> "登录会话不匹配，请重新登录"
        "AUTH_REFRESH_RACE" -> "会话正在续期，请稍后重试"
        "AUTH_SESSION_ISSUANCE_LIMIT" -> "登录过于频繁，请稍后再试"
        "AUTH_INTERNAL_ERROR" -> "认证服务暂时异常，请稍后重试"
        "AUTH_SESSION_NOT_FOUND" -> "该登录会话已不存在"
        "ACCESS_TOKEN_EXPIRED" -> "访问令牌已过期"
        "ACCESS_TOKEN_LEGACY_RETIRED" -> "旧版访问令牌已停用，请重新生成"
        "ACCESS_TOKEN_ROUTE_UNDECLARED", "ACCESS_TOKEN_SCOPE_DENIED" -> "当前访问令牌缺少所需权限"
        "SECURITY_PROOF_REQUIRED" -> "该操作需要安全验证"
        "SECURITY_PROOF_EXPIRED" -> "安全验证已过期，请重新验证"
        "SECURITY_PROOF_CONSUMED" -> "安全验证已失效，请重新验证"
        "SECURITY_VERIFICATION_FAILED" -> "安全验证未通过，请检查密码或验证码"
        "SECURITY_VERIFICATION_LOCKED" -> "验证失败次数过多，已暂时锁定，请稍后再试"
        "SECURITY_METHOD_UNAVAILABLE" -> "当前验证方式不可用"
        "TWOFA_CODE_INVALID" -> "两步验证码错误"
        "AUTH_FLOW_INVALID" -> "验证流程已过期，请重新登录"
        else -> null
    }

    private fun httpStatusMessage(status: Int): String = when (status) {
        400 -> "请求参数错误 (400)"
        401 -> "未登录或登录已过期 (401)"
        403 -> "权限不足 (403)"
        404 -> "接口或资源不存在 (404)"
        409 -> "请求状态冲突 (409)"
        429 -> "请求过于频繁，请稍后再试 (429)"
        in 500..599 -> "服务器异常 ($status)"
        else -> "请求失败 ($status)"
    }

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
