package com.newapi.ops.ui.admin.codes

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.Redemption
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.components.AppListRow
import com.newapi.ops.ui.components.AppSnackbarHost
import com.newapi.ops.ui.components.BackIconButton
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.EmptyState
import com.newapi.ops.ui.components.FilterChipRow
import com.newapi.ops.ui.components.FilterPillGroup
import com.newapi.ops.ui.components.FloatingBarScreen
import com.newapi.ops.ui.components.LoadMoreTrigger
import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SelectionAction
import com.newapi.ops.ui.components.SelectionActionBar
import com.newapi.ops.ui.components.SelectionTopBar
import com.newapi.ops.ui.components.SkeletonList
import com.newapi.ops.ui.components.StatusSelectSlot
import com.newapi.ops.ui.components.StickyBottomActionBar
import com.newapi.ops.ui.components.TopBarIconButton
import com.newapi.ops.ui.components.TopBarSearchConfig
import com.newapi.ops.ui.components.animateListItem
import com.newapi.ops.ui.components.pagingFooter
import com.newapi.ops.ui.components.rememberSelectProgress
import com.newapi.ops.ui.components.showCopiedMessage
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.tabular
import com.newapi.ops.util.copyToClipboard
import com.newapi.ops.util.formatExpiryUntil
import com.newapi.ops.util.formatQuota
import kotlinx.coroutines.launch

