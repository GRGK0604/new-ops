package com.newapi.ops.ui.logs

import com.newapi.ops.data.model.AuditCategory
import com.newapi.ops.data.model.AuditLogEntry
import com.newapi.ops.data.model.ChannelTypes
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.data.model.userRoleLabel
import com.newapi.ops.util.formatDateTimeSeconds
import com.newapi.ops.util.formatLogQuota
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * 一条审计日志解读后的展示文本。
 *
 * - [summary]：做了什么，例如「禁用渠道 #12」「通过密码登录」；
 * - [description]：补充说明，例如变更了哪些字段、状态 / 额度从什么变成什么、失败原因；
 * - [actor]：谁做的（管理员操作取 `admin_info.admin_username`，否则取记录归属的 `username`）；
 * - [operationRows] / [requestRows] / [extraRows]：详情页三组键值。
 */
data class AuditPresentation(
    val summary: String,
    val description: String?,
    val actor: String,
    val categoryLabel: String,
    val operationRows: List<Pair<String, String>>,
    val requestRows: List<Pair<String, String>>,
    val extraRows: List<Pair<String, String>>,
    /** 操作对象是渠道时的渠道 ID，详情页据此给出「打开渠道」入口。 */
    val channelId: Long? = null,
)

/**
 * 审计日志的解读与格式化（纯函数，便于 JVM 单测）。
 *
 * 规则对照网页端 `web/src/features/usage-logs/lib/format.ts` 的 `AUDIT_TEMPLATES` / `renderAuditContent`
 * 与 `audit/lib/audit-details.ts` 的 `buildAuditDetails`：优先按 `other.op.action` + `params` 拼中文；
 * 认不出的 action 退回服务端写的英文兜底 `content`（`controller/audit.go` 的 `auditContentEN`），
 * `content` 与 action 相同（服务端没有模板）时再退回分类名。
 */
object AuditFormat {

