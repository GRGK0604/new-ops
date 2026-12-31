package com.newapi.ops.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.lerp
import com.newapi.ops.ui.theme.EaseEmphasized
import com.newapi.ops.ui.theme.EaseExit
import com.newapi.ops.ui.theme.EaseStandard
import com.newapi.ops.ui.theme.Motion
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Stable
internal class FexpChoreography(initialExpanded: Boolean) {
    var targetExpanded by mutableStateOf(initialExpanded)
        private set
    private val clockMs = Animatable(SettledClockMs)
    private var totalDurationMs: Float = 1f
    private var indicatorDelay = 0f
    private var staggerStep = 0f
    private var startClip = if (initialExpanded) 1f else 0f
    private var startRestAlpha = 1f - startClip
    private var startRestTxFrac = startClip
    private var startIndAlpha = startClip
    private var startAlphas: FloatArray? = null
    private var startOffsets: FloatArray? = null

    val isSettled: Boolean
        get() = clockMs.value >= totalDurationMs

    suspend fun animateTo(expanded: Boolean, optionCount: Int, selectedIndex: Int) {
        if (expanded == targetExpanded) return
        // 反向前先按旧时钟采样，避免未完全出现的选项突然变亮或跳回起点。
        val interrupted = !isSettled
        val alphas = if (interrupted) FloatArray(optionCount, ::optionAlpha) else null
        val offsets = if (interrupted) FloatArray(optionCount, ::optionTxFrac) else null
        startClip = clipProgress()
        startRestAlpha = restAlpha()
        startRestTxFrac = restTxFrac()
        startIndAlpha = indicatorAlpha()
        startAlphas = alphas
        startOffsets = offsets
        val last = (optionCount - 1).coerceAtLeast(0)
        staggerStep = minOf(Motion.FexpStaggerStep.toFloat(), Motion.Fast.toFloat() / last.coerceAtLeast(1))
        indicatorDelay = optionDelay(selectedIndex.coerceIn(0, last)) + Motion.FexpIndicatorExtraDelay
        targetExpanded = expanded
        totalDurationMs = if (expanded) {
            maxOf(optionDelay(last) + Motion.Slow, indicatorDelay + Motion.Medium)
        } else {
            (Motion.Fast + Motion.Medium).toFloat()
        }
        clockMs.snapTo(0f)
        clockMs.animateTo(totalDurationMs, tween(totalDurationMs.roundToInt(), easing = LinearEasing))
        startAlphas = null
        startOffsets = null
    }

    private fun optionDelay(index: Int): Float = Motion.Fast + (index * staggerStep).coerceAtMost(Motion.Fast.toFloat())

    fun clipProgress(): Float {
        val t = clockMs.value
        if (t >= totalDurationMs) return if (targetExpanded) 1f else 0f
        return if (targetExpanded) {
            val p = EaseEmphasized.transform(((t - Motion.Fast) / Motion.Slow.toFloat()).coerceIn(0f, 1f))
            lerp(startClip, 1f, p)
        } else {
            val p = EaseExit.transform((t / Motion.Medium.toFloat()).coerceIn(0f, 1f))
            lerp(startClip, 0f, p)
        }
    }

    fun restAlpha(): Float {
        val t = clockMs.value
        if (t >= totalDurationMs) return if (targetExpanded) 0f else 1f
        return if (targetExpanded) {
            val p = EaseStandard.transform((t / Motion.Fast.toFloat()).coerceIn(0f, 1f))
            lerp(startRestAlpha, 0f, p)
        } else {
            val p = EaseStandard.transform(((t - Motion.Fast) / Motion.Medium.toFloat()).coerceIn(0f, 1f))
            lerp(startRestAlpha, 1f, p)
        }
    }

    fun restTxFrac(): Float {
        val t = clockMs.value
        if (t >= totalDurationMs) return if (targetExpanded) 1f else 0f
        return if (targetExpanded) {
            val p = EaseExit.transform((t / Motion.Medium.toFloat()).coerceIn(0f, 1f))
            lerp(startRestTxFrac, 1f, p)
        } else {
            val p = EaseEmphasized.transform((t / Motion.Slow.toFloat()).coerceIn(0f, 1f))
            lerp(startRestTxFrac, 0f, p)
        }
    }

    fun optionAlpha(index: Int): Float {
        val t = clockMs.value
        if (t >= totalDurationMs) return if (targetExpanded) 1f else 0f
        val start = startAlphas?.getOrNull(index) ?: if (targetExpanded) 0f else 1f
        return if (targetExpanded) {
            val delay = if (start > 0f) 0f else optionDelay(index)
            lerp(start, 1f, EaseStandard.transform(((t - delay) / Motion.Medium).coerceIn(0f, 1f)))
        } else {
            lerp(start, 0f, EaseStandard.transform((t / Motion.Fast).coerceIn(0f, 1f)))
        }
    }

    fun optionTxFrac(index: Int): Float {
        val t = clockMs.value
        if (t >= totalDurationMs) return if (targetExpanded) 0f else 1f
        val start = startOffsets?.getOrNull(index) ?: if (targetExpanded) 1f else 0f
        return if (targetExpanded) {
            val delay = if (start < 1f) 0f else optionDelay(index)
            lerp(start, 0f, EaseEmphasized.transform(((t - delay) / Motion.Slow).coerceIn(0f, 1f)))
        } else {
            lerp(start, 1f, EaseExit.transform((t / Motion.Medium).coerceIn(0f, 1f)))
        }
    }

