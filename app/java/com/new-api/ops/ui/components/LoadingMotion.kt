package com.newapi.ops.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.EaseEmphasized
import com.newapi.ops.ui.theme.EaseStandard
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.rememberIsReducedMotion

/**
 * 首屏「占位 → 真实内容」的单次入场编排，一个页面共用一个时钟。
 *
 * 每个部件按序号 i 错开 [StepMs]：占位用 t1 淡出，随后真实内容用 t2 淡入，
 * 同时从下方 8dp 用 t3（EaseEmphasized）归位；图表类部件用 [progress] 自己画生长。
 * 所有值只在 graphicsLayer / drawBehind 里读，不触发重组；播完 [isSettled] 置 true，
 * 之后翻页、下拉刷新、返回已缓存页面都不再播放。
 */
@Stable
class ListEnterAnimation(initiallySettled: Boolean) {
    private val clock = Animatable(0f)
    var isSettled by mutableStateOf(initiallySettled)
        private set

    internal suspend fun play() {
        if (isSettled) return
        try {
            clock.animateTo(TotalMs, tween(TotalMs.toInt(), easing = LinearEasing))
        } finally {
            isSettled = true
        }
    }

    internal fun settle() {
        isSettled = true
    }

    private fun elapsed(index: Int, delayMs: Float): Float =
        clock.value - index.coerceIn(0, MaxStagger) * StepMs - delayMs

    /** 占位部件 i 的不透明度：从 i 的起点起用 t1 淡出。 */
    fun skeletonAlpha(index: Int): Float =
        if (isSettled) 0f else 1f - EaseStandard.transform((elapsed(index, 0f) / Motion.Fast).coerceIn(0f, 1f))

    /** 最后一块占位淡完即可卸载扫光，真实内容和图表继续走自己的入场进度。 */
    @Composable
    fun skeletonVisible(lastIndex: Int = MaxStagger): Boolean =
        remember(this, lastIndex) { derivedStateOf { skeletonAlpha(lastIndex) > 0f } }.value

    /** 真实部件 i 的不透明度：占位淡出后用 t2 淡入。 */
    fun contentAlpha(index: Int): Float =
        if (isSettled) 1f else EaseStandard.transform((elapsed(index, Motion.Fast.toFloat()) / Motion.Medium).coerceIn(0f, 1f))

    /** 真实部件 i 的空间进度（0→1，t3 EaseEmphasized），可再叠加 [delayMs] 做部件内部的错峰（如柱子逐根生长）。 */
    fun progress(index: Int, delayMs: Float = 0f): Float =
        if (isSettled) 1f else EaseEmphasized.transform((elapsed(index, Motion.Fast + delayMs) / Motion.Slow).coerceIn(0f, 1f))

    companion object {
        const val StepMs = 24f
        const val MaxStagger = 12

        /** 部件内部错峰的上限：序号 ≤ [MaxStagger] 的部件再延后这么多也能在时钟结束前播完。 */
        const val InnerDelayBudgetMs = 120f
        private const val TotalMs = MaxStagger * StepMs + Motion.Fast + Motion.Slow + InnerDelayBudgetMs
    }
}

/** 由 [RefreshableContent] 提供；列表行用 [staggerIn] 接入。 */
val LocalListEnter = staticCompositionLocalOf<ListEnterAnimation?> { null }

/** 真实部件入场：淡入 + 8dp 上移。仍被占位遮住时不接轻点，滑动不受限。 */
@Composable
fun Modifier.staggerIn(anim: ListEnterAnimation?, index: Int): Modifier =
    if (anim == null || anim.isSettled) {
        this
    } else {
        graphicsLayer {
            alpha = anim.contentAlpha(index)
            translationY = (1f - anim.progress(index)) * 8.dp.toPx()
        }.tapsOnlyWhen { _, _ -> anim.contentAlpha(index) >= Motion.TapMinAlpha }
    }

/** 占位部件离场：与同序号的真实部件交叉过渡。 */
fun Modifier.skeletonOut(anim: ListEnterAnimation?, index: Int): Modifier =
    if (anim == null || anim.isSettled) this else graphicsLayer { alpha = anim.skeletonAlpha(index) }

/**
 * 只在「进入页面时正在加载、随后有了数据」时播放一次。进入时没在加载（数据已缓存，或空态 / 出错）、
 * 系统关闭动画、加载结束却没有数据，都直接结束，不会在之后的翻页、刷新里补播。
 */
@Composable
fun rememberListEnterAnimation(isLoading: Boolean, hasContent: Boolean): ListEnterAnimation {
    val reducedMotion = rememberIsReducedMotion()
    val anim = remember { ListEnterAnimation(initiallySettled = reducedMotion || !isLoading) }
    LaunchedEffect(isLoading, hasContent, reducedMotion) {
        if (anim.isSettled || isLoading) return@LaunchedEffect
        if (hasContent && !reducedMotion) anim.play() else anim.settle()
    }
    return anim
}

/**
 * 同一位置的「占位 ↔ 内容」：加载中只画 [skeleton]；数据到达后两者叠放，
 * 由内部部件各自的 [skeletonOut] / [staggerIn] 完成交叉过渡，播完移除占位。
 */
@Composable
fun SkeletonSwap(
    loaded: Boolean,
    enter: ListEnterAnimation,
    modifier: Modifier = Modifier,
    skeleton: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(modifier) {
        if (loaded) content()
        if (!loaded || enter.skeletonVisible()) skeleton()
    }
}

private class LastNonNullHolder<T : Any> {
    var value: T? = null
}

/**
 * 退场动画期间保留最后一个非空值：[value] 非空时原样返回，变为 null 后返回上一次的非空值。
 * 缓存只在组合成功提交后的 [SideEffect] 里更新，被丢弃或重跑的组合不会改写它。
 */
@Composable
fun <T : Any> rememberLastNonNull(value: T?): T? {
    val holder = remember { LastNonNullHolder<T>() }
    SideEffect {
        if (value != null) holder.value = value
    }
    return value ?: holder.value
}

/**
 * `mapFlash`：[flashKey] 变化时背景从 primary-soft 用 700ms 缓回 [base]。首次组合不闪。
 */
@Composable
fun Modifier.flashBackground(flashKey: Any?, base: Color, shapeRadius: Dp): Modifier {
    val colors = AppTheme.colors
    val progress = remember { Animatable(1f) }
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(flashKey) {
        if (first[0]) {
            first[0] = false
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        progress.animateTo(1f, Motion.standardTween(700))
    }
    val soft = colors.primarySoft
    return this
        .clip(RoundedCornerShape(shapeRadius))
        .drawBehind {
            drawRect(lerp(soft, base, progress.value))
        }
}
