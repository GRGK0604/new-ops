package com.newapi.ops.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * 审计日志（`GET /api/audit`、`/api/audit/self`），字段见 New-API `model/audit_log.go` 的 `AuditLog`。
 * 登录、安全操作、管理员操作和访问令牌调用都写在这张独立的表里，不再进普通日志。
 *
 * [other] 是 JSON 对象（不是普通日志那样的 JSON 字符串），结构见 `model/audit_other.go` 的 `AuditOther`：
 * `op{action,params}`、`admin_info`、`audit_info`、`root_info`、`login_method`、`user_agent`。
 * 普通用户视角（`/api/audit/self`）服务端会剥掉 `admin_info` / `audit_info`，非 Root 剥掉 `root_info`。
 */
@Serializable
data class AuditLogEntry(
    val id: Long = 0L,
    @SerialName("event_id") val eventId: String = "",
    @SerialName("user_id") val userId: Long = 0L,
    val username: String = "",
    /** 操作发生时操作者的角色：1 普通用户、10 管理员、100 Root；0 表示未知。 */
    @SerialName("actor_role") val actorRole: Int = 0,
    @SerialName("created_at") val createdAt: Long = 0L,
    val category: String = "",
    val action: String = "",
    @SerialName("token_ref") val tokenRef: String = "",
    @SerialName("auth_method") val authMethod: String = "",
    val ip: String = "",
    @SerialName("user_agent") val userAgent: String = "",
    val method: String = "",
    val route: String = "",
    val status: Int = 0,
    val success: Boolean = true,
    @SerialName("request_id") val requestId: String = "",
    val content: String = "",
    val other: JsonElement? = null,
)

@Serializable
data class AuditPage(
    val page: Int = 1,
    @SerialName("page_size") val pageSize: Int = 20,
    val total: Long = 0L,
    val items: List<AuditLogEntry> = emptyList(),
)

/** `category` 取值（`model/audit_log.go:18-21`）。 */
enum class AuditCategory(val code: String, val label: String) {
    Login("login", "登录"),
    Security("security", "账户安全"),
    Operation("operation", "管理操作"),
    AccessToken("access_token", "访问令牌");

    companion object {
        fun of(code: String): AuditCategory? = entries.firstOrNull { it.code == code }
    }
}

/** 结果筛选（`success=true|false`，省略为全部）。 */
enum class AuditResult(val label: String, val param: String?) {
    All("全部", null),
    Success("成功", "true"),
    Failure("失败", "false"),
}

/**
 * 审计日志的服务端过滤条件。[username] 只在管理员全站视角下生效（`/api/audit/self` 会忽略它）；
 * [requestId] 为精确匹配。
 */
data class AuditQueryFilter(
    val startTimestamp: Long? = null,
    val endTimestamp: Long? = null,
    val category: AuditCategory? = null,
    val result: AuditResult = AuditResult.All,
    val username: String? = null,
    val requestId: String? = null,
)
