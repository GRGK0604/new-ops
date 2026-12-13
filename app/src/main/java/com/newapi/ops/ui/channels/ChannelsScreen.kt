package com.newapi.ops.ui.channels

import com.newapi.ops.ui.components.rememberLastNonNull
import com.newapi.ops.ui.components.RollingNumber
import com.newapi.ops.ui.components.SkeletonTrailing
import com.newapi.ops.ui.components.SkeletonList
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.ChannelTypes
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppFab
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.AppSnackbarHost
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.DrawerMenuButton
import com.newapi.ops.ui.components.EmptyState
import com.newapi.ops.ui.components.ActiveConditionRow
import com.newapi.ops.ui.components.ExpandableFilterStrip
import com.newapi.ops.ui.components.FilterCondition
import com.newapi.ops.ui.components.FilterPillGroup
import com.newapi.ops.ui.components.FloatingBarScreen
import com.newapi.ops.ui.components.LoadMoreTrigger
import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.LocalMenuBleed
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.RadioDot
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SelectableChip
import com.newapi.ops.ui.components.SelectionAction
import com.newapi.ops.ui.components.SelectionActionBar
import com.newapi.ops.ui.components.StatusSelectSlot
import com.newapi.ops.ui.components.flashBackground
import com.newapi.ops.ui.components.rememberSelectProgress
import com.newapi.ops.ui.components.SelectionTopBar
import com.newapi.ops.ui.components.TopBarIconButton
import com.newapi.ops.ui.components.TopBarSearchConfig
import com.newapi.ops.ui.components.bleedHorizontally
import com.newapi.ops.ui.components.pagingFooter
import com.newapi.ops.ui.components.animateListItem
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.LabelMediumTabularStyle
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.util.formatRatio
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    val currentSite by viewModel.currentSite.collectAsStateWithLifecycle()
    val channelRevision by viewModel.channelRevision.collectAsStateWithLifecycle()
    val pendingChannelGroup by viewModel.pendingChannelGroup.collectAsStateWithLifecycle()

    val colors = AppTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 0.5f, behindFraction = 0.25f) }
    val listState = rememberLazyListState(cacheWindow = cacheWindow)
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var showSortSheet by remember { mutableStateOf(false) }
    // 打开时冻结目标：应用后多选会被清空，弹层仍要完整播完下滑；确认弹窗显示的数量就是提交的对象。
    var bulkGroupTargets by remember { mutableStateOf<List<Channel>?>(null) }
    var batchDeleteTargets by remember { mutableStateOf<Set<Long>?>(null) }
    var showDeleteDisabledConfirm by remember { mutableStateOf(false) }
    var groupExpanded by remember { mutableStateOf(false) }
    var groupCollapseJob by remember { mutableStateOf<Job?>(null) }

    // Back priority chain: fexp (highest, registered last) > selection > search
    BackHandler(enabled = uiState.isSearching) {
        viewModel.setSearching(false)
    }
    BackHandler(enabled = uiState.isSelecting) {
        viewModel.clearSelection()
    }
    BackHandler(enabled = groupExpanded) {
        groupCollapseJob?.cancel()
        groupExpanded = false
    }

    LaunchedEffect(uiState.isSelecting, groupExpanded) {
        onBlockDrawerGesture(uiState.isSelecting || groupExpanded)
    }

    LaunchedEffect(channelRevision, pendingChannelGroup?.id) {
        val pending = pendingChannelGroup
        if (pending != null) {
            viewModel.applyPendingGroupFilter(pending)
        } else {
            viewModel.onRevision(channelRevision)
        }
    }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage, viewModel::onMessageAction)
    LoadMoreTrigger(listState, uiState.paging, viewModel::loadNextPage)

    val knownGroups = remember(uiState.groups, uiState.channels) { viewModel.allKnownGroups() }
    val selectProgress = rememberSelectProgress(uiState.isSelecting)
    val longPressHintSeen by container.uiPreferences.longPressHintSeen.collectAsStateWithLifecycle()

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
        search = TopBarSearchConfig(
            isSearching = uiState.isSearching,
            query = uiState.query,
            placeholder = "搜索名称、ID、类型、模型",
            onOpen = { viewModel.setSearching(true) },
            onClose = { viewModel.setSearching(false) },
            onQueryChange = viewModel::updateQuery,
            onSearch = viewModel::submitSearch,
        ),
        actions = {
            TopBarIconButton(
                icon = Icons.Outlined.Tune,
                contentDescription = "排序与筛选",
                badgeColor = if (uiState.hasNonDefaultSortOrType) colors.primary else null,
                onClick = { showSortSheet = true },
            )
        },
        filters = {
            Column {
                ChannelFilterStrip(
                    groups = knownGroups,
                    selectedGroup = uiState.selectedGroup,
                    groupExpanded = groupExpanded,
                    onToggleGroupExpand = {
                        groupCollapseJob?.cancel()
                        groupExpanded = !groupExpanded
                    },
                    onSelectGroup = { grp ->
                        viewModel.setGroupFilter(grp)
                        groupCollapseJob?.cancel()
                        groupCollapseJob = scope.launch {
                            val dwell = Motion.effectiveDelay(context, Motion.FexpPickDwell)
                            if (dwell > 0L) delay(dwell)
                            groupExpanded = false
                        }
                    },
                    statusFilter = uiState.statusFilter,
                    statusCounts = uiState.statusCounts,
                    onSelectStatus = viewModel::setStatusFilter,
                )
                val selectedType = uiState.selectedType
                val conditions = remember(selectedType, viewModel) {
                    if (selectedType == null) {
                        emptyList()
                    } else {
                        listOf(FilterCondition("type", "类型", ChannelTypes.nameOf(selectedType)) { viewModel.setTypeFilter(null) })
                    }
                }
                ActiveConditionRow(conditions = conditions)
            }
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
                            bulkGroupTargets = viewModel.selectedChannels().takeIf { it.isNotEmpty() }
                        },
                        SelectionAction(Icons.Outlined.PowerSettingsNew, "启用") {
                            viewModel.batchSetStatus(Channel.STATUS_ENABLED)
                        },
                        SelectionAction(Icons.Outlined.PowerSettingsNew, "禁用", danger = true) {
                            viewModel.batchSetStatus(Channel.STATUS_MANUAL_DISABLED)
                        },
                        SelectionAction(Icons.Outlined.Delete, "删除", danger = true) {
                            batchDeleteTargets = uiState.selectedIds
                        },
                    ),
                )
            }
        },
        snackbarHost = if (showSnackbarHost) {
            { AppSnackbarHost(snackbarHostState, elevated = true) }
        } else {
            null
        },
        modifier = modifier,
    ) { topContentPadding ->
        val isDefaultFilter = uiState.query.isBlank() &&
            uiState.statusFilter == ChannelStatusFilter.All &&
            uiState.selectedGroup == null &&
            uiState.selectedType == null
        RefreshableContent(
            isLoading = uiState.paging.isLoading,
            isRefreshing = uiState.paging.isRefreshing,
            error = uiState.paging.error,
            isEmpty = uiState.channels.isEmpty(),
            onRefresh = viewModel::refresh,
            onRetry = { viewModel.reload(showSkeleton = true) },
            topContentPadding = topContentPadding,
            skeleton = { SkeletonList(trailing = SkeletonTrailing.Value, exit = it, modifier = Modifier.padding(top = 4.dp)) },
            emptyContent = {
                EmptyState(
                    title = "没有匹配的渠道",
                    description = if (uiState.query.isNotBlank()) "换个关键词试试" else "换个筛选条件或新建一个渠道",
                    actionLabel = if (isDefaultFilter) "新建渠道" else "重置筛选",
                    onAction = { if (isDefaultFilter) onCreateChannel() else viewModel.resetFilters() },
                )
            },
        ) {
            val listEnter = LocalListEnter.current
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = topContentPadding + 4.dp, bottom = 88.dp + navBarBottom),
            ) {
                        if (uiState.query.isNotBlank()) {
                            item(key = "search_summary", contentType = "summary") {
                                RollingNumber(
                                    text = "找到 ${uiState.paging.totalCount} 个渠道",
                                    color = colors.ink2,
                                    style = LabelMediumTabularStyle,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                                )
                            }
                        }

                        itemsIndexed(
                            items = uiState.items,
                            key = { _, it -> it.channel.id },
                            contentType = { _, _ -> "channel" },
                        ) { index, item ->
                            val channelId = item.channel.id
                            ChannelRow(
                                item = item,
                                isSelecting = uiState.isSelecting,
                                isSelected = channelId in uiState.selectedIds,
                                selectProgress = selectProgress,
                                onClick = {
                                    if (uiState.isSelecting) {
                                        viewModel.toggleSelection(channelId)
                                    } else {
                                        onOpenDetail(channelId)
                                    }
                                },
                                onLongClick = {
                                    if (!uiState.isSelecting) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        container.uiPreferences.markLongPressHintSeen()
                                        viewModel.startSelection(channelId)
                                    }
                                },
                                modifier = animateListItem().staggerIn(listEnter, index),
                            )
                        }

                        pagingFooter(
                            paging = uiState.paging,
                            onRetry = { viewModel.loadNextPage(retry = true) },
                            showLongPressHint = !longPressHintSeen && !uiState.isSelecting,
                        )
                    }
        }
    }

    if (showSortSheet) {
        ChannelSortFilterSheet(
            currentSort = uiState.sort,
            currentType = uiState.selectedType,
            typeCounts = uiState.typeCounts,
            enabledCount = uiState.enabledCount,
            groupCount = knownGroups.size,
            onSelectSort = viewModel::setSort,
            onApplyType = viewModel::setTypeFilter,
            onTestAllEnabled = viewModel::testAllEnabled,
            onCreateChannel = onCreateChannel,
            onManageGroups = onManageGroups,
            onDeleteDisabled = { showDeleteDisabledConfirm = true },
            onDismiss = { showSortSheet = false },
        )
    }

    bulkGroupTargets?.let { targets ->
        BulkGroupSheet(
            selectedChannels = targets,
            groups = knownGroups,
            onApply = { states -> viewModel.applyBulkGroups(targets, states) },
            onDismiss = { bulkGroupTargets = null },
        )
    }

    batchDeleteTargets?.let { targets ->
        ConfirmDialog(
            title = "删除 ${targets.size} 个渠道？",
            message = "所选渠道会被永久删除，正在使用它们的请求将切换到同模型的其他可用渠道。",
            confirmText = "删除",
            danger = true,
            onConfirm = {
                batchDeleteTargets = null
                viewModel.batchDelete(targets)
            },
            onDismiss = { batchDeleteTargets = null },
        )
    }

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
}

@Composable
private fun ChannelFilterStrip(
    groups: List<GroupInfo>,
    selectedGroup: String?,
    groupExpanded: Boolean,
    onToggleGroupExpand: () -> Unit,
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
        expanded = groupExpanded,
        onToggleExpand = onToggleGroupExpand,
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