    fun present(entry: AuditLogEntry, siteStatus: SiteStatus? = null): AuditPresentation {
        val other = entry.other as? JsonObject
        val op = other?.get("op") as? JsonObject
        val action = op?.str("action") ?: entry.action.trim()
        val params = Params((op?.get("params") as? JsonObject).orEmpty())
        val admin = (other?.get("admin_info") as? JsonObject).orEmpty()
        val auditInfo = other?.get("audit_info") as? JsonObject
        val routeParams = Params((auditInfo?.get("params") as? JsonObject).orEmpty())
        val category = AuditCategory.of(entry.category)
        val categoryLabel = category?.label ?: entry.category.ifBlank { "审计" }

        val described = describe(action, params, routeParams, entry, siteStatus)
        val summary = described?.summary
            ?: entry.content.trim().takeIf { it.isNotEmpty() && it != action }
            ?: categoryLabel
        val failureNote = if (!entry.success) failureReason(entry, params) else null
        val description = listOfNotNull(described?.description, failureNote)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
            .ifBlank { null }

        val adminName = Params(admin).str("admin_username")
        val adminId = Params(admin).long("admin_id")?.takeIf { it > 0L }
        val actor = adminName ?: entry.username.ifBlank { if (entry.userId > 0L) "#${entry.userId}" else "未知用户" }
        val actorId = adminId ?: entry.userId.takeIf { it > 0L }

        val operationRows = buildList {
            add("操作者" to withId(actor, actorId))
            if (entry.actorRole in KnownRoles) add("角色" to userRoleLabel(entry.actorRole))
            described?.target?.let { add("操作对象" to it) }
            authenticationLabel(entry.authMethod.ifBlank { Params(admin).str("auth_method").orEmpty() })
                ?.let { add("认证方式" to it) }
            val loginMethod = (other?.get("login_method") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (loginMethod.isNotEmpty() && params.str("method") == null) {
                add("登录方式" to loginMethodLabel(loginMethod))
            }
            addAll(described?.rows.orEmpty())
            params.remaining(described?.consumed.orEmpty()).forEach { (key, value) ->
                val text = formatParamValue(key, value, action)
                if (text.isNotEmpty()) add(fieldLabel(key) to text)
            }
        }

        // 结果与时间在详情页标题区显示；Request ID、令牌标识、客户端（User-Agent）由详情页做成可复制的行。
        val requestRows = buildList {
            val route = fillRoute(entry.route, routeParams.strings())
            val methodRoute = listOf(entry.method, route).filter { it.isNotBlank() }.joinToString(" ")
            if (methodRoute.isNotEmpty()) add("请求" to methodRoute)
            if (entry.status > 0) add("HTTP 状态" to entry.status.toString())
            if (entry.ip.isNotBlank()) add("IP" to entry.ip)
        }

        val extraRows = buildList {
            Params(admin).remaining(AdminInfoKeys).forEach { (key, value) ->
                val text = jsonText(value)
                if (text.isNotEmpty()) add(fieldLabel(key) to text)
            }
            other?.forEach { (key, value) ->
                if (key in OtherKnownKeys) return@forEach
                flatten(key, value).forEach { add(it) }
            }
        }

        return AuditPresentation(
            summary = summary,
            description = description,
            actor = actor,
            categoryLabel = categoryLabel,
            operationRows = operationRows,
            requestRows = requestRows,
            extraRows = extraRows,
            channelId = described?.channelId,
        )
    }

    /** 列表行副标题：谁 · 分类；失败时追加 HTTP 状态。 */
    fun subtitle(entry: AuditLogEntry, presentation: AuditPresentation): String = buildString {
        append(presentation.actor)
        append(" · ")
        append(presentation.categoryLabel)
        if (!entry.success && entry.status >= 400) {
            append(" · HTTP ")
            append(entry.status)
        }
    }

    fun loginMethodLabel(method: String): String {
        val normalized = method.trim().lowercase()
        return when (normalized) {
            "password" -> "密码"
            "2fa" -> "两步验证"
            "passkey" -> "Passkey"
            "wechat" -> "微信"
            "telegram" -> "Telegram"
            "oauth" -> "OAuth"
            "email" -> "邮箱"
            "", "unknown" -> "未知方式"
            else -> if (normalized.startsWith("oauth:")) {
                val provider = normalized.removePrefix("oauth:")
                "OAuth · ${OAuthProviders[provider] ?: provider}"
            } else {
                method.trim()
            }
        }
    }

    fun authenticationLabel(authMethod: String): String? = when (authMethod.trim()) {
        "" -> null
        "session" -> "登录会话"
        "access_token" -> "访问令牌"
        else -> loginMethodLabel(authMethod)
    }

    fun fieldLabel(key: String): String = FieldLabels[key] ?: key

    /** 把 `/api/user/:id` 里的占位符按 `audit_info.params` 填成 `/api/user/27`。 */
    fun fillRoute(route: String, routeParams: Map<String, String>): String {
        if (routeParams.isEmpty() || ':' !in route) return route
        return route.split('/').joinToString("/") { segment ->
            if (segment.startsWith(":")) routeParams[segment.removePrefix(":")] ?: segment else segment
        }
    }

    // ---- 各 action 的中文描述 ----

    private class Described(
        val summary: String,
        val description: String? = null,
        val target: String? = null,
        val rows: List<Pair<String, String>> = emptyList(),
        /** 已经在摘要 / 描述 / 对象里用掉的参数，不再在「其他参数」里重复列出。 */
        val consumed: Set<String> = emptySet(),
        val channelId: Long? = null,
    )

    private fun describe(
        action: String,
        p: Params,
        routeParams: Params,
        entry: AuditLogEntry,
        siteStatus: SiteStatus?,
    ): Described? {
        val name = p.str("name")
        val id = p.long("id")
        val nameId = named(name, id)
        val target = targetOf(name, id)
        val idConsumed = setOf("name", "id")
        return when (action) {
            "" -> if (entry.category == AuditCategory.AccessToken.code) {
                val call = listOf(entry.method, entry.route).filter { it.isNotBlank() }.joinToString(" ")
                Described(if (call.isNotEmpty()) "访问令牌调用 $call" else "访问令牌调用")
            } else {
                null
            }

            "login" -> {
                val method = p.str("method")?.let(::loginMethodLabel)
                    ?: (entry.other as? JsonObject)?.str("login_method")?.let(::loginMethodLabel)
                val verify = p.str("verification_method")?.let(::loginMethodLabel)
                Described(
                    summary = if (method != null) "通过${spaced(method)}登录" else "登录",
                    description = verify?.let { "已通过${spaced(it)}验证" },
                    consumed = setOf("method", "verification_method"),
                )
            }

            // 模型调用令牌（`middleware/audit.go` 的 TokenOperationAudit）
            "token.create" -> Described("创建令牌$nameId", target = target, consumed = idConsumed)
            "token.update" -> {
                val changed = p.strList("changed_fields")
                Described(
                    summary = "修改令牌$nameId",
                    description = when {
                        !entry.success || changed == null -> null
                        changed.isEmpty() -> "没有改动任何设置"
                        else -> "修改了 ${changed.joinToString("、") { fieldLabel(it) }}"
                    },
                    target = target,
                    consumed = idConsumed + "changed_fields",
                )
            }
            "token.status_update" -> {
                val from = p.long("from")
                val to = p.long("to")
                val verb = when (to) {
                    1L -> "启用令牌"
                    2L -> "禁用令牌"
                    else -> "更新令牌状态"
                }
                Described(
                    summary = "$verb$nameId",
                    description = if (entry.success && (from != null || to != null)) {
                        if (from == to) "状态未变：${tokenStatus(to)}" else "${tokenStatus(from)} → ${tokenStatus(to)}"
                    } else {
                        null
                    },
                    target = target,
                    consumed = idConsumed + setOf("from", "to"),
                )
            }
            "token.delete" -> Described("删除令牌$nameId", target = target, consumed = idConsumed)
            "token.key_view" -> Described("查看令牌密钥$nameId", target = target, consumed = idConsumed)
            "token.delete_batch" -> Described(
                summary = "批量删除令牌",
                description = batchCounts(p.long("total"), p.long("count").takeIf { entry.success }, "删除"),
                consumed = setOf("total", "count"),
            )
            "token.key_view_batch" -> Described(
                summary = "批量查看令牌密钥",
                description = batchCounts(p.long("total"), p.long("count").takeIf { entry.success }, "返回"),
                consumed = setOf("total", "count"),
            )

            // 面板访问令牌（PAT）
            "access_token.generate" -> Described("创建访问令牌${named(name, null)}", consumed = setOf("name"))
            "access_token.revoke" -> Described(
                summary = if (p.bool("legacy") == true) "撤销旧版访问令牌" else "撤销访问令牌${named(name, null)}",
                consumed = setOf("name", "legacy"),
            )
            "access_token.rename" -> Described(
                summary = if (name != null) "将访问令牌重命名为「$name」" else "重命名访问令牌",
                consumed = setOf("name"),
            )
            "access_token.update" -> Described("修改访问令牌权限${named(name, null)}", consumed = setOf("name"))

            // 账户安全（普通用户自己的操作）
            "user.2fa_setup" -> Described("开始设置两步验证")
            "user.2fa_enable" -> Described("启用两步验证")
            "user.2fa_disable_self" -> Described("关闭两步验证")
            "user.2fa_backup_codes" -> Described("重新生成两步验证备用码")
            "user.security_verify" -> {
                val method = p.str("method")?.let(::loginMethodLabel)
                Described(
                    summary = "完成安全验证",
                    description = method?.let { "验证方式：$it" },
                    consumed = setOf("method"),
                )
            }
            "user.password_change" -> Described("修改账户密码")
            "user.binding_start" -> Described("发起账户绑定${p.str("provider")?.let { "（$it）" }.orEmpty()}", consumed = setOf("provider"))
            "user.binding_bind" -> Described("绑定账户${p.str("provider")?.let { "（$it）" }.orEmpty()}", consumed = setOf("provider"))
            "user.binding_unbind" -> Described("解绑账户")
            "user.email_binding_resend" -> Described("重发邮箱确认码")
            "user.passkey_register" -> Described("注册 Passkey")
            "user.passkey_delete" -> Described("删除 Passkey")
            "user.account_delete" -> Described("注销账号")

            // 用户管理
            "user.create" -> {
                val user = named(p.str("username"), p.long("target_user_id"))
                val role = p.long("role")?.toInt()?.takeIf { it in KnownRoles }?.let(::userRoleLabel)
                Described(
                    summary = "创建用户$user",
                    description = role?.let { "角色：$it" },
                    target = targetOf(p.str("username"), p.long("target_user_id")),
                    consumed = setOf("username", "target_user_id", "role"),
                )
            }
            "user.update" -> userTarget(p).let { (user, userTarget) ->
                Described("更新用户$user", target = userTarget, consumed = UserKeys)
            }
            "user.delete" -> userTarget(p).let { (user, userTarget) ->
                Described("删除用户$user", target = userTarget, consumed = UserKeys)
            }
            "user.manage" -> userTarget(p).let { (user, userTarget) ->
                val manageAction = p.str("action")
                Described(
                    summary = when (manageAction) {
                        "disable" -> "禁用用户$user"
                        "enable" -> "启用用户$user"
                        "delete" -> "删除用户$user"
                        "promote" -> join("将用户", user, "设为管理员")
                        "demote" -> join("将用户", user, "降为普通用户")
                        null -> "管理用户$user"
                        else -> join("对用户", user, "执行 $manageAction")
                    },
                    target = userTarget,
                    consumed = UserKeys + "action",
                )
            }
            "user.quota_add", "user.quota_subtract", "user.quota_override" ->
                quotaOperation(action, p, entry.success, siteStatus)
            "generic" -> if (p.str("action") == "add_quota") {
                quotaOperation(action, p, entry.success, siteStatus)
            } else {
                val method = p.str("method") ?: entry.method
                val route = fillRoute(p.str("route") ?: entry.route, routeParams.strings())
                Described(
                    summary = listOf(method, route).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "管理操作" },
                    consumed = setOf("method", "route"),
                )
            }
            "user.binding_clear" -> {
                val user = named(p.str("username"), null)
                val type = p.str("bindingType")
                Described(
                    summary = join("清除用户", user, "的") + (type?.let { " $it " } ?: "") + "绑定",
                    target = targetOf(p.str("username"), null),
                    consumed = setOf("username", "bindingType"),
                )
            }
            "user.2fa_disable" -> Described("强制关闭用户的两步验证")
            "user.topup_complete" -> Described("为用户补单")
            "user.reset_passkey" -> Described("重置用户的 Passkey")
            "user.oauth_unbind" -> Described("解除用户的 OAuth 绑定")

            // 系统设置
            "option.update" -> Described(
                summary = p.str("key")?.let { "修改系统设置 $it" } ?: "修改系统设置",
                consumed = setOf("key"),
            )
            "option.passkey_domains" -> Described("更新 Passkey 域名", description = passkeyDomains(p), consumed = PasskeyKeys)
            "option.passkey_domains_confirmed" -> Described("确认删除 Passkey 域名", description = passkeyDomains(p), consumed = PasskeyKeys)
            "option.passkey_domains_blocked" -> Described("Passkey 域名变更被阻止", description = passkeyDomains(p), consumed = PasskeyKeys)
            "option.passkey_domains_failed" -> Described("Passkey 域名更新失败", consumed = PasskeyKeys)
            "option.payment_compliance" -> Described("确认支付合规")
            "option.reset_ratio" -> Described("重置模型倍率")
            "option.clear_affinity_cache" -> Described("清除渠道亲和缓存")
            "custom_oauth.create" -> Described("创建自定义 OAuth 提供方")
            "custom_oauth.update" -> Described("更新自定义 OAuth 提供方")
            "custom_oauth.delete" -> Described("删除自定义 OAuth 提供方")
            "performance.clear_disk_cache" -> Described("清除磁盘缓存")
            "performance.gc" -> Described("触发垃圾回收")
            "performance.clear_logs" -> Described("清理日志文件")

            // 渠道
            "channel.create" -> {
                val count = p.long("count")
                val type = p.long("type")?.toInt()
                Described(
                    summary = if (count != null && count > 1L) "批量创建 $count 个渠道${named(name, null)}" else "创建渠道$nameId",
                    description = type?.let { "类型：${ChannelTypes.nameOf(it)}" },
                    target = target,
                    consumed = idConsumed + setOf("count", "type"),
                    channelId = id,
                )
            }
            "channel.update" -> {
                val changed = p.strList("changed_fields")
                Described(
                    summary = "更新渠道$nameId",
                    description = changed?.takeIf { it.isNotEmpty() }
                        ?.let { "修改了 ${it.joinToString("、") { f -> fieldLabel(f) }}" },
                    target = target,
                    consumed = idConsumed + "changed_fields",
                    channelId = id,
                )
            }
            "channel.status_update" -> {
                val status = p.long("status")
                val verb = when (status) {
                    1L -> "启用渠道"
                    2L -> "禁用渠道"
                    3L -> "自动禁用渠道"
                    else -> "更新渠道状态"
                }
                Described(
                    summary = "$verb$nameId",
                    description = if (p.bool("changed") == false && entry.success) "状态本来就是${channelStatus(status)}，未变化" else null,
                    target = target,
                    consumed = idConsumed + setOf("status", "changed"),
                    channelId = id,
                )
            }
            "channel.status_update_batch" -> {
                val status = p.long("status")
                val verb = when (status) {
                    1L -> "批量启用渠道"
                    2L -> "批量禁用渠道"
                    else -> "批量更新渠道状态"
                }
                val count = p.long("count")
                val total = p.long("total")
                Described(
                    summary = verb,
                    description = if (count != null && total != null) "$count / $total 个已变更" else null,
                    consumed = setOf("status", "count", "total"),
                )
            }
            "channel.delete" -> Described("删除渠道$nameId", target = target, consumed = idConsumed)
            "channel.delete_batch" -> Described(
                summary = p.long("count")?.let { "批量删除 $it 个渠道" } ?: "批量删除渠道",
                consumed = setOf("count"),
            )
            "channel.delete_disabled" -> Described(
                summary = "删除全部已禁用渠道",
                description = p.long("count")?.let { "共 $it 个" },
                consumed = setOf("count"),
            )
            "channel.key_view" -> Described(
                summary = "查看渠道密钥$nameId",
                target = target,
                consumed = idConsumed,
                channelId = id,
            )
            "channel.tag_disable" -> Described(tagSummary(p, "禁用"), consumed = setOf("tag"))
            "channel.tag_enable" -> Described(tagSummary(p, "启用"), consumed = setOf("tag"))
            "channel.tag_edit" -> Described(tagSummary(p, "编辑"), consumed = setOf("tag"))
            "channel.tag_batch_set" -> Described(
                summary = p.long("count")?.let { "为 $it 个渠道设置标签" } ?: "批量设置渠道标签",
                consumed = setOf("count"),
            )
            "channel.copy" -> {
                val source = p.long("sourceId")
                Described(
                    summary = buildString {
                        append("复制渠道")
                        source?.let { append(" #").append(it) }
                        if (nameId.isNotEmpty()) append(if (source != null) " 为" else "为").append(nameId.trimStart())
                    },
                    target = target,
                    consumed = idConsumed + "sourceId",
                    channelId = id,
                )
            }
            "channel.multi_key_manage" -> Described(
                summary = join("渠道", named(null, id), "多密钥管理") + p.str("action")?.let { "：$it" }.orEmpty(),
                target = targetOf(null, id),
                consumed = setOf("id", "action"),
                channelId = id,
            )
            "channel.upstream_apply" -> Described(
                summary = join("为渠道", nameId, "应用上游模型变更"),
                target = target,
                consumed = idConsumed,
                channelId = id,
            )
            "channel.upstream_apply_all" -> Described(
                summary = p.long("count")?.let { "为 $it 个渠道应用上游模型变更" } ?: "为渠道批量应用上游模型变更",
                consumed = setOf("count"),
            )
            "channel.upstream_detect_all" -> Described("检测全部渠道的上游模型变更")

            // 兑换码
            "redemption.create" -> {
                val count = p.long("count")
                Described(
                    summary = (if (count != null) "创建 $count 个兑换码" else "创建兑换码") + named(name, null),
                    description = p.str("quota")?.let { "每个 $it" },
                    consumed = setOf("count", "name", "quota"),
                )
            }
            "redemption.update" -> Described("更新兑换码${named(null, routeParams.long("id"))}")
            "redemption.delete" -> if (entry.route == "/api/redemption/batch") {
                redemptionBatch(p, entry.success)
            } else {
                Described("删除兑换码${named(null, routeParams.long("id"))}")
            }
            "redemption.delete_batch" -> redemptionBatch(p, entry.success)
            "redemption.delete_invalid" -> Described("删除失效兑换码")

            // 其他资源
            "prefill_group.create" -> Described("创建预填组")
            "prefill_group.update" -> Described("更新预填组")
            "prefill_group.delete" -> Described("删除预填组")
            "vendor.create" -> Described("创建供应商")
            "vendor.update" -> Described("更新供应商")
            "vendor.delete" -> Described("删除供应商")
            "vendor.metadata.save" -> Described("保存供应商信息${named(name, null)}", consumed = setOf("name"))
            "vendor.metadata.delete" -> Described("删除供应商信息")
            "model.create" -> Described("创建模型")
            "model.update" -> Described("更新模型")
            "model.delete" -> Described("删除模型")
            "model.delete_batch" -> Described("批量删除模型")
            "model.sync_upstream" -> Described("同步上游模型")
            "model.metadata.sync" -> Described("同步模型元数据")
            "model.pricing.update" -> Described("更新模型定价")
            "deployment.create" -> Described("创建部署")
            "deployment.update" -> Described("更新部署")
            "deployment.delete" -> Described("删除部署")
            "subscription.plan_create" -> Described("创建订阅套餐")
            "subscription.plan_update" -> Described("更新订阅套餐")
            "subscription.bind" -> Described("绑定订阅")
            "subscription.plan_reset" -> Described(
                summary = join("重置套餐", named(null, p.long("plan_id")), "的有效订阅"),
                consumed = setOf("plan_id"),
            )
            "subscription.user_plan_reset" -> Described(
                summary = join("重置用户", named(null, p.long("target_user_id")), "的套餐订阅"),
                consumed = setOf("target_user_id"),
            )
            "subscription.user_quota_reset" -> Described(
                summary = join("重置订阅套餐", named(p.str("plan_title"), p.long("plan_id")), "的额度"),
                consumed = setOf("plan_title", "plan_id"),
            )
            "log.clear" -> Described("清理历史日志")
            "log.cleanup_start" -> Described("启动日志清理任务")
            else -> null
        }
    }

