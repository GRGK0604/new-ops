package com.newapi.ops.ui.logs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.AuditResult
import com.newapi.ops.data.model.LogType
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.ActiveConditionRow
import com.newapi.ops.ui.components.AppSnackbarHost
import com.newapi.ops.ui.components.DrawerMenuButton
import com.newapi.ops.ui.components.FilterCondition
import com.newapi.ops.ui.components.FloatingBarScreen
import com.newapi.ops.ui.components.LoadMoreTrigger
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.ScrollToTopOnChange
import com.newapi.ops.ui.components.TimeRangePickerHost
import com.newapi.ops.ui.components.TimeRangeStripState
import com.newapi.ops.ui.components.TopBarIconButton
import com.newapi.ops.ui.components.TopBarSearchConfig
import com.newapi.ops.ui.components.rememberTimeRangeStripState
import com.newapi.ops.ui.theme.AppTheme

@OptIn(ExperimentalFoundationApi::class)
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
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()

    val cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 0.5f, behindFraction = 0.25f) }
    val listState = rememberLazyListState(cacheWindow = cacheWindow)
    val siteStatus = statuses[session.siteId]

    val rangeStrip = rememberTimeRangeStripState()
    var showFilterSheet by remember { mutableStateOf(false) }
    var showAuditFilterSheet by remember { mutableStateOf(false) }

    // Back priority chain: time range options (highest; the strip registers its own handler when the top bar
    // composes, after this one) > search
    BackHandler(enabled = uiState.isSearching) {
        viewModel.setSearching(false)
    }

    LaunchedEffect(rangeStrip.expanded) {
        onBlockDrawerGesture(rangeStrip.expanded)
    }

    PendingLogFilterEffect(viewModel)

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)

    ScrollOnFilterChange(listState, uiState)

    // 100 rows a page take longer to fetch: start the next page about two screens before the end.
    LoadMoreTrigger(listState, uiState.paging, viewModel::loadNextPage, buffer = 20)

    LogsContent(
        uiState, viewModel, listState, siteStatus, rangeStrip, snackbarHostState, showSnackbarHost,
        modifier, onOpenDrawer, onOpenDetail, onOpenAuditDetail,
    ) {
        if (uiState.auditMode) showAuditFilterSheet = true else showFilterSheet = true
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
private fun PendingLogFilterEffect(viewModel: LogsViewModel) {
    val pendingFilter by viewModel.pendingLogFilter.collectAsStateWithLifecycle()
    LaunchedEffect(pendingFilter?.id) {
        val req = pendingFilter
        if (req != null) {
            viewModel.applyPendingFilter(req)
        } else {
            viewModel.ensureLoaded()
        }
    }
}

@Composable
private fun ScrollOnFilterChange(listState: LazyListState, uiState: LogsState) {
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
}

private fun logSearch(uiState: LogsState, viewModel: LogsViewModel, rangeStrip: TimeRangeStripState): TopBarSearchConfig? {
    return if (!uiState.canSearch) null else TopBarSearchConfig(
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
    )
}

@Composable
private fun LogsContent(
    uiState: LogsState,
    viewModel: LogsViewModel,
    listState: LazyListState,
    siteStatus: SiteStatus?,
    rangeStrip: TimeRangeStripState,
    snackbarHostState: SnackbarHostState,
    showSnackbarHost: Boolean,
    modifier: Modifier,
    onOpenDrawer: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenAuditDetail: (String) -> Unit,
    onShowFilter: () -> Unit,
) {
    val colors = AppTheme.colors
    FloatingBarScreen(
        title = "日志",
        listState = listState,
        navigationIcon = { DrawerMenuButton(onOpenDrawer) },
        // 旧版服务端的「管理」下，普通用户没有可搜的字段（见 [LogsState.canSearch]）。
        search = logSearch(uiState, viewModel, rangeStrip),
        actions = {
            TopBarIconButton(
                icon = Icons.Outlined.Tune,
                contentDescription = when {
                    uiState.legacyManageMode -> "筛选管理日志"
                    uiState.auditMode -> "筛选审计日志"
                    else -> "筛选日志"
                },
                badgeColor = if (uiState.hasExtraFilters) colors.primary else null,
                onClick = onShowFilter,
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
        LogList(
            uiState,
            viewModel,
            listState,
            siteStatus,
            rangeStrip,
            topContentPadding,
            onOpenDetail,
            onOpenAuditDetail,
        )
    }
}
