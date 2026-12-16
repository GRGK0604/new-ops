package com.newapi.ops.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.animation.AnimatedContent
import com.newapi.ops.ui.theme.rememberIsReducedMotion
import com.newapi.ops.ui.theme.Motion
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.abs
import kotlin.math.ceil
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.ListEnterAnimation
import com.newapi.ops.ui.components.RollingNumber
import com.newapi.ops.ui.components.SegmentedControl
import com.newapi.ops.ui.components.ShimmerBlock
import com.newapi.ops.ui.components.SkeletonSwap
import com.newapi.ops.ui.components.rememberShimmerPhase
import com.newapi.ops.ui.components.skeletonOut
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.util.formatCompact
import com.newapi.ops.util.formatNumber
import com.newapi.ops.util.formatQuota
import com.newapi.ops.util.quotaCurrencySymbol
import com.newapi.ops.util.quotaDisplayValue
import java.util.Locale
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

private val ChartHeadValueStyle = TextStyle(
    lineHeightStyle = HomeCenteredLines,
    fontWeight = FontWeight.SemiBold,
    fontSize = 20.sp,
    lineHeight = 26.sp,
    fontFeatureSettings = "tnum",
)
private val ChartHeadSmallStyle = TextStyle(
    lineHeightStyle = HomeCenteredLines,
    fontSize = 12.sp,
    lineHeight = 16.sp,
    fontFeatureSettings = "tnum",
)
private val ShareNameStyle = TextStyle(fontSize = 13.5.sp, lineHeight = 20.sp)
private val SharePercentStyle = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum")
private val ShareValueStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 13.5.sp,
    lineHeight = 20.sp,
    fontFeatureSettings = "tnum",
)

private const val TrendHeadEnterIndex = 6
private const val TrendBarsEnterIndex = 7

/** 柱子逐根错开的间隔上限；柱子多时按 [ListEnterAnimation.InnerDelayBudgetMs] 均分。 */
private const val BarStaggerMs = 16f

private val SkeletonBarHeights = floatArrayOf(0.42f, 0.58f, 0.36f, 0.70f, 0.52f, 0.64f, 0.46f)

private const val ShareStackEnterIndex = 8
private const val ShareRowsEnterIndex = 9

/** KPI 下面只剩一行四列，趋势区块紧跟着它，比区块间默认的 40dp 收紧一些。 */
private val TrendBlockTop = 32.dp
private val ShareNameWidths = floatArrayOf(0.62f, 0.46f, 0.54f)

