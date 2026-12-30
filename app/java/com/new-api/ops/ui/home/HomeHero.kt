package com.newapi.ops.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.common.TimeRange
import com.newapi.ops.ui.components.ListEnterAnimation
import com.newapi.ops.ui.components.RollingNumber
import com.newapi.ops.ui.components.ShimmerBlock
import com.newapi.ops.ui.components.SkeletonSwap
import com.newapi.ops.ui.components.rememberShimmerPhase
import com.newapi.ops.ui.components.skeletonOut
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.util.formatCompact
import com.newapi.ops.util.formatNumber
import com.newapi.ops.util.formatQuota
import kotlin.math.roundToInt

private val KpiBigStyle = TextStyle(
    lineHeightStyle = HomeCenteredLines,
    fontWeight = FontWeight.SemiBold,
    fontSize = 34.sp,
    lineHeight = 42.sp,
    letterSpacing = (-0.5).sp,
    fontFeatureSettings = "tnum",
)
private val KpiWindowStyle = TextStyle(
    lineHeightStyle = HomeCenteredLines,
    fontSize = 12.5.sp,
    lineHeight = 18.sp,
    fontFeatureSettings = "tnum",
)
private val KpiSmallLabelStyle = TextStyle(lineHeightStyle = HomeCenteredLines, fontSize = 12.sp, lineHeight = 16.sp)
private val KpiValueStyle = TextStyle(
    lineHeightStyle = HomeCenteredLines,
    fontWeight = FontWeight.SemiBold,
    fontSize = 17.sp,
    lineHeight = 24.sp,
    fontFeatureSettings = "tnum",
)
private val BlockTitleStyle = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp)
private val BlockCaptionStyle = TextStyle(lineHeightStyle = HomeCenteredLines, fontSize = 12.5.sp, lineHeight = 18.sp)

/** 大数下面一行四列：区间内的请求、Tokens，以及按区间分钟数平均的 RPM、TPM。 */
private val KpiCellLabels = listOf("请求", "Tokens", "平均 RPM", "平均 TPM")
private val KpiSkeletonWidths = listOf(52.dp, 56.dp, 30.dp, 40.dp)
private val KpiCellGap = 8.dp
/** 一行四列时列间空隙的下限；四列内容加上这些空隙放不下时退成两行。 */
private val KpiMinGap = 16.dp

/**
 * 四列里最宽的数值：[formatCompact] 最多「999.9M」这样 6 个字符（RPM 不到一万时用千分位「9,999」，更窄）。
 * 量一次这个样本的实际宽度来决定一行放不放得下四列；样本不随数据变，切换范围时版式不会跳。
 */
private const val KpiWidestValueSample = "888.8M"

@Composable
internal fun HeroKpiSection(
    state: HomeState,
    siteStatus: SiteStatus?,
    loaded: Boolean,
    enter: ListEnterAnimation,
) {
    val colors = AppTheme.colors
    val texts = remember(state.usage, state.range, state.isAdmin, state.windowText, siteStatus) {
        HeroTexts.from(state, siteStatus)
    }
    // 每个数值位的高度由对应文字的行高（sp）换算后固定下来：占位条与文字在同一个定高槽位里，
    // 切换范围时「占位 ↔ 内容」交替不会因为两者高度差（哪怕取整差 1px）让下方内容跳动。
    val density = LocalDensity.current
    val bigH = with(density) { KpiBigStyle.lineHeight.toDp() }
    val windowH = with(density) { KpiWindowStyle.lineHeight.toDp() }
    val loadingSemantics = if (loaded) Modifier else Modifier.clearAndSetSemantics { contentDescription = "正在加载" }
    // 没有标签行：大数直接接在选择条下面，选择条本身就说明了范围；读屏文本里补上范围。
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 4.dp)
            .then(loadingSemantics),
    ) {
        SkeletonSwap(
            loaded = loaded,
            enter = enter,
            modifier = Modifier.height(bigH),
            skeleton = {
                SkeletonBar(rememberShimmerPhase(), lineHeight = bigH, barHeight = 28.dp, width = 148.dp, modifier = Modifier.skeletonOut(enter, 0))
            },
            content = {
                RollingNumber(
                    text = texts.spend,
                    color = colors.ink,
                    style = KpiBigStyle,
                    modifier = Modifier
                        .staggerIn(enter, 0)
                        .clearAndSetSemantics { contentDescription = texts.spendDescription },
                )
            },
        )
        SkeletonSwap(
            loaded = loaded,
            enter = enter,
            modifier = Modifier.height(windowH),
            skeleton = {
                SkeletonBar(rememberShimmerPhase(), lineHeight = windowH, barHeight = 9.dp, width = 156.dp, modifier = Modifier.skeletonOut(enter, 1))
            },
            content = {
                Text(
                    text = texts.windowText,
                    color = colors.ink2,
                    style = KpiWindowStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .staggerIn(enter, 1)
                        .clearAndSetSemantics { contentDescription = texts.windowDescription },
                )
            },
        )
        // 各列固定等高标签槽位顶对齐，避免拉丁字母「Tokens」与汉字「请求」基线差异导致整列下移。
        HeroStats(texts, loaded, enter)
    }
}