    private fun quotaOperation(action: String, p: Params, success: Boolean, siteStatus: SiteStatus?): Described {
        val user = named(p.str("target_username"), p.long("target_user_id"))
        val requested = quotaText(p["requested_quota"] ?: p["quota"], siteStatus)
        val summary = when (action) {
            "user.quota_add" -> join("为用户", user, "增加额度 $requested")
            "user.quota_subtract" -> join("为用户", user, "减少额度 $requested")
            "user.quota_override" -> join("将用户", user, "的额度设为 $requested")
            else -> join("调整用户", user, "的额度")
        }
        val description = if (success && (p["from"] != null || p["to"] != null)) {
            val from = quotaText(p["from"], siteStatus)
            val to = quotaText(p["to"], siteStatus)
            if (from == to) "额度未变：$to" else "$from → $to"
        } else {
            null
        }
        return Described(
            summary = summary,
            description = description,
            target = targetOf(p.str("target_username"), p.long("target_user_id")),
            consumed = setOf("target_username", "target_user_id", "requested_quota", "quota", "from", "to", "mode", "action", "method", "route"),
        )
    }

    private fun redemptionBatch(p: Params, success: Boolean): Described {
        if (!success) return Described("批量删除兑换码失败", consumed = setOf("count", "total", "requested_redemption_ids"))
        return Described(
            summary = p.long("count")?.let { "批量删除 $it 个兑换码" } ?: "批量删除兑换码",
            consumed = setOf("count", "total"),
        )
    }

