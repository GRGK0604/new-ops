package com.newapi.ops.ui.admin.pricing

import com.newapi.ops.data.AppJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PricingOptionsTest {

    @Test
    fun decodeDistinguishesMissingValidAndCorrupt() {
        assertEquals(PriceOptionDecode.Missing, decodePriceOption(AppJson, null))
        assertEquals(PriceOptionDecode.Missing, decodePriceOption(AppJson, "  "))
        assertEquals(PriceOptionDecode.Valid(mapOf("gpt-4o" to 1.25)), decodePriceOption(AppJson, """{"gpt-4o":1.25}"""))
        assertEquals(PriceOptionDecode.Corrupt, decodePriceOption(AppJson, """{"gpt-4o":"abc"}"""))
        assertEquals(PriceOptionDecode.Corrupt, decodePriceOption(AppJson, "not json"))
    }

    @Test
    fun corruptKeysAreReported() {
        val tables = decodePricingTables(
            AppJson,
            mapOf(
                PricingKeys.MODEL_RATIO to """{"a":1}""",
                PricingKeys.MODEL_PRICE to "{broken",
            ),
        )
        assertEquals(listOf(PricingKeys.MODEL_PRICE), tables.corruptKeys)
        assertEquals(mapOf("a" to 1.0), tables.ratios)
        assertTrue(tables.completions.isEmpty())
    }

    @Test
    fun mergeTouchesOnlyTargetModel() {
        // 最新的表里有其他管理员新加的模型 c：合并后必须保留。
        val latest = PricingTables(
            ratios = mapOf("a" to 1.0, "c" to 3.0),
            completions = mapOf("a" to 2.0),
            prices = mapOf("b" to 0.1),
        )
        val perCall = mergeModelPricing(latest, "a", perCall = true, modelRatio = null, completionRatio = null, modelPrice = 0.5)
        assertEquals(mapOf("c" to 3.0), perCall.ratios)
        assertTrue(perCall.completions.isEmpty())
        assertEquals(mapOf("b" to 0.1, "a" to 0.5), perCall.prices)

        val ratio = mergeModelPricing(latest, "b", perCall = false, modelRatio = 2.0, completionRatio = null, modelPrice = null)
        assertEquals(mapOf("a" to 1.0, "c" to 3.0, "b" to 2.0), ratio.ratios)
        assertEquals(mapOf("a" to 2.0), ratio.completions)
        assertTrue(ratio.prices.isEmpty())
    }
}
