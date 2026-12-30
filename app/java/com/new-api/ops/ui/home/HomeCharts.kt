package com.newapi.ops.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.ListEnterAnimation
import com.newapi.ops.ui.components.RollingNumber
import com.newapi.ops.ui.components.SegmentedControl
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
private const val TrendHeadEnterIndex = 6
internal const val TrendBarsEnterIndex = 7

private val SkeletonBarHeights = floatArrayOf(0.42f, 0.58f, 0.36f, 0.70f, 0.52f, 0.64f, 0.46f)

/** KPI 下面只剩一行四列，趋势区块紧跟着它，比区块间默认的 40dp 收紧一些。 */
private val TrendBlockTop = 32.dp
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
    val metricOptions = remember { TrendMetric.entries.map { it.label } }
    val safeIndex = selectedIndex.coerceIn(0, (buckets.size - 1).coerceAtLeast(0))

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
                TrendPlot(buckets, unit, metric, siteStatus, safeIndex, enter, onSelectBucket)
            }
        }
    }
}

@Composable
private fun TrendPlot(
    buckets: List<UsageBucket>,
    unit: BucketUnit?,
    metric: TrendMetric,
    siteStatus: SiteStatus?,
    safeIndex: Int,
    enter: ListEnterAnimation,
    onSelectBucket: (Int) -> Unit,
) {
    val selectedBucket = buckets.getOrNull(safeIndex)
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
    val formatAxis = rememberAxisFormat(metric, sym)
    TrendSelection(enter, metric, barLabels.getOrElse(safeIndex) { "—" }, selectedBucket?.title.orEmpty())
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

@Composable
private fun rememberAxisFormat(metric: TrendMetric, sym: String): (Double) -> String =
    remember(metric, sym) {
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

@Composable
private fun TrendSelection(enter: ListEnterAnimation, metric: TrendMetric, value: String, title: String) {
    val colors = AppTheme.colors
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
            text = value,
            color = colors.ink,
            style = ChartHeadValueStyle,
            unitKey = metric,
        )
        RollingNumber(
            text = title,
            color = colors.ink2,
            style = ChartHeadSmallStyle,
            modifier = Modifier.padding(bottom = 3.dp),
        )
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

internal val ChartPadLeft = 34.dp
internal val ChartPadTop = 20.dp
internal val ChartPadBottom = 22.dp

/** 柱宽：7 根时沿用原型的 min(24dp, slot × 0.5)；柱子多时占比加大到 0.6，30 根在手机宽度下仍有约 6dp。 */
internal fun androidx.compose.ui.unit.Density.barWidth(slot: Float, count: Int): Float =
    minOf(24.dp.toPx(), slot * if (count > 12) 0.6f else 0.5f)
