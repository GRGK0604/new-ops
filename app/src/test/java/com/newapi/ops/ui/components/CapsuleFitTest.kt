package com.newapi.ops.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 收起态胶囊一级菜单的版式。尺寸按 1dp = 1px 写；可用宽度是筛选内容自身坐标（已除掉胶囊 0.86 的缩放），
 * 并已减去取整余量，对应 393 / 411 / 360dp 宽的手机（顶栏有搜索和一个操作按钮）。
 * 文字块宽度按 13.5sp 估算：两个汉字约 27，「全部 21」约 47，「已禁用 7」约 53，触发按钮文字 + 5 + 箭头 16 + 1。
 */
class CapsuleFitTest {

    private val metrics = CapsuleFitMetrics(
        triggerTrailPx = 6f,
        gapPx = 2f,
        padMinPx = 6f,
        padPreferredPx = 8f,
        padMaxPx = 14f,
        maxTextScale = 1f / 0.86f,
    )

    private val channelTrigger = 49f // 「分组」
    private val channelPills = listOf(47f, 47f, 53f) // 全部 21 / 启用 14 / 已禁用 7
    private val logPills = listOf(27f, 27f, 27f, 27f) // 全部 / 消费 / 错误 / 管理

    private fun fit(available: Float, trigger: Float, pills: List<Float>): CapsuleFit {
        val fit = fitCapsuleRow(available, trigger, pills, metrics)
        assertNotNull(fit)
        return fit!!
    }

    private fun width(fit: CapsuleFit, trigger: Float, pills: List<Float>) = capsuleRowWidth(fit, trigger, pills, metrics)

    @Test
    fun channelsOn393dpGrowTextAndFillTheCapsule() {
        val fit = fit(282f, channelTrigger, channelPills)
        assertTrue(fit.textScale > 1.05f && fit.textScale < metrics.maxTextScale)
        assertEquals(8f, fit.padPx, 0.001f)
        assertEquals(0f, fit.separatorPx, 0f)
        assertEquals(282f, width(fit, channelTrigger, channelPills), 0.01f)
    }

    @Test
    fun channelsOn411dpCapTextAtFullWidthSizeAndWidenPadding() {
        val fit = fit(303f, channelTrigger, channelPills)
        assertEquals(metrics.maxTextScale, fit.textScale, 0.0001f)
        assertTrue(fit.padPx > 8f && fit.padPx < 14f)
        assertEquals(303f, width(fit, channelTrigger, channelPills), 0.01f)
    }

    @Test
    fun channelsOn360dpFallBackToScrollingAtNormalSize() {
        val fit = fit(242f, channelTrigger, channelPills)
        assertEquals(1f, fit.textScale, 0f)
        assertEquals(metrics.padMinPx, fit.padPx, 0f)
        assertTrue(width(fit, channelTrigger, channelPills) > 242f)
    }

    @Test
    fun logsWithShortRangeFillAtCappedTextSize() {
        val trigger = 60f // 「近 1 天」
        val fit = fit(282f, trigger, logPills)
        assertEquals(metrics.maxTextScale, fit.textScale, 0.0001f)
        assertTrue(fit.padPx >= 8f && fit.padPx <= 14f)
        assertEquals(282f, width(fit, trigger, logPills), 0.01f)
    }

    @Test
    fun logsWithCustomRangeKeepNormalTextAndTightenPadding() {
        val trigger = 102f // 「12/01 – 12/14」
        val fit = fit(282f, trigger, logPills)
        assertEquals(1f, fit.textScale, 0f)
        assertTrue(fit.padPx >= metrics.padMinPx && fit.padPx < metrics.padPreferredPx)
        assertEquals(282f, width(fit, trigger, logPills), 0.01f)
    }

    @Test
    fun largeSystemFontNeverShrinksTextAndScrollsInstead() {
        val scaled = channelPills.map { it * 1.3f }
        val fit = fit(282f, channelTrigger * 1.3f, scaled)
        assertEquals(1f, fit.textScale, 0f)
        assertEquals(metrics.padMinPx, fit.padPx, 0f)
        assertTrue(width(fit, channelTrigger * 1.3f, scaled) > 282f)
    }

    @Test
    fun wideCapsuleStopsAtMaximumsAndLeavesTheRest() {
        val fit = fit(600f, channelTrigger, channelPills)
        assertEquals(metrics.maxTextScale, fit.textScale, 0.0001f)
        assertEquals(metrics.padMaxPx, fit.padPx, 0f)
        assertTrue(width(fit, channelTrigger, channelPills) < 600f)
    }

    @Test
    fun triggerOnlyStripStillFits() {
        val fit = fit(282f, channelTrigger, emptyList())
        assertEquals(metrics.maxTextScale, fit.textScale, 0.0001f)
        assertEquals(metrics.padMaxPx, fit.padPx, 0f)
    }

    @Test
    fun unknownSizesKeepTheCurrentLayout() {
        assertNull(fitCapsuleRow(0f, channelTrigger, channelPills, metrics))
        assertNull(fitCapsuleRow(-4f, channelTrigger, channelPills, metrics))
        assertNull(fitCapsuleRow(282f, 0f, emptyList(), metrics))
    }

    @Test
    fun baseFitRoundsExactlyLikeThePaddingModifier() {
        // 12dp at 2.625x is 31.5px: Modifier.padding rounds each side to 32.
        val base = CapsuleFit(textScale = 1f, padPx = 31.5f, separatorPx = 21f)
        assertEquals(100 + 2 * 32, fitPillWidth(100, base))
        assertEquals(151, fitTriggerWidth(150.7f, leadPx = 31.5f, trailPx = 15.75f, fit = base))
    }

    @Test
    fun pillGeometryFollowsTheFit() {
        val fit = CapsuleFit(textScale = 1.5f, padPx = 10f, separatorPx = 0f)
        assertEquals(40 + 20 + 20, fitPillWidth(40, fit))
        val widths = intArrayOf(40, 60, 30)
        assertEquals(0, fitPillLeft(widths, 0, gapPx = 2, fit = fit))
        assertEquals(80 + 2, fitPillLeft(widths, 1, gapPx = 2, fit = fit))
        assertEquals(80 + 2 + 110 + 2, fitPillLeft(widths, 2, gapPx = 2, fit = fit))
    }

    @Test
    fun triggerGrowsOnlyByItsTextBlockAndLeadingPadding() {
        val fit = CapsuleFit(textScale = 1.2f, padPx = 8f, separatorPx = 0f)
        // base 67 = lead 12 + block 49 + trail 6  ->  8 + 49 * 1.2 + 6 = 72.8
        assertEquals(73, fitTriggerWidth(67f, leadPx = 12f, trailPx = 6f, fit = fit))
    }

    @Test
    fun fitsInterpolateLinearly() {
        val a = CapsuleFit(textScale = 1f, padPx = 12f, separatorPx = 7f)
        val b = CapsuleFit(textScale = 1.2f, padPx = 8f, separatorPx = 0f)
        assertEquals(a, lerp(a, b, 0f))
        assertEquals(b, lerp(a, b, 1f))
        val mid = lerp(a, b, 0.5f)
        assertEquals(1.1f, mid.textScale, 0.0001f)
        assertEquals(10f, mid.padPx, 0.0001f)
        assertEquals(3.5f, mid.separatorPx, 0.0001f)
    }
}
