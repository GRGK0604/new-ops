package com.newapi.ops.ui.logs

import com.newapi.ops.ui.logs.AuditFormat.str
import com.newapi.ops.ui.logs.AuditFormat.loginMethodLabel
import com.newapi.ops.ui.logs.AuditFormat.fieldLabel
import com.newapi.ops.ui.logs.AuditFormat.fillRoute
import com.newapi.ops.ui.logs.AuditFormat.quotaOperation
import com.newapi.ops.ui.logs.AuditFormat.redemptionBatch
import com.newapi.ops.ui.logs.AuditFormat.userTarget
import com.newapi.ops.ui.logs.AuditFormat.UserKeys
import com.newapi.ops.ui.logs.AuditFormat.passkeyDomains
import com.newapi.ops.ui.logs.AuditFormat.PasskeyKeys
import com.newapi.ops.ui.logs.AuditFormat.tagSummary
import com.newapi.ops.ui.logs.AuditFormat.batchCounts
import com.newapi.ops.ui.logs.AuditFormat.tokenStatus
import com.newapi.ops.ui.logs.AuditFormat.channelStatus
import com.newapi.ops.ui.logs.AuditFormat.named
import com.newapi.ops.ui.logs.AuditFormat.join
import com.newapi.ops.ui.logs.AuditFormat.targetOf
import com.newapi.ops.ui.logs.AuditFormat.spaced
import com.newapi.ops.ui.logs.AuditFormat.KnownRoles
import com.newapi.ops.ui.logs.AuditFormat.Params
import com.newapi.ops.data.model.AuditCategory
import com.newapi.ops.data.model.AuditLogEntry
import com.newapi.ops.data.model.ChannelTypes
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.data.model.userRoleLabel
import kotlinx.serialization.json.JsonObject

internal class Described(
    val summary: String,
    val description: String? = null,
    val target: String? = null,
    val rows: List<Pair<String, String>> = emptyList(),
    /** 已经在摘要 / 描述 / 对象里用掉的参数，不再在「其他参数」里重复列出。 */
    val consumed: Set<String> = emptySet(),
    val channelId: Long? = null,
)

internal fun describeAuditAction(
    action: String,
    p: Params,
    routeParams: Params,
    entry: AuditLogEntry,
    siteStatus: SiteStatus?,
): Described? {
    return when (val domain = action.substringBefore('.')) {
        "token", "access_token" -> tokens(action, p, entry)
        "user", "generic" -> security(action, p) ?: users(action, p, entry, routeParams, siteStatus)
        "option", "custom_oauth", "performance" -> options(action, p)
        "channel" -> channels(action, p, entry) ?: channelActions(action, p)
        "" -> if (action == domain && entry.category == AuditCategory.AccessToken.code) {
            val call = listOf(entry.method, entry.route).filter { it.isNotBlank() }.joinToString(" ")
            Described(if (call.isNotEmpty()) "访问令牌调用 $call" else "访问令牌调用")
        } else {
            null
        }

        "login" -> if (action == domain) {
            val method = p.str("method")?.let(::loginMethodLabel)
                ?: (entry.other as? JsonObject)?.str("login_method")?.let(::loginMethodLabel)
            val verify = p.str("verification_method")?.let(::loginMethodLabel)
            Described(
                summary = if (method != null) "通过${spaced(method)}登录" else "登录",
                description = verify?.let { "已通过${spaced(it)}验证" },
                consumed = setOf("method", "verification_method"),
            )
        } else null

        else -> resources(action, p, entry, routeParams)
    }
}

private fun tokens(action: String, p: Params, entry: AuditLogEntry): Described? {
    val name = p.str("name")
    val id = p.long("id")
    val nameId = named(name, id)
    val target = targetOf(name, id)
    val idConsumed = setOf("name", "id")
    return when (action) {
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
        else -> null
    }
}

private fun security(action: String, p: Params): Described? {
    return when (action) {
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
        else -> null
    }
}

private fun users(action: String, p: Params, entry: AuditLogEntry, routeParams: Params, siteStatus: SiteStatus?): Described? {
    return when (action) {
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
        else -> null
    }
}

private fun options(action: String, p: Params): Described? {
    return when (action) {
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
        else -> null
    }
}

private fun channels(action: String, p: Params, entry: AuditLogEntry): Described? {
    val name = p.str("name")
    val id = p.long("id")
    val nameId = named(name, id)
    val target = targetOf(name, id)
    val idConsumed = setOf("name", "id")
    return when (action) {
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
        else -> null
    }
}

private fun channelActions(action: String, p: Params): Described? {
    val name = p.str("name")
    val id = p.long("id")
    val nameId = named(name, id)
    val target = targetOf(name, id)
    val idConsumed = setOf("name", "id")
    return when (action) {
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
        else -> null
    }
}

private fun resources(action: String, p: Params, entry: AuditLogEntry, routeParams: Params): Described? {
    val name = p.str("name")
    return when (action) {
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
