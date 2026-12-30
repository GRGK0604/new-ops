package com.newapi.ops.ui.home

import com.newapi.ops.ui.theme.AppColors
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.foundation.Canvas
import com.newapi.ops.ui.theme.rememberIsReducedMotion
import com.newapi.ops.ui.theme.Motion
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.abs
import kotlin.math.ceil
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.components.ListEnterAnimation
import com.newapi.ops.ui.theme.AppTheme
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** 柱子逐根错开的间隔上限；柱子多时按 [ListEnterAnimation.InnerDelayBudgetMs] 均分。 */
private const val BarStaggerMs = 16f

/**
 * 原型 `drawChart()`：左留 34dp 刻度，顶角 4dp；未选中柱 = primary 与 bg-2 按 28% 混色，选中柱 primary，
 * 柱顶数值用 ink 11.5sp / 600。
 *
 * 柱子多（24 / 30 根）时横轴标签按实际宽度隔几根标一个，并始终从最新一根往回数，保证「现在」那根有标签；
 * 选中柱的标签加粗显示，挡住它的相邻标签让位。点按或横向拖动都能选柱（拖动时会拦下抽屉手势）。
 */
@Composable
internal fun TrendBarChartCanvas(
    labels: List<String>,
    values: List<Double>,
    selectedIndex: Int,
    formatAxis: (Double) -> String,
    /** 刻度步长下限：请求数、Tokens 是整数，步长不能小于 1；消耗是金额，不设下限。 */
    minStep: Double,
    barLabels: List<String>,
    /** 换了它（切换消耗 / Tokens / 请求）且柱数不变时，柱高从旧指标平滑变到新指标，刻度和柱顶数值交叉淡化。 */
    morphKey: Any,
    onSelectIndex: (Int) -> Unit,
    enter: ListEnterAnimation,
    modifier: Modifier = Modifier,
) {
    val morph = rememberChartMorph(values, minStep, formatAxis, barLabels, morphKey)
    val colors = AppTheme.colors
    val density = LocalDensity.current
    val renderer = remember(colors, density, labels, values, enter, morph) {
        TrendRenderer(colors, density, labels, values, enter, morph)
    }
    val padLeftPx = renderer.padLeftPx
    val haptics = LocalHapticFeedback.current
    val latestSelected = rememberUpdatedState(selectedIndex)
    val latestOnSelect = rememberUpdatedState(onSelectIndex)
    Canvas(
        modifier = modifier
            .pointerInput(values.size, padLeftPx) {
                detectTapGestures { offset ->
                    if (values.isEmpty()) return@detectTapGestures
                    latestOnSelect.value(trendIndexAt(offset.x, size.width, padLeftPx, values.size))
                }
            }
            .pointerInput(values.size, padLeftPx) {
                if (values.size <= 1) return@pointerInput
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val idx = trendIndexAt(change.position.x, size.width, padLeftPx, values.size)
                    if (idx != latestSelected.value) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        latestOnSelect.value(idx)
                    }
                }
            },
    ) {
        if (values.isNotEmpty()) with(renderer) { drawChart(selectedIndex) }
    }
}

internal fun trendIndexAt(x: Float, width: Int, padLeftPx: Float, count: Int): Int {
    val slot = trendSlot(width.toFloat(), padLeftPx, count)
    return ((x - padLeftPx) / slot).toInt().coerceIn(0, count - 1)
}

private fun trendSlot(width: Float, left: Float, count: Int) = (width - left).coerceAtLeast(1f) / count