@Composable
internal fun TrendSection(
    buckets: List<UsageBucket>,
    unit: BucketUnit?,
    metric: TrendMetric,
    selectedIndex: Int,
    skeletonBars: Int,
    siteStatus: SiteStatus?,
    onMetricChange: (TrendMetric) -> Unit,
    onSelectBucket: (Int) -> Unit,
    loaded: Boolean,
    enter: ListEnterAnimation,
) {
    val colors = AppTheme.colors
    val metricOptions = remember { TrendMetric.entries.map { it.label } }
    val sym = remember(siteStatus) { quotaCurrencySymbol(siteStatus) }

    val values: List<Double> = remember(buckets, metric, siteStatus) {
        buckets.map { b ->
            when (metric) {
                TrendMetric.Spend -> quotaDisplayValue(b.quota, siteStatus)
                TrendMetric.Tokens -> b.tokens.toDouble()
                TrendMetric.Requests -> b.requests.toDouble()
            }
        }
    }
    // 每根柱的数值文案按数据与指标缓存。
    val barLabels = remember(buckets, metric, siteStatus) {
        buckets.map { bucket ->
            when (metric) {
                TrendMetric.Spend -> formatQuota(bucket.quota, siteStatus)
                TrendMetric.Tokens -> formatCompact(bucket.tokens)
                TrendMetric.Requests -> formatNumber(bucket.requests)
            }
        }
    }
    val formatAxis: (Double) -> String = remember(metric, sym) {
        { v ->
            when (metric) {
                TrendMetric.Spend -> when {
                    sym.isEmpty() -> formatCompact(v.toLong())
                    v >= 1000 -> "$sym${formatCompact(v.toLong())}"
                    v >= 10 || v == v.toLong().toDouble() -> "$sym${v.roundToInt()}"
                    // 刻度可能是 0.25 这样的两位小数：去掉多余的 0，但不四舍五入成看起来不等距的「0.3」。
                    else -> "$sym${String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')}"
                }
                TrendMetric.Tokens, TrendMetric.Requests -> formatCompact(v.toLong())
            }
        }
    }

    val safeIndex = selectedIndex.coerceIn(0, (buckets.size - 1).coerceAtLeast(0))
    val selectedBucket = buckets.getOrNull(safeIndex)

    Column(modifier = Modifier.fillMaxWidth()) {
        // 标题旁写明粒度：一根柱子是一小时 / 一天 / 一周 / 一月。
        BlockHeader(title = "趋势", caption = unit?.caption, topPadding = TrendBlockTop) {
            SegmentedControl(
                options = metricOptions,
                selectedIndex = metric.ordinal,
                onSelect = { onMetricChange(TrendMetric.entries[it]) },
                compact = true,
            )
        }

        SkeletonSwap(
            loaded = loaded,
            enter = enter,
            skeleton = { TrendSkeleton(enter, skeletonBars) },
        ) {
            Column {
                // 选中柱的数值与时段。合计已在上方 KPI 里，这里不再重复，避免两个「总数」互相比对。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .staggerIn(enter, TrendHeadEnterIndex)
                        .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                        .clearAndSetSemantics { },
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    // 换指标时单位和格式都变了：整段交叉淡化；同一指标下换选中柱才逐位滚动。
                    RollingNumber(
                        text = barLabels.getOrElse(safeIndex) { "—" },
                        color = colors.ink,
                        style = ChartHeadValueStyle,
                        unitKey = metric,
                    )
                    RollingNumber(
                        text = selectedBucket?.title.orEmpty(),
                        color = colors.ink2,
                        style = ChartHeadSmallStyle,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }

                val axisLabels = remember(buckets) { buckets.map { it.axisLabel } }
                val description = buildString {
                    append("${metric.label}趋势柱状图")
                    if (unit != null) append("，${unit.caption}，共 ${buckets.size} 根")
                    if (selectedBucket != null) {
                        append("，选中 ${selectedBucket.title.replace("–", " 至 ")}，${barLabels.getOrElse(safeIndex) { "" }}")
                    }
                }
                TrendBarChartCanvas(
                    labels = axisLabels,
                    values = values,
                    selectedIndex = safeIndex,
                    formatAxis = formatAxis,
                    minStep = if (metric == TrendMetric.Spend) 0.0 else 1.0,
                    barLabels = barLabels,
                    morphKey = metric,
                    onSelectIndex = onSelectBucket,
                    enter = enter,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(156.dp)
                        .semantics {
                            contentDescription = description
                            if (buckets.isNotEmpty()) stateDescription = "第 ${safeIndex + 1} 段，共 ${buckets.size} 段"
                            customActions = buildList {
                                if (safeIndex > 0) add(CustomAccessibilityAction("上一时段") {
                                    onSelectBucket(safeIndex - 1)
                                    true
                                })
                                if (safeIndex < buckets.lastIndex) add(CustomAccessibilityAction("下一时段") {
                                    onSelectBucket(safeIndex + 1)
                                    true
                                })
                            }
                        },
                )
            }
        }
    }
}

/**
 * 趋势图占位：选中值 / 时段的文字条，以及与真实图表同几何的网格线和 [barCount] 根高低不一的扫光柱。
 * 网格线与真实图表重合，交叉过渡时看起来不动，只有柱子从占位换成从基线长出的真实柱。
 */
