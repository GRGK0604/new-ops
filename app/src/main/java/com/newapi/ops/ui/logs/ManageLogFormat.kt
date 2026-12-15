package com.newapi.ops.ui.logs

import com.newapi.ops.data.AppJson
import com.newapi.ops.data.model.AuditCategory
import com.newapi.ops.data.model.AuditLogEntry
import com.newapi.ops.data.model.LogEntry
import com.newapi.ops.data.model.LogType
import com.newapi.ops.data.model.SiteStatus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.math.BigDecimal

/**
 * 普通日志表里的「管理」（`type = 3`）和「登录」（`type = 7`）记录解读后的展示文本。
 *
 * - [title]：做了什么，作为列表行标题和详情页标题；
 * - [subtitle]：列表行第二行，谁做的 / 对谁做的；
 * - [note]：详情页补充说明（没有时为 null）；
 * - [detailRows]：详情页「操作」相关的键值（含操作者、操作对象，详情页不再另加「用户」行）。
 */
data class ManageLogPresentation(
    val title: String,
    val subtitle: String,
    val note: String?,
    val detailRows: List<Pair<String, String>>,
)

/**
 * 旧版服务端（没有 `/api/audit`）的管理日志，以及新版升级前留在普通日志表里的管理 / 登录记录（纯函数）。
 *
 * App 用 JWT 会话登录，最低要求 `v1.0.0-rc.22`（`controller/user.go` 登录开始返回 `access_token`）；没有审计接口、
 * 又能登录的服务端只可能是 `rc.22`–`rc.33`，它们按第 2 代写法记录。第 1 代仍可能出现在升级前留下的旧记录里，
 * 以及 `rc.33` 仍走 `RecordLogWithAdminInfo` 的订阅重置（`controller/subscription.go`）。
 *
 * 服务端写法分两代：
 * 1. 稳定版 `v0.13.x`、`v1.0.0-alpha.1` 及更早：`model/log.go` 的 `RecordLog` / `RecordLogWithAdminInfo`。
 *    `content` 是中文句子（`controller/user.go` 的「管理员增加用户额度 ＄5.000000 额度」等），
 *    `username` 是**被操作的用户**，操作者只在 `other.admin_info.admin_id / admin_username` 里，
 *    `/api/log/self` 会剥掉 `admin_info`（`formatUserLogs`）。
 * 2. `v1.0.0-rc.11` 到 `rc.33`：`RecordOperationAuditLog` / `RecordLoginLog` 把结构化的 `op{action,params}`、
 *    `admin_info`、`audit_info` 写进 `other`，`content` 是英文兜底，`username` 是操作者。
 *    结构与后来的审计日志相同，直接交给 [AuditFormat] 解读成中文。
 */
object ManageLogFormat {

    fun handles(entry: LogEntry): Boolean =
        entry.type == LogType.Manage.code || entry.type == LogType.Login.code

    fun present(entry: LogEntry, isAdmin: Boolean, siteStatus: SiteStatus? = null): ManageLogPresentation? {
        if (!handles(entry)) return null
        val other = parseOther(entry.other)
        val op = other?.get("op") as? JsonObject
        val action = op?.str("action")
        if (other != null && action != null) {
            return presentStructured(entry, other, action, siteStatus)
        }
        return presentClassic(entry, other, isAdmin)
    }

    /** 第 2 代：转成审计记录交给 [AuditFormat]。 */
    private fun presentStructured(
        entry: LogEntry,
        other: JsonObject,
        action: String,
        siteStatus: SiteStatus?,
    ): ManageLogPresentation {
        val auditInfo = other["audit_info"] as? JsonObject
        // 服务端写入时：带 admin_info 的是管理员操作，不带的是用户自己的安全操作（`controller/audit.go` 的
        // recordManageAuditFor / recordUserSecurityAudit）。`/api/log/self` 会剥掉 admin_info，再按 action 兜底。
        val category = when {
            entry.type == LogType.Login.code -> AuditCategory.Login
            other["admin_info"] is JsonObject -> AuditCategory.Operation
            SecurityActionPrefixes.any { action.startsWith(it) } -> AuditCategory.Security
            else -> AuditCategory.Operation
        }
        val audit = AuditLogEntry(
            id = entry.id,
            userId = entry.userId,
            username = entry.username,
            createdAt = entry.createdAt,
            category = category.code,
            action = action,
            ip = entry.ip,
            method = auditInfo?.str("method").orEmpty(),
            route = auditInfo?.str("route").orEmpty(),
            status = (auditInfo?.get("status") as? JsonPrimitive)?.intOrNull ?: 0,
            success = (auditInfo?.get("success") as? JsonPrimitive)?.booleanOrNull ?: true,
            requestId = entry.requestId,
            content = entry.content,
            other = other,
        )
        val p = AuditFormat.present(audit, siteStatus)
        // rc 版的额度参数是 `logger.LogQuota` 已格式化好的字符串（「＄5.000000 额度」），同样整理一遍。
        return ManageLogPresentation(
            title = prettifyContent(p.summary),
            subtitle = AuditFormat.subtitle(audit, p),
            note = p.description?.let(::prettifyContent),
            detailRows = (p.operationRows + p.requestRows.filter { it.first != "IP" })
                .map { (k, v) -> k to prettifyContent(v) },
        )
    }

