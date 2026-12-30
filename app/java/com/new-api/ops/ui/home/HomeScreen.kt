package com.newapi.ops.ui.home

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.common.TimeRange
import com.newapi.ops.ui.components.AppSnackbarHost
import com.newapi.ops.ui.components.DrawerMenuButton
import com.newapi.ops.ui.components.FloatingBarScreen
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.ScrollToTopOnChange
import com.newapi.ops.ui.components.TimeRangePickerHost
import com.newapi.ops.ui.components.TimeRangeStrip
import com.newapi.ops.ui.components.TimeRangeStripState
import com.newapi.ops.ui.components.TopBarIconButton
import com.newapi.ops.ui.components.rememberListEnterAnimation
import com.newapi.ops.ui.components.rememberTimeRangeStripState
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.theme.AppTheme

/** 中英混排时（「Tokens」与「请求」）让各行文字在行高内居中，避免基线错位。 */
internal val HomeCenteredLines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

private val NoteStyle = TextStyle(fontSize = 13.sp, lineHeight = 20.sp)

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
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()
    val siteStatus = statuses[session.siteId]
    var showNoticeSheet by remember { mutableStateOf(false) }
    val rangeStrip = rememberTimeRangeStripState()

    LaunchedEffect(rangeStrip.expanded) {
        onBlockDrawerGesture(rangeStrip.expanded)
    }

    LaunchedEffect(viewModel) {
        viewModel.load(forceRefresh = false)
    }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)

    ScrollToTopOnChange(listState, listOf(uiState.range, uiState.customFromSec, uiState.customToSec))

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
        HomeUsage(uiState, viewModel, listState, siteStatus, topContentPadding)
    }

    HomeRangePicker(uiState, viewModel, rangeStrip)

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
private fun HomeUsage(
    uiState: HomeState,
    viewModel: HomeViewModel,
    listState: LazyListState,
    siteStatus: SiteStatus?,
    topContentPadding: Dp,
) {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // 各组件的占位 → 内容交叉过渡共用一个时钟；序号：KPI 0–5、趋势 6–7（或说明 6）、模型占比 8 起。
    // 首屏和每次切换范围都会换一个新时钟，「占位 → 内容」的入场照常播一遍。
    val loaded = !uiState.isLoading
    val enter = key(uiState.placeholderEpoch) {
        rememberListEnterAnimation(uiState.isLoading, hasContent = uiState.usage != null)
    }
    // 加载中先按有趋势与占比的版式画占位；加载完以数据为准（站点关了数据看板统计时换成一行说明）。
    val breakdown = if (uiState.isLoading) Breakdown.Available else uiState.usage?.breakdown ?: Breakdown.Available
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

@Composable
private fun HomeRangePicker(
    uiState: HomeState,
    viewModel: HomeViewModel,
    rangeStrip: TimeRangeStripState,
) {
    TimeRangePickerHost(
        state = rangeStrip,
        customFromSec = uiState.customFromSec,
        customToSec = uiState.customToSec,
        onApply = viewModel::applyCustomRange,
    )
}