@Composable
private fun TrendSkeleton(enter: ListEnterAnimation, barCount: Int) {
    val phase = rememberShimmerPhase()
    val colors = AppTheme.colors
    val sk = colors.sk
    val peak = remember(colors) { lerp(colors.sk, colors.skHi, 0.7f) }
    val gridColor = colors.line
    val bars = barCount.coerceIn(1, UsageWindowResolver.MaxBars)
    Column(modifier = Modifier.clearAndSetSemantics { contentDescription = "正在加载" }) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .skeletonOut(enter, TrendHeadEnterIndex)
                .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SkeletonBar(phase, lineHeight = 26.dp, barHeight = 16.dp, width = 76.dp)
            SkeletonBar(phase, lineHeight = 16.dp, barHeight = 9.dp, width = 64.dp)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(156.dp)
                .skeletonOut(enter, TrendBarsEnterIndex),
        ) {
            val padLeft = ChartPadLeft.toPx()
            val padTop = ChartPadTop.toPx()
            val innerH = size.height - padTop - ChartPadBottom.toPx()
            val baseline = padTop + innerH
            for (k in 0..3) {
                val y = baseline - innerH * k / 3f
                drawLine(gridColor, Offset(padLeft, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            val slot = (size.width - padLeft) / bars
            val barW = barWidth(slot, bars)
            // 一道高光扫过整排柱子（而不是每根各扫各的），两端都完全移出画布。
            val center = -0.3f * size.width + 1.6f * size.width * phase.value
            val brush = Brush.horizontalGradient(
                0f to sk, 0.35f to peak, 0.65f to peak, 1f to sk,
                startX = center - 0.3f * size.width,
                endX = center + 0.3f * size.width,
            )
            val r = CornerRadius(minOf(4.dp.toPx(), barW / 2f))
            for (i in 0 until bars) {
                val x = padLeft + slot * i + (slot - barW) / 2f
                val barH = innerH * SkeletonBarHeights[i % SkeletonBarHeights.size]
                drawRoundRect(brush, Offset(x, baseline - barH), Size(barW, barH), r)
            }
        }
    }
}

private val ChartPadLeft = 34.dp
private val ChartPadTop = 20.dp
private val ChartPadBottom = 22.dp

/** 柱宽：7 根时沿用原型的 min(24dp, slot × 0.5)；柱子多时占比加大到 0.6，30 根在手机宽度下仍有约 6dp。 */
private fun androidx.compose.ui.unit.Density.barWidth(slot: Float, count: Int): Float =
    minOf(24.dp.toPx(), slot * if (count > 12) 0.6f else 0.5f)

/**
 * 原型 `drawChart()`：左留 34dp 刻度，顶角 4dp；未选中柱 = primary 与 bg-2 按 28% 混色，选中柱 primary，
 * 柱顶数值用 ink 11.5sp / 600。
 *
 * 柱子多（24 / 30 根）时横轴标签按实际宽度隔几根标一个，并始终从最新一根往回数，保证「现在」那根有标签；
 * 选中柱的标签加粗显示，挡住它的相邻标签让位。点按或横向拖动都能选柱（拖动时会拦下抽屉手势）。
 */
@Composable
private fun TrendBarChartCanvas(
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
    val colors = AppTheme.colors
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
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    val axisPaint = remember(colors.ink3, density) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = colors.ink3.toArgb()
            textSize = with(density) { 10.5.sp.toPx() }
            textAlign = android.graphics.Paint.Align.LEFT
        }
    }
    val xLabelPaint = remember(colors.ink3, density) {
        android.graphics.Paint(axisPaint).apply { textAlign = android.graphics.Paint.Align.CENTER }
    }
    val xLabelSelectedPaint = remember(colors.ink, density) {
        android.graphics.Paint(xLabelPaint).apply {
            color = colors.ink.toArgb()
            typeface = SemiBoldTypeface
        }
    }
    val valPaint = remember(colors.ink, density) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = colors.ink.toArgb()
            textSize = with(density) { 11.5.sp.toPx() }
            typeface = SemiBoldTypeface
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    val labelWidths = remember(labels, xLabelSelectedPaint) {
        FloatArray(labels.size) { xLabelSelectedPaint.measureText(labels[it]) }
    }

    val barColor = colors.primary
    val barDimColor = remember(colors) { lerp(colors.bg2, colors.primary, 0.28f) }
    val gridColor = colors.line
    val padLeftPx = with(density) { ChartPadLeft.toPx() }
    val padTopPx = with(density) { ChartPadTop.toPx() }
    val padBottomPx = with(density) { ChartPadBottom.toPx() }
    val labelGapPx = with(density) { 8.dp.toPx() }
    val barPath = remember { Path() }
    val latestSelected = rememberUpdatedState(selectedIndex)
    val latestOnSelect = rememberUpdatedState(onSelectIndex)
    // 柱子逐根错开的间隔：总错峰不超过 [ListEnterAnimation.InnerDelayBudgetMs]。
    val barStaggerMs = remember(values.size) {
        if (values.size <= 1) 0f else minOf(BarStaggerMs, ListEnterAnimation.InnerDelayBudgetMs / (values.size - 1))
    }

    fun indexAt(x: Float, width: Int): Int {
        val chartW = (width - padLeftPx).coerceAtLeast(1f)
        val slot = chartW / values.size
        return ((x - padLeftPx) / slot).toInt().coerceIn(0, values.size - 1)
    }

    Canvas(
        modifier = modifier
            .pointerInput(values.size) {
                detectTapGestures { offset ->
                    if (values.isEmpty()) return@detectTapGestures
                    latestOnSelect.value(indexAt(offset.x, size.width))
                }
            }
            .pointerInput(values.size) {
                if (values.size <= 1) return@pointerInput
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val idx = indexAt(change.position.x, size.width)
                    if (idx != latestSelected.value) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        latestOnSelect.value(idx)
                    }
                }
            },
    ) {
        if (values.isEmpty()) return@Canvas

        // 纵轴上限就是三格刻度的顶端，网格线和柱高用同一把尺（见 [target]）；网格线位置与指标无关，切换时不动。
        // 不能再给上限单独设下限，否则小金额（如 $0.13 → 刻度 0.05）时网格和柱子会被压扁在底部。
        val p = morph.drawProgress()
        val fromFrame = morph.from
        val toFrame = morph.to
        val oldAlpha = (1f - p * 2f).coerceIn(0f, 1f)
        val newAlpha = (p * 2f - 1f).coerceIn(0f, 1f)
        val innerH = (size.height - padTopPx - padBottomPx).coerceAtLeast(1f)
        val chartW = (size.width - padLeftPx).coerceAtLeast(1f)
        val slot = chartW / values.size
        val barW = barWidth(slot, values.size)
        val cornerR = 4.dp.toPx()

        fun yOfRatio(ratio: Float): Float = padTopPx + innerH - ratio * innerH
        fun centerOf(idx: Int): Float = padLeftPx + slot * idx + slot / 2f

        // 首屏：刻度文字随柱子淡入，柱子从基线逐根长出（只在 draw 阶段读入场时钟）。
        val axisAlpha = (enter.contentAlpha(TrendBarsEnterIndex) * 255).roundToInt()
        axisPaint.alpha = axisAlpha
        xLabelPaint.alpha = axisAlpha
        xLabelSelectedPaint.alpha = axisAlpha
        val strokeW = 1.dp.toPx()
        for (k in 0..3) {
            val yy = yOfRatio(k / 3f)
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
                    centerX.coerceIn(padLeftPx + half, size.width - half),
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
                // 柱顶数值跟着柱顶走；换指标时旧数值淡出、新数值淡入。
                fun drawValue(lbl: String, alpha: Float) {
                    if (alpha <= 0f || lbl.isEmpty()) return
                    valPaint.alpha = (grow * alpha * 255).roundToInt()
                    val halfW = valPaint.measureText(lbl) / 2f
                    val clampedX = centerX.coerceIn(padLeftPx + halfW, size.width - halfW)
                    drawContext.canvas.nativeCanvas.drawText(
                        lbl,
                        clampedX,
                        (actualTop - 6.dp.toPx()).coerceAtLeast(valPaint.textSize),
                        valPaint,
                    )
                }
                if (p >= 1f) {
                    drawValue(toFrame.barLabels.getOrNull(idx).orEmpty(), 1f)
                } else {
                    drawValue(fromFrame.barLabels.getOrNull(idx).orEmpty(), oldAlpha)
                    drawValue(toFrame.barLabels.getOrNull(idx).orEmpty(), newAlpha)
                }
            }
        }
    }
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

