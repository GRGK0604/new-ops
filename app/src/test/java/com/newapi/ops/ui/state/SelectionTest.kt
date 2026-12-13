package com.newapi.ops.ui.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionTest {

    @Test
    fun queryReplacementClearsSelection() {
        assertEquals(emptySet<Long>(), reconcileSelection(setOf(1L, 2L), setOf(1L, 2L), queryReplaced = true))
    }

    @Test
    fun sameQueryRefreshKeepsIntersection() {
        assertEquals(setOf(2L), reconcileSelection(setOf(1L, 2L), setOf(2L, 3L), queryReplaced = false))
        val unchanged = setOf(1L)
        assertTrue(unchanged === reconcileSelection(unchanged, setOf(1L, 5L), queryReplaced = false))
    }

    @Test
    fun selectAllComparesSetsNotSizes() {
        // 选了 A 之后列表换成了同样大小的 B：数量相同，但不是全选。
        assertFalse(isAllSelected(setOf(1L, 2L), setOf(3L, 4L)))
        assertTrue(isAllSelected(setOf(3L, 4L), setOf(3L, 4L)))
        assertFalse(isAllSelected(emptySet(), emptySet<Long>()))
        assertEquals(setOf(3L, 4L), toggleSelectAll(setOf(1L, 2L), setOf(3L, 4L)))
        assertEquals(emptySet<Long>(), toggleSelectAll(setOf(3L, 4L), setOf(3L, 4L)))
    }

    @Test
    fun frozenTargetsSkipItemsNoLongerLoaded() {
        val resolved = resolveFrozenTargets(listOf(1L, 2L, 3L), setOf(1L, 3L, 9L))
        assertEquals(listOf(1L, 3L), resolved.valid)
        assertEquals(1, resolved.stale)
    }
}