/**
 * 把子项摆进固定槽位：第 i 个子项的左边界只由 [slotWidths] 和父宽决定（首槽贴左、末槽贴右、槽间空隙相等），
 * 子项按槽宽定宽测量，测出来的尺寸不参与定位。
 */
@Composable
private fun KpiSlotRow(slotWidths: List<Dp>, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val slots = slotWidths.map { it.roundToPx() }
        val width = constraints.maxWidth
        val gap = if (slots.size > 1) ((width - slots.sum()).coerceAtLeast(0)) / (slots.size - 1).toFloat() else 0f
        val placeables = measurables.mapIndexed { i, m ->
            m.measure(Constraints(minWidth = slots[i], maxWidth = slots[i], minHeight = 0, maxHeight = constraints.maxHeight))
        }
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(width, height) {
            var x = 0f
            placeables.forEachIndexed { i, p ->
                // 末槽贴右，避免累积取整让最后一列差一个像素。
                val left = if (i == placeables.lastIndex) width - slots[i] else x.roundToInt()
                p.placeRelative(left, 0)
                x += slots[i] + gap
            }
        }
    }
}

/** 一条数值占位：[lineHeight] 是真实文字的行高，条在其中垂直居中。 */
@Composable
internal fun SkeletonBar(
    phase: State<Float>,
    lineHeight: Dp,
    barHeight: Dp,
    width: Dp,
    modifier: Modifier = Modifier,
    lag: Float = 0f,
) {
    Box(modifier = modifier.height(lineHeight), contentAlignment = Alignment.CenterStart) {
        ShimmerBlock(phase, Modifier.width(width).height(barHeight), lag = lag)
    }
}

private class HeroTexts(
    val spend: String,
    val spendDescription: String,
    val windowText: String,
    val windowDescription: String,
    val requests: String,
    val rpm: String,
    val tokens: String,
    val tpm: String,
    val cellDescriptions: List<String>,
) {
    companion object {
        fun from(state: HomeState, siteStatus: SiteStatus?): HeroTexts {
            val usage = state.usage
            val rangeWord = if (state.range == TimeRange.Custom) "所选时段" else state.range.chipLabel
            val spend = usage?.spendQuota?.let { formatQuota(it, siteStatus) } ?: "—"
            val requests = usage?.requests?.let(::formatCompact) ?: "—"
            val tokens = usage?.tokens?.let(::formatCompact) ?: "—"
            val tokensDescription = if (usage?.tokens != null) "Tokens $tokens" else "Tokens 无数据"
            // 平均 RPM / TPM = 区间内请求数、Tokens ÷ 区间分钟数；保证四列里最宽的值不超过「999.9M」。
            val rpm = usage?.avgRpm?.let(::formatAverageRate) ?: "—"
            val tpm = usage?.avgTpm?.let(::formatAverageRate) ?: "—"
            return HeroTexts(
                spend = spend,
                spendDescription = "${rangeWord}${if (state.isAdmin) "全站" else ""}消耗 $spend",
                windowText = state.windowText,
                windowDescription = "统计时段 ${state.windowText.replace(" – ", " 至 ")}",
                requests = requests,
                rpm = rpm,
                tokens = tokens,
                tpm = tpm,
                cellDescriptions = listOf(
                    "请求 $requests",
                    tokensDescription,
                    "平均 RPM $rpm，即所选时段内平均每分钟请求数",
                    "平均 TPM $tpm，即所选时段内平均每分钟 Tokens",
                ),
            )
        }
    }
}