    private fun failureReason(entry: AuditLogEntry, p: Params): String? {
        val code = p.str("failure_reason") ?: return null
        val label = when (code) {
            "expired" -> "访问令牌已过期"
            "scope_denied" -> "访问令牌缺少所需权限"
            "route_undeclared" -> "访问令牌不能使用此功能"
            "session_required" -> "此功能需要登录面板后使用"
            "invalid_parameters" -> "额度调整参数无效"
            "permission_denied" -> "无权调整该用户的额度"
            "target_not_found" -> "目标用户不存在"
            "quota_limit_exceeded" -> "超出额度上限"
            "database_error" -> "额度更新失败"
            else -> code
        }
        return if (entry.success) null else "失败原因：$label"
    }

    /** 用户类操作的宾语与「操作对象」：用户名 + ID（`id` 缺省时取 `target_user_id`）。 */
    private fun userTarget(p: Params): Pair<String, String?> {
        val id = p.long("id") ?: p.long("target_user_id")
        return named(p.str("username"), id) to targetOf(p.str("username"), id)
    }

    private val UserKeys = setOf("username", "id", "target_user_id")

    private fun passkeyDomains(p: Params): String? = buildList {
        p.str("domains")?.let { add("删除 $it") }
        p.long("known")?.let { add("已知受影响 $it") }
        p.long("unknown")?.let { add("归属未知 $it") }
    }.joinToString("；").ifBlank { null }