@Composable
private fun rememberChartMorph(
    values: List<Double>,
    minStep: Double,
    formatAxis: (Double) -> String,
    barLabels: List<String>,
    morphKey: Any,
): ChartMorph {
    val reducedMotion = rememberIsReducedMotion()

    // 这一帧要画的目标：每根柱的高度比例（0..1）、三格刻度文字、柱顶数值。纵轴上限与网格同一把尺。
    val target = remember(values, minStep, formatAxis, barLabels) {
        val step = niceStep(values.maxOrNull() ?: 0.0).coerceAtLeast(minStep)
        val yMax = step * 3.0
        ChartFrame(
            ratios = FloatArray(values.size) { (values[it] / yMax).coerceIn(0.0, 1.0).toFloat() },
            ticks = List(3) { formatAxis(step * (it + 1)) },
            barLabels = barLabels,
        )
    }
    val morph = remember { ChartMorph(target, morphKey) }
    // 在组合阶段就把新目标登记好，绘制当帧就从旧画面起步，不会先闪一帧新柱再跳回去。
    if (morph.to !== target) {
        val animate = !reducedMotion && morphKey != morph.key && morph.to.ratios.size == target.ratios.size
        morph.from = if (animate) morph.snapshot() else target
        morph.to = target
        morph.key = morphKey
        morph.pendingStart = animate
        morph.version++
        if (!animate) morph.pendingSnap = true
    }
    LaunchedEffect(morph.version) {
        if (morph.pendingStart) {
            morph.progress.snapTo(0f)
            morph.pendingStart = false
            morph.progress.animateTo(1f, Motion.moveTween(Motion.Slow))
        } else {
            morph.progress.snapTo(1f)
            morph.pendingSnap = false
        }
    }
    return morph
}

