package com.newapi.ops.ui.channels

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.ChannelTypes
import com.newapi.ops.ui.components.ActiveConditionRow
import com.newapi.ops.ui.components.AppFab
import com.newapi.ops.ui.components.AppSnackbarHost
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.DrawerMenuButton
import com.newapi.ops.ui.components.EmptyState
import com.newapi.ops.ui.components.ExpandableFilterStrip
import com.newapi.ops.ui.components.ExpandableStripState
import com.newapi.ops.ui.components.FilterCondition
import com.newapi.ops.ui.components.FilterPillGroup
import com.newapi.ops.ui.components.FloatingBarScreen
import com.newapi.ops.ui.components.LoadMoreTrigger
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SelectionAction
import com.newapi.ops.ui.components.SelectionActionBar
import com.newapi.ops.ui.components.SelectionTopBar
import com.newapi.ops.ui.components.SkeletonList
import com.newapi.ops.ui.components.SkeletonTrailing
import com.newapi.ops.ui.components.TopBarIconButton
import com.newapi.ops.ui.components.TopBarSearchConfig
import com.newapi.ops.ui.components.rememberExpandableStripState
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChannelsScreen(
    container: AppContainer,
    session: SiteSession,
    snackbarHostState: SnackbarHostState,
    onOpenDrawer: () -> Unit,
    onBlockDrawerGesture: (Boolean) -> Unit,
    onOpenDetail: (Long) -> Unit,
    onCreateChannel: () -> Unit,
    onManageGroups: () -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val viewModel: ChannelsViewModel = viewModel(factory = ChannelsViewModel.factory(container, session))
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val channelRevision by viewModel.channelRevision.collectAsStateWithLifecycle()
    val pendingChannelGroup by viewModel.pendingChannelGroup.collectAsStateWithLifecycle()

    val cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 0.5f, behindFraction = 0.25f) }
    val listState = rememberLazyListState(cacheWindow = cacheWindow)

    var showSortSheet by remember { mutableStateOf(false) }
    // 打开时冻结目标：应用后多选会被清空，弹层仍要完整播完下滑；确认弹窗显示的数量就是提交的对象。
    var bulkGroupTargets by remember { mutableStateOf<List<Channel>?>(null) }
    var batchDeleteTargets by remember { mutableStateOf<Set<Long>?>(null) }
    val groupStrip = rememberExpandableStripState()

    // Back priority chain: group options (highest; the strip registers its own handler when the top bar composes,
    // after these) > selection > search
    BackHandler(enabled = uiState.isSearching) {
        viewModel.pages.search.close()
    }
    BackHandler(enabled = uiState.isSelecting) {
        viewModel.clearSelection()
    }

    LaunchedEffect(uiState.isSelecting, groupStrip.expanded) {
        onBlockDrawerGesture(uiState.isSelecting || groupStrip.expanded)
    }

    LaunchedEffect(channelRevision, pendingChannelGroup?.id) {
        val pending = pendingChannelGroup
        if (pending != null) {
            viewModel.pages.applyPendingGroupFilter(pending)
        } else {
            viewModel.pages.onRevision(channelRevision)
        }
    }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage, viewModel::onMessageAction)
    LoadMoreTrigger(listState, uiState.paging, viewModel.pages::loadNextPage)

    val knownGroups = remember(uiState.groups, uiState.channels) { viewModel.allKnownGroups() }

    ChannelContent(
        uiState, viewModel, container, listState, knownGroups, groupStrip, snackbarHostState, showSnackbarHost,
        modifier, onOpenDrawer, onOpenDetail, onCreateChannel,
        onShowSort = { showSortSheet = true },
        onBulkGroup = { bulkGroupTargets = viewModel.selectedChannels().takeIf { it.isNotEmpty() } },
        onDelete = { batchDeleteTargets = uiState.selectedIds },
    )

    ChannelSortSheet(uiState, viewModel, knownGroups, onCreateChannel, onManageGroups, showSortSheet) {
        showSortSheet = false
    }

    ChannelBatchDialogs(
        uiState, viewModel, knownGroups, bulkGroupTargets, batchDeleteTargets,
        onCloseGroups = { bulkGroupTargets = null },
        onCloseDelete = { batchDeleteTargets = null },
    )
}

