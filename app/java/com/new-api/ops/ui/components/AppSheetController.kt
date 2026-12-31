package com.newapi.ops.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.DragScope
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.util.lerp
import com.newapi.ops.ui.theme.Motion
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// ---------------------------------------------------------------------------------------------------------------
// 几何与落点判定。
//
// 坐标：弹层只有一个位移量 offset（px），表示「比最高位置往下移了多少」。最高位置（Full）恒为 0，
// 与内容高度、键盘高度都无关；键盘、窗口尺寸、内容高度变化只改变 Half / Hidden 两个锚点和弹层的摆放，
// 不需要重算 offset，所以不会出现「锚点在手指下来回跳」的抽搐。
// ---------------------------------------------------------------------------------------------------------------

internal enum class SheetAnchor { Full, Half, Hidden }

/** [half] 只有可展开弹层才有；[hidden] 是完全移出可见区域时的 offset。 */
internal data class SheetAnchors(val half: Float?, val hidden: Float) {
    fun positionOf(anchor: SheetAnchor): Float = when (anchor) {
        SheetAnchor.Full -> 0f
        SheetAnchor.Half -> half ?: 0f
        SheetAnchor.Hidden -> hidden
    }

    /** 从上到下。 */
    val ordered: List<SheetAnchor>
        get() = if (half != null) {
            listOf(SheetAnchor.Full, SheetAnchor.Half, SheetAnchor.Hidden)
        } else {
            listOf(SheetAnchor.Full, SheetAnchor.Hidden)
        }
}

/**
 * 可展开弹层的锚点。弹层顶边 = offset，底边贴住可见区域底边（屏幕底或键盘顶）。
 * 半屏：弹层高为窗口高的一半、底边贴住可见区域底边，所以半屏时列表的最后一行也在屏幕内；
 * 键盘高过半屏时半屏退化为全屏。只依赖窗口尺寸与键盘，不依赖内容测量。
 */
internal fun expandableAnchors(viewportHeight: Int, windowHeight: Int): SheetAnchors {
    val viewport = viewportHeight.coerceAtLeast(0)
    val half = (viewport - windowHeight / 2).coerceAtLeast(0)
    return SheetAnchors(half = half.toFloat(), hidden = viewport.toFloat())
}

/** 可展开弹层在某个 offset 下的摆放：[top] 弹层顶边，[height] 弹层高（含状态栏留白），[statusPad] 内容避开状态栏的留白。 */
internal data class ExpandableSheetBounds(val top: Int, val height: Int, val statusPad: Int)

/**
 * 半屏与全屏之间，底边贴住可见区域底边、顶边跟着 offset 走（越往上露出越多列表行）；
 * 半屏以下（进出场、下拉关闭）保持半屏高度整体平移，内容不重排。
 * 顶边进入状态栏后，内容下移让出状态栏，背景照样铺到顶边。
 */
internal fun expandableSheetBounds(
    offset: Float,
    anchors: SheetAnchors,
    viewportHeight: Int,
    statusTop: Int,
): ExpandableSheetBounds {
    val top = offset.roundToInt().coerceAtLeast(0)
    val half = (anchors.half ?: 0f).roundToInt()
    val height = (viewportHeight - min(top, half)).coerceAtLeast(0)
    val pad = (statusTop - top).coerceIn(0, height)
    return ExpandableSheetBounds(top = top, height = height, statusPad = pad)
}

/**
 * 普通弹层（含 tall）的高度上限：整个弹层最高「窗口高 − [topGap]」，且不超过键盘上方的可见高度。
 * 弹层到了最高、顶边进入状态栏时（只会在键盘弹起时出现），内容最多只能到状态栏下沿：
 * [contentMax] 是内容可用的最大高度，[topReserve] 是这时背景往上补到屏幕顶的那一段。
 */
internal data class FixedSheetLimits(val contentMax: Int, val topReserve: Int)

internal fun fixedSheetLimits(windowHeight: Int, viewportHeight: Int, topGap: Int, statusTop: Int): FixedSheetLimits {
    val viewport = viewportHeight.coerceAtLeast(0)
    val maxSheet = min(windowHeight - topGap, viewport).coerceAtLeast(0)
    val reserve = (statusTop - (viewport - maxSheet)).coerceIn(0, maxSheet)
    return FixedSheetLimits(contentMax = maxSheet - reserve, topReserve = reserve)
}

