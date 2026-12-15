package com.newapi.ops.ui.logs

import com.newapi.ops.data.AppJson
import com.newapi.ops.data.model.AuditLogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/** 样本取自本地 New-API（`GET /api/audit`）的真实返回，字段含义见 `model/audit_log.go` / `model/audit_other.go`。 */
class AuditFormatTest {

    private fun entry(json: String): AuditLogEntry = AppJson.decodeFromString(json)

    private val adminInfo = """"admin_info":{"admin_id":1,"admin_username":"root","admin_role":100,"auth_method":"session"}"""

    @Test
    fun loginReadsMethodAndRequestMetadata() {
        val e = entry(
            """{"id":1162,"event_id":"ev1","user_id":1,"username":"root","actor_role":100,"created_at":1797183620,
            "category":"login","action":"login","auth_method":"session","ip":"::1","user_agent":"curl/8.7.1",
            "method":"POST","route":"/api/user/login","status":200,"success":true,"request_id":"req-1",
            "content":"Logged in successfully via password",
            "other":{"op":{"action":"login","params":{"method":"password"}},"login_method":"password","user_agent":"curl/8.7.1"}}""",
        )
        val p = AuditFormat.present(e)
        assertEquals("通过密码登录", p.summary)
        assertNull(p.description)
        assertEquals("root", p.actor)
        assertEquals("登录", p.categoryLabel)
        assertTrue("操作者" to "root（ID 1）" in p.operationRows)
        assertTrue("角色" to "超级管理员" in p.operationRows)
        assertTrue("认证方式" to "登录会话" in p.operationRows)
        // 参数里已有登录方式，不再重复列「登录方式」。
        assertTrue(p.operationRows.none { it.first == "登录方式" || it.first == "方式" })
        assertEquals(
            listOf("请求" to "POST /api/user/login", "HTTP 状态" to "200", "IP" to "::1"),
            p.requestRows,
        )
        // user_agent / login_method 已在请求区与操作区显示，不进附加信息。
        assertTrue(p.extraRows.isEmpty())
    }

    @Test
    fun loginWithLatinMethodKeepsSpacing() {
        val e = entry("""{"category":"login","success":true,"other":{"op":{"action":"login","params":{"method":"passkey","verification_method":"2fa"}}}}""")
        val p = AuditFormat.present(e)
        assertEquals("通过 Passkey 登录", p.summary)
        assertEquals("已通过两步验证验证", p.description)
        assertEquals("通过 OAuth · GitHub 登录", AuditFormat.present(entry("""{"category":"login","other":{"op":{"action":"login","params":{"method":"oauth:github"}}}}""")).summary)
    }

    @Test
    fun channelStatusUpdateNamesTheVerbAndLinksChannel() {
        val e = entry(
            """{"user_id":1,"username":"root","actor_role":100,"category":"operation","action":"channel.status_update",
            "method":"POST","route":"/api/channel/:id/status","status":200,"success":true,"content":"channel.status_update",
            "other":{"op":{"action":"channel.status_update","params":{"changed":true,"id":4,"status":2}},$adminInfo}}""",
        )
        val p = AuditFormat.present(e)
        assertEquals("禁用渠道 #4", p.summary)
        assertNull(p.description)
        assertEquals(4L, p.channelId)
        assertTrue("操作对象" to "ID 4" in p.operationRows)
        // id / status / changed 都已用在摘要里，不再作为参数重复列出。
        assertTrue(p.operationRows.none { it.first in setOf("ID", "状态", "状态已变更") })
        assertEquals("管理操作", p.categoryLabel)

        val unchanged = entry(
            """{"category":"operation","success":true,"other":{"op":{"action":"channel.status_update","params":{"changed":false,"id":4,"status":1}}}}""",
        )
        val up = AuditFormat.present(unchanged)
        assertEquals("启用渠道 #4", up.summary)
        assertEquals("状态本来就是已启用，未变化", up.description)
    }

