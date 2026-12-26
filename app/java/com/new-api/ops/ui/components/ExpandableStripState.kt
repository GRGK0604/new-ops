package com.newapi.ops.ui.components

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.lerp
import com.newapi.ops.ui.theme.EaseEmphasized
import com.newapi.ops.ui.theme.EaseExit
import com.newapi.ops.ui.theme.EaseStandard
import com.newapi.ops.ui.theme.Motion
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Stable
internal class FexpChoreography(initialExpanded: Boolean) {
    var targetExpanded by mutableStateOf(initialExpanded)
    val clockMs = Animatable(SettledClockMs)
    var totalDurationMs: Float = 1f
    var selectedIdxSnapshot: Int = 0

    var startClip: Float = if (initialExpanded) 1f else 0f
    var startRestAlpha: Float = if (initialExpanded) 0f else 1f
    var startRestTxFrac: Float = if (initialExpanded) 1f else 0f
    var startIndAlpha: Float = if (initialExpanded) 1f else 0f

    val isSettled: Boolean
        get() = clockMs.value >= totalDurationMs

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
        return if (targetExpanded) {
            val delay = Motion.Fast + index * Motion.FexpStaggerStep
            EaseStandard.transform(((t - delay) / Motion.Medium.toFloat()).coerceIn(0f, 1f))
        } else {
            1f - EaseStandard.transform((t / Motion.Fast.toFloat()).coerceIn(0f, 1f))
        }
    }

    fun optionTxFrac(index: Int): Float {
        val t = clockMs.value
        if (t >= totalDurationMs) return if (targetExpanded) 0f else 1f
        return if (targetExpanded) {
            val delay = Motion.Fast + index * Motion.FexpStaggerStep
            1f - EaseEmphasized.transform(((t - delay) / Motion.Slow.toFloat()).coerceIn(0f, 1f))
        } else {
            EaseExit.transform((t / Motion.Medium.toFloat()).coerceIn(0f, 1f))
        }
    }

    /**
     * Whether the option at stagger [slot] has faded in far enough to take a tap ([OptionTapMinAlpha]). Closing, the
     * options take no taps at all (the strip checks [targetExpanded]), so this only gates the way in.
     */
    fun optionTappable(slot: Int): Boolean = optionAlpha(slot) >= OptionTapMinAlpha

    /** Something of the options layer is still drawn: open, or closing and not yet faded out. */
    fun optionsDrawn(): Boolean = targetExpanded || optionAlpha(0) > 0.002f

    fun indicatorAlpha(): Float {
        val t = clockMs.value
        if (t >= totalDurationMs) return if (targetExpanded) 1f else 0f
        return if (targetExpanded) {
            val delay = Motion.Fast + selectedIdxSnapshot.coerceAtLeast(0) * Motion.FexpStaggerStep + Motion.FexpIndicatorExtraDelay
            val p = EaseStandard.transform(((t - delay) / Motion.Medium.toFloat()).coerceIn(0f, 1f))
            lerp(startIndAlpha, 1f, p)
        } else {
            val p = EaseStandard.transform((t / Motion.Fast.toFloat()).coerceIn(0f, 1f))
            lerp(startIndAlpha, 0f, p)
        }
    }

    companion object {
        private const val SettledClockMs = 10_000f

        /**
         * An option opening in takes taps as soon as it is recognisably there (what the user can see, they can tap);
         * below that it is still the empty strip (or the first-level pills that just left that spot) they see.
         */
        private const val OptionTapMinAlpha = 0.2f
    }
}

/**
 * Whether [x] (in the options layer's own coordinates, [width] wide) lies in the part the reveal clip shows at [clip]:
 * a band of `(width + extraPx) * clip` from the trigger side (the start, or the end when [mirrored]). Fully revealed
 * (the clip is dropped from 0.999) everything shows. Pure; the options layer's drawing clip uses the same geometry.
 */
internal fun isRevealed(x: Float, width: Float, clip: Float, extraPx: Float, mirrored: Boolean): Boolean {
    if (clip >= 0.999f) return true
    if (clip <= 0.001f) return false
    val revealed = (width + extraPx) * clip
    return if (mirrored) x >= width - revealed else x <= revealed
}

/**
 * Lets a tap through only where and while [tappable] says so; otherwise the finger's down is consumed on the way in
 * (before the buttons inside see it), so nothing there is pressed or clicked. Moves are never consumed, so the strip
 * still scrolls and the page / drawer / top bar gestures still see a swipe that starts here.
 *
 * Used on the layers of an [ExpandableFilterStrip] that are on their way out or not yet in: they may be on screen but
 * must not be picked by a tap meant for what is replacing them.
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
    private val context: Context,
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
            val wait = Motion.effectiveDelay(context, waitMs)
            if (wait > 0L) delay(wait)
            action()
        }
    }
}

@Composable
fun rememberExpandableStripState(): ExpandableStripState {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    return remember(scope, context) { ExpandableStripState(scope, context) }
}

/** Which way an [ExpandableFilterStrip] opens: from a trigger at the start towards the end, or mirrored. */
enum class FilterStripDirection { StartToEnd, EndToStart }

@Composable
internal fun rememberStripMotion(
    expanded: Boolean,
    optionCount: Int,
    selectedOptionIndex: Int,
    leadingSlots: Int,
): FexpChoreography {
    val choreography = remember { FexpChoreography(expanded) }
    LaunchedEffect(expanded) {
        if (expanded != choreography.targetExpanded) {
            choreography.startClip = choreography.clipProgress()
            choreography.startRestAlpha = choreography.restAlpha()
            choreography.startRestTxFrac = choreography.restTxFrac()
            choreography.startIndAlpha = choreography.indicatorAlpha()
            choreography.selectedIdxSnapshot = selectedOptionIndex.coerceAtLeast(0) + leadingSlots
            choreography.targetExpanded = expanded
            val totalMs = if (expanded) {
                val maxOptEnd = Motion.Fast + (optionCount + leadingSlots - 1).coerceAtLeast(0) * Motion.FexpStaggerStep + Motion.Slow
                val indEnd = Motion.Fast + choreography.selectedIdxSnapshot * Motion.FexpStaggerStep + Motion.FexpIndicatorExtraDelay + Motion.Medium
                maxOf(maxOptEnd, indEnd).toFloat()
            } else {
                (Motion.Fast + Motion.Medium).toFloat()
            }
            choreography.totalDurationMs = totalMs
            choreography.clockMs.snapTo(0f)
            choreography.clockMs.animateTo(
                targetValue = totalMs,
                animationSpec = tween(durationMillis = totalMs.roundToInt(), easing = LinearEasing),
            )
        }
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
