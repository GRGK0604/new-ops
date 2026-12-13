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
import androidx.compose.foundation.layout.Box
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
import java.util.Locale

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
private val MetaLineStyle = TextStyle(lineHeightStyle = HomeCenteredLines, fontSize = 12.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum")
private val BlockTitleStyle = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp)
private val BlockCaptionStyle = TextStyle(lineHeightStyle = HomeCenteredLines, fontSize = 12.5.sp, lineHeight = 18.sp)
private val NoteStyle = TextStyle(fontSize = 13.sp, lineHeight = 20.sp)

private val KpiCellLabels = listOf("请求", "Tokens", "成功率")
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

    // 各组件的占位 → 内容交叉过渡共用一个时钟；序号：KPI 0–5、趋势 6–7（或说明 6）、模型占比 8–11。
    // 首屏和每次切换范围都会换一个新时钟，「占位 → 内容」的入场照常播一遍。
    val loaded = !uiState.isLoading
    val enter = key(uiState.placeholderEpoch) {
        rememberListEnterAnimation(uiState.isLoading, hasContent = uiState.usage != null)
    }
    val window = uiState.window
    // 加载中按正在请求的时间窗决定版式（「1 小时」没有趋势与占比）；加载完以数据为准。
    val breakdown = when {
        uiState.isLoading || uiState.usage == null -> if (window != null && window.unit == null) Breakdown.NeedsLongerRange else Breakdown.Available
        else -> uiState.usage?.breakdown ?: Breakdown.Available
    }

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
                            items = uiState.usage?.modelShares.orEmpty(),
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
        Breakdown.NeedsLongerRange -> "Tokens、趋势和模型占比按整点小时汇总，1 小时内无法细分；选择 1 天或更长的范围即可查看。"
        Breakdown.DataExportOff -> "站点未开启数据看板统计，暂无 Tokens、趋势和模型占比。"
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
 * 原型 `.kpi`：34sp 大数、时间范围行，下面三列 `.kpis` 和一行 `.meta-line`。无卡片。
 * 结构（三列标签、行距）只画一份、始终在场；占位 ↔ 内容的交叉过渡只发生在各个数值位上，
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
    val metaH = with(density) { MetaLineStyle.lineHeight.toDp() }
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
        // 三列固定等高标签槽位顶对齐，避免拉丁字母「Tokens」与汉字「请求 / 成功率」基线差异导致整列下移。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp),
            verticalAlignment = Alignment.Top,
        ) {
            val values = listOf(texts.requests, texts.tokens, texts.successRate)
            KpiCellLabels.forEachIndexed { i, label ->
                KpiStatCell(
                    label = label,
                    modifier = Modifier
                        .weight(1f)
                        .clearAndSetSemantics { contentDescription = texts.cellDescriptions[i] },
                ) {
                    SkeletonSwap(
                        loaded = loaded,
                        enter = enter,
                        skeleton = {
                            SkeletonBar(rememberShimmerPhase(), lineHeight = 24.dp, barHeight = 14.dp, width = (56 - i * 6).dp, modifier = Modifier.skeletonOut(enter, 2 + i))
                        },
                        content = {
                            RollingNumber(text = values[i], color = colors.ink, style = KpiValueStyle, modifier = Modifier.staggerIn(enter, 2 + i))
                        },
                    )
                }
            }
        }
        SkeletonSwap(
            loaded = loaded,
            enter = enter,
            modifier = Modifier.padding(top = 12.dp).height(metaH),
            skeleton = {
                SkeletonBar(rememberShimmerPhase(), lineHeight = metaH, barHeight = 9.dp, width = 112.dp, modifier = Modifier.skeletonOut(enter, 5))
            },
            content = {
                RollingNumber(
                    text = texts.meta,
                    color = colors.ink3,
                    style = MetaLineStyle,
                    modifier = Modifier
                        .staggerIn(enter, 5)
                        .clearAndSetSemantics { contentDescription = texts.metaDescription },
                )
            },
        )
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
    val tokens: String,
    val successRate: String,
    val cellDescriptions: List<String>,
    val meta: String,
    val metaDescription: String,
) {
    companion object {
        fun from(state: HomeState, siteStatus: SiteStatus?): HeroTexts {
            val usage = state.usage
            val rangeWord = if (state.range == TimeRange.Custom) "所选时段" else state.range.chipLabel
            val spend = usage?.spendQuota?.let { formatQuota(it, siteStatus) } ?: "—"
            val requests = usage?.requests?.let(::formatCompact) ?: "—"
            val tokens = usage?.tokens?.let(::formatCompact) ?: "—"
            val successRate = usage?.successRate?.let {
                String.format(Locale.US, "%.1f%%", it).replace(".0%", "%")
            } ?: "—"
            val tokensDescription = when {
                usage?.tokens != null -> "Tokens $tokens"
                usage?.breakdown == Breakdown.NeedsLongerRange -> "Tokens 无数据，按小时汇总，1 小时内无法统计"
                else -> "Tokens 无数据"
            }
            // RPM / TPM 是服务端最近 60 秒的实时值，与所选范围无关；界面只写「RPM · TPM」，读屏补上口径。
            val rpm = usage?.rpm?.let(::formatNumber) ?: "—"
            val tpm = usage?.tpm?.let(::formatCompact) ?: "—"
            return HeroTexts(
                spend = spend,
                spendDescription = "${rangeWord}${if (state.isAdmin) "全站" else ""}消耗 $spend",
                windowText = state.windowText,
                windowDescription = "统计时段 ${state.windowText.replace(" – ", " 至 ")}",
                requests = requests,
                tokens = tokens,
                successRate = successRate,
                cellDescriptions = listOf("请求 $requests", tokensDescription, "成功率 $successRate"),
                meta = "RPM $rpm · TPM $tpm",
                metaDescription = "实时速率，最近 60 秒：RPM $rpm，TPM $tpm",
            )
        }
    }
}

@Composable
private fun KpiStatCell(
    label: String,
    modifier: Modifier = Modifier,
    value: @Composable () -> Unit,
) {
    val colors = AppTheme.colors
    Column(modifier = modifier) {
        Box(modifier = Modifier.height(18.dp), contentAlignment = Alignment.CenterStart) {
            Text(text = label, color = colors.ink2, style = KpiSmallLabelStyle)
        }
        Box(modifier = Modifier.height(24.dp), contentAlignment = Alignment.CenterStart) {
            value()
        }
    }
}

/** 区块标题行 `.bh`：15sp / 600，可带一段 ink3 说明（如「按小时」），右侧可放切换或链接；区块之间留 40dp（`.block`）。 */
@Composable
internal fun BlockHeader(
    title: String,
    caption: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 40.dp, bottom = 10.dp)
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