    /**
     * Whether the option at stagger [slot] has faded in far enough to take a tap ([Motion.TapMinAlpha]). Closing, the
     * options take no taps at all (the strip checks [targetExpanded]), so this only gates the way in.
     */
    fun optionTappable(slot: Int): Boolean = optionAlpha(slot) >= Motion.TapMinAlpha

    /** Something of the options layer is still drawn: open, or closing and not yet faded out. */
    fun optionsDrawn(): Boolean = targetExpanded || optionAlpha(0) > 0.002f

    fun indicatorAlpha(): Float {
        val t = clockMs.value
        if (t >= totalDurationMs) return if (targetExpanded) 1f else 0f
        return if (targetExpanded) {
            val delay = if (startIndAlpha > 0f) 0f else indicatorDelay
            val p = EaseStandard.transform(((t - delay) / Motion.Medium.toFloat()).coerceIn(0f, 1f))
            lerp(startIndAlpha, 1f, p)
        } else {
            val p = EaseStandard.transform((t / Motion.Fast.toFloat()).coerceIn(0f, 1f))
            lerp(startIndAlpha, 0f, p)
        }
    }

    companion object {
        private const val SettledClockMs = 10_000f
    }
}

/**
 * Whether [x] (in the options layer's own coordinates, [width] wide) lies in the part the reveal clip shows at [clip]:
 * a band of `(width + extraPx) * clip` from the trigger side. Fully revealed
 * (the clip is dropped from 0.999) everything shows. Pure; the options layer's drawing clip uses the same geometry.
 */
internal fun isRevealed(x: Float, width: Float, clip: Float, extraPx: Float): Boolean {
    if (clip >= 0.999f) return true
    if (clip <= 0.001f) return false
    val revealed = (width + extraPx) * clip
    return x <= revealed
}

/**
 * Lets a tap through only where and while [tappable] says so; otherwise the finger's down is consumed on the way in
 * (before the buttons inside see it), so nothing there is pressed or clicked. Moves are never consumed, so the strip
 * still scrolls and the page / drawer / top bar gestures still see a swipe that starts here.
 *
 * Used for filter layers and first-load content while the previous layer is still visible.
 */
@Composable
internal fun Modifier.tapsOnlyWhen(tappable: (position: Offset, size: IntSize) -> Boolean): Modifier {
    val currentTappable by rememberUpdatedState(tappable)
    return pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { change ->
                    if (change.changedToDownIgnoreConsumed() && !currentTappable(change.position, size)) {
                        change.consume()
                    }
                }
            }
        }
    }
}

/**
 * Open / closed state of an [ExpandableFilterStrip], with the strip's own interaction rules, so pages never write
 * collapse jobs or back handlers for it:
 * - [toggle] / [collapse] act at once and cancel a pending collapse.
 * - [collapseAfterPick]: after an option is picked the options stay up for [Motion.FexpPickDwell], so the dark slider
 *   is seen landing on the pick, then close (at once with animations off).
 * - Back closes the open options; the strip registers that itself (see [ExpandableFilterStrip]).
 *
 * The picked value itself belongs to the page (usually its ViewModel). Not saved: a strip comes back closed.
 */
@Stable
class ExpandableStripState internal constructor(
    private val scope: CoroutineScope,
) {
    var expanded by mutableStateOf(false)
        private set

    private var pending: Job? = null

    fun toggle() {
        pending?.cancel()
        expanded = !expanded
    }

    fun collapse() {
        pending?.cancel()
        expanded = false
    }

    fun collapseAfterPick() {
        after(Motion.FexpPickDwell) { expanded = false }
    }

    /**
     * Closes now and runs [then] [waitMs] later (e.g. opening a sheet once the options have started to close).
     * A [toggle] or [collapse] in between cancels [then].
     */
    internal fun collapseThen(waitMs: Long, then: () -> Unit) {
        expanded = false
        after(waitMs, then)
    }

    /** A deliberate pause from the motion spec (skipped with animations off), not a guess at layout timing. */
    private fun after(waitMs: Long, action: () -> Unit) {
        pending?.cancel()
        pending = scope.launch {
            val wait = (waitMs * (coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f)).roundToLong()
            if (wait > 0L) delay(wait)
            action()
        }
    }
}

@Composable
fun rememberExpandableStripState(): ExpandableStripState {
    val scope = rememberCoroutineScope()
    return remember(scope) { ExpandableStripState(scope) }
}

@Composable
internal fun rememberStripMotion(
    expanded: Boolean,
    optionCount: Int,
    selectedOptionIndex: Int,
): FexpChoreography {
    val choreography = remember { FexpChoreography(expanded) }
    LaunchedEffect(expanded) {
        choreography.animateTo(expanded, optionCount, selectedOptionIndex)
    }
    return choreography
}

@Composable
internal fun rememberStripScroll(expanded: Boolean): ScrollState {
    val scrollState = rememberScrollState()
    val floating = LocalFilterFloating.current
    val scrollBeforeExpand = remember { IntArray(1) }
    LaunchedEffect(expanded) {
        if (floating) {
            if (expanded) {
                scrollBeforeExpand[0] = scrollState.value
            } else if (scrollState.value != scrollBeforeExpand[0]) {
                scrollState.animateScrollTo(scrollBeforeExpand[0], Motion.moveTween(Motion.Slow))
            }
        } else if (expanded && scrollState.value > 0) {
            scrollState.animateScrollTo(0, Motion.moveTween(Motion.Slow))
        }
    }
    return scrollState
}
