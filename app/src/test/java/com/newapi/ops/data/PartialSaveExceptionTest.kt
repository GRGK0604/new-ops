package com.newapi.ops.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PartialSaveExceptionTest {
    @Test
    fun describesSavedAndPendingKeys() {
        val e = PartialSaveException(listOf("A"), listOf("B"), ApiException("超时"))
        assertEquals("部分已保存：甲 已写入，乙 未保存（超时）", e.describe { if (it == "A") "甲" else "乙" })
    }
}