@Composable
private fun KpiStatCell(
    label: String,
    valueHeight: Dp,
    modifier: Modifier = Modifier,
    value: @Composable () -> Unit,
) {
    val colors = AppTheme.colors
    Column(modifier = modifier) {
        Box(modifier = Modifier.height(18.dp), contentAlignment = Alignment.CenterStart) {
            Text(text = label, color = colors.ink2, style = KpiSmallLabelStyle)
        }
        Box(modifier = Modifier.height(valueHeight), contentAlignment = Alignment.CenterStart) {
            value()
        }
    }
}

/**
 * 区块标题行 `.bh`：15sp / 600，可带一段 ink3 说明（如「按小时」），右侧可放切换或链接；
 * 区块之间默认留 40dp（`.block`），紧跟 KPI 的趋势区块收紧一些（[topPadding]）。
 */
@Composable
internal fun BlockHeader(
    title: String,
    caption: String? = null,
    topPadding: Dp = 40.dp,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = topPadding, bottom = 10.dp)
            .heightIn(min = 24.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = title, color = AppTheme.colors.ink, style = BlockTitleStyle, modifier = Modifier.semantics { heading() })
            if (caption != null) {
                // 粒度随时间范围变化：原地交叉淡化。
                RollingNumber(
                    text = caption,
                    color = AppTheme.colors.ink3,
                    style = BlockCaptionStyle,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
        trailing?.invoke()
    }
}

/** 平均速率：不到 10 保留一位小数（去掉「.0」），一万以下用千分位整数，再大用缩写。 */
private fun formatAverageRate(value: Double): String = when {
    value < 10.0 -> String.format(java.util.Locale.US, "%.1f", value).removeSuffix(".0")
    value < 10_000.0 -> formatNumber(Math.round(value))
    else -> formatCompact(Math.round(value))
}

@Composable
private fun HeroStats(texts: HeroTexts, loaded: Boolean, enter: ListEnterAnimation) {
    val colors = AppTheme.colors
    val density = LocalDensity.current
    val valueH = with(density) { KpiValueStyle.lineHeight.toDp() }
    val textMeasurer = rememberTextMeasurer()
    val widestValue = remember(textMeasurer, density) {
        with(density) { textMeasurer.measure(KpiWidestValueSample, KpiValueStyle, maxLines = 1).size.width.toDp() }
    }
    // 四列各占一个固定槽位：槽宽 = max(标签宽, 最宽数值「888.8M」宽)，任何数值都装得下；
    // 槽位之间的空隙相等（首列贴左、末列贴右）。槽位的位置只由标签和样本算出，由 [KpiSlotRow] 直接摆放，
    // 不读子项量出来的宽度：占位条换成数字、切换范围、数字变长变短时，标签和数值都不会挪。
    val values = listOf(texts.requests, texts.tokens, texts.rpm, texts.tpm)
    val slotWidths = remember(textMeasurer, density, widestValue) {
        KpiCellLabels.map {
            val label = with(density) { textMeasurer.measure(it, KpiSmallLabelStyle, maxLines = 1).size.width.toDp() }
            maxOf(label, widestValue)
        }
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp),
    ) {
        // 槽位不随数据变，所以一行还是两行也只取决于屏宽和字号，切换范围时不会跳。
        val oneRow = slotWidths.fold(0.dp) { acc, w -> acc + w } + KpiMinGap * (KpiCellLabels.size - 1) <= maxWidth
        val cell: @Composable (Int, Modifier) -> Unit = { i, cellModifier ->
            KpiStatCell(
                label = KpiCellLabels[i],
                valueHeight = valueH,
                modifier = cellModifier.clearAndSetSemantics { contentDescription = texts.cellDescriptions[i] },
            ) {
                SkeletonSwap(
                    loaded = loaded,
                    enter = enter,
                    skeleton = {
                        SkeletonBar(rememberShimmerPhase(), lineHeight = valueH, barHeight = 14.dp, width = KpiSkeletonWidths[i], modifier = Modifier.skeletonOut(enter, 2 + i))
                    },
                    content = {
                        RollingNumber(text = values[i], color = colors.ink, style = KpiValueStyle, modifier = Modifier.staggerIn(enter, 2 + i))
                    },
                )
            }
        }
        if (oneRow) {
            KpiSlotRow(slotWidths = slotWidths, modifier = Modifier.fillMaxWidth()) {
                KpiCellLabels.indices.forEach { i -> cell(i, Modifier) }
            }
        } else {
            // 字号调得很大、一行放不下时：两行两列等宽（weight 只看父宽，同样不随内容变）。
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                KpiCellLabels.indices.chunked(2).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(KpiCellGap),
                        verticalAlignment = Alignment.Top,
                    ) {
                        row.forEach { i -> cell(i, Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
