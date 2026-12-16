package com.newapi.ops.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sign

enum class TopBarMode { Expanded, Compact }

/**
 * The user's expand / compact choice for a floating top bar. It is decided by the user's vertical finger drags
 * only: finger up (browsing further down) collapses, finger down (looking back) expands.
 *
 * [mode] has exactly one writer, [reduce], and [reduce] has exactly one input, [VerticalDrag], fed by
 * [observeTopBarDrags]. Search, focus, IME, filters, reloads, refresh, list height or position, programmatic or fling
 * scrolling, navigation and rotation have no way to change it. Selection only overrides what is displayed
 * (see `FloatingBarScreen`), never [mode].
 *
 * Saved per page instance with [rememberTopBarGestureState]; the per-drag recognition context is not saved.
 */
@Stable
class TopBarGestureState internal constructor(initial: TopBarMode) {
    var mode: TopBarMode by mutableStateOf(initial)
        private set

    // Recognition context of the current drag only (never saved): finger y since the drag locked, and its peak
    // (largest y, lowest on screen) and valley (smallest y) since the drag started or since the last transition.
    // Measuring from the peak / valley means small jitter never loses distance already covered, while a real
    // reversal naturally counts from its turning point.
    private var fingerY = 0f
    private var peakY = 0f
    private var valleyY = 0f

    /** One vertical finger move of a drag that has locked to the vertical axis. */
    private class VerticalDrag(val dy: Float, val startsDrag: Boolean, val collapsePx: Float, val expandPx: Float)

    private fun reduce(drag: VerticalDrag) {
        if (drag.startsDrag) {
            fingerY = 0f
            peakY = 0f
            valleyY = 0f
        }
        fingerY += drag.dy
        peakY = maxOf(peakY, fingerY)
        valleyY = minOf(valleyY, fingerY)
        mode = when {
            mode == TopBarMode.Expanded && fingerY <= peakY - drag.collapsePx -> TopBarMode.Compact
            mode == TopBarMode.Compact && fingerY >= valleyY + drag.expandPx -> TopBarMode.Expanded
            else -> return
        }
        peakY = fingerY
        valleyY = fingerY
    }

    internal fun Modifier.observeDrags(): Modifier = pointerInput(this@TopBarGestureState) {
        val slop = viewConfiguration.touchSlop
        val collapsePx = CollapseDragDistance.toPx()
        val expandPx = ExpandDragDistance.toPx()
        awaitEachGesture {
            // Initial pass, read-only: nothing is consumed, so lists, pull-to-refresh, text selection and the drawer
            // see the same stream. Raw positions are used, so an edge, a short list or a placeholder still counts.
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var totalX = 0f
            var totalY = 0f
            var locked = false
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes
                    .firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val dx = change.position.x - change.previousPosition.x
                val dy = change.position.y - change.previousPosition.y
                if (locked) {
                    if (dy != 0f) reduce(VerticalDrag(dy, startsDrag = false, collapsePx, expandPx))
                    continue
                }
                totalX += dx
                totalY += dy
                if (abs(totalX) < slop && abs(totalY) < slop) continue
                // Horizontal (capsule, chart, drawer, text selection) ends recognition for this gesture. The drawer
                // only takes drags with |dx| > 1.3 |dy| at the same slop, so it never shares a drag locked here.
                if (abs(totalY) <= abs(totalX)) break
                locked = true
                reduce(VerticalDrag(totalY - sign(totalY) * slop, startsDrag = true, collapsePx, expandPx))
            }
        }
    }

    companion object {
        private val CollapseDragDistance = 24.dp
        private val ExpandDragDistance = 36.dp

        val Saver: Saver<TopBarGestureState, String> = Saver(
            save = { it.mode.name },
            restore = { TopBarGestureState(TopBarMode.valueOf(it)) },
        )
    }
}

/** A new page instance starts expanded; a restored one (back from a detail, saved tab switch, rotation) keeps its mode. */
@Composable
fun rememberTopBarGestureState(): TopBarGestureState =
    rememberSaveable(saver = TopBarGestureState.Saver) { TopBarGestureState(TopBarMode.Expanded) }

/** Feeds [state] from vertical drags that start inside this (viewport-filling) element. Never consumes events. */
fun Modifier.observeTopBarDrags(state: TopBarGestureState): Modifier = with(state) { this@observeTopBarDrags.observeDrags() }