    @Test
    fun channelBatchStatusAndUpdateDescribeCounts() {
        val batch = entry(
            """{"category":"operation","success":true,"content":"channel.status_update_batch",
            "other":{"op":{"action":"channel.status_update_batch","params":{"count":1,"status":2,"total":3}},$adminInfo}}""",
        )
        val bp = AuditFormat.present(batch)
        assertEquals("批量禁用渠道", bp.summary)
        assertEquals("1 / 3 个已变更", bp.description)

        val update = entry(
            """{"category":"operation","success":true,
            "other":{"op":{"action":"channel.update","params":{"changed_fields":["models","base_url"],"id":4,"name":"DeepSeek 官方"}},$adminInfo}}""",
        )
        val p = AuditFormat.present(update)
        assertEquals("更新渠道「DeepSeek 官方」#4", p.summary)
        assertEquals("修改了 模型、代理地址", p.description)
        assertTrue("操作对象" to "DeepSeek 官方（ID 4）" in p.operationRows)

        val create = entry(
            """{"category":"operation","success":true,"other":{"op":{"action":"channel.create","params":{"count":1,"name":"zz","type":1}}}}""",
        )
        val cp = AuditFormat.present(create)
        assertEquals("创建渠道「zz」", cp.summary)
        assertTrue(cp.description!!.startsWith("类型："))
    }

    @Test
    fun tokenOperationsDescribeStatusAndChangedFields() {
        val status = entry(
            """{"category":"security","success":true,"content":"API token status update",
            "other":{"op":{"action":"token.status_update","params":{"from":2,"id":6,"name":"临时测试","to":1}}}}""",
        )
        val sp = AuditFormat.present(status)
        assertEquals("启用令牌「临时测试」#6", sp.summary)
        assertEquals("已禁用 → 已启用", sp.description)
        assertEquals("账户安全", sp.categoryLabel)

        val update = entry(
            """{"category":"security","success":true,
            "other":{"op":{"action":"token.update","params":{"changed_fields":["expired_time","remain_quota"],"id":15,"name":"QA"}}}}""",
        )
        assertEquals("修改了 过期时间、剩余额度", AuditFormat.present(update).description)

        val batch = entry(
            """{"category":"security","success":true,
            "other":{"op":{"action":"token.key_view_batch","params":{"count":2,"requested_ids":[16,15],"returned_ids":[15,16],"total":2}}}}""",
        )
        val bp = AuditFormat.present(batch)
        assertEquals("批量查看令牌密钥", bp.summary)
        assertEquals("请求 2 个 · 已返回 2 个", bp.description)
        assertTrue("请求的令牌 ID" to "16、15" in bp.operationRows)
    }

    @Test
    fun quotaAdjustmentFormatsAmountsWithSiteCurrency() {
        val e = entry(
            """{"category":"operation","success":true,"content":"Decreased user quota by 2500000",
            "other":{"op":{"action":"user.quota_subtract","params":{"from":2500000,"mode":"subtract","quota":2500000,
            "requested_quota":2500000,"target_user_id":7,"target_username":"test01","to":0}},$adminInfo}}""",
        )
        val p = AuditFormat.present(e)
        assertEquals("为用户「test01」#7 减少额度 $5.00", p.summary)
        assertEquals("$5.00 → $0.00", p.description)
        assertTrue("操作对象" to "test01（ID 7）" in p.operationRows)
        // 额度相关参数都已用在摘要 / 描述里。
        assertTrue(p.operationRows.none { it.first in setOf("调整方式", "请求额度", "原值", "新值", "额度") })
    }

    @Test
    fun genericFallbackFillsRouteParamsAndMarksFailure() {
        val e = entry(
            """{"user_id":1,"username":"root","actor_role":100,"category":"operation","action":"generic",
            "method":"DELETE","route":"/api/user/:id","status":403,"success":false,"content":"DELETE /api/user/:id",
            "other":{"op":{"action":"generic","params":{"method":"DELETE","route":"/api/user/:id"}},$adminInfo,
            "audit_info":{"method":"DELETE","route":"/api/user/:id","path":"/api/user/:id","status":403,"success":false,"params":{"id":"27"}}}}""",
        )
        val p = AuditFormat.present(e)
        assertEquals("DELETE /api/user/27", p.summary)
        assertTrue("请求" to "DELETE /api/user/27" in p.requestRows)
        assertEquals("root · 管理操作 · HTTP 403", AuditFormat.subtitle(e, p))
    }