private val SemiBoldTypeface: android.graphics.Typeface =
    if (android.os.Build.VERSION.SDK_INT >= 28) {
        android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false)
    } else {
        android.graphics.Typeface.DEFAULT_BOLD
    }

private fun niceStep(maxVal: Double): Double {
    if (maxVal <= 0.0) return 1.0
    val raw = maxVal * 1.1 / 3.0
    val p = 10.0.pow(floor(log10(raw)))
    val mult = listOf(1.0, 2.0, 2.5, 5.0, 10.0).firstOrNull { it * p >= raw } ?: 10.0
    return mult * p
}

/**
 * 原型 `.stack` + `.share`：10dp 堆叠条，段间 2dp，每段 2dp 圆角、首尾 4dp；
 * 图例行高 30dp，8dp 圆角小方块、正文字体模型名、右侧固定宽的百分比（36dp）与金额（62dp）。
 */
@Composable
internal fun ModelShareSection(
    shares: Map<TrendMetric, List<ModelShareItem>>,
    metric: TrendMetric,
    siteStatus: SiteStatus?,
    loaded: Boolean,
    enter: ListEnterAnimation,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        BlockHeader(title = metric.shareTitle)
        SkeletonSwap(
            loaded = loaded,
            enter = enter,
            skeleton = { ModelShareSkeleton(enter) },
        ) {
            // 跟着趋势图的指标走：换指标时旧排行先淡出，新排行再淡入，行数不同时高度平滑过渡。
            AnimatedContent(
                targetState = metric,
                transitionSpec = { Motion.contentSwap() },
                label = "model_share_metric",
            ) { m ->
                ModelShareContent(shares[m].orEmpty(), m, siteStatus, enter)
            }
        }
    }
}

