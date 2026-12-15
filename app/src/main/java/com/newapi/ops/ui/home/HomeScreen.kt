package com.newapi.ops.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.key
import androidx.compose.ui.text.style.TextOverflow
import com.newapi.ops.ui.common.TimeRange
import com.newapi.ops.ui.components.ScrollToTopOnChange
import com.newapi.ops.ui.components.TimeRangePickerHost
import com.newapi.ops.ui.components.TimeRangeStrip
import com.newapi.ops.ui.components.rememberTimeRangeStripState
import androidx.compose.foundation.layout.Arrangement
import kotlin.math.roundToInt
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.AppSnackbarHost
import com.newapi.ops.ui.components.DrawerMenuButton
import com.newapi.ops.ui.components.FloatingBarScreen
import com.newapi.ops.ui.components.ListEnterAnimation
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.RollingNumber
import com.newapi.ops.ui.components.ShimmerBlock
import com.newapi.ops.ui.components.SkeletonSwap
import com.newapi.ops.ui.components.TopBarIconButton
import com.newapi.ops.ui.components.rememberListEnterAnimation
import com.newapi.ops.ui.components.rememberShimmerPhase
import com.newapi.ops.ui.components.skeletonOut
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.util.formatCompact
import com.newapi.ops.util.formatNumber
import com.newapi.ops.util.formatQuota

/** 中英混排时（「Tokens」与「请求」）让各行文字在行高内居中，避免基线错位。 */
internal val HomeCenteredLines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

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
private val NoteStyle = TextStyle(fontSize = 13.sp, lineHeight = 20.sp)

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

private const val BreakdownNoteEnterIndex = 6

@Composable
fun HomeScreen(
    container: AppContainer,
    session: SiteSession,
    snackbarHostState: SnackbarHostState,
    onOpenDrawer: () -> Unit,
    onBlockDrawerGesture: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val viewModel: HomeViewModel = viewModel(factory = HomeViewModel.factory(container, session))
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val currentSite by viewModel.currentSite.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()
    val channelRevision by viewModel.channelRevision.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()
    val siteStatus = currentSite?.id?.let { statuses[it] }
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var showNoticeSheet by remember { mutableStateOf(false) }
    val rangeStrip = rememberTimeRangeStripState()

    BackHandler(enabled = rangeStrip.expanded) {
        rangeStrip.collapse()
    }

    LaunchedEffect(rangeStrip.expanded) {
        onBlockDrawerGesture(rangeStrip.expanded)
    }

    LaunchedEffect(viewModel) {
        viewModel.load(forceRefresh = false)
    }

    LaunchedEffect(channelRevision) {
        viewModel.onChannelRevisionChanged(channelRevision)
    }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)

    ScrollToTopOnChange(listState, listOf(uiState.range, uiState.customFromSec, uiState.customToSec))

    // 各组件的占位 → 内容交叉过渡共用一个时钟；序号：KPI 0–5、趋势 6–7（或说明 6）、模型占比 8 起。
    // 首屏和每次切换范围都会换一个新时钟，「占位 → 内容」的入场照常播一遍。
    val loaded = !uiState.isLoading
    val enter = key(uiState.placeholderEpoch) {
        rememberListEnterAnimation(uiState.isLoading, hasContent = uiState.usage != null)
    }
    // 加载中先按有趋势与占比的版式画占位；加载完以数据为准（站点关了数据看板统计时换成一行说明）。
    val breakdown = if (uiState.isLoading) Breakdown.Available else uiState.usage?.breakdown ?: Breakdown.Available

    FloatingBarScreen(
        title = "概览",
        listState = listState,
        navigationIcon = { DrawerMenuButton(onOpenDrawer) },
        // 精简后一屏放得下：顶栏固定展开。小屏 / 大字号放不下时内容照常滚动，顶栏也不收起，免得内容被裁掉。
        collapsible = false,
        actions = {
            TopBarIconButton(
                icon = Icons.Outlined.Notifications,
                contentDescription = "公告",
                onClick = {
                    showNoticeSheet = true
                    viewModel.loadNotice()
                },
            )
        },
        filters = {
            TimeRangeStrip(
                state = rangeStrip,
                selected = uiState.range,
                collapsedLabel = uiState.rangeChipLabel,
                isActive = uiState.isNonDefaultRange,
                onSelect = viewModel::selectRange,
                presets = TimeRange.HomePresets,
            )
        },
        snackbarHost = if (showSnackbarHost) {
            { AppSnackbarHost(snackbarHostState) }
        } else {
            null
        },
        modifier = modifier,
    ) { topContentPadding ->
        // 概览页不用整页骨架：区块标题、指标切换这些结构立刻出现，各组件自己画占位并在数据到达时各自过渡。
        RefreshableContent(
            isLoading = false,
            isRefreshing = uiState.isRefreshing,
            error = uiState.error,
            isEmpty = uiState.usage == null,
            onRefresh = { viewModel.load(forceRefresh = true) },
            topContentPadding = topContentPadding,
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topContentPadding, bottom = 32.dp + navBarBottom),
            ) {
                item(key = "hero_kpi", contentType = "hero") {
                    HeroKpiSection(state = uiState, siteStatus = siteStatus, loaded = loaded, enter = enter)
                }

                if (breakdown == Breakdown.Available) {
                    item(key = "trend_chart", contentType = "chart") {
                        TrendSection(
                            buckets = uiState.usage?.buckets.orEmpty(),
                            unit = uiState.window?.unit,
                            metric = uiState.selectedMetric,
                            selectedIndex = uiState.selectedBucketIndex,
                            skeletonBars = uiState.window?.bucketStarts?.size ?: 7,
                            siteStatus = siteStatus,
                            onMetricChange = viewModel::selectMetric,
                            onSelectBucket = viewModel::selectBucket,
                            loaded = loaded,
                            enter = enter,
                        )
                    }

                    item(key = "model_share", contentType = "share") {
                        ModelShareSection(
                            shares = uiState.usage?.modelShares.orEmpty(),
                            metric = uiState.selectedMetric,
                            siteStatus = siteStatus,
                            loaded = loaded,
                            enter = enter,
                        )
                    }
                } else {
                    item(key = "breakdown_note", contentType = "note") {
                        BreakdownNote(breakdown, Modifier.staggerIn(enter, BreakdownNoteEnterIndex))
                    }
                }
            }
        }
    }

    TimeRangePickerHost(
        state = rangeStrip,
        customFromSec = uiState.customFromSec,
        customToSec = uiState.customToSec,
        onApply = viewModel::applyCustomRange,
    )

    if (showNoticeSheet) {
        SiteNoticeSheet(
            blocks = uiState.noticeBlocks,
            isLoading = uiState.isNoticeLoading && !uiState.noticeLoaded,
            onDismiss = { showNoticeSheet = false },
        )
    }
}