    private val PasskeyKeys = setOf("domains", "known", "unknown", "removed_rp_ids", "success", "confirmed")

    private fun tagSummary(p: Params, verb: String): String =
        p.str("tag")?.let { "${verb}标签「$it」下的渠道" } ?: "按标签${verb}渠道"

    private fun batchCounts(total: Long?, processed: Long?, verb: String): String? = buildList {
        total?.let { add("请求 $it 个") }
        processed?.let { add("已$verb $it 个") }
    }.joinToString(" · ").ifBlank { null }

    private fun quotaText(value: JsonElement?, siteStatus: SiteStatus?): String {
        val primitive = value as? JsonPrimitive ?: return "未记录"
        if (primitive is JsonNull) return "未记录"
        primitive.longOrNull?.let { return formatLogQuota(it, siteStatus) }
        return primitive.contentOrNull?.trim()?.ifBlank { null } ?: "未记录"
    }

    private fun tokenStatus(status: Long?): String = when (status) {
        1L -> "已启用"
        2L -> "已禁用"
        3L -> "已过期"
        4L -> "已耗尽"
        null -> "未记录"
        else -> "状态 $status"
    }

    private fun channelStatus(status: Long?): String = when (status) {
        1L -> "已启用"
        2L -> "已禁用"
        3L -> "已自动禁用"
        null -> "未记录"
        else -> "状态 $status"
    }

