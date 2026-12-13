package com.newapi.ops.util

import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.tokens.TokenFormViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuotaConversionTest {

    @Test
    fun convertsUsdCnyAndTokensAccurately() {
        val usd = SiteStatus(quotaDisplayType = "USD", quotaPerUnit = 500_000.0)
        val cny = SiteStatus(quotaDisplayType = "CNY", quotaPerUnit = 500_000.0, usdExchangeRate = 7.0)
        val tokens = SiteStatus(quotaDisplayType = "TOKENS", quotaPerUnit = 500_000.0)

        assertEquals(1_000_000L, displayAmountToQuotaOrNull(2.0, usd))
        assertEquals(500_000L, displayAmountToQuotaOrNull(7.0, cny))
        assertEquals(123_456L, displayAmountToQuotaOrNull(123_456.0, tokens))
    }

    @Test
    fun rejectsNonFiniteAndOverflow() {
        val usd = SiteStatus(quotaDisplayType = "USD", quotaPerUnit = 500_000.0)
        assertNull(displayAmountToQuotaOrNull(Double.NaN, usd))
        assertNull(displayAmountToQuotaOrNull(Double.POSITIVE_INFINITY, usd))
        assertNull(displayAmountToQuotaOrNull(Double.NEGATIVE_INFINITY, usd))
        assertNull(displayAmountToQuotaOrNull(1e20, usd))
        assertNull(TokenFormViewModel.displayAmountToQuota(1e20, usd))
        assertNull(TokenFormViewModel.displayAmountToQuota(Double.NaN, usd))
    }
}
