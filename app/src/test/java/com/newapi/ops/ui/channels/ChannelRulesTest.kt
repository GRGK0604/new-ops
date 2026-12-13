package com.newapi.ops.ui.channels

import com.newapi.ops.data.ApiException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelRulesTest {

    @Test
    fun groupSetsCompareNormalized() {
        assertTrue(ChannelsViewModel.sameGroupSet("default,vip", " vip , default ,"))
        assertFalse(ChannelsViewModel.sameGroupSet("default,vip", "default,vip,svip"))
    }

    @Test
    fun onlyExplicitNotFoundCountsAsEmpty() {
        assertTrue(ChannelsViewModel.isNotFoundError(ApiException("record not found")))
        assertTrue(ChannelsViewModel.isNotFoundError(ApiException("接口或资源不存在 (404)", httpStatus = 404)))
        assertFalse(ChannelsViewModel.isNotFoundError(ApiException("请求超时，请稍后重试")))
        assertFalse(ChannelsViewModel.isNotFoundError(ApiException("未登录或登录已过期 (401)", httpStatus = 401)))
    }
}
