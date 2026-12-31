package com.newapi.ops.ui.nav

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.components.onBlankTap
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Stable
class AppDrawerState {
    internal val progress = Animatable(0f)
    internal val scrimProgress = Animatable(0f)

    var targetOpen by mutableStateOf(false)
        private set

    val isVisible: Boolean by derivedStateOf {
        progress.value > 0.002f || targetOpen
    }

    val isOpen: Boolean
        get() = targetOpen

    suspend fun open() = animateTo(true)

    suspend fun close() = animateTo(false)

    private suspend fun animateTo(open: Boolean) {
        targetOpen = open
        val target = if (open) 1f else 0f
        val distance = maxOf(abs(target - progress.value), abs(target - scrimProgress.value))
        val duration = Motion.settleDuration(distance)
        coroutineScope {
            launch { progress.animateTo(target, Motion.moveTween(duration)) }
            launch { scrimProgress.animateTo(target, Motion.standardTween(duration)) }
        }
    }

    internal suspend fun snapTo(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        progress.snapTo(clamped)
        scrimProgress.snapTo(clamped)
    }

    internal suspend fun settle(velocityPxPerSec: Float, velocityThresholdPxPerSec: Float) {
        val shouldOpen = when {
            velocityPxPerSec > velocityThresholdPxPerSec -> true
            velocityPxPerSec < -velocityThresholdPxPerSec -> false
            else -> progress.value > 0.5f
        }
        if (shouldOpen) open() else close()
    }
}

private class DrawerDragQueue {
    private val signal = Channel<Unit>(Channel.CONFLATED)
    @Volatile
    private var pendingSnap: Float? = null
    @Volatile
    private var pendingSettleVelocity: Float? = null

    fun snap(fraction: Float) {
        pendingSettleVelocity = null
        pendingSnap = fraction
        signal.trySend(Unit)
    }

    fun settle(velocityPxPerSec: Float) {
        pendingSettleVelocity = velocityPxPerSec
        signal.trySend(Unit)
    }

    suspend fun consume(drawerState: AppDrawerState, velocityThresholdPxPerSec: Float) = coroutineScope {
        var settleJob: Job? = null
        for (ignored in signal) {
            // 同一帧的最后一次移动和抬手可能合并成一个信号，先应用位置再判定落点。
            val snapFraction = pendingSnap
            val settleVelocity = pendingSettleVelocity
            // 已唤醒的接收方和缓冲区可能各有一个信号，空信号不能打断刚启动的归位。
            if (snapFraction == null && settleVelocity == null) continue
            pendingSnap = null
            pendingSettleVelocity = null
            settleJob?.cancel()
            if (snapFraction != null) drawerState.snapTo(snapFraction)
            settleJob = settleVelocity?.let { velocity ->
                launch { drawerState.settle(velocity, velocityThresholdPxPerSec) }
            }
        }
    }
}

@Composable
fun rememberAppDrawerState(): AppDrawerState = remember { AppDrawerState() }

/**
 * Left navigation drawer with content-area swipe gestures.
 * - Width `min(300dp, 82% of screen)`, right corners `20dp`.
 * - Slide `translateX(-102% <-> 0)` in `300ms EaseEmphasized`, scrim `300ms EaseStandard`.
 * - Right-swipe inside content area (`x >= 28dp`, preserving Android's left-edge system back gesture)
 *   pulls drawer open; left-swipe closes it. Horizontal-scroll children consume drags first.
 *
 * Opening the drawer is the one place input is dismissed: the user's swipe (once it is recognised as a drawer drag)
 * and [content]'s `openDrawer` (the menu button) both drop focus and the keyboard right then. Nothing in the drawer
 * takes focus and the scrim covers the page while it is open, so picking a tab or a site needs no second dismissal.
 *
 * Touch follows what is on screen: once the drawer starts closing, the uncovered page takes touches right away (the
 * scrim stops taking them); only the strip of drawer still on screen is held, by the drawer sheet.
 */
