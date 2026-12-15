package com.newapi.ops.ui.logs

import com.newapi.ops.data.model.AuditCategory
import com.newapi.ops.data.model.AuditResult
import com.newapi.ops.data.model.LogEntry
import com.newapi.ops.data.model.LogType
import com.newapi.ops.ui.common.TimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 旧版服务端（没有审计接口）的「管理」：哪些筛选、搜索可用，以及管理日志在列表里的样子。 */
class LegacyManageStateTest {

    private val admin = LogsState(isAdmin = true, auditMode = true, manageLegacy = true)
    private val user = LogsState(isAdmin = false, auditMode = true, manageLegacy = true)

    @Test
    fun legacyAdminFiltersByLoginTypeAndUsername() {
        assertTrue(admin.legacyManageMode)
        assertTrue(admin.canSearch)
        assertTrue(admin.canFilterAuditUser)
        // 旧接口只认「登录」（type=7）这一种分类；其他分类和结果筛选不生效，不算作筛选条件。
        assertFalse(admin.copy(auditCategory = AuditCategory.Operation, auditResult = AuditResult.Failure).hasExtraFilters)
        assertTrue(admin.copy(auditCategory = AuditCategory.Login).hasExtraFilters)
        assertTrue(admin.copy(auditUsername = "bob").hasExtraFilters)
        // 退回只看自己（403）只属于审计接口，不影响旧接口按用户名筛选。
        assertTrue(admin.copy(auditSelfOnly = true).canFilterAuditUser)
    }

    @Test
    fun legacyUserHasNothingToSearch() {
        assertFalse(user.canSearch)
        assertFalse(user.canFilterAuditUser)
        assertFalse(user.copy(auditUsername = "bob").hasExtraFilters)
        assertTrue(user.copy(auditCategory = AuditCategory.Login).hasExtraFilters)
        assertTrue(user.copy(timeRange = TimeRange.SevenDays).hasAnyFilter)
    }

    @Test
    fun otherModesAreUnchanged() {
        val audit = LogsState(isAdmin = true, auditMode = true)
        assertFalse(audit.legacyManageMode)
        assertTrue(audit.copy(auditCategory = AuditCategory.Login).hasExtraFilters)
        assertFalse(audit.copy(auditSelfOnly = true).canFilterAuditUser)
        // 「全部」等普通日志模式下，即使已知服务端是旧版，搜索和筛选照常。
        val logs = LogsState(isAdmin = false, manageLegacy = true)
        assertFalse(logs.legacyManageMode)
        assertTrue(logs.canSearch)
    }

    @Test
    fun manageRowsInTheListShowWhatHappened() {
        val entry = LogEntry(
            id = 9,
            createdAt = 1_797_000_000L,
            type = LogType.Manage.code,
            content = "管理员减少用户额度 ＄2.500000 额度",
            username = "bob",
            other = """{"admin_info":{"admin_id":1,"admin_username":"root"}}""",
        )
        val snapshot = RawLogSnapshot(version = 1, isAdmin = true, entries = LogSectionPresenter.indexBatch(listOf(entry), 0).entries)
        val item = LogSectionPresenter.presentAll(snapshot, siteStatus = null).single().items.single()
        assertEquals("管理员减少用户额度 ＄2.50", item.titleText)
        assertEquals("用户 bob · 由 root 操作", item.subtitleText)
        // 右侧写类型而不是金额：管理日志没有消耗。
        assertEquals("管理", item.primaryValueText)
        assertEquals("", item.promptTokensText)
    }

    @Test
    fun legacyEmptyDescriptions() {
        assertEquals(
            LogQueryResolver.LEGACY_MANAGE_EMPTY_DESCRIPTION,
            LogQueryResolver.buildLegacyManageEmptyDescription("", hasAnyFilter = false),
        )
        assertEquals(
            LogQueryResolver.FILTERED_EMPTY_DESCRIPTION,
            LogQueryResolver.buildLegacyManageEmptyDescription("", hasAnyFilter = true),
        )
        assertTrue(LogQueryResolver.buildLegacyManageEmptyDescription("bob", hasAnyFilter = true).contains("「bob」的管理记录"))
        assertEquals(
            LogQueryResolver.LEGACY_LOGIN_EMPTY_DESCRIPTION,
            LogQueryResolver.buildLegacyManageEmptyDescription("", hasAnyFilter = true, login = true),
        )
        assertTrue(LogQueryResolver.buildLegacyManageEmptyDescription("bob", hasAnyFilter = true, login = true).contains("「bob」的登录记录"))
    }
}
