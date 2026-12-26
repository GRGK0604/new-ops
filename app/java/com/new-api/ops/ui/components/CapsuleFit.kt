package com.newapi.ops.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.util.lerp
import com.newapi.ops.ui.theme.Motion
import kotlin.math.roundToInt

/**
 * 一级菜单（[ExpandableFilterStrip] 的触发按钮 + `restContent` 里的 [FilterPillGroup]）的一套版式。
 *
 * 一级菜单由若干「文字块」（触发按钮的文字 + 箭头、每个胶囊的文字 + 数字）和它们两侧的内边距组成。
 * 文字块始终按原字号排版（悬浮胶囊里的字号只由胶囊整体缩放 `FloatingChipScale` 决定，与直接用 [FilterChipRow]
 * 的页面一致），版式只调内边距：触发按钮左侧和每个胶囊两侧的内边距是 [padPx]，触发按钮与胶囊之间的分割线
 * （连同它后面的间距）占 [separatorPx]。整宽筛选条用的是基准版式（12dp、分割线完整），收起成悬浮胶囊后用
 * [fitCapsuleRow] 算出的版式。
 */
internal data class CapsuleFit(
    val padPx: Float,
    val separatorPx: Float,
)

internal fun lerp(start: CapsuleFit, stop: CapsuleFit, fraction: Float): CapsuleFit = CapsuleFit(
    padPx = lerp(start.padPx, stop.padPx, fraction),
    separatorPx = lerp(start.separatorPx, stop.separatorPx, fraction),
)

/** [fitCapsuleRow] 的尺寸约束，全部是像素（由调用方按 density 换算）。 */
internal data class CapsuleFitMetrics(
    /** 触发按钮右侧内边距（箭头外侧），不参与伸缩。 */
    val triggerTrailPx: Float,
    /** 触发按钮与第一个胶囊之间、相邻胶囊之间的间距。 */
    val gapPx: Float,
    val padMinPx: Float,
    val padMaxPx: Float,
)

/**
 * 按胶囊里的可用宽度算收起后一级菜单的版式（纯函数）。
 *
 * 文字块按原字号，把剩下的宽度平分给各个内边距，夹在 `[padMinPx, padMaxPx]` 之间：放得下时内边距放宽把胶囊铺满，
 * 放不下时收紧；收到最紧还放不下，就保持这个版式，多出来的部分交给胶囊横向滚动，不截断文字。
 *
 * 分割线在收起版式里收掉（[CapsuleFit.separatorPx] 为 0）。
 * [availablePx] 或文字块总宽不是正数时返回 null（还没量到，不改版式）。
 */
internal fun fitCapsuleRow(
    availablePx: Float,
    triggerBlockPx: Float,
    pillBlocksPx: List<Float>,
    metrics: CapsuleFitMetrics,
): CapsuleFit? {
    val blocks = triggerBlockPx + pillBlocksPx.sum()
    if (availablePx <= 0f || blocks <= 0f) return null
    val padSlots = 1 + 2 * pillBlocksPx.size
    val room = availablePx - metrics.triggerTrailPx - metrics.gapPx * pillBlocksPx.size
    val pad = ((room - blocks) / padSlots).coerceIn(metrics.padMinPx, metrics.padMaxPx)
    return CapsuleFit(padPx = pad, separatorPx = 0f)
}

/**
 * 一个胶囊按 [fit] 排版时的宽度：文字块 [contentPx] 加两侧内边距。
 * 与 `Modifier.padding(horizontal = pad)` 的取整方式完全一致，整宽筛选条一像素不差。
 */
internal fun fitPillWidth(contentPx: Int, fit: CapsuleFit): Int =
    contentPx + 2 * fit.padPx.roundToInt()

/** 第 [index] 个胶囊按 [fit] 排版时的左边缘（胶囊组自身坐标）。 */
internal fun fitPillLeft(contentWidths: IntArray, index: Int, gapPx: Int, fit: CapsuleFit): Int {
    var x = 0
    for (j in 0 until index) x += fitPillWidth(contentWidths[j], fit) + gapPx
    return x
}