private val TrendMetric.shareTitle: String
    get() = when (this) {
        TrendMetric.Spend -> "模型消耗"
        TrendMetric.Tokens -> "模型 Tokens"
        TrendMetric.Requests -> "模型请求"
    }

/** 堆叠条从左向右展开（只在 draw 阶段裁剪），图例行随后逐行淡入。 */
@Composable
private fun ModelShareContent(
    items: List<ModelShareItem>,
    metric: TrendMetric,
    siteStatus: SiteStatus?,
    enter: ListEnterAnimation,
) {
    val colors = AppTheme.colors
    // 前 [UsageAggregator.TopModels] 个模型各一种颜色，「其他」用 sOther。
    val palette = listOf(colors.s1, colors.s2, colors.s3, colors.s4, colors.s5, colors.s6)
    val rows = remember(items, metric, siteStatus) {
        items.map {
            val value = when (metric) {
                TrendMetric.Spend -> formatQuota(it.value, siteStatus)
                TrendMetric.Tokens -> formatCompact(it.value)
                TrendMetric.Requests -> if (it.value < 10_000L) formatNumber(it.value) else formatCompact(it.value)
            }
            "${it.percent.roundToInt()}%" to value
        }
    }

    if (items.isEmpty()) {
        Text(
            text = when (metric) {
                TrendMetric.Spend -> "这段时间没有模型消耗记录"
                TrendMetric.Tokens -> "这段时间没有 Tokens 记录"
                TrendMetric.Requests -> "这段时间没有请求记录"
            },
            color = colors.ink3,
            style = ShareNameStyle,
            modifier = Modifier.staggerIn(enter, ShareStackEnterIndex).padding(start = 4.dp),
        )
        return
    }

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 10.dp)
                .height(10.dp)
                .then(
                    if (enter.isSettled) {
                        Modifier
                    } else {
                        Modifier.drawWithContent {
                            clipRect(right = size.width * enter.progress(ShareStackEnterIndex)) {
                                this@drawWithContent.drawContent()
                            }
                        }
                    },
                )
                .clearAndSetSemantics { contentDescription = "各模型${metric.label}占比" },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val last = items.lastIndex
            items.forEachIndexed { idx, item ->
                val segColor = if (item.isOther) colors.sOther else palette[idx % palette.size]
                val shape = when {
                    last == 0 -> RoundedCornerShape(4.dp)
                    idx == 0 -> RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 2.dp, bottomEnd = 2.dp)
                    idx == last -> RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp, topEnd = 4.dp, bottomEnd = 4.dp)
                    else -> RoundedCornerShape(2.dp)
                }
                Box(
                    modifier = Modifier
                        .weight(item.value.toFloat().coerceAtLeast(1f))
                        .fillMaxHeight()
                        .background(segColor, shape),
                )
            }
        }

        items.forEachIndexed { idx, item ->
            val dotColor = if (item.isOther) colors.sOther else palette[idx % palette.size]
            val (pct, value) = rows[idx]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .staggerIn(enter, ShareRowsEnterIndex + idx)
                    .height(30.dp)
                    .padding(horizontal = 4.dp)
                    .clearAndSetSemantics { contentDescription = "${item.model}，占 $pct，$value" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(modifier = Modifier.size(8.dp).background(dotColor, RoundedCornerShape(2.dp)))
                Text(
                    text = item.model,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = ShareNameStyle,
                    modifier = Modifier.weight(1f),
                )
                Text(text = pct, color = colors.ink3, style = SharePercentStyle, textAlign = TextAlign.End, modifier = Modifier.width(36.dp))
                Text(text = value, color = colors.ink, style = ShareValueStyle, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.widthIn(min = 62.dp))
            }
        }
    }
}