@Composable
private fun ChannelFilterStrip(
    groups: List<GroupInfo>,
    selectedGroup: String?,
    groupStrip: ExpandableStripState,
    onSelectGroup: (String?) -> Unit,
    statusFilter: ChannelStatusFilter,
    statusCounts: List<Int>?,
    onSelectStatus: (ChannelStatusFilter) -> Unit,
) {
    val statusLabels = remember { ChannelStatusFilter.entries.map { it.label } }
    val groupOptions = remember(groups) { listOf("全部") + groups.map { it.name } }
    val selectedGroupIdx = remember(selectedGroup, groups) {
        if (selectedGroup == null) {
            0
        } else {
            val idx = groups.indexOfFirst { it.name == selectedGroup }
            if (idx >= 0) idx + 1 else 0
        }
    }

    ExpandableFilterStrip(
        state = groupStrip,
        expandedTitle = "分组",
        collapsedLabel = selectedGroup ?: "分组",
        isActive = selectedGroup != null,
        options = groupOptions,
        selectedOptionIndex = selectedGroupIdx,
        onOptionClick = { idx ->
            val picked = if (idx == 0) null else groups.getOrNull(idx - 1)?.name
            onSelectGroup(picked)
        },
    ) {
        FilterPillGroup(
            options = statusLabels,
            counts = statusCounts,
            selectedIndex = statusFilter.ordinal,
            onSelect = { onSelectStatus(ChannelStatusFilter.entries[it]) },
        )
    }
}

@Composable
private fun ChannelResults(
    uiState: ChannelsState,
    viewModel: ChannelsViewModel,
    container: AppContainer,
    listState: LazyListState,
    topContentPadding: Dp,
    onOpenDetail: (Long) -> Unit,
    onCreateChannel: () -> Unit,
) {
    val isDefaultFilter = uiState.query.isBlank() &&
        uiState.statusFilter == ChannelStatusFilter.All &&
        uiState.selectedGroup == null &&
        uiState.selectedType == null
    RefreshableContent(
        isLoading = uiState.paging.isLoading,
        isRefreshing = uiState.paging.isRefreshing,
        error = uiState.paging.error,
        isEmpty = uiState.channels.isEmpty(),
        onRefresh = viewModel.pages::refresh,
        onRetry = { viewModel.pages.reload(showSkeleton = true) },
        topContentPadding = topContentPadding,
        skeleton = { SkeletonList(trailing = SkeletonTrailing.Value, exit = it, modifier = Modifier.padding(top = 4.dp)) },
        emptyContent = {
            EmptyState(
                title = "没有匹配的渠道",
                description = if (uiState.query.isNotBlank()) "换个关键词试试" else "换个筛选条件或新建一个渠道",
                actionLabel = if (isDefaultFilter) "新建渠道" else "重置筛选",
                onAction = { if (isDefaultFilter) onCreateChannel() else viewModel.pages.resetFilters() },
            )
        },
    ) {
        ChannelList(uiState, viewModel, container, listState, topContentPadding, onOpenDetail)
    }
}

@Composable
private fun ChannelFilters(
    uiState: ChannelsState,
    viewModel: ChannelsViewModel,
    knownGroups: List<GroupInfo>,
    groupStrip: ExpandableStripState,
) {
    Column {
        ChannelFilterStrip(
            groups = knownGroups,
            selectedGroup = uiState.selectedGroup,
            groupStrip = groupStrip,
            onSelectGroup = { grp ->
                viewModel.pages.setGroupFilter(grp)
                groupStrip.collapseAfterPick()
            },
            statusFilter = uiState.statusFilter,
            statusCounts = uiState.statusCounts,
            onSelectStatus = viewModel.pages::setStatusFilter,
        )
        val selectedType = uiState.selectedType
        val conditions = remember(selectedType, viewModel) {
            if (selectedType == null) {
                emptyList()
            } else {
                listOf(FilterCondition("type", "类型", ChannelTypes.nameOf(selectedType)) { viewModel.pages.setTypeFilter(null) })
            }
        }
        ActiveConditionRow(conditions = conditions)
    }
}

@Composable
private fun ChannelBatchActions(
    uiState: ChannelsState,
    viewModel: ChannelsViewModel,
    onBulkGroup: () -> Unit,
    onDelete: () -> Unit,
) {
    AnimatedVisibility(
        visible = uiState.isSelecting,
        enter = slideInVertically(Motion.moveTween(Motion.Slow)) { it },
        exit = slideOutVertically(Motion.moveTween(Motion.Slow)) { it },
    ) {
        SelectionActionBar(
            enabled = !uiState.isBatchBusy && uiState.selectedIds.isNotEmpty(),
            actions = listOf(
                SelectionAction(Icons.Default.Bolt, "测速") {
                    viewModel.batchTestSelected()
                },
                SelectionAction(Icons.Outlined.Folder, "分组") {
                    onBulkGroup()
                },
                SelectionAction(Icons.Outlined.PowerSettingsNew, "启用") {
                    viewModel.batchSetStatus(Channel.STATUS_ENABLED)
                },
                SelectionAction(Icons.Outlined.PowerSettingsNew, "禁用", danger = true) {
                    viewModel.batchSetStatus(Channel.STATUS_MANUAL_DISABLED)
                },
                SelectionAction(Icons.Outlined.Delete, "删除", danger = true) {
                    onDelete()
                },
            ),
        )
    }
}