    @Test
    fun userManageAndRedemptionDescribeTarget() {
        val manage = entry(
            """{"category":"operation","success":true,
            "other":{"op":{"action":"user.manage","params":{"action":"delete","id":27,"revoked_access_tokens":0,
            "target_user_id":27,"username":"qa_pg_u18","verification_method":"password"}},$adminInfo}}""",
        )
        val mp = AuditFormat.present(manage)
        assertEquals("删除用户「qa_pg_u18」#27", mp.summary)
        assertTrue("验证方式" to "密码" in mp.operationRows)
        assertTrue("撤销的访问令牌" to "0" in mp.operationRows)

        val promote = entry("""{"category":"operation","other":{"op":{"action":"user.manage","params":{"action":"promote","id":3,"username":"bob"}}}}""")
        assertEquals("将用户「bob」#3 设为管理员", AuditFormat.present(promote).summary)

        val redemption = entry(
            """{"category":"operation","success":true,"route":"/api/redemption/:id",
            "other":{"op":{"action":"redemption.delete"},"audit_info":{"route":"/api/redemption/:id","params":{"id":"19"}}}}""",
        )
        assertEquals("删除兑换码 #19", AuditFormat.present(redemption).summary)

        val option = entry("""{"category":"operation","other":{"op":{"action":"option.update","params":{"key":"ModelPrice"}}}}""")
        assertEquals("修改系统设置 ModelPrice", AuditFormat.present(option).summary)
    }

    @Test
    fun accessTokenCallWithoutActionDescribesRouteAndFailureReason() {
        val e = entry(
            """{"user_id":5,"username":"alice","actor_role":1,"category":"access_token","action":"","auth_method":"access_token",
            "token_ref":"abc","method":"GET","route":"/api/user/self","status":403,"success":false,
            "other":{"op":{"action":"","params":{"failure_reason":"scope_denied"}}}}""",
        )
        val p = AuditFormat.present(e)
        assertEquals("访问令牌调用 GET /api/user/self", p.summary)
        assertEquals("失败原因：访问令牌缺少所需权限", p.description)
        assertTrue("认证方式" to "访问令牌" in p.operationRows)
        assertTrue("角色" to "普通用户" in p.operationRows)
    }

    @Test
    fun selfViewWithoutAdminInfoUsesRecordOwner() {
        val e = entry(
            """{"user_id":7,"username":"test01","actor_role":1,"category":"security","success":true,
            "other":{"op":{"action":"user.2fa_enable"}}}""",
        )
        val p = AuditFormat.present(e)
        assertEquals("启用两步验证", p.summary)
        assertEquals("test01", p.actor)
        assertTrue("操作者" to "test01（ID 7）" in p.operationRows)
    }

    @Test
    fun unknownActionFallsBackToContentThenCategory() {
        val withContent = entry("""{"category":"operation","action":"future.thing","content":"Did a future thing","other":{"op":{"action":"future.thing","params":{"foo":"bar"}}}}""")
        val p = AuditFormat.present(withContent)
        assertEquals("Did a future thing", p.summary)
        assertTrue("foo" to "bar" in p.operationRows)

        val sameAsAction = entry("""{"category":"operation","action":"future.thing","content":"future.thing"}""")
        assertEquals("管理操作", AuditFormat.present(sameAsAction).summary)

        // other 不是对象（旧数据或异常）时不崩溃。
        val broken = entry("""{"category":"login","content":"hello","other":"oops"}""")
        assertEquals("hello", AuditFormat.present(broken).summary)
        val nullOther = entry("""{"category":"security","other":null}""")
        assertEquals("账户安全", AuditFormat.present(nullOther).summary)
    }