/** 模型占比占位：整条 10dp 堆叠条 + 3 行图例（色块、模型名、百分比、金额），尺寸与真实行一致。 */
@Composable
private fun ModelShareSkeleton(enter: ListEnterAnimation) {
    val phase = rememberShimmerPhase()
    Column(modifier = Modifier.clearAndSetSemantics { contentDescription = "正在加载" }) {
        ShimmerBlock(
            phase = phase,
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier
                .skeletonOut(enter, ShareStackEnterIndex)
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 10.dp)
                .height(10.dp),
        )
        repeat(3) { idx ->
            val lag = (idx + 1) * 0.045f
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .skeletonOut(enter, ShareRowsEnterIndex + idx)
                    .height(30.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ShimmerBlock(phase, Modifier.size(8.dp), shape = RoundedCornerShape(2.dp), lag = lag)
                Box(modifier = Modifier.weight(1f)) {
                    ShimmerBlock(phase, Modifier.fillMaxWidth(ShareNameWidths[idx]).height(11.dp), lag = lag)
                }
                Box(modifier = Modifier.width(36.dp), contentAlignment = Alignment.CenterEnd) {
                    ShimmerBlock(phase, Modifier.width(24.dp).height(9.dp), lag = lag)
                }
                Box(modifier = Modifier.width(62.dp), contentAlignment = Alignment.CenterEnd) {
                    ShimmerBlock(phase, Modifier.width(48.dp).height(11.dp), lag = lag)
                }
            }
        }
    }
}
