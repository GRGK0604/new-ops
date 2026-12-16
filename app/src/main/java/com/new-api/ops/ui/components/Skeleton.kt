package com.newapi.ops.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.EaseStandard
import com.newapi.ops.ui.theme.rememberIsReducedMotion

// 占位骨架：每种占位的尺寸都按对应真实组件的行高、内边距和文字行宽来画，
// 文字条的高度约等于该字号的字面高度，并在行高内垂直居中。

/**
 * 扫光进度（0→1，1.6s 一轮），各骨架条在 draw 阶段读取，不触发重组。
 * 由帧时间取模得到，所有骨架实例同相位：加载骨架换成离场覆盖层时高光不会跳回起点。
 * 系统关闭动画时保持静止。
 */
@Composable
fun rememberShimmerPhase(): State<Float> {
    val reducedMotion = rememberIsReducedMotion()
    val phase = remember { mutableFloatStateOf(0f) }
    if (!reducedMotion) {
        LaunchedEffect(Unit) {
            while (true) {
                withFrameMillis { now ->
                    phase.floatValue = EaseStandard.transform((now % ShimmerPeriodMs) / ShimmerPeriodMs.toFloat())
                }
            }
        }
    }
    return phase
}

private const val ShimmerPeriodMs = 1600L

/**
 * 单条扫光骨架：底色 sk 上走过一道宽而淡的高光（五段渐变，峰值只到 sk→skHi 的 70%），
 * 高光在两端都完全移出块外，循环衔接处不跳。[lag] 让下方的行稍晚一点，形成自上而下的柔和波纹。
 */
@Composable
fun ShimmerBlock(
    phase: State<Float>,
    modifier: Modifier = Modifier,
    shape: Shape = SkeletonShape,
    lag: Float = 0f,
) {
    val sk = AppTheme.colors.sk
    val peak = lerp(sk, AppTheme.colors.skHi, 0.7f)
    val mid = lerp(sk, peak, 0.45f)
    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                val w = size.width.coerceAtLeast(1f)
                val p = (phase.value - lag).let { it - kotlin.math.floor(it) }
                val center = -0.8f * w + 2.6f * w * p
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to sk, 0.3f to mid, 0.5f to peak, 0.7f to mid, 1f to sk,
                        startX = center - 0.8f * w,
                        endX = center + 0.8f * w,
                    ),
                )
            },
    )
}

private val SkeletonShape = RoundedCornerShape(5.dp)
private const val RowLag = 0.045f

/** 一行文字的占位：[lineHeight] 是真实文字的行高，条高 [barHeight] 在其中垂直居中。 */
@Composable
private fun TextBar(
    phase: State<Float>,
    lineHeight: Dp,
    barHeight: Dp,
    modifier: Modifier = Modifier,
    lag: Float = 0f,
) {
    Box(modifier = Modifier.height(lineHeight), contentAlignment = Alignment.CenterStart) {
        ShimmerBlock(phase, modifier.height(barHeight), lag = lag)
    }
}

/** 列表行右侧的形状，对应各页真实行的右栏。 */
enum class SkeletonTrailing {
    /** 一个数值（渠道延迟）。 */
    Value,

    /** 数值 + 小字说明（用户余额、兑换码面额、模型价格、分组倍率、日志金额）。 */
    ValueAndCaption,

    /** 数值 + 3dp 用量条（令牌）。 */
    ValueAndBar,
}

private val TitleWidths = floatArrayOf(0.58f, 0.44f, 0.66f, 0.52f, 0.62f, 0.40f, 0.56f, 0.70f, 0.48f, 0.60f)
private val SubtitleWidths = floatArrayOf(0.80f, 0.66f, 0.56f, 0.74f, 0.60f, 0.78f, 0.64f, 0.52f, 0.72f, 0.58f)

/**
 * 列表首屏骨架，按真实行（`AppListRow` / 渠道 / 令牌 / 日志行）的版式：
 * 行高 66dp（上下 12dp + 标题 22dp + 间距 + 副标题 18dp），左侧 8dp 状态点，标题后带一个短的 #ID，
 * 没有状态点时默认仍留出这一列（分组、系统设置）；[keepDotColumn] 为 false 时不留（日志行左对齐到分段标题），
 * 右栏按 [trailing]。[showSummary] 对应日志页的统计行，[showHeader] 对应分段标题（40dp）。
 * 作为离场覆盖层时传入 [exit]，各行与同序号的真实行交叉过渡。
 */
@Composable
fun SkeletonList(
    modifier: Modifier = Modifier,
    count: Int = 10,
    showHeader: Boolean = false,
    showSummary: Boolean = false,
    showDot: Boolean = true,
    keepDotColumn: Boolean = true,
    trailing: SkeletonTrailing = SkeletonTrailing.ValueAndCaption,
    exit: ListEnterAnimation? = null,
) {
    val phase = rememberShimmerPhase()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = "正在加载" },
    ) {
        if (showSummary) {
            // 日志统计行：最小 28dp，上 2 下 6，12.5sp 文字。
            Box(
                modifier = Modifier
                    .skeletonOut(exit, 0)
                    .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 6.dp)
                    .height(20.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                ShimmerBlock(phase, Modifier.width(168.dp).height(10.dp))
            }
        }
        if (showHeader) {
            // `SectionHeader`：40dp，左右 20dp，12.5sp 标题 + 右侧摘要。
            Row(
                modifier = Modifier
                    .skeletonOut(exit, 0)
                    .fillMaxWidth()
                    .height(40.dp)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ShimmerBlock(phase, Modifier.width(64.dp).height(10.dp))
                Spacer(Modifier.weight(1f))
                ShimmerBlock(phase, Modifier.width(96.dp).height(9.dp))
            }
        }
        repeat(count) { idx ->
            SkeletonRow(phase, idx, showDot, keepDotColumn, trailing, Modifier.skeletonOut(exit, idx))
        }
    }
}