    /**
     * 名称与 ID 拼成动词后面的宾语：`「DeepSeek 官方」#4`、`「NextChat」`、` #12`，两个都没有时为空。
     * 结果带前导空格或以「开头，直接接在动词后面。
     */
    private fun named(name: String?, id: Long?): String {
        val n = name?.trim()?.takeIf { it.isNotEmpty() }
        val i = id?.takeIf { it > 0L }
        return when {
            n != null && i != null -> "「$n」#$i"
            n != null -> "「$n」"
            i != null -> " #$i"
            else -> ""
        }
    }

    /**
     * 动词 + 宾语 + 后半句：宾语为空时直接相连（「重置套餐的有效订阅」）；宾语以 ID 结尾时补一个空格
     * （「重置套餐 #5 的有效订阅」），以」结尾时不补（「重置订阅套餐「月卡」的额度」）。
     */
    private fun join(prefix: String, obj: String, suffix: String): String {
        if (obj.isEmpty()) return prefix + suffix
        val gap = if (obj.last().isLetterOrDigit() && obj.last().code < 0x2E80) " " else ""
        return prefix + obj + gap + suffix
    }

    /** 详情「操作对象」：`NextChat（ID 2）`、`NextChat`、`ID 2`；都没有时为 null。 */
    private fun targetOf(name: String?, id: Long?): String? {
        val n = name?.trim()?.takeIf { it.isNotEmpty() }
        val i = id?.takeIf { it > 0L }
        return when {
            n != null && i != null -> "$n（ID $i）"
            n != null -> n
            i != null -> "ID $i"
            else -> null
        }
    }