/** 不画趋势与模型占比时的一行说明，放在它们原来的位置，口径写清楚而不是留一块空白。 */
@Composable
private fun BreakdownNote(breakdown: Breakdown, modifier: Modifier = Modifier) {
    val text = when (breakdown) {
        Breakdown.DataExportOff -> "站点未开启数据看板统计，无法汇总该范围的用量；可在日志页查看明细。"
        Breakdown.Available -> return
    }
    Text(
        text = text,
        color = AppTheme.colors.ink3,
        style = NoteStyle,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 40.dp),
    )
}

/**
 * 原型 `.kpi`：34sp 大数、时间范围行，下面一行四列 `.kpis`：请求、RPM、Tokens、TPM。无卡片。
 * 手机宽度下四列排得开；字号调得很大、一行放不下最宽的数值时改成两行两列（请求、RPM / Tokens、TPM）。
 * 结构（列标签、行距）只画一份、始终在场；占位 ↔ 内容的交叉过渡只发生在各个数值位上，
 * 切换时间范围重播过渡时，标签不会出现两份叠在一起。之后数值变化逐位滚动。
 */
@Composable
private fun HeroKpiSection(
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
    val valueH = with(density) { KpiValueStyle.lineHeight.toDp() }
    val textMeasurer = rememberTextMeasurer()
    val widestValue = remember(textMeasurer, density) {
        with(density) { textMeasurer.measure(KpiWidestValueSample, KpiValueStyle, maxLines = 1).size.width.toDp() }
    }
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
internal fun formatAverageRate(value: Double): String = when {
    value < 10.0 -> String.format(java.util.Locale.US, "%.1f", value).removeSuffix(".0")
    value < 10_000.0 -> formatNumber(Math.round(value))
    else -> formatCompact(Math.round(value))
}