@Composable
fun AppDrawerContainer(
    drawerState: AppDrawerState,
    gesturesEnabled: Boolean,
    drawerContent: @Composable (onClose: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (openDrawer: () -> Unit) -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val dismissInput by rememberUpdatedState {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }
    val openDrawer: () -> Unit = remember(drawerState, scope) {
        {
            dismissInput()
            scope.launch { drawerState.open() }
        }
    }
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val edgeExclusionPx = with(density) { 28.dp.toPx() }
    val velocityThresholdPxPerSec = with(density) { 400.dp.toPx() }
    val dragQueue = remember(drawerState) { DrawerDragQueue() }

    LaunchedEffect(drawerState, velocityThresholdPxPerSec) {
        dragQueue.consume(drawerState, velocityThresholdPxPerSec)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val drawerWidthDp = (maxWidth * 0.82f).coerceAtMost(300.dp)
        val drawerWidthPx = with(density) { drawerWidthDp.toPx() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(drawerState, gesturesEnabled, drawerWidthPx) {
                    if (drawerWidthPx <= 0f) return@pointerInput
                    trackDrawerDrag(
                        drawerState, gesturesEnabled, drawerWidthPx, edgeExclusionPx, touchSlop, dragQueue,
                    ) { dismissInput() }
                },
        ) {
            content(openDrawer)

            DrawerOverlay(drawerState, drawerWidthDp, drawerWidthPx, scope, drawerContent)
        }
    }
}

private suspend fun PointerInputScope.trackDrawerDrag(
    drawerState: AppDrawerState,
    gesturesEnabled: Boolean,
    drawerWidthPx: Float,
    edgeExclusionPx: Float,
    touchSlop: Float,
    dragQueue: DrawerDragQueue,
    dismissInput: () -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
        val wasOpen = drawerState.isOpen || drawerState.progress.value > 0.5f
        if (!wasOpen) {
            if (!gesturesEnabled) return@awaitEachGesture
            if (down.position.x < edgeExclusionPx) return@awaitEachGesture
        }

        var totalDx = 0f
        var totalDy = 0f
        var dragging = false
        var startProgress = 0f
        val velocityTracker = VelocityTracker()
        velocityTracker.addPosition(down.uptimeMillis, down.position)

        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id }
                ?: event.changes.firstOrNull()
                ?: break

            if (!change.pressed) {
                if (dragging) {
                    val vx = velocityTracker.calculateVelocity().x
                    dragQueue.settle(vx)
                }
                break
            }

            val delta = change.positionChange()
            velocityTracker.addPosition(change.uptimeMillis, change.position)

            if (!dragging) {
                if (change.isConsumed) {
                    // A child (e.g. horizontal filter strip or chart) claimed the gesture.
                    return@awaitEachGesture
                }
                totalDx += delta.x
                totalDy += delta.y
                val absX = abs(totalDx)
                val absY = abs(totalDy)
                if (absX < touchSlop && absY < touchSlop) continue

                val validDir = if (wasOpen) totalDx < 0f else totalDx > 0f
                if (absX > absY * 1.3f && validDir) {
                    startProgress = drawerState.progress.value
                    dragging = true
                    if (!wasOpen) {
                        dismissInput()
                    }
                    change.consume()
                    val next = (startProgress + totalDx / drawerWidthPx).coerceIn(0f, 1f)
                    dragQueue.snap(next)
                } else {
                    return@awaitEachGesture
                }
            } else {
                change.consume()
                totalDx += delta.x
                val next = (startProgress + totalDx / drawerWidthPx).coerceIn(0f, 1f)
                dragQueue.snap(next)
            }
        }
    }
}

@Composable
private fun DrawerOverlay(
    drawerState: AppDrawerState,
    drawerWidthDp: Dp,
    drawerWidthPx: Float,
    scope: CoroutineScope,
    drawerContent: @Composable (onClose: () -> Unit) -> Unit,
) {
    val colors = AppTheme.colors
    val drawerShape = remember { RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp) }
    val shadowAlpha = if (colors.isDark) 0.50f else 0.18f
    if (drawerState.isVisible) {
        PredictiveBackHandler(enabled = drawerState.isOpen) { events ->
            // 打开动画中也能开始返回，此时抽屉和遮罩可能处于不同进度。
            val start = drawerState.progress.value
            val scrimStart = drawerState.scrimProgress.value
            try {
                events.collect { event ->
                    if (!drawerState.isOpen) return@collect
                    val remaining = 1f - event.progress.coerceIn(0f, 1f)
                    drawerState.progress.snapTo(start * remaining)
                    drawerState.scrimProgress.snapTo(scrimStart * remaining)
                }
                scope.launch { if (drawerState.isOpen) drawerState.close() }
            } catch (e: CancellationException) {
                scope.launch { if (drawerState.isOpen) drawerState.open() }
                throw e
            }
        }

        // Scrim overlay. It only takes touches while the drawer is meant to be open: then it covers the page
        // and a tap on it (not a swipe) closes the drawer. While the drawer is closing (or only being dragged
        // open) it is just a fading picture, so the page it uncovers can be scrolled and tapped at once, and
        // the part of the drawer still on screen is held by the drawer sheet itself.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = drawerState.scrimProgress.value }
                .background(colors.scrim)
                .then(
                    if (drawerState.targetOpen) {
                        Modifier.onBlankTap { scope.launch { drawerState.close() } }
                    } else {
                        Modifier
                    },
                ),
        )

        // Drawer sheet
        Box(
            modifier = Modifier
                .width(drawerWidthDp)
                .fillMaxHeight()
                .graphicsLayer {
                    val p = drawerState.progress.value
                    translationX = -(1f - p) * drawerWidthPx * 1.02f
                    shadowElevation = if (p > 0.01f) 16.dp.toPx() * p else 0f
                    shape = drawerShape
                    clip = false
                    val effectiveShadowAlpha = shadowAlpha * p
                    ambientShadowColor = Color.Black.copy(alpha = effectiveShadowAlpha)
                    spotShadowColor = Color.Black.copy(alpha = effectiveShadowAlpha)
                }
                .clip(drawerShape)
                .background(colors.bg)
                .pointerInput(Unit) {
                    detectTapGestures { }
                },
        ) {
            drawerContent {
                scope.launch { drawerState.close() }
            }
        }
    }
}
