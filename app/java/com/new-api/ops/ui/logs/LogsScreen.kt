package com.newapi.ops.ui.logs

import com.newapi.ops.ui.components.rememberLastNonNull
import com.newapi.ops.ui.components.LocalListEnter
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import com.newapi.ops.util.formatCompact
import com.newapi.ops.ui.components.RollingNumber
import com.newapi.ops.ui.components.ScrollToTopOnChange
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.AuditCategory
import com.newapi.ops.data.model.AuditResult
import com.newapi.ops.data.model.LogStat
import com.newapi.ops.data.model.LogType
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.ActiveConditionRow
import com.newapi.ops.ui.components.AppSnackbarHost
import com.newapi.ops.ui.components.DrawerMenuButton
import com.newapi.ops.ui.components.EmptyState
import com.newapi.ops.ui.components.FilterCondition
import com.newapi.ops.ui.components.FilterPillGroup
import com.newapi.ops.ui.components.FloatingBarScreen
import com.newapi.ops.ui.components.LoadMoreTrigger
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SectionHeader
import com.newapi.ops.ui.components.SkeletonList
import com.newapi.ops.ui.components.TopBarIconButton
import com.newapi.ops.ui.components.TimeRangePickerHost
import com.newapi.ops.ui.components.TimeRangeStrip
import com.newapi.ops.ui.components.TimeRangeStripState
import com.newapi.ops.ui.components.TopBarSearchConfig
import com.newapi.ops.ui.components.rememberTimeRangeStripState
import com.newapi.ops.ui.common.TimeRange
import com.newapi.ops.ui.components.animateListItem
import com.newapi.ops.ui.components.pagingFooter
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.SummaryLineStyle
import com.newapi.ops.util.formatNumber
import com.newapi.ops.util.formatQuota

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LogsScreen(
    container: AppContainer,
    session: SiteSession,
    snackbarHostState: SnackbarHostState,
    onOpenDrawer: () -> Unit,
    onBlockDrawerGesture: (Boolean) -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenAuditDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val viewModel: LogsViewModel = viewModel(factory = LogsViewModel.factory(container, session))
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val currentSite by viewModel.currentSite.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()
    val pendingFilter by viewModel.pendingLogFilter.collectAsStateWithLifecycle()

    val colors = AppTheme.colors
    val cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 0.5f, behindFraction = 0.25f) }
    val listState = rememberLazyListState(cacheWindow = cacheWindow)
    val siteStatus = currentSite?.id?.let { statuses[it] }
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val promptPainter = rememberVectorPainter(Icons.Rounded.ArrowUpward)
    val completionPainter = rememberVectorPainter(Icons.Rounded.ArrowDownward)
    val cachePainter = rememberVectorPainter(Icons.Outlined.Schedule)

    val rangeStrip = rememberTimeRangeStripState()
    var showFilterSheet by remember { mutableStateOf(false) }
    var showAuditFilterSheet by remember { mutableStateOf(false) }

    // Back priority chain: fexp (rangeStrip.expanded) > search
    BackHandler(enabled = uiState.isSearching) {
        viewModel.setSearching(false)
    }
    BackHandler(enabled = rangeStrip.expanded) {
        rangeStrip.collapse()
    }

    LaunchedEffect(rangeStrip.expanded) {
        onBlockDrawerGesture(rangeStrip.expanded)
    }

    LaunchedEffect(pendingFilter?.id) {
        val req = pendingFilter
        if (req != null) {
            viewModel.applyPendingFilter(req)
        } else {
            viewModel.ensureLoaded()
        }
    }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)

    ScrollToTopOnChange(
        listState,
        listOf(
            uiState.timeRange,
            uiState.customFromSec,
            uiState.customToSec,
            uiState.logType,
            uiState.modelName,
            uiState.tokenName,
            uiState.channelId,
            uiState.username,
            uiState.searchQuery,
            uiState.searchField,
            uiState.auditMode,
            uiState.auditCategory,
            uiState.auditResult,
            uiState.auditUsername,
            uiState.auditSearchField,
        ),
    )

    // 100 rows a page take longer to fetch: start the next page about two screens before the end.
    LoadMoreTrigger(listState, uiState.paging, viewModel::loadNextPage, buffer = 20)

    FloatingBarScreen(
        title = "日志",
        listState = listState,
        navigationIcon = { DrawerMenuButton(onOpenDrawer) },
        // 旧版服务端的「管理」下，普通用户没有可搜的字段（见 [LogsState.canSearch]）。
        search = if (!uiState.canSearch) null else TopBarSearchConfig(
            isSearching = uiState.isSearching,
            query = uiState.searchQuery,
            placeholder = when {
                uiState.legacyManageMode -> "用户名"
                uiState.auditMode && uiState.canFilterAuditUser -> "用户名、Request ID"
                uiState.auditMode -> "Request ID"
                uiState.isAdmin -> "模型、#渠道、令牌、Request ID"
                else -> "模型、令牌、Request ID"
            },
            onOpen = {
                rangeStrip.collapse()
                viewModel.setSearching(true)
            },
            onClose = { viewModel.setSearching(false) },
            onQueryChange = viewModel::updateSearchQuery,
            onSearch = viewModel::submitSearch,
        ),
        actions = {
            TopBarIconButton(
                icon = Icons.Outlined.Tune,
                contentDescription = when {
                    uiState.legacyManageMode -> "筛选管理日志"
                    uiState.auditMode -> "筛选审计日志"
                    else -> "筛选日志"
                },
                badgeColor = if (uiState.hasExtraFilters) colors.primary else null,
                onClick = {
                    if (uiState.auditMode) showAuditFilterSheet = true else showFilterSheet = true
                },
            )
        },
        filters = {
            Column {
                LogFilterStrip(
                    state = uiState,
                    rangeStrip = rangeStrip,
                    onSelectRange = viewModel::selectTimeRange,
                    onPickPrimaryType = viewModel::setLogType,
                    onPickAudit = viewModel::selectAudit,
                )
                ActiveConditionRow(conditions = logConditions(uiState, viewModel))
            }
        },
        snackbarHost = if (showSnackbarHost) {
            { AppSnackbarHost(snackbarHostState) }
        } else {
            null
        },
        modifier = modifier,
    ) { topContentPadding ->
        RefreshableContent(
            isLoading = uiState.paging.isLoading,
            isRefreshing = uiState.paging.isRefreshing,
            error = uiState.paging.error,
            isEmpty = uiState.isListEmpty,
            onRefresh = viewModel::refresh,
            onRetry = { viewModel.reload(showSkeleton = true) },
            topContentPadding = topContentPadding,
            skeleton = { exit ->
                SkeletonList(
                    showSummary = true,
                    showHeader = true,
                    showDot = false,
                    keepDotColumn = false,
                    exit = exit,
                )
            },
        ) {
            // 空态和有数据共用同一个 LazyColumn，统计行用同一个 key：两种状态互相切换时它是同一个实例，数字照常滚动。
            val listEnter = LocalListEnter.current
            val isEmpty = uiState.isListEmpty
            val hasAnyFilter = uiState.hasAnyFilter
            val showingAudit = uiState.showingAudit
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = topContentPadding, bottom = 28.dp + navBarBottom),
            ) {
                if (showingAudit && (!isEmpty || uiState.auditFailureCount != null)) {
                    item(key = "audit_summary", contentType = "audit_summary") {
                        AuditSummaryBar(
                            total = uiState.paging.totalCount,
                            failureCount = uiState.auditFailureCount,
                            result = uiState.auditResult,
                            selfOnly = uiState.isAdmin && uiState.auditSelfOnly,
                            matchHint = uiState.resultMatchHint,
                            modifier = Modifier.staggerIn(listEnter, 0),
                        )
                    }
                }
                if (uiState.showingLegacyManage) {
                    item(key = "legacy_manage_summary", contentType = "legacy_manage_summary") {
                        LegacyManageSummaryBar(
                            login = uiState.auditCategory == AuditCategory.Login,
                            matchHint = uiState.resultMatchHint,
                            modifier = Modifier.staggerIn(listEnter, 0),
                        )
                    }
                }
                if (!showingAudit && !uiState.showingLegacyManage && (!isEmpty || uiState.stat != null || uiState.errorCount == null)) {
                    item(key = "stat_header", contentType = "stat") {
                        LogStatSummaryBar(
                            stat = uiState.stat,
                            errorCount = uiState.errorCount,
                            liveRate = uiState.liveRate,
                            siteStatus = siteStatus,
                            matchHint = uiState.resultMatchHint,
                            modifier = Modifier.staggerIn(listEnter, 0),
                        )
                    }
                }

                if (isEmpty) {
                    item(key = "empty", contentType = "empty") {
                        EmptyState(
                            title = when {
                                uiState.legacyManageMode -> "暂无管理记录"
                                uiState.auditMode -> "暂无审计记录"
                                else -> "暂无匹配的日志"
                            },
                            description = uiState.emptyDescription,
                            actionLabel = if (hasAnyFilter) "重置筛选" else "调整时间范围",
                            onAction = {
                                if (hasAnyFilter) viewModel.resetFilters() else rangeStrip.openPicker()
                            },
                        )
                    }
                }

                // Row offset for staggerIn, computed from the same sections this builder iterates.
                var rowOffset = 0
                if (showingAudit) {
                    uiState.auditSections.forEach { section ->
                        val isExpanded = section.key !in uiState.collapsedSections
                        val headerIdx = rowOffset
                        item(key = section.key, contentType = "hour_header") {
                            SectionHeader(
                                title = section.title,
                                modifier = Modifier.animateListItem(this).staggerIn(listEnter, headerIdx),
                                rightText = section.rightSummaryText,
                                expanded = isExpanded,
                                onToggle = { viewModel.toggleSection(section.key) },
                                accessibilityText = section.accessibilityText,
                            )
                        }
                        if (isExpanded) {
                            val baseRowIdx = rowOffset
                            rowOffset += section.items.size
                            itemsIndexed(
                                items = section.items,
                                key = { _, it -> it.uniqueKey },
                                contentType = { _, _ -> "audit_row" },
                            ) { itemIdx, item ->
                                AuditRow(
                                    item = item,
                                    onClick = { onOpenAuditDetail(item.uniqueKey) },
                                    modifier = Modifier.animateListItem(this).staggerIn(listEnter, baseRowIdx + itemIdx),
                                )
                            }
                        }
                    }
                }
                if (!showingAudit) uiState.sections.forEach { section ->
                    val isExpanded = section.key !in uiState.collapsedSections
                    val headerIdx = rowOffset
                    item(
                        key = section.key,
                        contentType = "hour_header",
                    ) {
                        SectionHeader(
                            title = section.title,
                            modifier = Modifier.animateListItem(this).staggerIn(listEnter, headerIdx),
                            rightText = section.rightSummaryText,
                            expanded = isExpanded,
                            onToggle = { viewModel.toggleSection(section.key) },
                            accessibilityText = section.accessibilityText,
                        )
                    }

                    if (isExpanded) {
                        val baseRowIdx = rowOffset
                        rowOffset += section.items.size
                        itemsIndexed(
                            items = section.items,
                            key = { _, it -> it.uniqueKey },
                            contentType = { _, _ -> "log_row" },
                        ) { itemIdx, item ->
                            LogRow(
                                item = item,
                                promptPainter = promptPainter,
                                completionPainter = completionPainter,
                                cachePainter = cachePainter,
                                onClick = { onOpenDetail(item.uniqueKey) },
                                modifier = Modifier.animateListItem(this).staggerIn(listEnter, baseRowIdx + itemIdx),
                            )
                        }
                    }
                }

                if (!isEmpty) {
                    pagingFooter(
                        paging = uiState.paging,
                        onRetry = { viewModel.loadNextPage(retry = true) },
                    )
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

    if (showFilterSheet) {
        LogFilterSheet(
            state = uiState,
            onApply = viewModel::applyFilterSheet,
            onReset = viewModel::resetFilters,
            onDismiss = { showFilterSheet = false },
        )
    }

    if (showAuditFilterSheet) {
        AuditFilterSheet(
            state = uiState,
            onApply = viewModel::applyAuditFilterSheet,
            onReset = viewModel::resetFilters,
            onDismiss = { showAuditFilterSheet = false },
        )
    }
}

/** Extra conditions on top of the time range and primary type, in a fixed order (see [ActiveConditionRow]). */
@Composable
private fun logConditions(state: LogsState, viewModel: LogsViewModel): List<FilterCondition> {
    if (state.auditMode) {
        val user = state.auditUsername.takeIf { state.canFilterAuditUser && it.isNotBlank() }
        return remember(state.auditCategory, state.auditResult, user, viewModel) {
            buildList {
                state.auditCategory?.let {
                    add(FilterCondition("audit_category", "分类", it.label, viewModel::clearAuditCategory))
                }
                if (state.auditResult != AuditResult.All) {
                    add(FilterCondition("audit_result", "结果", state.auditResult.label, viewModel::clearAuditResult))
                }
                if (user != null) {
                    add(FilterCondition("audit_user", "用户", user, viewModel::clearAuditUsername))
                }
            }
        }
    }
    val extraType = state.logType.takeIf { it in LogType.ExtraOptions }
    return remember(extraType, state.channelId, state.channelName, state.tokenName, state.modelName, state.username, viewModel) {
        buildList {
            if (extraType != null) {
                add(FilterCondition("type", "类型", extraType.label) { viewModel.setLogType(LogType.All) })
            }
            if (state.channelId != null) {
                val value = if (state.channelName.isNotBlank()) "#${state.channelId} ${state.channelName}" else "#${state.channelId}"
                add(FilterCondition("channel", "渠道", value, viewModel::clearChannelFilter))
            }
            if (state.tokenName.isNotBlank()) {
                add(FilterCondition("token", "令牌", state.tokenName, viewModel::clearTokenFilter))
            }
            if (state.modelName.isNotBlank()) {
                add(FilterCondition("model", "模型", state.modelName, viewModel::clearModelFilter))
            }
            if (state.username.isNotBlank()) {
                add(FilterCondition("user", "用户", state.username, viewModel::clearUsernameFilter))
            }
        }
    }
}

@Composable
private fun LogFilterStrip(
    state: LogsState,
    rangeStrip: TimeRangeStripState,
    onSelectRange: (TimeRange) -> Unit,
    onPickPrimaryType: (LogType) -> Unit,
    onPickAudit: () -> Unit,
) {
    // 「全部 / 消费 / 错误」对应普通日志的 type；最后一项「管理」改看审计日志。
    val primaryTypeLabels = remember { LogType.PrimaryOptions.map { it.label } + AUDIT_OPTION_LABEL }
    val selectedPrimaryIdx = if (state.auditMode) LogType.PrimaryOptions.size else LogType.PrimaryOptions.indexOf(state.logType)

    // 与下方统计行同时出现：列表内容（含「暂无匹配」+ 统计）显示出来时才有条数，骨架屏 / 整页错误时不显示。
    val paging = state.paging
    val hasSummary = when {
        state.showingAudit -> state.auditFailureCount != null
        state.showingLegacyManage -> true
        else -> state.stat != null || state.errorCount == null
    }
    val countVisible = !paging.isLoading &&
        !(paging.error != null && state.isListEmpty) &&
        (!state.isListEmpty || hasSummary)

    TimeRangeStrip(
        state = rangeStrip,
        selected = state.timeRange,
        collapsedLabel = state.rangeChipLabel,
        isActive = state.isNonDefaultRange,
        onSelect = onSelectRange,
        restContent = {
            FilterPillGroup(
                options = primaryTypeLabels,
                selectedIndex = selectedPrimaryIdx,
                onSelect = { idx ->
                    if (idx >= LogType.PrimaryOptions.size) onPickAudit() else onPickPrimaryType(LogType.PrimaryOptions[idx])
                },
            )
        },
        trailingContent = {
            LogTotalCount(
                totalCount = paging.totalCount,
                visible = countVisible,
                unitLabel = when {
                    state.showingAudit -> "条审计记录"
                    state.showingLegacyManage -> "条管理记录"
                    else -> "条日志"
                },
            )
        },
    )
}

/** 筛选条最右端的结果条数，变化时逐位滚动；出现 / 消失时淡入淡出并平滑让出宽度。 */
@Composable
private fun LogTotalCount(totalCount: Long, visible: Boolean, unitLabel: String) {
    val colors = AppTheme.colors
    val countText = remember(totalCount) { formatNumber(totalCount) }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(Motion.fadeInAfterExit()) + expandHorizontally(Motion.moveTween(), expandFrom = Alignment.End),
        exit = fadeOut(Motion.fadeOutFast()) + shrinkHorizontally(Motion.moveTween(), shrinkTowards = Alignment.End),
    ) {
        Row(
            modifier = Modifier.clearAndSetSemantics { contentDescription = "共 $countText $unitLabel" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RollingNumber(text = countText, style = SummaryStrongStyle, color = colors.ink)
            Text(text = " 条", color = colors.ink2, maxLines = 1, style = SummaryLineStyle)
        }
    }
}

private const val AUDIT_OPTION_LABEL = "管理"

private val SummaryStrongStyle = SummaryLineStyle.copy(fontWeight = FontWeight.SemiBold)
private val SummaryLiveValueStyle = SummaryLineStyle.copy(fontWeight = FontWeight.Medium)

/**
 * 统计行（条数在筛选条最右端，见 [LogTotalCount]）：左侧是所选时间范围（及筛选）下的消耗 / 错误合计；
 * 右侧靠右是最近 60 秒的实时 RPM / TPM，只在拿到服务端真实统计时出现（Request ID 搜索的本地兜底没有这两个值）。
 * 两段左右分开、实时段用更浅的 ink3，避免把实时速率读成区间合计；读屏文本仍说明它是近 60 秒的值。
 */
@Composable
private fun LogStatSummaryBar(
    stat: LogStat?,
    errorCount: Long?,
    liveRate: LiveRate?,
    siteStatus: SiteStatus?,
    matchHint: String?,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    // 匹配方式段淡出期间仍显示最后一个值。
    val lastMatchHint = rememberLastNonNull(matchHint).orEmpty()
    val quotaText = remember(stat?.quota, siteStatus) { stat?.let { formatQuota(it.quota, siteStatus) } ?: "—" }
    val errText = remember(errorCount) {
        when (errorCount) {
            null -> "未知"
            0L -> null
            else -> formatNumber(errorCount)
        }
    }
    val errColor = if (errorCount == null) colors.ink2 else colors.crit
    // 错误段淡出期间仍显示最后一个值。
    val lastErrText = rememberLastNonNull(errText).orEmpty()
    // 实时段收起期间仍显示最后一组值。
    val shownRate = rememberLastNonNull(liveRate)
    val rpmText = remember(shownRate?.rpm) { formatNumber(shownRate?.rpm ?: 0L) }
    val tpmText = remember(shownRate?.tpm) { formatCompact(shownRate?.tpm ?: 0L) }
    val accessibilityText = remember(quotaText, errorCount, errText, matchHint, liveRate, rpmText, tpmText) {
        buildString {
            append("消耗 ")
            append(quotaText)
            if (errorCount == null) {
                append("，错误统计暂不可用")
            } else if (errText != null) {
                append("，错误 ")
                append(errText)
                append(" 条")
            }
            if (matchHint != null) {
                append("，")
                append(matchHint)
            }
            if (liveRate != null) {
                append("。实时速率，近 60 秒：RPM ")
                append(rpmText)
                append("，TPM ")
                append(tpmText)
            }
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 28.dp)
            .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 6.dp)
            .clearAndSetSemantics {
                contentDescription = accessibilityText
            },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 合计段先让实时段量好宽度，再用剩下的空间：放得下时消耗、错误数逐位滚动，错误 / 匹配方式段出现消失时淡入淡出
        // 并平滑展开宽度；放不下（按最终文字判断）改用静态单行文字，末尾省略号，不滚动。
        RollingOrEllipsized(
            modifier = Modifier.weight(1f, fill = false),
            rolling = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = "消耗 ", color = colors.ink2, maxLines = 1, style = SummaryLineStyle)
                    RollingNumber(text = quotaText, style = SummaryStrongStyle, color = colors.ink)
                    AnimatedVisibility(
                        visible = errText != null,
                        enter = fadeIn(Motion.fadeInAfterExit()) + expandHorizontally(Motion.moveTween(), expandFrom = Alignment.Start),
                        exit = fadeOut(Motion.fadeOutFast()) + shrinkHorizontally(Motion.moveTween(), shrinkTowards = Alignment.Start),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(text = " · 错误 ", color = colors.ink2, maxLines = 1, style = SummaryLineStyle)
                            RollingNumber(text = lastErrText, style = SummaryStrongStyle, color = errColor)
                        }
                    }
                    AnimatedVisibility(
                        visible = matchHint != null,
                        enter = fadeIn(Motion.fadeInAfterExit()) + expandHorizontally(Motion.moveTween(), expandFrom = Alignment.Start),
                        exit = fadeOut(Motion.fadeOutFast()) + shrinkHorizontally(Motion.moveTween(), shrinkTowards = Alignment.Start),
                    ) {
                        AnimatedContent(
                            targetState = lastMatchHint,
                            transitionSpec = { Motion.contentSwap() },
                            label = "log_match_hint",
                        ) { hint ->
                            Text(text = " · $hint", color = colors.ink3, maxLines = 1, style = SummaryLineStyle)
                        }
                    }
                }
            },
            static = {
                val summary = remember(quotaText, errText, errColor, matchHint, colors) {
                    buildAnnotatedString {
                        append("消耗 ")
                        withStyle(SpanStyle(color = colors.ink, fontWeight = FontWeight.SemiBold)) { append(quotaText) }
                        if (errText != null) {
                            append(" · 错误 ")
                            withStyle(SpanStyle(color = errColor, fontWeight = FontWeight.SemiBold)) { append(errText) }
                        }
                        if (matchHint != null) {
                            withStyle(SpanStyle(color = colors.ink3)) { append(" · $matchHint") }
                        }
                    }
                }
                Text(text = summary, color = colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, style = SummaryLineStyle)
            },
        )

        // 实时段：靠右，数值逐位滚动；整段用更浅的 ink3，层级低于左侧合计。出现 / 消失时淡入淡出并从右侧展开 / 收起宽度，
        // 左侧合计随之平滑让出 / 收回空间。左侧 12dp 的间距跟着它一起收起。
        AnimatedVisibility(
            visible = liveRate != null,
            enter = fadeIn(Motion.fadeInAfterExit()) + expandHorizontally(Motion.moveTween(), expandFrom = Alignment.End),
            exit = fadeOut(Motion.fadeOutFast()) + shrinkHorizontally(Motion.moveTween(), shrinkTowards = Alignment.End),
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "RPM ", color = colors.ink3, maxLines = 1, style = SummaryLineStyle)
                RollingNumber(text = rpmText, style = SummaryLiveValueStyle, color = colors.ink2)
                Text(text = " · TPM ", color = colors.ink3, maxLines = 1, style = SummaryLineStyle)
                RollingNumber(text = tpmText, style = SummaryLiveValueStyle, color = colors.ink2)
            }
        }
    }
}