    /** 拉丁字母开头 / 结尾的方式名与汉字之间补空格：「通过 Passkey 登录」「通过密码登录」。 */
    private fun spaced(label: String): String {
        val first = label.firstOrNull() ?: return label
        val last = label.last()
        val lead = if (first.code < 0x2E80) " " else ""
        val trail = if (last.code < 0x2E80) " " else ""
        return "$lead$label$trail"
    }

    private fun withId(name: String, id: Long?): String =
        if (id != null && id > 0L && name != "#$id") "$name（ID $id）" else name

    private fun formatParamValue(key: String, value: JsonElement, action: String): String {
        val primitive = value as? JsonPrimitive
        if (primitive != null && primitive !is JsonNull) {
            if (primitive.isString) {
                val text = primitive.content.trim()
                return if (key == "method" || key == "verification_method") loginMethodLabel(text) else text
            }
            primitive.booleanOrNull?.let { return if (it) "是" else "否" }
            val number = primitive.longOrNull
            if (number != null) {
                return when {
                    key == "role" && number.toInt() in KnownRoles -> userRoleLabel(number.toInt())
                    key == "status" && action.startsWith("channel.") -> channelStatus(number)
                    key == "status" && action.startsWith("token.") -> tokenStatus(number)
                    key == "expires_at" || key == "expired_time" ->
                        if (number <= 0L) "永不过期" else formatDateTimeSeconds(number)
                    else -> number.toString()
                }
            }
            return primitive.content
        }
        return when (value) {
            is JsonArray -> {
                val items = value.map { jsonText(it) }.filter { it.isNotEmpty() }
                when {
                    items.isEmpty() -> "无"
                    key == "changed_fields" -> items.joinToString("、") { fieldLabel(it) }
                    key == "scopes" || key == "previous_scopes" -> "${items.size} 项权限"
                    else -> items.joinToString("、")
                }
            }
            else -> jsonText(value)
        }
    }

    /** 任意 JSON 值转成一行文字：字符串原样、数组逗号连接、对象 `键：值`。 */
    fun jsonText(value: JsonElement?): String = when (value) {
        null, JsonNull -> ""
        is JsonPrimitive -> if (value.isString) value.content.trim() else value.content
        is JsonArray -> value.joinToString("、") { jsonText(it) }
        is JsonObject -> value.entries.joinToString("，") { (k, v) -> "${fieldLabel(k)}：${jsonText(v)}" }
    }

    private fun flatten(key: String, value: JsonElement): List<Pair<String, String>> = when (value) {
        is JsonObject -> value.entries.flatMap { (k, v) -> flatten("${fieldLabel(key)} · ${fieldLabel(k)}", v) }
        else -> jsonText(value).takeIf { it.isNotEmpty() }?.let { listOf(fieldLabel(key) to it) }.orEmpty()
    }