private class TrendRenderer(
    colors: AppColors,
    density: Density,
    val labels: List<String>,
    val values: List<Double>,
    val enter: ListEnterAnimation,
    val morph: ChartMorph,
) {
    val axisPaint = run {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = colors.ink3.toArgb()
            textSize = with(density) { 10.5.sp.toPx() }
            textAlign = android.graphics.Paint.Align.LEFT
        }
    }
    val xLabelPaint = run {
        android.graphics.Paint(axisPaint).apply { textAlign = android.graphics.Paint.Align.CENTER }
    }
    val xLabelSelectedPaint = run {
        android.graphics.Paint(xLabelPaint).apply {
            color = colors.ink.toArgb()
            typeface = SemiBoldTypeface
        }
    }
    val valPaint = run {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = colors.ink.toArgb()
            textSize = with(density) { 11.5.sp.toPx() }
            typeface = SemiBoldTypeface
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    val labelWidths = run {
        FloatArray(labels.size) { xLabelSelectedPaint.measureText(labels[it]) }
    }

    val barColor = colors.primary
    val barDimColor = lerp(colors.bg2, colors.primary, 0.28f)
    val gridColor = colors.line
    val padLeftPx = with(density) { ChartPadLeft.toPx() }
    val padTopPx = with(density) { ChartPadTop.toPx() }
    val padBottomPx = with(density) { ChartPadBottom.toPx() }
    val labelGapPx = with(density) { 8.dp.toPx() }
    val barPath = Path()
    // 柱子逐根错开的间隔：总错峰不超过 [ListEnterAnimation.InnerDelayBudgetMs]。
    val barStaggerMs = run {
        if (values.size <= 1) 0f else minOf(BarStaggerMs, ListEnterAnimation.InnerDelayBudgetMs / (values.size - 1))
    }
    fun DrawScope.drawChart(selectedIndex: Int) {
        // 纵轴上限就是三格刻度的顶端，网格线和柱高用同一把尺（见 [target]）；网格线位置与指标无关，切换时不动。
        // 不能再给上限单独设下限，否则小金额（如 $0.13 → 刻度 0.05）时网格和柱子会被压扁在底部。
        val p = morph.drawProgress()
        val fromFrame = morph.from
        val toFrame = morph.to
        val oldAlpha = (1f - p * 2f).coerceIn(0f, 1f)
        val newAlpha = (p * 2f - 1f).coerceIn(0f, 1f)
        val innerH = (size.height - padTopPx - padBottomPx).coerceAtLeast(1f)
        val slot = trendSlot(size.width, padLeftPx, values.size)
        val barW = barWidth(slot, values.size)
        val cornerR = 4.dp.toPx()

        fun yOfRatio(ratio: Float): Float = padTopPx + innerH - ratio * innerH
        fun centerOf(idx: Int): Float = padLeftPx + slot * idx + slot / 2f

        drawGrid(innerH, oldAlpha, newAlpha)
        val baseline = padTopPx + innerH
        val last = values.lastIndex
        val maxLabelW = labelWidths.maxOrNull() ?: 0f
        val stride = ceil((maxLabelW + labelGapPx) / slot).toInt().coerceAtLeast(1)
        val labelY = size.height - 4.dp.toPx()
        val selCenter = centerOf(selectedIndex)
        val selHalf = labelWidths.getOrElse(selectedIndex) { 0f } / 2f

        values.forEachIndexed { idx, value ->
            val x = padLeftPx + slot * idx + (slot - barW) / 2f
            val ratio = morph.ratioAt(idx, p)
            val top = yOfRatio(ratio)
            val grow = enter.progress(TrendBarsEnterIndex, idx * barStaggerMs)
            val barH = (baseline - top).coerceAtLeast(if (value > 0.0) 3.dp.toPx() else 2.dp.toPx()) * grow
            val actualTop = baseline - barH
            val r = minOf(cornerR, barH / 2f, barW / 2f)
            val isSel = idx == selectedIndex

            if (barH > 0f) {
                barPath.reset()
                barPath.moveTo(x, baseline)
                barPath.lineTo(x, actualTop + r)
                barPath.quadraticTo(x, actualTop, x + r, actualTop)
                barPath.lineTo(x + barW - r, actualTop)
                barPath.quadraticTo(x + barW, actualTop, x + barW, actualTop + r)
                barPath.lineTo(x + barW, baseline)
                barPath.close()
                drawPath(path = barPath, color = if (isSel) barColor else barDimColor, style = Fill)
            }

            val centerX = centerOf(idx)
            val label = labels.getOrNull(idx).orEmpty()
            if (isSel) {
                val half = selHalf
                drawContext.canvas.nativeCanvas.drawText(
                    label,
                    clampLabel(centerX, half),
                    labelY,
                    xLabelSelectedPaint,
                )
            } else if ((last - idx) % stride == 0) {
                val half = labelWidths.getOrElse(idx) { 0f } / 2f
                val clearOfSelected = abs(centerX - selCenter) >= half + selHalf + labelGapPx / 2f
                if (clearOfSelected && centerX - half >= 0f && centerX + half <= size.width) {
                    drawContext.canvas.nativeCanvas.drawText(label, centerX, labelY, xLabelPaint)
                }
            }

            if (isSel) {
                drawSelectedValue(centerX, actualTop, grow, fromFrame.barLabels.getOrNull(idx), oldAlpha)
                drawSelectedValue(centerX, actualTop, grow, toFrame.barLabels.getOrNull(idx), newAlpha)
            }
        }
    }

    private fun DrawScope.drawGrid(innerH: Float, oldAlpha: Float, newAlpha: Float) {
        val fromFrame = morph.from
        val toFrame = morph.to
        // 首屏：刻度文字随柱子淡入，柱子从基线逐根长出（只在 draw 阶段读入场时钟）。
        val axisAlpha = (enter.contentAlpha(TrendBarsEnterIndex) * 255).roundToInt()
        axisPaint.alpha = axisAlpha
        xLabelPaint.alpha = axisAlpha
        xLabelSelectedPaint.alpha = axisAlpha
        val strokeW = 1.dp.toPx()
        for (k in 0..3) {
            val yy = padTopPx + innerH - k / 3f * innerH
            drawLine(color = gridColor, start = Offset(padLeftPx, yy), end = Offset(size.width, yy), strokeWidth = strokeW)
            val ty = yy + 4.dp.toPx()
            if (k == 0) {
                drawContext.canvas.nativeCanvas.drawText("0", 0f, ty, axisPaint)
            } else {
                // 刻度文字：旧指标的先淡出，新指标的再淡入，不会两组字叠在一起。
                if (oldAlpha > 0f) {
                    axisPaint.alpha = (axisAlpha * oldAlpha).roundToInt()
                    drawContext.canvas.nativeCanvas.drawText(fromFrame.ticks[k - 1], 0f, ty, axisPaint)
                }
                if (newAlpha > 0f) {
                    axisPaint.alpha = (axisAlpha * newAlpha).roundToInt()
                    drawContext.canvas.nativeCanvas.drawText(toFrame.ticks[k - 1], 0f, ty, axisPaint)
                }
                axisPaint.alpha = axisAlpha
            }
        }
    }

    private fun DrawScope.drawSelectedValue(centerX: Float, actualTop: Float, grow: Float, lbl: String?, alpha: Float) {
        if (alpha <= 0f || lbl.isNullOrEmpty()) return
        valPaint.alpha = (grow * alpha * 255).roundToInt()
        val halfW = valPaint.measureText(lbl) / 2f
        val clampedX = clampLabel(centerX, halfW)
        drawContext.canvas.nativeCanvas.drawText(
            lbl,
            clampedX,
            (actualTop - 6.dp.toPx()).coerceAtLeast(valPaint.textSize),
            valPaint,
        )
    }

    private fun DrawScope.clampLabel(x: Float, half: Float): Float =
        if (size.width - padLeftPx < 2 * half) (size.width + padLeftPx) / 2
        else x.coerceIn(padLeftPx + half, size.width - half)
}

