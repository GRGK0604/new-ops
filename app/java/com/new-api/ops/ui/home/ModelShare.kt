package com.newapi.ops.ui.home

import androidx.compose.animation.AnimatedContent
import com.newapi.ops.ui.theme.Motion
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.ListEnterAnimation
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

private val ShareNameStyle = TextStyle(fontSize = 13.5.sp, lineHeight = 20.sp)
private val SharePercentStyle = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum")
private val ShareValueStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 13.5.sp,
    lineHeight = 20.sp,
    fontFeatureSettings = "tnum",
)

private const val ShareStackEnterIndex = 8
private const val ShareRowsEnterIndex = 9

private val ShareNameWidths = floatArrayOf(0.62f, 0.46f, 0.54f)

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
        ModelShareStack(items, metric, colors, enter, palette)
        ModelShareRows(items, rows, colors, enter, palette)
    }
}

@Composable
private fun ModelShareStack(
    items: List<ModelShareItem>,
    metric: TrendMetric,
    colors: com.newapi.ops.ui.theme.AppColors,
    enter: ListEnterAnimation,
    palette: List<androidx.compose.ui.graphics.Color>,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 10.dp)
            .height(10.dp)
            .then(if (enter.isSettled) Modifier else Modifier.drawWithContent {
                clipRect(right = size.width * enter.progress(ShareStackEnterIndex)) { this@drawWithContent.drawContent() }
            })
            .clearAndSetSemantics { contentDescription = "各模型${metric.label}占比" },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val last = items.lastIndex
        items.forEachIndexed { index, item ->
            val shape = when {
                last == 0 -> RoundedCornerShape(4.dp)
                index == 0 -> RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 2.dp, bottomEnd = 2.dp)
                index == last -> RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp, topEnd = 4.dp, bottomEnd = 4.dp)
                else -> RoundedCornerShape(2.dp)
            }
            Box(
                Modifier.weight(item.value.toFloat().coerceAtLeast(1f)).fillMaxHeight()
                    .background(if (item.isOther) colors.sOther else palette[index % palette.size], shape),
            )
        }
    }
}

@Composable
private fun ModelShareRows(
    items: List<ModelShareItem>,
    rows: List<Pair<String, String>>,
    colors: com.newapi.ops.ui.theme.AppColors,
    enter: ListEnterAnimation,
    palette: List<androidx.compose.ui.graphics.Color>,
) {
    items.forEachIndexed { index, item ->
        val dotColor = if (item.isOther) colors.sOther else palette[index % palette.size]
        val (percent, value) = rows[index]
        Row(
            modifier = Modifier.fillMaxWidth().staggerIn(enter, ShareRowsEnterIndex + index).height(30.dp)
                .padding(horizontal = 4.dp)
                .clearAndSetSemantics { contentDescription = "${item.model}，占 $percent，$value" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(8.dp).background(dotColor, RoundedCornerShape(2.dp)))
            Text(item.model, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = ShareNameStyle, modifier = Modifier.weight(1f))
            Text(percent, color = colors.ink3, style = SharePercentStyle, textAlign = TextAlign.End, modifier = Modifier.width(36.dp))
            Text(value, color = colors.ink, style = ShareValueStyle, textAlign = TextAlign.End,
                maxLines = 1, modifier = Modifier.widthIn(min = 62.dp))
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