    /** 第 1 代：中文句子 + `admin_info` 里的操作者。 */
    private fun presentClassic(entry: LogEntry, other: JsonObject?, isAdmin: Boolean): ManageLogPresentation {
        val title = prettifyContent(entry.content).ifBlank { entry.typeLabel }
        val operator = operatorOf(other)
        val operatorShort = operatorOf(other, withId = false)
        val target = entry.username.trim().takeIf { it.isNotEmpty() }
        val subtitle = if (isAdmin) {
            listOfNotNull(target?.let { "用户 $it" }, operatorShort?.let { "由 $it 操作" })
                .joinToString(" · ")
                .ifBlank { "管理员操作" }
        } else {
            "管理员操作"
        }
        val rows = buildList {
            if (isAdmin && target != null) add("用户" to target)
            if (isAdmin && operator != null) add("操作管理员" to operator)
        }
        return ManageLogPresentation(title = title, subtitle = subtitle, note = null, detailRows = rows)
    }

    /**
     * `admin_info` 里的操作管理员：「root（ID 1）」，只有名字或只有 ID 时显示其一（对照旧版网页端「操作管理员」）。
     * [withId] 为 false 时有名字就只写名字（列表行副标题）。
     */
    fun operatorOf(other: JsonObject?, withId: Boolean = true): String? {
        val admin = other?.get("admin_info") as? JsonObject ?: return null
        val name = admin.str("admin_username")
        val id = (admin["admin_id"] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.trim()?.toLongOrNull() }
            ?.takeIf { it > 0L }
        return when {
            name != null && id != null && withId -> "$name（ID $id）"
            name != null -> name
            id != null -> "ID $id"
            else -> null
        }
    }

    /**
     * 旧版 `content` 的整理：
     * - `logger.LogQuota` 写的金额是 6 位小数加「额度」（「＄5.000000 额度」「¥0.120000 额度」），
     *   去掉多余的 0（至少留 2 位）和「额度」字样；后面紧跟汉字时补一个空格（`v0.12` 的「从 %s修改为 %s」）。
     *   「1000 点额度」（按 Token 显示）保持原样。
     * - `controller/user.go` 的英文「admin cleared github binding for user bob」翻译成中文。
     */
    fun prettifyContent(content: String): String {
        val text = content.trim()
        if (text.isEmpty()) return text
        ClearBindingRegex.matchEntire(text)?.let { m ->
            val binding = m.groupValues[1]
            val label = BindingLabels[binding.lowercase()] ?: binding
            return "管理员解除了用户「${m.groupValues[2]}」的 $label 绑定"
        }
        return QuotaAmountRegex.replace(text) { m ->
            val amount = BigDecimal(m.groupValues[1]).stripTrailingZeros()
            val scaled = if (amount.scale() < 2) amount.setScale(2) else amount
            val next = m.groupValues[2]
            scaled.toPlainString() + if (next.isNotEmpty()) " $next" else ""
        }
    }

    /** 用户自己的账户安全操作（没有管理员操作者）。 */
    private val SecurityActionPrefixes = listOf(
        "token.",
        "access_token.",
        "user.passkey_",
        "user.2fa_",
        "user.password_",
        "user.security_",
    )

    private val QuotaAmountRegex = Regex("""(\d+\.\d{6}) 额度([\u4e00-\u9fff]?)""")
    private val ClearBindingRegex = Regex("""^admin cleared (\S+) binding for user (.+)$""")
    private val BindingLabels = mapOf(
        "email" to "邮箱",
        "github" to "GitHub",
        "discord" to "Discord",
        "oidc" to "OIDC",
        "wechat" to "微信",
        "telegram" to "Telegram",
        "linuxdo" to "LinuxDO",
    )

    private fun parseOther(raw: String): JsonObject? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return null
        return runCatching { AppJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
}
