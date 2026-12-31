package com.newapi.ops.ui.theme

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlin.math.sqrt

val EaseEmphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
val EaseExit = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
val EaseStandard = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

object Motion {
    const val Fast = 120
    const val Medium = 200
    const val Slow = 300
    const val SearchClose = 260
    const val TapMinAlpha = 0.2f
    const val FexpStaggerStep = 24
    const val FexpIndicatorExtraDelay = 60
    const val FexpPickDwell = 260L
    const val FexpSheetDelay = 140L

    fun <T> enterTween(durationMillis: Int = Medium): TweenSpec<T> =
        tween(durationMillis = durationMillis, easing = EaseEmphasized)

    fun <T> exitTween(durationMillis: Int = Fast): TweenSpec<T> =
        tween(durationMillis = durationMillis, easing = EaseExit)

    fun <T> standardTween(durationMillis: Int = Medium): TweenSpec<T> =
        tween(durationMillis = durationMillis, easing = EaseStandard)

    fun <T> moveTween(durationMillis: Int = Slow): TweenSpec<T> =
        tween(durationMillis = durationMillis, easing = EaseEmphasized)

    /** Old-out t1 (EaseStandard) -> New-in t2 (EaseStandard, delayed by t1). */
    fun <T> fadeInAfterExit(durationMillis: Int = Medium): TweenSpec<T> =
        tween(durationMillis = durationMillis, delayMillis = Fast, easing = EaseStandard)

    fun <T> fadeOutFast(): TweenSpec<T> =
        tween(durationMillis = Fast, easing = EaseStandard)

    /** 尺寸变化属于空间位移：t3 EaseEmphasized，不裁切（替换 AnimatedContent 默认的 spring）。 */
    val contentSize: SizeTransform = SizeTransform(clip = false) { _, _ -> tween(Slow, easing = EaseEmphasized) }

    fun contentSwap(): ContentTransform =
        ContentTransform(fadeIn(fadeInAfterExit()), fadeOut(fadeOutFast()), sizeTransform = contentSize)

    /** Top bar / filter identity swap (`swapIn`: 200ms EaseEmphasized + 4dp vertical lift after 120ms exit). */
    fun swapInContent(offsetPx: Int): ContentTransform =
        ContentTransform(
            fadeIn(fadeInAfterExit()) + slideInVertically(tween(Medium, delayMillis = Fast, easing = EaseEmphasized)) { offsetPx },
            fadeOut(fadeOutFast()),
            sizeTransform = contentSize,
        )

    /** 列表行增删 / 移位（`Modifier.animateItem`）：新行在旧行淡出后用 t2 淡入，旧行 t1 淡出，位移 t3。 */
    val itemFadeIn: TweenSpec<Float> = tween(Medium, delayMillis = Fast, easing = EaseStandard)
    val itemFadeOut: TweenSpec<Float> = tween(Fast, easing = EaseStandard)
    val itemPlacement: TweenSpec<IntOffset> = tween(Slow, easing = EaseEmphasized)
    // 底部提示等旧行淡出完再移位，避免上移时与旧行重叠。
    val footerPlacement: TweenSpec<IntOffset> = tween(Slow, delayMillis = Fast, easing = EaseEmphasized)

    /** 拖到接近终点时缩短收尾，短距离仍保留可见的减速段。 */
    fun settleDuration(remaining: Float): Int =
        if (remaining <= 0f) 0 else (Slow * sqrt(remaining.coerceAtMost(1f))).roundToInt().coerceAtLeast(Fast)
}

@Composable
internal fun motionDurationScale(): Float =
    rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f

@Composable
fun rememberIsReducedMotion(): Boolean = motionDurationScale() == 0f