private fun channelSearch(uiState: ChannelsState, viewModel: ChannelsViewModel): TopBarSearchConfig {
    return TopBarSearchConfig(
        isSearching = uiState.isSearching,
        query = uiState.query,
        placeholder = "搜索名称、ID、类型、模型",
        onOpen = viewModel.pages.search::open,
        onClose = viewModel.pages.search::close,
        onQueryChange = viewModel.pages.search::change,
        onSearch = viewModel.pages.search::submit,
    )
}

@Composable
private fun ChannelContent(
    uiState: ChannelsState,
    viewModel: ChannelsViewModel,
    container: AppContainer,
    listState: LazyListState,
    knownGroups: List<GroupInfo>,
    groupStrip: ExpandableStripState,
    snackbarHostState: SnackbarHostState,
    showSnackbarHost: Boolean,
    modifier: Modifier,
    onOpenDrawer: () -> Unit,
    onOpenDetail: (Long) -> Unit,
    onCreateChannel: () -> Unit,
    onShowSort: () -> Unit,
    onBulkGroup: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = AppTheme.colors
    FloatingBarScreen(
        title = "渠道",
        listState = listState,
        navigationIcon = { DrawerMenuButton(onOpenDrawer) },
        isSelecting = uiState.isSelecting,
        selectionBar = {
            SelectionTopBar(
                selectedCount = uiState.selectedIds.size,
                onClose = viewModel::clearSelection,
                onSelectAll = viewModel::selectAllVisible,
            )
        },
        search = channelSearch(uiState, viewModel),
        actions = {
            TopBarIconButton(
                icon = Icons.Outlined.Tune,
                contentDescription = "排序与筛选",
                badgeColor = if (uiState.hasNonDefaultSortOrType) colors.primary else null,
                onClick = onShowSort,
            )
        },
        filters = {
            ChannelFilters(uiState, viewModel, knownGroups, groupStrip)
        },
        fab = { fabExpanded ->
            AppFab(
                text = "新建",
                contentDescription = "新建渠道",
                expanded = fabExpanded,
                visible = !uiState.isSelecting,
                onClick = onCreateChannel,
            )
        },
        bottomBar = {
            ChannelBatchActions(uiState, viewModel, onBulkGroup, onDelete)
        },
        snackbarHost = if (showSnackbarHost) {
            { AppSnackbarHost(snackbarHostState, elevated = true) }
        } else {
            null
        },
        modifier = modifier,
    ) { topContentPadding ->
        ChannelResults(
            uiState,
            viewModel,
            container,
            listState,
            topContentPadding,
            onOpenDetail,
            onCreateChannel,
        )
    }
}

@Composable
private fun ChannelSortSheet(
    uiState: ChannelsState,
    viewModel: ChannelsViewModel,
    knownGroups: List<GroupInfo>,
    onCreateChannel: () -> Unit,
    onManageGroups: () -> Unit,
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    var showDeleteDisabledConfirm by remember { mutableStateOf(false) }
    if (showDeleteDisabledConfirm) {
        ConfirmDialog(
            title = "清理已禁用渠道？",
            message = "将永久删除全部手动禁用与自动禁用的渠道，无法恢复。",
            confirmText = "清理",
            danger = true,
            onConfirm = {
                showDeleteDisabledConfirm = false
                viewModel.deleteAllDisabled()
            },
            onDismiss = { showDeleteDisabledConfirm = false },
        )
    }
    if (visible) {
        ChannelSortFilterSheet(
            currentSort = uiState.sort,
            currentType = uiState.selectedType,
            typeCounts = uiState.typeCounts,
            enabledCount = uiState.enabledCount,
            groupCount = knownGroups.size,
            onSelectSort = viewModel.pages::setSort,
            onApplyType = viewModel.pages::setTypeFilter,
            onTestAllEnabled = viewModel::testAllEnabled,
            onCreateChannel = onCreateChannel,
            onManageGroups = onManageGroups,
            onDeleteDisabled = { showDeleteDisabledConfirm = true },
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun ChannelBatchDialogs(
    uiState: ChannelsState,
    viewModel: ChannelsViewModel,
    knownGroups: List<GroupInfo>,
    bulkGroupTargets: List<Channel>?,
    batchDeleteTargets: Set<Long>?,
    onCloseGroups: () -> Unit,
    onCloseDelete: () -> Unit,
) {
    bulkGroupTargets?.let { targets ->
        BulkGroupSheet(
            selectedChannels = targets,
            groups = knownGroups,
            onApply = { states -> viewModel.applyBulkGroups(targets, states) },
            onDismiss = { onCloseGroups() },
        )
    }

    batchDeleteTargets?.let { targets ->
        ConfirmDialog(
            title = "删除 ${targets.size} 个渠道？",
            message = "所选渠道会被永久删除，正在使用它们的请求将切换到同模型的其他可用渠道。",
            confirmText = "删除",
            danger = true,
            onConfirm = {
                onCloseDelete()
                viewModel.batchDelete(targets)
            },
            onDismiss = { onCloseDelete() },
        )
    }
}
