package com.newapi.ops.ui.logs

import com.newapi.ops.data.model.LogEntry
import com.newapi.ops.data.model.LogType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 普通日志表里的管理 / 登录记录。样本按旧版源码的写法构造：
 * - `v0.13.2` `controller/user.go:937-957`、`controller/twofa.go:551`、`controller/user.go:618`；
 * - `v1.0.0-rc.33` `model/log.go` 的 `RecordOperationAuditLog` / `RecordLoginLog`。
 */
class ManageLogFormatTest {

    private val adminOther = """{"admin_info":{"admin_id":1,"admin_username":"root"}}"""

    private fun manage(content: String, username: String = "bob", other: String = "", type: Int = LogType.Manage.code) =
        LogEntry(id = 7, userId = 3, createdAt = 1_797_000_000L, type = type, content = content, username = username, other = other)

    @Test
    fun onlyManageAndLoginRowsAreHandled() {
        assertNull(ManageLogFormat.present(LogEntry(type = LogType.Consume.code, content = "x"), isAdmin = true))
        assertNull(ManageLogFormat.present(LogEntry(type = LogType.System.code, content = "x"), isAdmin = true))
    }

    @Test
    fun quotaAmountsLoseTrailingZerosAndQuotaWord() {
        assertEquals("管理员增加用户额度 ＄5.00", ManageLogFormat.prettifyContent("管理员增加用户额度 ＄5.000000 额度"))
        assertEquals(
            "管理员覆盖用户额度从 ¥0.12345 为 ¥12.50",
            ManageLogFormat.prettifyContent("管理员覆盖用户额度从 ¥0.123450 额度 为 ¥12.500000 额度"),
        )
        // v0.12 的「从 %s修改为 %s」：金额后紧跟汉字时补空格。
        assertEquals(
            "管理员将用户额度从 ＄1.00 修改为 ＄2.00",
            ManageLogFormat.prettifyContent("管理员将用户额度从 ＄1.000000 额度修改为 ＄2.000000 额度"),
        )
        // 按 Token 显示时原样保留。
        assertEquals("管理员减少用户额度 1000 点额度", ManageLogFormat.prettifyContent("管理员减少用户额度 1000 点额度"))
    }

    @Test
    fun clearBindingIsTranslated() {
        assertEquals(
            "管理员解除了用户「bob」的 GitHub 绑定",
            ManageLogFormat.prettifyContent("admin cleared github binding for user bob"),
        )
        assertEquals(
            "管理员解除了用户「a b」的 微信 绑定",
            ManageLogFormat.prettifyContent("admin cleared wechat binding for user a b"),
        )
    }

    @Test
    fun classicRowForAdminNamesTargetAndOperator() {
        val p = ManageLogFormat.present(manage("管理员增加用户额度 ＄5.000000 额度", other = adminOther), isAdmin = true)!!
        assertEquals("管理员增加用户额度 ＄5.00", p.title)
        assertEquals("用户 bob · 由 root 操作", p.subtitle)
        assertNull(p.note)
        assertEquals(listOf("用户" to "bob", "操作管理员" to "root（ID 1）"), p.detailRows)
    }

    @Test
    fun classicRowWithoutAdminInfo() {
        // `admin cleared …` 用的是 RecordLog，没有 admin_info；v0.9 的「管理员(ID:%d)…」也一样。
        val p = ManageLogFormat.present(manage("admin cleared email binding for user bob"), isAdmin = true)!!
        assertEquals("管理员解除了用户「bob」的 邮箱 绑定", p.title)
        assertEquals("用户 bob", p.subtitle)
        assertEquals(listOf("用户" to "bob"), p.detailRows)
    }

    @Test
    fun classicRowForSelfViewHidesIdentities() {
        // /api/log/self 剥掉 admin_info（formatUserLogs），记录归属就是自己。
        val p = ManageLogFormat.present(manage("管理员强制禁用了用户的两步验证", other = "{}"), isAdmin = false)!!
        assertEquals("管理员强制禁用了用户的两步验证", p.title)
        assertEquals("管理员操作", p.subtitle)
        assertTrue(p.detailRows.isEmpty())
    }

    @Test
    fun blankContentFallsBackToTypeLabel() {
        assertEquals("管理", ManageLogFormat.present(manage(""), isAdmin = true)!!.title)
    }

    @Test
    fun operatorWithOnlyNameOrId() {
        val p1 = ManageLogFormat.present(manage("x", other = """{"admin_info":{"admin_username":"ops"}}"""), isAdmin = true)!!
        assertEquals("用户 bob · 由 ops 操作", p1.subtitle)
        val p2 = ManageLogFormat.present(manage("x", other = """{"admin_info":{"admin_id":"9"}}"""), isAdmin = true)!!
        assertEquals("用户 bob · 由 ID 9 操作", p2.subtitle)
    }

    @Test
    fun structuredRcRowsAreReadLikeAuditLogs() {
        val other = """{"op":{"action":"channel.status_update","params":{"changed":true,"id":4,"status":2}},
            "admin_info":{"admin_id":1,"admin_username":"root","admin_role":100,"auth_method":"session"},
            "audit_info":{"method":"POST","route":"/api/channel/:id/status","path":"/api/channel/4/status","status":200,"success":true,"params":{"id":"4"}}}"""
        val p = ManageLogFormat.present(manage("channel.status_update", username = "root", other = other), isAdmin = true)!!
        assertEquals("禁用渠道 #4", p.title)
        assertEquals("root · 管理操作", p.subtitle)
        assertTrue("操作者" to "root（ID 1）" in p.detailRows)
        assertTrue("请求" to "POST /api/channel/4/status" in p.detailRows)
    }

    @Test
    fun structuredRcQuotaParamIsPreformatted() {
        // 本地 rc.33 的真实返回：params.quota 是 logger.LogQuota 的字符串，不是原始额度。
        val other = """{"admin_info":{"admin_id":1,"admin_role":100,"admin_username":"root","auth_method":"session"},
            "op":{"action":"user.quota_add","params":{"quota":"＄5.000000 额度","target_user_id":2}}}"""
        val p = ManageLogFormat.present(manage("Increased user quota by ＄5.000000 额度", username = "root", other = other), isAdmin = true)!!
        assertEquals("为用户 #2 增加额度 ＄5.00", p.title)
        assertEquals("root · 管理操作", p.subtitle)
    }

    @Test
    fun structuredRcSelfViewWithoutAdminInfoKeepsOperationCategory() {
        // /api/log/self 剥掉 admin_info / audit_info：按 action 判断，渠道操作仍是管理操作，passkey 是账户安全。
        val channel = """{"op":{"action":"channel.status_update","params":{"changed":true,"id":1,"status":2}}}"""
        assertEquals("root · 管理操作", ManageLogFormat.present(manage("channel.status_update", "root", channel), isAdmin = false)!!.subtitle)
        val passkey = """{"op":{"action":"user.passkey_register","params":{}}}"""
        assertTrue(ManageLogFormat.present(manage("x", "alice", passkey), isAdmin = false)!!.subtitle.endsWith("账户安全"))
    }

    @Test
    fun structuredRcLoginRow() {
        val other = """{"op":{"action":"login","params":{"method":"password"}},"login_method":"password"}"""
        val p = ManageLogFormat.present(
            manage("Logged in successfully via password", username = "alice", other = other, type = LogType.Login.code),
            isAdmin = false,
        )!!
        assertEquals("通过密码登录", p.title)
        assertEquals("alice · 登录", p.subtitle)
    }
}