/** 趋势图某一刻的画面：柱高比例、三格刻度文字、柱顶数值。 */
private class ChartFrame(
    val ratios: FloatArray,
    val ticks: List<String>,
    val barLabels: List<String>,
)

/**
 * 切换指标时的柱高过渡：[from] → [to]，进度只在绘制阶段读取，不触发重组。
 * 过渡途中又切换时，从此刻屏幕上的高度（[snapshot]）接着变，不先跳回。
 */
private class ChartMorph(initial: ChartFrame, var key: Any) {
    var from: ChartFrame = initial
    var to: ChartFrame = initial
    val progress = Animatable(1f)
    var version by mutableIntStateOf(0)
    /** 已登记要过渡、但过渡协程还没把进度归零：这几帧按起点画。 */
    var pendingStart = false
    /** 已登记直接落位、但协程还没把进度置 1：这几帧按终点画。 */
    var pendingSnap = false

    fun drawProgress(): Float = when {
        pendingStart -> 0f
        pendingSnap -> 1f
        else -> progress.value
    }

    /** [p] 已经是按 [Motion.moveTween] 缓动后的进度，直接线性插值。 */
    fun ratioAt(idx: Int, p: Float): Float {
        val b = to.ratios.getOrElse(idx) { 0f }
        if (p >= 1f || from.ratios.size != to.ratios.size) return b
        val a = from.ratios.getOrElse(idx) { 0f }
        return a + (b - a) * p
    }

    fun snapshot(): ChartFrame {
        val p = drawProgress()
        if (p >= 1f) return to
        return ChartFrame(
            ratios = FloatArray(to.ratios.size) { ratioAt(it, p) },
            ticks = if (p < 0.5f) from.ticks else to.ticks,
            barLabels = if (p < 0.5f) from.barLabels else to.barLabels,
        )
    }
}

private val SemiBoldTypeface: android.graphics.Typeface by lazy {
    if (android.os.Build.VERSION.SDK_INT >= 28) {
        android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false)
    } else {
        android.graphics.Typeface.DEFAULT_BOLD
    }
}

private fun niceStep(maxVal: Double): Double {
    if (maxVal <= 0.0) return 1.0
    val raw = maxVal * 1.1 / 3.0
    val p = 10.0.pow(floor(log10(raw)))
    val mult = listOf(1.0, 2.0, 2.5, 5.0, 10.0).firstOrNull { it * p >= raw } ?: 10.0
    return mult * p
}