/**
 * 触发按钮按 [fit] 排版时的宽度。[basePx] 是整宽版式下的按钮宽度（左内边距 [leadPx] + 文字 + 箭头 + 右内边距）：
 * 左内边距换成 [CapsuleFit.padPx]，其余不变。基准版式下就是 `basePx` 取整。
 */
internal fun fitTriggerWidth(basePx: Float, leadPx: Float, fit: CapsuleFit): Int =
    (basePx + (fit.padPx - leadPx)).roundToInt()

/**
 * 一级菜单在两套版式之间的过渡。
 *
 * - [layoutFit] 是布局真正用的版式，只在过渡的两端切换一次，过渡中间不重排。
 *   收向胶囊版式时一开始就切过去；回到整宽版式时等过渡播完才切回，所以胶囊还窄的时候内容不会变宽、不会出现滚动。
 * - 屏幕上看到的位置是 [from] 与 [to] 两套版式按 [progress] 插值，各元素用 graphicsLayer 平移
 *   或在绘制阶段算出来，与布局位置的差由图层补上。
 */
@Stable
internal class FitMorph(initial: CapsuleFit) {
    var from by mutableStateOf(initial)
        private set
    var to by mutableStateOf(initial)
        private set
    var layoutFit by mutableStateOf(initial)
        private set
    var progress by mutableFloatStateOf(1f)
        private set

    /** 已经按量到的尺寸排过一次版：此后版式变化才做过渡，第一次直接落位。 */
    var primed = false

    /** 屏幕上的一个尺寸 [of] 此刻的值：两套版式下的取值按进度插值。只在 layer / draw 里调用。 */
    inline fun visual(of: (CapsuleFit) -> Int): Float = lerp(of(from).toFloat(), of(to).toFloat(), progress)

    /** 布局里的同一个尺寸减去屏幕上的，即图层需要补的平移量。 */
    inline fun offset(of: (CapsuleFit) -> Int): Float = visual(of) - of(layoutFit)

    suspend fun morphTo(target: CapsuleFit, base: CapsuleFit, animate: Boolean) {
        if (target == to && progress >= 1f) {
            layoutFit = target
            return
        }
        // 从屏幕上此刻的样子接着过渡（中途改向也不跳）。这几次写入之间没有挂起点，不会有半新半旧的一帧。
        from = lerp(from, to, progress)
        to = target
        progress = 0f
        if (target != base) layoutFit = target
        if (animate) {
            animate(0f, 1f, animationSpec = Motion.moveTween(Motion.Slow)) { value, _ -> progress = value }
        }
        progress = 1f
        layoutFit = target
    }
}

/**
 * 由 [ExpandableFilterStrip] 提供给自己的一级筛选（`restContent`）。二级选项和页面其他地方的 [FilterPillGroup]
 * 拿到的是 null，保持原来的布局。
 */
@Stable
internal class CapsuleFirstLevel(val morph: FitMorph) {
    /**
     * 一级胶囊组上报的各文字块宽度（基准字号，组合阶段用 TextMeasurer 量出，只在选项或数字变了时更新）。
     * null 表示还没上报；`restContent` 里只应放一个 [FilterPillGroup]。
     */
    var pillBlocks by mutableStateOf<List<Float>?>(null)
}

internal val LocalCapsuleFirstLevel = compositionLocalOf<CapsuleFirstLevel?> { null }

/**
 * 悬浮胶囊收起后，筛选内容（[FilterChipRow] 两侧留白以内）可用的宽度，单位是筛选内容自身的像素
 * （即已经除掉胶囊的缩放）。不在悬浮顶栏里时为 0。由 `FloatingFilters` 提供。
 */
internal val LocalCapsuleContentWidth = compositionLocalOf { 0 }
