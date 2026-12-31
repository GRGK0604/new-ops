package com.newapi.ops.data

import com.newapi.ops.util.CLEARTEXT_REJECTED_MESSAGE
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

val AppJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    isLenient = true
}

open class ApiException(
    override val message: String,
    val code: String? = null,
    val httpStatus: Int = 0,
    val errorMessage: String? = null,
    internal val errorData: JsonElement? = null,
) : Exception(message)

internal fun nestedErrorMessage(root: JsonObject): String? =
    ((root["error"] as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull

/** 只有服务端明确指出请求路径不存在时才能判定缺少接口。反向代理可能保留站点前缀。 */
internal fun isMissingRouteError(e: Throwable, path: String): Boolean {
    if (e !is ApiException || e.httpStatus != 404) return false
    val message = e.errorMessage?.trim() ?: return false
    if (!message.startsWith("Invalid URL (GET /") || !message.endsWith(')')) return false
    val target = message.removePrefix("Invalid URL (GET ").removeSuffix(")").trimEnd('/')
    return target.endsWith(path.trimEnd('/'))
}

data class RawApiResponse<T>(
    val data: T,
    val headers: Headers,
)

/** 在 OkHttp 工作线程消费并关闭响应，读取响应体期间取消协程也能中断请求。 */
internal suspend fun <T> OkHttpClient.executeCall(request: Request, consume: (Response) -> T): T {
    return suspendCancellableCoroutine { cont ->
        val call = newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = fail(e)

            private fun fail(e: IOException, status: Int = 0) {
                if (!cont.isActive) return
                val msg = when (e) {
                    is SocketTimeoutException -> "请求超时，请稍后重试"
                    is UnknownHostException -> "无法解析服务器域名，请检查站点地址"
                    is ConnectException -> "无法连接到服务器，请检查网络或地址"
                    is SSLException -> "安全连接失败，请检查服务器证书"
                    else -> if (status == 0) "网络请求失败，请检查网络连接" else "服务器响应读取失败，请检查网络连接"
                }
                cont.resumeWithException(ApiException(msg, httpStatus = status))
            }

            override fun onResponse(call: Call, response: Response) {
                val result = try {
                    response.use {
                        if (!cont.isActive) return
                        consume(it)
                    }
                } catch (e: CancellationException) {
                    cont.cancel(e)
                    return
                } catch (e: IOException) {
                    fail(e, response.code)
                    return
                } catch (_: Exception) {
                    cont.resumeWithException(ApiException("服务器返回格式异常", httpStatus = response.code))
                    return
                }
                cont.resume(result)
            }
        })
    }
}

internal fun <T> Json.parseApiResponse(
    res: Response,
    deserializer: DeserializationStrategy<T>,
): Result<RawApiResponse<T>> {
    val httpStatus = res.code
    val headers = res.headers

    // OkHttp 已跟随允许的跳转，剩余的重定向响应不能当作业务数据。
    if (httpStatus in 300..399) {
        val target = res.header("Location")?.let { res.request.url.resolve(it) }
        val message = if (target?.isHttps == false) CLEARTEXT_REJECTED_MESSAGE
            else "服务器返回重定向 ($httpStatus)，请检查站点地址是否准确"
        return Result.failure(ApiException(message, httpStatus = httpStatus))
    }

    val requiresSuccess = deserializer.descriptor.serialName == "kotlin.Unit" ||
        when (res.request.method) {
            "POST", "PUT", "PATCH", "DELETE" -> true
            else -> false
        }
    val rawBody = res.body?.string().orEmpty()

    if (rawBody.isBlank()) {
        if (!res.isSuccessful) {
            return Result.failure(
                ApiException(httpStatusMessage(httpStatus), null, httpStatus),
            )
        }
        if (requiresSuccess && httpStatus != 204) {
            return Result.failure(ApiException("服务器未确认写入结果，请刷新核对", httpStatus = httpStatus))
        }
        return decodeData(null, deserializer, headers, httpStatus)
    }

    val rootObj = try {
        parseToJsonElement(rawBody).jsonObject
    } catch (_: IllegalArgumentException) {
        val msg = if (!res.isSuccessful) {
            httpStatusMessage(httpStatus)
        } else {
            "服务器返回格式异常"
        }
        return Result.failure(ApiException(msg, null, httpStatus))
    }

    val success = (rootObj["success"] as? JsonPrimitive)?.booleanOrNull
    val message = (rootObj["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
    val code = (rootObj["code"] as? JsonPrimitive)?.contentOrNull
    if (("success" in rootObj && success == null) ||
        ("message" in rootObj && rootObj["message"] !is JsonPrimitive) ||
        ("code" in rootObj && rootObj["code"] !is JsonPrimitive)
    ) {
        val msg = if (res.isSuccessful) "服务器返回格式异常" else httpStatusMessage(httpStatus)
        return Result.failure(ApiException(msg, code, httpStatus))
    }

    if (!res.isSuccessful || success == false) {
        val errMsg = knownErrorCodeMessage(code)
            ?: message.ifBlank { httpStatusMessage(httpStatus) }
        return Result.failure(
            ApiException(
                errMsg, code, httpStatus,
                errorMessage = nestedErrorMessage(rootObj),
                errorData = if (rootObj["success"] == JsonPrimitive(false)) rootObj["data"] else null,
            ),
        )
    }

    if (requiresSuccess && rootObj["success"] != JsonPrimitive(true)) {
        val nested = nestedErrorMessage(rootObj)
        val reason = knownErrorCodeMessage(code) ?: message.ifBlank { nested ?: "服务器未确认写入结果，请刷新核对" }
        return Result.failure(ApiException(reason, code, httpStatus, errorMessage = nested))
    }

    val dataElement: JsonElement? = if ("data" in rootObj) rootObj["data"] else rootObj
    return decodeData(dataElement, deserializer, headers, httpStatus)
}

@Suppress("UNCHECKED_CAST")
private fun <T> Json.decodeData(
    element: JsonElement?,
    deserializer: DeserializationStrategy<T>,
    headers: Headers,
    httpStatus: Int,
): Result<RawApiResponse<T>> {
    if (deserializer.descriptor.serialName == "kotlin.Unit") {
        return Result.success(RawApiResponse(Unit as T, headers))
    }
    if (element == null || element is JsonNull) {
        if (deserializer.descriptor.isNullable) {
            return Result.success(RawApiResponse(null as T, headers))
        }
        return Result.failure(ApiException("服务器未返回数据", httpStatus = httpStatus))
    }
    return try {
        val decoded = decodeFromJsonElement(deserializer, element)
        Result.success(RawApiResponse(decoded, headers))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Result.failure(ApiException("数据解析失败，请检查服务器返回格式", httpStatus = httpStatus))
    }
}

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