/**
 * 「管理」下的统计行：不显示消耗与 RPM / TPM（它们只对消费日志有意义），改为当前查询下成功 / 失败条数，
 * 失败数大于 0 时用 crit。管理员没有全站审计权限而退回本人记录时，追加「仅显示我的记录」。
 */
@Composable
private fun AuditSummaryBar(
    total: Long,
    failureCount: Long?,
    result: AuditResult,
    selfOnly: Boolean,
    matchHint: String?,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val failures = failureCount?.coerceIn(0L, total)
    val successText = remember(total, failures) { failures?.let { formatNumber(total - it) } ?: "—" }
    val failureText = remember(failures) { failures?.let { formatNumber(it) } ?: "—" }
    val showSuccess = result != AuditResult.Failure
    val showFailure = result != AuditResult.Success
    val failureColor = if ((failures ?: 0L) > 0L) colors.crit else colors.ink
    val notes = remember(selfOnly, matchHint) {
        listOfNotNull(if (selfOnly) "仅显示我的记录" else null, matchHint)
    }
    val accessibilityText = remember(showSuccess, showFailure, successText, failureText, notes) {
        buildList {
            if (showSuccess) add("成功 $successText 条")
            if (showFailure) add("失败 $failureText 条")
            addAll(notes)
        }.joinToString("，")
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 28.dp)
            .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 6.dp)
            .clearAndSetSemantics { contentDescription = accessibilityText },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RollingOrEllipsized(
            rolling = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showSuccess) {
                        Text(text = "成功 ", color = colors.ink2, maxLines = 1, style = SummaryLineStyle)
                        RollingNumber(text = successText, style = SummaryStrongStyle, color = colors.ink)
                    }
                    if (showSuccess && showFailure) {
                        Text(text = " · ", color = colors.ink2, maxLines = 1, style = SummaryLineStyle)
                    }
                    if (showFailure) {
                        Text(text = "失败 ", color = colors.ink2, maxLines = 1, style = SummaryLineStyle)
                        RollingNumber(text = failureText, style = SummaryStrongStyle, color = failureColor)
                    }
                    notes.forEach { note ->
                        Text(text = " · $note", color = colors.ink3, maxLines = 1, style = SummaryLineStyle)
                    }
                }
            },
            static = {
                val summary = remember(showSuccess, showFailure, successText, failureText, failureColor, notes, colors) {
                    buildAnnotatedString {
                        if (showSuccess) {
                            append("成功 ")
                            withStyle(SpanStyle(color = colors.ink, fontWeight = FontWeight.SemiBold)) { append(successText) }
                        }
                        if (showSuccess && showFailure) append(" · ")
                        if (showFailure) {
                            append("失败 ")
                            withStyle(SpanStyle(color = failureColor, fontWeight = FontWeight.SemiBold)) { append(failureText) }
                        }
                        notes.forEach { note -> withStyle(SpanStyle(color = colors.ink3)) { append(" · $note") } }
                    }
                }
                Text(text = summary, color = colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, style = SummaryLineStyle)
            },
        )
    }
}