/** 内容顶满上限时，背景往上补 [FixedSheetLimits.topReserve]，弹层铺到屏幕顶、不露出一条遮罩。 */
internal fun fixedSheetTopExtension(contentHeight: Int, limits: FixedSheetLimits): Int =
    if (limits.topReserve > 0 && contentHeight >= limits.contentMax) limits.topReserve else 0

/** 顶边离屏幕顶不足圆角半径时把圆角收小，铺满到顶时是直角（圆角外不会露出两小块遮罩）。 */
internal fun sheetCornerRadius(top: Int, radius: Float): Float = min(radius, top.coerceAtLeast(0).toFloat())

/** 遮罩浓度跟着弹层位置走：在第一个停靠位置（半屏或全屏）及以上为 1，收到底为 0。 */
internal fun scrimFraction(offset: Float, anchors: SheetAnchors): Float {
    val shown = anchors.half ?: 0f
    val range = anchors.hidden - shown
    if (range <= 0f) return if (offset >= anchors.hidden) 0f else 1f
    return ((anchors.hidden - offset) / range).coerceIn(0f, 1f)
}

/** 松手落点的阈值（px、px/s）。 */
internal data class SheetSettleThresholds(
    /** 慢速松手时，离开起始锚点超过这段距离才换锚点（同 M3 的 56dp）。 */
    val positional: Float,
    /** 超过这个速度按方向去下一个锚点（同 M3 的 125dp/s）。 */
    val velocity: Float,
    /** 向下快甩超过这个速度直接关闭，不在半屏停一下。 */
    val dismissVelocity: Float,
)

/**
 * 松手后落到哪个锚点。[start] 是这次拖动开始时弹层要去 / 停着的锚点，[dragStartOffset] 是开始拖动时的位置
 * （停在锚点上时两者相同；动画途中被拖住时是当时的位置）；[velocity] 向下为正。
 * - 向下快甩（≥ dismissVelocity）：关闭。
 * - 向下 / 向上轻甩（≥ velocity）：offset 下方 / 上方最近的锚点。
 * - 慢速：这次拖动移动不足 positional 回起点（出场途中碰一下列表不会被当成下拉关闭）；
 *   否则在起点那一侧的锚点里取离松手位置最近的（全屏轻拉回半屏，拉过半屏与关闭的中点才关闭）。
 * - [canRiseAboveStart] 为 false（从内容区 / 列表顶部拖动）时，结果不会高于起点：只有拖顶部栏能把半屏拉成全屏。
 */
internal fun settleTarget(
    offset: Float,
    velocity: Float,
    start: SheetAnchor,
    dragStartOffset: Float,
    anchors: SheetAnchors,
    thresholds: SheetSettleThresholds,
    canRiseAboveStart: Boolean,
): SheetAnchor {
    val startPos = anchors.positionOf(start)
    val ordered = anchors.ordered
    val moved = offset - dragStartOffset
    val target = when {
        velocity >= thresholds.dismissVelocity -> SheetAnchor.Hidden
        velocity >= thresholds.velocity ->
            ordered.firstOrNull { anchors.positionOf(it) > offset } ?: SheetAnchor.Hidden
        velocity <= -thresholds.velocity ->
            ordered.lastOrNull { anchors.positionOf(it) < offset } ?: SheetAnchor.Full
        moved > thresholds.positional && offset > startPos ->
            ordered.filter { anchors.positionOf(it) > startPos }
                .minByOrNull { abs(anchors.positionOf(it) - offset) } ?: start
        moved < -thresholds.positional && offset < startPos ->
            ordered.filter { anchors.positionOf(it) < startPos }
                .minByOrNull { abs(anchors.positionOf(it) - offset) } ?: start
        else -> start
    }
    if (!canRiseAboveStart && anchors.positionOf(target) < startPos) return start
    return target
}

// ---------------------------------------------------------------------------------------------------------------
// 控制器：弹层位移的唯一写入方。
// ---------------------------------------------------------------------------------------------------------------

/** 点搜索框后等键盘起步的最长时间；超过就认为这次不会有软键盘，直接按时间展开。 */
private const val ImeStartTimeoutMillis = 300L