    private val KnownRoles = setOf(1, 10, 100)

    private val AdminInfoKeys = setOf("admin_id", "admin_username", "admin_role", "auth_method")

    private val OtherKnownKeys = setOf("op", "admin_info", "audit_info", "login_method", "user_agent")

    private val OAuthProviders = mapOf(
        "discord" to "Discord",
        "github" to "GitHub",
        "linuxdo" to "LinuxDO",
        "oidc" to "OIDC",
    )

    /** 参数名中文标签，对照网页端 `auditFieldLabel` 的中文翻译。 */
    private val FieldLabels = mapOf(
        "status" to "状态",
        "role" to "角色",
        "changed_fields" to "变更字段",
        "changed" to "状态已变更",
        "count" to "数量",
        "total" to "总计",
        "requested_redemption_ids" to "请求删除的兑换码 ID",
        "requested_ids" to "请求的令牌 ID",
        "returned_ids" to "返回的令牌 ID",
        "requested_ids_truncated" to "令牌 ID 已截断",
        "expired_time" to "过期时间",
        "remain_quota" to "剩余额度",
        "unlimited_quota" to "无限额度",
        "model_limits_enabled" to "模型限制开关",
        "model_limits" to "模型限制",
        "allow_ips" to "IP 白名单",
        "allow_user_quota_query" to "允许查询额度",
        "auto_groups" to "自动分组链",
        "cross_group_retry" to "跨分组重试",
        "sourceId" to "来源 ID",
        "id" to "ID",
        "name" to "名称",
        "username" to "用户名",
        "target_user_id" to "用户 ID",
        "target_username" to "目标用户",
        "plan_id" to "套餐 ID",
        "plan_title" to "套餐名称",
        "reset_count" to "重置数量",
        "user_count" to "用户数量",
        "advance_reset_time" to "推进下次重置时间",
        "bindingType" to "绑定类型",
        "from" to "原值",
        "to" to "新值",
        "action" to "操作",
        "method" to "方式",
        "key" to "密钥",
        "tag" to "标签",
        "group" to "分组",
        "models" to "模型",
        "type" to "类型",
        "base_url" to "代理地址",
        "base_url_source" to "地址来源",
        "quota" to "额度",
        "admin_info" to "操作管理员",
        "audit_info" to "请求",
        "root_info" to "Root 信息",
        "token_id" to "令牌 ID",
        "token_ref" to "令牌标识",
        "scopes" to "权限",
        "previous_scopes" to "原权限",
        "expires_at" to "过期时间",
        "required_scope" to "所需权限",
        "failure_reason" to "失败原因",
        "legacy" to "旧版令牌",
        "revoked_access_tokens" to "撤销的访问令牌",
        "verification_method" to "验证方式",
        "password_reset" to "重置密码",
        "admin_permissions_updated" to "更新了管理员权限",
        "provider" to "提供方",
        "provider_id" to "提供方 ID",
        "scope" to "验证用途",
        "code" to "错误码",
        "success" to "是否成功",
        "notification_failed" to "通知发送失败",
        "confirmed" to "已确认",
        "mode" to "调整方式",
        "requested_quota" to "请求额度",
        "previous_rp_id" to "原 RP ID",
        "effective_rp_id" to "生效 RP ID",
        "removed_rp_ids" to "删除的 RP ID",
        "domains" to "域名",
        "known" to "已知受影响",
        "unknown" to "归属未知",
    )

    // ---- JSON 读取 ----

    private class Params(val map: Map<String, JsonElement>) {
        operator fun get(key: String): JsonElement? = map[key]?.takeIf { it !is JsonNull }

        fun str(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

        fun long(key: String): Long? {
            val primitive = get(key) as? JsonPrimitive ?: return null
            return primitive.longOrNull ?: primitive.contentOrNull?.trim()?.toDoubleOrNull()?.toLong()
        }

        fun bool(key: String): Boolean? = (get(key) as? JsonPrimitive)?.booleanOrNull

        fun strList(key: String): List<String>? = (get(key) as? JsonArray)?.mapNotNull {
            (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() }
        }

        fun strings(): Map<String, String> = map.mapNotNull { (k, v) ->
            (v as? JsonPrimitive)?.contentOrNull?.let { k to it }
        }.toMap()

        fun remaining(consumed: Set<String>): List<Pair<String, JsonElement>> =
            map.entries.filter { it.key !in consumed && it.value !is JsonNull }.map { it.key to it.value }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject?.orEmpty(): Map<String, JsonElement> = this ?: emptyMap()
}
