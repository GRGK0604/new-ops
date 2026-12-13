package com.newapi.ops.ui.state

import com.newapi.ops.data.SiteStore
import com.newapi.ops.data.model.Site
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerationTest {

    @Test
    fun operationInvalidatesInFlightRead() {
        val reads = ReadGeneration()
        val slowGet = reads.startRead()
        reads.invalidate() // 开始修改
        reads.invalidate() // 修改完成
        assertFalse(reads.isCurrent(slowGet))
        val fresh = reads.startRead()
        assertTrue(reads.isCurrent(fresh))
    }

    @Test
    fun newerReadSupersedesOlder() {
        val reads = ReadGeneration()
        val first = reads.startRead()
        val second = reads.startRead()
        assertFalse(reads.isCurrent(first))
        assertTrue(reads.isCurrent(second))
    }

    @Test
    fun sessionVersionMatchesOnlySameLogin() {
        val site = Site(id = "s", name = "n", baseUrl = "https://x", accessToken = "t", sessionVersion = 3L)
        assertTrue(SiteStore.isSameSession(site, 3L))
        // 正常续期只换凭证，不改代次。
        assertTrue(SiteStore.isSameSession(site.copy(accessToken = "t2", refreshCookie = "c2"), 3L))
        // 重新登录后代次变化：旧撤销结果不能清掉新会话。
        assertFalse(SiteStore.isSameSession(site.copy(sessionVersion = 4L), 3L))
        // 已经退出。
        assertFalse(SiteStore.isSameSession(site.copy(accessToken = ""), 3L))
    }
}
