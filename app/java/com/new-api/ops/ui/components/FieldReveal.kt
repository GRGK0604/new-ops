package com.newapi.ops.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onPlaced
import kotlinx.coroutines.flow.first

/*
 * 校验失败 → 展开折叠分组 → 滚动 → 聚焦，全仓共用的一套做法。
 *
 * 规则：状态只管布局与可见性；焦点与键盘只响应显式事件，并且在目标节点实际完成组合 / 布局之后才执行。
 * 所以校验失败这个事件里，页面只改状态（例如展开出错字段所在的分组），然后交给 [RevealTarget.reveal]：
 * 它等目标真正挂上并完成布局、所在的展开过渡（[AdvancedSection]，或任何用了 [RevealAfterEnter] 的 AnimatedVisibility）
 * 也已走完，才滚进视口并聚焦。不用毫秒延时去猜组合时机；系统关闭动画时过渡瞬间完成，下一帧就执行。
 *
 * 接入（每个字段一两行）：
 * - 每个可能出错的字段一个 `remember { RevealTarget() }`；
 * - 输入框：`FormTextField(revealTarget = target)`（滚动整组标签 + 输入框 + 提示，并聚焦输入框）；
 *   其他控件组：外层 `Modifier.revealTarget(target)`，组里要聚焦的输入框再加 `Modifier.revealFocus(target)`（不加则只滚动）；
 * - 校验失败：`RevealOnValidationFailure(uiState.validationTick) { 需要时先展开分组; 第一个出错字段的 target }`。
 */

/** 一个校验失败时要把用户带过去的字段（或控件组）。 */
@Stable
class RevealTarget {
    internal val bringIntoViewRequester = BringIntoViewRequester()
    internal val focusRequester = FocusRequester()

    /** In the current layout: false until composed and placed, and again once it leaves composition. */
    internal var placed by mutableStateOf(false)

    /** Whether the input carrying [focusRequester] is in composition; reveal only scrolls without one. */
    internal var focusAttached by mutableStateOf(false)

    /** Whether everything it appears through (expanding sections) has finished entering. */
    internal var settled by mutableStateOf<() -> Boolean>({ true })

    /**
     * Waits until the target is placed and settled, then scrolls it into view and focuses its input.
     * Suspends for as long as the target is not there (e.g. the user closed the section again); the caller's effect
     * being cancelled ends the wait. If the user's own scroll interrupts the bring-into-view, focus is not taken.
     */
    suspend fun reveal() {
        snapshotFlow { placed && settled() }.first { it }
        bringIntoViewRequester.bringIntoView()
        if (focusAttached) focusRequester.requestFocus()
    }
}

/**
 * Runs once for each validation failure: [validationTick] is the ViewModel's failure counter. [target] is called in
 * that event; it may change layout state first (expand the section holding the field) and returns the field to go to,
 * or null. The tick seen when this enters composition counts as handled, so recreating the screen (rotation, theme
 * change) never replays the last failure's scroll and keyboard.
 */
@Composable
fun RevealOnValidationFailure(validationTick: Int, target: () -> RevealTarget?) {
    val handledOnEntry = remember { validationTick }
    val latestTarget by rememberUpdatedState(target)
    LaunchedEffect(validationTick) {
        if (validationTick == handledOnEntry) return@LaunchedEffect
        latestTarget()?.reveal()
    }
}

/** Scroll target for [target]: the whole group (label, controls, note) that should come into view. */
@Composable
fun Modifier.revealTarget(target: RevealTarget): Modifier =
    bringIntoViewRequester(target.bringIntoViewRequester).revealAnchor(target)

/**
 * The input inside a [revealTarget] group that takes focus once the group is in view. Put it on the input itself, or
 * on a wrapper whose first focusable descendant is that input (e.g. a [FormTextField]'s modifier): focus goes to the
 * first focusable node below it.
 */
@Composable
fun Modifier.revealFocus(target: RevealTarget): Modifier {
    DisposableEffect(target) {
        target.focusAttached = true
        onDispose { target.focusAttached = false }
    }
    return focusRequester(target.focusRequester)
}

/**
 * Placement tracking for [target] without its bring-into-view requester, for a node that already carries that
 * requester (FormTextField shares it with [keepInViewWhileEditing]).
 */
@Composable
internal fun Modifier.revealAnchor(target: RevealTarget): Modifier {
    val gate = LocalRevealGate.current
    SideEffect { target.settled = gate }
    DisposableEffect(target) {
        onDispose { target.placed = false }
    }
    return onPlaced { target.placed = true }
}

/**
 * Content that appears through this AnimatedVisibility: [RevealTarget]s inside wait until it has fully entered, so
 * the scroll is measured against the final layout instead of a section that is still growing.
 */
@Composable
fun AnimatedVisibilityScope.RevealAfterEnter(content: @Composable () -> Unit) {
    val outer = LocalRevealGate.current
    val enterExit = transition
    val gate = remember(outer, enterExit) {
        { outer() && enterExit.currentState == EnterExitState.Visible }
    }
    CompositionLocalProvider(LocalRevealGate provides gate, content = content)
}

private val LocalRevealGate = staticCompositionLocalOf<() -> Boolean> { { true } }
