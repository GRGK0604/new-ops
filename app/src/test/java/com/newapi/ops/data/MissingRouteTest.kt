package com.newapi.ops.data

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「接口不存在」的判定。样本是旧版服务端（`v0.13.2` 的 `router/web-router.go` NoRoute →
 * `controller/relay.go` 的 `RelayNotFound`）对 `/api/audit` 的真实返回形状。
 */
class MissingRouteTest {

    private fun notFound(errorMessage: String?, status: Int = 404) =
        ApiException("接口或资源不存在 (404)", null, status, errorMessage = errorMessage)

    @Test
    fun nestedErrorMessageReadsOpenAiStyleBody() {
        val body = AppJson.parseToJsonElement(
            """{"error":{"message":"Invalid URL (GET /api/audit)","type":"invalid_request_error","param":"","code":""}}""",
        ).jsonObject
        assertEquals("Invalid URL (GET /api/audit)", nestedErrorMessage(body))
        assertNull(nestedErrorMessage(AppJson.parseToJsonElement("""{"success":false,"message":"x"}""").jsonObject))
        assertNull(nestedErrorMessage(AppJson.parseToJsonElement("""{"error":"plain"}""").jsonObject))
    }

    @Test
    fun noRoute404OnTheRequestedPathIsMissing() {
        assertTrue(isMissingRouteError(notFound("Invalid URL (GET /api/audit)"), LogApi.AUDIT_PATH))
        assertTrue(isMissingRouteError(notFound("Invalid URL (GET /api/audit/self)"), LogApi.AUDIT_SELF_PATH))
        // 站点挂在子路径下、反向代理没有剥前缀。
        assertTrue(isMissingRouteError(notFound("Invalid URL (GET /newapi/api/audit)"), LogApi.AUDIT_PATH))
        // 服务端路由带尾斜杠的写法。
        assertTrue(isMissingRouteError(notFound("Invalid URL (GET /api/audit/)"), LogApi.AUDIT_PATH))
    }

    @Test
    fun other404sAreNotMissingRoutes() {
        // 业务 404（没有嵌套错误，或文字不同）。
        assertFalse(isMissingRouteError(notFound(null), LogApi.AUDIT_PATH))
        assertFalse(isMissingRouteError(notFound("record not found"), LogApi.AUDIT_PATH))
        // 另一个路由不存在，不能说明审计接口不存在。
        assertFalse(isMissingRouteError(notFound("Invalid URL (GET /api/audit/self)"), LogApi.AUDIT_PATH))
        assertFalse(isMissingRouteError(notFound("Invalid URL (GET /api/xaudit)"), LogApi.AUDIT_PATH))
        // 状态码不是 404。
        assertFalse(isMissingRouteError(notFound("Invalid URL (GET /api/audit)", status = 403), LogApi.AUDIT_PATH))
        assertFalse(isMissingRouteError(IllegalStateException("Invalid URL (GET /api/audit)"), LogApi.AUDIT_PATH))
    }

    @Test
    fun missingExceptionKeepsTheOriginalError() {
        val e = AuditApiMissingException(notFound("Invalid URL (GET /api/audit)"))
        assertEquals(404, e.httpStatus)
        assertEquals("接口或资源不存在 (404)", e.message)
        assertTrue(isMissingRouteError(e, LogApi.AUDIT_PATH))
    }
}
