package com.newapi.ops.ui.channels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCandidatesTest {

    @Test
    fun addsOnlyPickedModelsNotAlreadyInForm() {
        val added = modelsToAdd(
            current = listOf("gpt-4o", "gpt-4o-mini"),
            candidates = listOf("gpt-4o", "gpt-4.1", "o3", "gpt-4o-mini", "o4-mini"),
            picked = setOf("gpt-4o", "o4-mini", "gpt-4.1"),
        )
        // 按候选顺序，已存在的 gpt-4o 不重复加入，未勾选的 o3 不加入。
        assertEquals(listOf("gpt-4.1", "o4-mini"), added)
    }

    @Test
    fun emptySelectionAddsNothing() {
        assertTrue(modelsToAdd(listOf("a"), listOf("a", "b"), emptySet()).isEmpty())
    }

    @Test
    fun picksOutsideCandidatesAreDropped() {
        // 重新获取后上游不再返回的勾选项，不会被加入。
        val added = modelsToAdd(current = emptyList(), candidates = listOf("b", "c"), picked = setOf("a", "c"))
        assertEquals(listOf("c"), added)
    }

    @Test
    fun duplicateCandidatesAddedOnce() {
        val added = modelsToAdd(current = emptyList(), candidates = listOf("x", "y", "x"), picked = setOf("x", "y"))
        assertEquals(listOf("x", "y"), added)
    }

    @Test
    fun selectAllOnlyAddsVisible() {
        val selected = selectAllVisible(setOf("hidden"), listOf("a", "b"))
        assertEquals(setOf("hidden", "a", "b"), selected)
        val again = selectAllVisible(selected, listOf("a", "b"))
        assertSame(selected, again)
    }

    @Test
    fun filterIsCaseInsensitiveAndPrefixFirst() {
        val models = listOf("gpt-4o", "chatgpt-4o-latest", "GPT-4.1", "claude-3")
        assertEquals(listOf("GPT-4.1", "gpt-4o", "chatgpt-4o-latest"), filterModels(models, " gpt "))
        assertSame(models, filterModels(models, "  "))
    }

    @Test
    fun builtinFallbackKeepsOrderAndDedupes() {
        val fallback = builtinModelCandidates(
            current = listOf("my-model", "gpt-4o"),
            typeDefaults = listOf("gpt-4o", "gpt-4o-mini"),
            builtin = listOf("gpt-4o-mini", "o3"),
        )
        assertEquals(listOf("my-model", "gpt-4o", "gpt-4o-mini", "o3"), fallback)
    }
}