/**
 * [AppBottomSheet] 的位移、锚点与手势。所有改变位移的入口（出场、展开、关闭、松手回弹、顶部栏拖动、内容区拖动、
 * 列表顶部继续下拉）都经过这里，任何时刻只有一个阶段在写：
 * - [SheetPhase.Settled]：停在锚点上，位置随锚点实时变化（键盘升降时跟着键盘，不另起动画）。
 * - [SheetPhase.Moving]：300ms EaseEmphasized（`Motion.moveTween`）从起点插值到目标锚点的「实时」位置，
 *   视觉停稳即结束，没有弹簧的亚像素长尾。
 * - [SheetPhase.Dragging]：手指跟手；开始拖动时取消正在进行的动画。
 *
 * 触摸不在按下时被弹层抢走：顶部栏 / 内容区的 `draggable` 都不 `startDragImmediately`，
 * 只有位移超过触控阈值后才接管，接管时才取消动画；列表、按钮、输入框照常收到按下。
 *
 * [onDismissRequest] 只在收起动画正常跑完时调用一次；被拖动或新目标打断的收起动画不会触发它。
 */
@Stable
internal class AppSheetController(
    private val scope: CoroutineScope,
    val expandable: Boolean,
    private val onDismissRequest: State<() -> Unit>,
) {
    private sealed interface SheetPhase {
        data class Settled(val anchor: SheetAnchor) : SheetPhase
        /** [byIme]：进度不走时间，而是跟着键盘弹起的进度走（见 [followImeToFull]）。 */
        data class Moving(
            val from: SheetAnchor?,
            val fromOffset: Float,
            val target: SheetAnchor,
            val byIme: Boolean = false,
        ) : SheetPhase
        data class Dragging(
            val start: SheetAnchor,
            val startOffset: Float,
            val floor: Float,
            val fromContent: Boolean,
        ) : SheetPhase
    }

    private var phase by mutableStateOf<SheetPhase>(SheetPhase.Settled(SheetAnchor.Hidden))
    private var progress by mutableFloatStateOf(0f)
    private var dragOffset by mutableFloatStateOf(0f)

    /** 最近一次布局算出的锚点（布局阶段写入；只在布局之后读）。 */
    var anchors: SheetAnchors? = null
        private set

    var thresholds = SheetSettleThresholds(positional = 0f, velocity = 0f, dismissVelocity = Float.MAX_VALUE)

    /** 让输入框失焦、收起键盘；由弹层窗口内的组合提供。 */
    var releaseInput: () -> Unit = {}

    /** 键盘此刻的高度与这次键盘动画的终点高度（px，读的是 insets 快照状态）；由弹层窗口内的组合提供。 */
    var imeBottom: () -> Int = { 0 }
    var imeTarget: () -> Int = { 0 }

    /** 跟随键盘展开时的进度（键盘高度 / 终点高度），在布局阶段随键盘逐帧更新，只增不减。 */
    private var imeFollow = 0f

    private val laidOut = CompletableDeferred<Unit>()
    private var animation: Job? = null
    private val afterHidden = mutableListOf<() -> Unit>()
    private var dismissed = false
    private var inputReleasedThisDrag = false
    var dismissEnabled by mutableStateOf(true)
        private set

    fun updateDismissEnabled(enabled: Boolean) {
        dismissEnabled = enabled
        // 提交可能始于下拉或收起途中。先撤销这次关闭，否则宿主拒绝移除时会留下不可见的 Dialog。
        if (!enabled && !dismissed && (isClosing || phase is SheetPhase.Dragging)) {
            animateTo(if (expandable) SheetAnchor.Half else SheetAnchor.Full)
        }
    }

    fun onLayout(newAnchors: SheetAnchors, imeBottomPx: Int, imeTargetPx: Int) {
        anchors = newAnchors
        if ((phase as? SheetPhase.Moving)?.byIme == true && imeTargetPx > 0) {
            imeFollow = max(imeFollow, (imeBottomPx.toFloat() / imeTargetPx).coerceIn(0f, 1f))
        }
        if (!laidOut.isCompleted) laidOut.complete(Unit)
    }

    /** 当前 offset（读快照状态：在布局 / 绘制里读会随位移刷新）。 */
    fun offset(anchors: SheetAnchors): Float = when (val p = phase) {
        is SheetPhase.Settled -> anchors.positionOf(p.anchor)
        is SheetPhase.Moving -> lerp(
            p.from?.let(anchors::positionOf) ?: p.fromOffset,
            anchors.positionOf(p.target),
            if (p.byIme) imeFollow else progress,
        )
        is SheetPhase.Dragging -> dragOffset
    }

    fun scrimFraction(): Float {
        val a = anchors ?: return 0f
        return scrimFraction(offset(a), a)
    }

    private val targetAnchor: SheetAnchor
        get() = when (val p = phase) {
            is SheetPhase.Settled -> p.anchor
            is SheetPhase.Moving -> p.target
            is SheetPhase.Dragging -> p.start
        }

    /** 正在收起（或已经收完）。 */
    val isClosing: Boolean
        get() = dismissed || (phase as? SheetPhase.Moving)?.target == SheetAnchor.Hidden

    private val isContentDragging: Boolean
        get() = (phase as? SheetPhase.Dragging)?.fromContent == true

    /** 首次布局之后从屏幕底出场：可展开弹层到半屏，其余到最高位置。 */
    suspend fun showAfterFirstLayout() {
        laidOut.await()
        if (!dismissed && phase == SheetPhase.Settled(SheetAnchor.Hidden)) {
            animateTo(if (expandable) SheetAnchor.Half else SheetAnchor.Full)
        }
    }

    /** 输入框获得焦点：可展开弹层展开到全屏，和键盘弹起是同一段动作（见 [followImeToFull]）。 */
    fun expandForInput() {
        if (!expandable || isClosing || phase is SheetPhase.Dragging) return
        if (targetAnchor == SheetAnchor.Full) return
        // 键盘已经在屏幕上（没有弹起动画可跟）时按时间展开。
        if (anchors == null || imeBottom() > 0) animateTo(SheetAnchor.Full) else followImeToFull()
    }

    /**
     * 跟着键盘展开到全屏：弹层顶边的进度就是键盘弹起的进度（键盘高度 / 终点高度），布局阶段逐帧读取，
     * 所以顶边和键盘同一帧起步、同一条曲线、同一帧到位。键盘起步前弹层不动。
     *
     * 键盘迟迟不来（外接键盘、悬浮键盘：系统不会给任何「不会有键盘」的信号，只能等一小段时间）或中途又收回去时，
     * 剩下的一段按时间走完，保证点搜索框一定展开到全屏。
     */
    private fun followImeToFull() {
        val a = anchors ?: return
        val fromOffset = offset(a)
        animation?.cancel()
        afterHidden.clear()
        imeFollow = 0f
        phase = SheetPhase.Moving(from = null, fromOffset = fromOffset, target = SheetAnchor.Full, byIme = true)
        animation = scope.launch {
            val started = withTimeoutOrNull(ImeStartTimeoutMillis) { snapshotFlow { imeTarget() }.first { it > 0 } }
            if (started != null) {
                val (bottom, target) = snapshotFlow { imeBottom() to imeTarget() }
                    .first { (bottom, target) -> target <= 0 || bottom >= target }
                if (target > 0 && bottom >= target) imeFollow = 1f
            }
            if (imeFollow < 1f) {
                progress = imeFollow
                phase = SheetPhase.Moving(from = null, fromOffset = fromOffset, target = SheetAnchor.Full)
                animate(imeFollow, 1f, animationSpec = Motion.moveTween()) { value, _ -> progress = value }
            }
            phase = SheetPhase.Settled(SheetAnchor.Full)
        }
    }

    /**
     * 播放收起，收到底后调用 onDismissRequest，再按顺序执行 [after]。
     * 已在收起时，[after] 接到这次收起后面；收起被拖动打断时，挂着的 [after] 一并作废（同原来的 `close`）。
     */
    fun dismiss(after: (() -> Unit)? = null) {
        if (dismissed || !dismissEnabled) return
        after?.let(afterHidden::add)
        if (isClosing) return
        releaseInput()
        if (phase == SheetPhase.Settled(SheetAnchor.Hidden)) {
            // 还没出场（首帧之前）就被要求关闭：没有可播的收起，直接结束。
            finishHidden()
        } else {
            animateTo(SheetAnchor.Hidden)
        }
    }

    private fun animateTo(target: SheetAnchor) {
        val current = phase
        val a = anchors
        val from = (current as? SheetPhase.Settled)?.anchor
        if (from == target) return
        val fromOffset = if (a != null) offset(a) else 0f
        val duration = if (from == null && a != null && a.hidden > 0f) {
            val destination = a.positionOf(target)
            val start = (current as? SheetPhase.Dragging)?.start
            val travel = if (start != null && start != target) abs(a.positionOf(start) - destination) else a.hidden
            Motion.settleDuration(abs(destination - fromOffset) / travel.coerceAtLeast(1f))
        } else {
            Motion.Slow
        }
        animation?.cancel()
        if (target != SheetAnchor.Hidden) afterHidden.clear()
        progress = 0f
        phase = SheetPhase.Moving(from = from, fromOffset = fromOffset, target = target)
        animation = scope.launch {
            animate(0f, 1f, animationSpec = Motion.moveTween(duration)) { value, _ -> progress = value }
            phase = SheetPhase.Settled(target)
            if (target == SheetAnchor.Hidden) finishHidden()
        }
    }

    private fun finishHidden() {
        if (dismissed) return
        dismissed = true
        val afters = afterHidden.toList()
        afterHidden.clear()
        onDismissRequest.value()
        afters.forEach { it() }
    }

    private fun beginDrag(fromContent: Boolean) {
        val a = anchors ?: return
        if (dismissed || !dismissEnabled) return
        val current = offset(a)
        val start = targetAnchor
        animation?.cancel()
        animation = null
        afterHidden.clear()
        val floor = if (fromContent) min(current, a.positionOf(start)) else 0f
        inputReleasedThisDrag = false
        dragOffset = current
        phase = SheetPhase.Dragging(start = start, startOffset = current, floor = floor, fromContent = fromContent)
    }

    /** 返回实际移动的距离。 */
    private fun dragBy(delta: Float): Float {
        val p = phase as? SheetPhase.Dragging ?: return 0f
        val a = anchors ?: return 0f
        val old = dragOffset
        val new = (old + delta).coerceIn(p.floor, maxOf(p.floor, a.hidden))
        dragOffset = new
        // 可展开弹层往下拖时收起键盘：之后再点搜索框会重新获得焦点、再次展开。
        if (expandable && !inputReleasedThisDrag && new > p.startOffset) {
            inputReleasedThisDrag = true
            releaseInput()
        }
        return new - old
    }

    private fun endDrag(velocity: Float) {
        val p = phase as? SheetPhase.Dragging ?: return
        val a = anchors ?: return
        val target = settleTarget(
            offset = dragOffset,
            velocity = velocity,
            start = p.start,
            dragStartOffset = p.startOffset,
            anchors = a,
            thresholds = thresholds,
            canRiseAboveStart = !p.fromContent,
        )
        if (target == SheetAnchor.Hidden) releaseInput()
        // 阶段仍是 Dragging，animateTo 以松手时的 offset 为起点。
        animateTo(target)
    }

    private inner class SheetDraggableState(private val fromContent: Boolean) : DraggableState {
        private val dragScope = object : DragScope {
            override fun dragBy(pixels: Float) {
                this@AppSheetController.dragBy(pixels)
            }
        }

        override suspend fun drag(dragPriority: MutatePriority, block: suspend DragScope.() -> Unit) {
            beginDrag(fromContent)
            dragScope.block()
        }

        override fun dispatchRawDelta(delta: Float) {
            dragBy(delta)
        }
    }

    /** 顶部栏（抓手 + 标题）：可在全屏与关闭之间自由拖动，半屏上拉展开为全屏的入口之一。 */
    val headerDraggableState: DraggableState = SheetDraggableState(fromContent = false)

    /** 内容区空白处：只能从起始位置往下拉（下拉关闭 / 全屏回半屏），往回推最多推回起点。 */
    val contentDraggableState: DraggableState = SheetDraggableState(fromContent = true)

    fun onDragStopped(velocity: Float) = endDrag(velocity)

    /**
     * 内容区里的列表 / 滚动容器：
     * - 列表自己能滚的量全部归列表（半屏时上滑只滚列表，不把弹层拉成全屏）；
     * - 列表在顶部、手指继续下拉（只看手指拖动，不看惯性）时带动弹层下移，同一手势往回推时先把弹层推回起点，
     *   多出来的再滚列表；
     * - 列表到底后剩余的上滑量、惯性撞顶 / 撞底的剩余速度都不带动弹层；
     * - 只有这次手势确实带动了弹层，抬手时才按速度落点，并吃掉速度（列表不再惯性滚动）。
     */
    val contentNestedScroll: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y >= 0f || !isContentDragging) return Offset.Zero
            return Offset(0f, dragBy(available.y))
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (available.y < 0f) return Offset(0f, available.y)
            if (available.y > 0f && source == NestedScrollSource.UserInput) {
                val p = phase
                if (p is SheetPhase.Dragging && !p.fromContent) return Offset.Zero
                if (!isContentDragging) beginDrag(fromContent = true)
                if (!isContentDragging) return Offset.Zero
                return Offset(0f, dragBy(available.y))
            }
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!isContentDragging) return Velocity.Zero
            endDrag(available.y)
            return available
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            // 正常情况下 onPreFling 已经结束了拖动；这里只防止拖动状态残留。
            if (isContentDragging) endDrag(0f)
            return Velocity.Zero
        }
    }
}