    @Test
    fun rootInfoAndExtraAdminFieldsGoToExtraRows() {
        val e = entry(
            """{"category":"operation","success":true,
            "other":{"op":{"action":"log.clear"},"admin_info":{"admin_id":1,"admin_username":"root","node":"n1"},
            "root_info":{"server_ip":"10.0.0.1","nested":{"k":"v"}}}}""",
        )
        val p = AuditFormat.present(e)
        assertEquals("清理历史日志", p.summary)
        assertTrue("node" to "n1" in p.extraRows)
        assertTrue("Root 信息 · server_ip" to "10.0.0.1" in p.extraRows)
        assertTrue("Root 信息 · nested · k" to "v" in p.extraRows)
    }

    @Test
    fun fillRouteReplacesKnownPlaceholdersOnly() {
        assertEquals("/api/user/27", AuditFormat.fillRoute("/api/user/:id", mapOf("id" to "27")))
        assertEquals("/api/x/:other", AuditFormat.fillRoute("/api/x/:other", mapOf("id" to "1")))
        assertEquals("/api/token/", AuditFormat.fillRoute("/api/token/", emptyMap()))
    }

    @Test
    fun auditSearchFieldDependsOnUsernameCapability() {
        assertEquals(AuditSearchField.Username, LogQueryResolver.detectAuditSearchField("root", canFilterUsername = true))
        assertEquals(AuditSearchField.RequestId, LogQueryResolver.detectAuditSearchField("root", canFilterUsername = false))
        assertEquals(
            AuditSearchField.RequestId,
            LogQueryResolver.detectAuditSearchField("202612131740203465400008268d9d6d9FGrt7b", canFilterUsername = true),
        )
        assertNull(LogQueryResolver.buildAuditMatchHint(" ", AuditSearchField.Username))
        assertEquals("按用户名匹配", LogQueryResolver.buildAuditMatchHint("root", AuditSearchField.Username))
        assertEquals(
            LogQueryResolver.AUDIT_EMPTY_DESCRIPTION,
            LogQueryResolver.buildAuditEmptyDescription("", AuditSearchField.Username, hasAnyFilter = false),
        )
        assertEquals(
            LogQueryResolver.FILTERED_EMPTY_DESCRIPTION,
            LogQueryResolver.buildAuditEmptyDescription("", AuditSearchField.Username, hasAnyFilter = true),
        )
    }

    @Test
    fun sectionPresenterGroupsByHourAndCountsFailures() {
        val base = 1_797_181_200L // 整点
        val entries = listOf(
            entry("""{"event_id":"a","created_at":${base + 1800},"category":"login","success":true,"username":"root","other":{"op":{"action":"login","params":{"method":"password"}}}}"""),
            entry("""{"event_id":"b","created_at":${base + 60},"category":"operation","success":false,"status":403,"username":"root","method":"DELETE","route":"/api/user/:id"}"""),
            entry("""{"event_id":"c","created_at":${base - 60},"category":"security","success":true,"username":"root","other":{"op":{"action":"user.2fa_enable"}}}"""),
        )
        val (keyed, nextSeq) = AuditSectionPresenter.index(entries.take(2), startSeq = 10L)
        assertEquals(12L, nextSeq)
        assertEquals("a_a_10", keyed[0].first)
        val sections = AuditSectionPresenter.merge(emptyList(), keyed, null, ZoneOffset.UTC)
        assertEquals(1, sections.size)
        assertEquals("2 条 · 失败 1", sections[0].rightSummaryText)
        val failed = sections[0].items[1]
        assertTrue(failed.isFailure)
        assertEquals("失败", failed.statusText)
        assertTrue(failed.accessibilityText.contains("失败"))
        assertTrue(failed.accessibilityText.contains("HTTP 403"))

        // 追加下一页：新的小时排在后面，旧分段不变。
        val (more, _) = AuditSectionPresenter.index(entries.drop(2), startSeq = nextSeq)
        val merged = AuditSectionPresenter.merge(sections, more, null, ZoneOffset.UTC)
        assertEquals(2, merged.size)
        assertEquals("1 条", merged[1].rightSummaryText)
        assertFalse(merged[1].items[0].isFailure)
        assertEquals("启用两步验证", merged[1].items[0].titleText)
    }
}