/**
 * 旧版服务端「管理」（普通日志 `type = 3`，登录 `type = 7`）的统计行：这类记录没有消耗，RPM / TPM 与它无关，
 * 这些数字一概不显示；只说明这是旧版服务端日志里的哪类记录（所以没有结果筛选），有搜索时追加匹配方式。
 * 条数在筛选条最右端。
 */
@Composable
private fun LegacyManageSummaryBar(
    login: Boolean,
    matchHint: String?,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val text = remember(login, matchHint) {
        listOfNotNull(if (login) LEGACY_LOGIN_NOTE else LEGACY_MANAGE_NOTE, matchHint).joinToString(" · ")
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 28.dp)
            .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 6.dp)
            .clearAndSetSemantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = text, color = colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis, style = SummaryLineStyle)
    }
}

private const val LEGACY_MANAGE_NOTE = "旧版服务端 · 管理与安全操作记录"
private const val LEGACY_LOGIN_NOTE = "旧版服务端 · 登录记录"

/** 按 [static] 的完整宽度判断：放得下就显示可滚动数字的 [rolling]，放不下改用末尾省略的 [static]。 */
@Composable
private fun RollingOrEllipsized(
    rolling: @Composable () -> Unit,
    static: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        content = {
            rolling()
            static()
        },
        modifier = modifier.clipToBounds(),
    ) { measurables, constraints ->
        val (rollingMeasurable, staticMeasurable) = measurables
        val loose = constraints.copy(minWidth = 0)
        if (staticMeasurable.maxIntrinsicWidth(Constraints.Infinity) <= constraints.maxWidth) {
            val row = rollingMeasurable.measure(loose.copy(maxWidth = Constraints.Infinity))
            layout(minOf(row.width, constraints.maxWidth), row.height) { row.place(0, 0) }
        } else {
            val text = staticMeasurable.measure(loose)
            layout(text.width, text.height) { text.place(0, 0) }
        }
    }
}