@Composable
private fun SkeletonRow(
    phase: State<Float>,
    index: Int,
    showDot: Boolean,
    keepDotColumn: Boolean,
    trailing: SkeletonTrailing,
    modifier: Modifier,
) {
    val lag = index * RowLag
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .height(66.dp)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showDot) {
            ShimmerBlock(
                phase = phase,
                modifier = Modifier.align(Alignment.Top).padding(top = 7.dp).size(8.dp),
                shape = CircleShape,
                lag = lag,
            )
        } else if (keepDotColumn) {
            Spacer(Modifier.width(8.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextBar(phase, 22.dp, 12.dp, Modifier.fillMaxWidth(TitleWidths[index % TitleWidths.size]), lag = lag)
                if (index % 3 != 2) TextBar(phase, 22.dp, 9.dp, Modifier.width(22.dp), lag = lag)
            }
            TextBar(phase, 18.dp, 9.dp, Modifier.fillMaxWidth(SubtitleWidths[index % SubtitleWidths.size]), lag = lag)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val valueWidth = (40 + (index * 7) % 18).dp
            TextBar(phase, 21.dp, 12.dp, Modifier.width(valueWidth), lag = lag)
            when (trailing) {
                SkeletonTrailing.Value -> Unit
                SkeletonTrailing.ValueAndCaption -> TextBar(phase, 16.dp, 8.dp, Modifier.width(26.dp), lag = lag)
                SkeletonTrailing.ValueAndBar -> ShimmerBlock(
                    phase = phase,
                    modifier = Modifier.padding(vertical = 6.dp).size(width = 56.dp, height = 3.dp),
                    shape = RoundedCornerShape(2.dp),
                    lag = lag,
                )
            }
        }
    }
}

/**
 * 详情页骨架，对应 `DetailHeader`（22sp 标题 + 状态行）、`DetailButtonRow`（两颗 40dp 胶囊）
 * 和若干 `DetailKeyValueRow`（左键右值，40dp）。外层左右 16dp 由调用方给出，这里只加 `.d-head` 的 4dp。
 * 区块序号：标题 0、按钮 1、键值区 2（[showButtons] 为 false 时键值区为 1），与详情页真实区块一一对应。
 */
@Composable
fun SkeletonDetail(
    modifier: Modifier = Modifier,
    rows: Int = 7,
    showButtons: Boolean = true,
    exit: ListEnterAnimation? = null,
) {
    val phase = rememberShimmerPhase()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = "正在加载" },
    ) {
        Column(
            modifier = Modifier
                .skeletonOut(exit, 0)
                .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 24.dp),
        ) {
            TextBar(phase, 30.dp, 18.dp, Modifier.fillMaxWidth(0.52f))
            Row(
                modifier = Modifier.padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ShimmerBlock(phase, Modifier.size(8.dp), shape = CircleShape)
                TextBar(phase, 18.dp, 9.dp, Modifier.fillMaxWidth(0.46f))
            }
        }
        if (showButtons) {
            Row(
                modifier = Modifier
                    .skeletonOut(exit, 1)
                    .fillMaxWidth()
                    .padding(bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val pill = RoundedCornerShape(20.dp)
                ShimmerBlock(phase, Modifier.weight(1f).height(40.dp), shape = pill, lag = RowLag)
                ShimmerBlock(phase, Modifier.weight(1f).height(40.dp), shape = pill, lag = RowLag)
            }
        }
        Column(modifier = Modifier.skeletonOut(exit, if (showButtons) 2 else 1)) {
            repeat(rows) { idx ->
                val lag = (idx + 2) * RowLag
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ShimmerBlock(phase, Modifier.width((52 + (idx * 11) % 24).dp).height(11.dp), lag = lag)
                    ShimmerBlock(phase, Modifier.width((64 + (idx * 37) % 72).dp).height(11.dp), lag = lag)
                }
            }
        }
    }
}

/**
 * 表单骨架，对应 `FieldLabel`（12.5sp，下 8dp）+ 48dp 输入框，字段间距 18dp；
 * 外层左右 16dp、顶部 4dp 与表单页一致。表单整体一个区块，离场由调用方加 [skeletonOut]。
 */
@Composable
fun SkeletonForm(
    modifier: Modifier = Modifier,
    fields: Int = 6,
) {
    val phase = rememberShimmerPhase()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = "正在加载" }
            .padding(start = 16.dp, end = 16.dp, top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        repeat(fields) { idx ->
            val lag = idx * RowLag
            Column {
                TextBar(phase, 18.dp, 10.dp, Modifier.padding(start = 2.dp).width((44 + (idx * 13) % 28).dp), lag = lag)
                Spacer(Modifier.height(8.dp))
                ShimmerBlock(phase, Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(12.dp), lag = lag)
            }
        }
    }
}