@Composable
fun RedemptionsScreen(
    container: AppContainer,
    session: SiteSession,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onOpenGeneratedResult: () -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
    viewModel: RedemptionsViewModel = viewModel(factory = RedemptionsViewModel.factory(container, session)),
) {
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val currentSite by viewModel.currentSite.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()

    val colors = AppTheme.colors
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val siteStatus = currentSite?.id?.let { statuses[it] }
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var showCreateSheet by remember { mutableStateOf(false) }
    var activeCode by remember { mutableStateOf<Redemption?>(null) }
    var codeToDelete by remember { mutableStateOf<Redemption?>(null) }
    var showCleanInvalidConfirm by remember { mutableStateOf(false) }
    var batchDeleteTargets by remember { mutableStateOf<Set<Long>?>(null) }

    BackHandler(enabled = uiState.isSearching) {
        viewModel.setSearching(false)
    }
    BackHandler(enabled = uiState.isSelecting) {
        viewModel.clearSelection()
    }

    // 生成成功后等「批量生成」弹层收完再推入结果页。
    LaunchedEffect(uiState.pendingPushResult, showCreateSheet) {
        if (uiState.pendingPushResult && uiState.generatedResult != null && !showCreateSheet) {
            viewModel.consumePushResult()
            onOpenGeneratedResult()
        }
    }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)
    LoadMoreTrigger(listState, uiState.paging, viewModel::loadNextPage)

    val statusLabels = remember { RedemptionStatusFilter.entries.map { it.label } }
    val selectProgress = rememberSelectProgress(uiState.isSelecting)
    val longPressHintSeen by container.uiPreferences.longPressHintSeen.collectAsStateWithLifecycle()

    FloatingBarScreen(
        title = "兑换码",
        listState = listState,
        navigationIcon = { BackIconButton(onBack) },
        isSubPage = true,
        isSelecting = uiState.isSelecting,
        selectionBar = {
            SelectionTopBar(
                selectedCount = uiState.selectedIds.size,
                onClose = viewModel::clearSelection,
                onSelectAll = viewModel::selectAllLoaded,
            )
        },
        search = TopBarSearchConfig(
            isSearching = uiState.isSearching,
            query = uiState.query,
            placeholder = "搜索兑换码 ID 或名称前缀",
            onOpen = { viewModel.setSearching(true) },
            onClose = { viewModel.setSearching(false) },
            onQueryChange = viewModel::updateQuery,
            onSearch = viewModel::submitSearch,
        ),
        actions = {
            TopBarIconButton(
                icon = Icons.Outlined.DeleteSweep,
                contentDescription = "清理失效兑换码",
                enabled = !uiState.isBatchBusy,
                onClick = { showCleanInvalidConfirm = true },
            )
        },
        filters = {
            FilterChipRow {
                FilterPillGroup(
                    options = statusLabels,
                    selectedIndex = uiState.statusFilter.ordinal,
                    onSelect = { idx -> viewModel.setStatusFilter(RedemptionStatusFilter.entries[idx]) },
                )
            }
        },
        bottomBar = {
            Box(modifier = Modifier.fillMaxWidth()) {
                AnimatedVisibility(
                    visible = !uiState.isSelecting,
                    enter = slideInVertically(Motion.moveTween(Motion.Slow)) { it },
                    exit = slideOutVertically(Motion.moveTween(Motion.Slow)) { it },
                ) {
                    StickyBottomActionBar(
                        text = "批量生成",
                        icon = Icons.Default.Add,
                        loading = false,
                        onClick = { showCreateSheet = true },
                    )
                }
                AnimatedVisibility(
                    visible = uiState.isSelecting,
                    enter = slideInVertically(Motion.moveTween(Motion.Slow)) { it },
                    exit = slideOutVertically(Motion.moveTween(Motion.Slow)) { it },
                ) {
                    SelectionActionBar(
                        enabled = !uiState.isBatchBusy && uiState.selectedIds.isNotEmpty(),
                        actions = listOf(
                            SelectionAction(
                                icon = Icons.Outlined.Delete,
                                label = "删除",
                                danger = true,
                                onClick = { batchDeleteTargets = uiState.selectedIds },
                            ),
                        ),
                    )
                }
            }
        },
        snackbarHost = if (showSnackbarHost) {
            { AppSnackbarHost(snackbarHostState, elevated = true) }
        } else {
            null
        },
        modifier = modifier,
    ) { topContentPadding ->
        RefreshableContent(
            isLoading = uiState.paging.isLoading,
            isRefreshing = uiState.paging.isRefreshing,
            error = uiState.paging.error,
            isEmpty = uiState.items.isEmpty(),
            onRefresh = viewModel::refresh,
            topContentPadding = topContentPadding,
            skeleton = { SkeletonList(exit = it, modifier = Modifier.padding(top = 4.dp)) },
            emptyContent = {
                EmptyState(
                    title = if (uiState.hasActiveFilters) "没有匹配的兑换码" else "暂无兑换码",
                    description = if (uiState.hasActiveFilters) "尝试切换状态或清空搜索词" else null,
                    actionLabel = if (uiState.hasActiveFilters) "重置筛选" else "批量生成",
                    onAction = if (uiState.hasActiveFilters) viewModel::resetFilters else ({ showCreateSheet = true }),
                )
            },
        ) {
            val listEnter = LocalListEnter.current
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = topContentPadding + 4.dp, bottom = 92.dp + navBarBottom),
            ) {
                item(key = "summary", contentType = "summary") {
                    Text(
                        text = "共 ${uiState.paging.totalCount} 个",
                        color = colors.ink3,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                }

                itemsIndexed(
                    items = uiState.items,
                    key = { _, it -> it.id },
                    contentType = { _, _ -> "code" },
                ) { index, item ->
                    val selected = item.id in uiState.selectedIds
                    val level = when {
                        item.isUnused() -> StatusLevel.Good
                        item.status == 2 -> StatusLevel.Off
                        item.isExpired() -> StatusLevel.Warn
                        else -> StatusLevel.None
                    }
                    AppListRow(
                        title = item.name.ifBlank { "未命名兑换码" },
                        idLabel = "#${item.id}",
                        subtitle = buildString {
                            append(item.maskedKey)
                            if (item.expiredTime > 0L) {
                                append(" · ")
                                append(formatExpiryUntil(item.expiredTime))
                            }
                        },
                        trailingPrimary = formatQuota(item.quota, siteStatus),
                        trailingPrimaryColor = if (item.isUnused()) colors.ink else colors.ink3,
                        trailingSecondary = item.statusLabel(),
                        selected = selected,
                        leading = {
                            StatusSelectSlot(
                                level = level,
                                selected = selected,
                                selectProgress = selectProgress,
                                modifier = Modifier.align(Alignment.Top),
                            )
                        },
                        onClick = {
                            if (uiState.isSelecting) {
                                viewModel.toggleSelection(item.id)
                            } else {
                                activeCode = item
                            }
                        },
                        onLongClick = {
                            if (!uiState.isSelecting) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                container.uiPreferences.markLongPressHintSeen()
                                viewModel.toggleSelection(item.id)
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

    activeCode?.let { code ->
        val latest = uiState.items.firstOrNull { it.id == code.id } ?: code
        RedemptionDetailSheet(
            item = latest,
            status = siteStatus,
            isToggling = latest.id in uiState.togglingIds,
            submitState = uiState.detailSheet,
            onCopy = {
                copyToClipboard(context, "兑换码", latest.key, sensitive = true)
                close()
                scope.launch { snackbarHostState.showCopiedMessage("已复制兑换码") }
            },
            onToggle = { viewModel.toggleStatus(latest) },
            onDelete = {
                close { codeToDelete = latest }
            },
            onDismiss = { activeCode = null },
        )
    }

    if (showCreateSheet) {
        CreateRedemptionSheet(
            status = siteStatus,
            submitState = uiState.createSheet,
            onClearServerError = viewModel::clearCreateError,
            onSubmit = viewModel::createCodes,
            onDismiss = { if (!uiState.isCreating) showCreateSheet = false },
        )
    }

    codeToDelete?.let { target ->
        ConfirmDialog(
            title = "删除兑换码？",
            message = "删除「${target.name}」(#${target.id}) 后无法恢复，且不能再用于充值。",
            confirmText = "删除",
            danger = true,
            onConfirm = {
                codeToDelete = null
                viewModel.deleteOne(target)
            },
            onDismiss = { codeToDelete = null },
        )
    }

    if (showCleanInvalidConfirm) {
        ConfirmDialog(
            title = "清理失效兑换码？",
            message = "将永久删除所有已使用、已禁用及已过期的兑换码，未使用的有效兑换码不受影响。",
            confirmText = "清理",
            danger = true,
            onConfirm = {
                showCleanInvalidConfirm = false
                viewModel.deleteInvalid()
            },
            onDismiss = { showCleanInvalidConfirm = false },
        )
    }

    batchDeleteTargets?.let { targets ->
        ConfirmDialog(
            title = "删除 ${targets.size} 个兑换码？",
            message = "删除后无法恢复，未使用的兑换码也将立即失效。",
            confirmText = "删除",
            danger = true,
            onConfirm = {
                batchDeleteTargets = null
                viewModel.batchDelete(targets)
            },
            onDismiss = { batchDeleteTargets = null },
        )
    }
}
