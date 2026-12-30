package com.newapi.ops.ui.tokens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.TokenHighlightRequest
import com.newapi.ops.data.model.Token
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppFab
import com.newapi.ops.ui.components.AppSnackbarHost
import com.newapi.ops.ui.components.ClipboardEffect
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.DrawerMenuButton
import com.newapi.ops.ui.components.EmptyState
import com.newapi.ops.ui.components.FilterChipRow
import com.newapi.ops.ui.components.FilterPillGroup
import com.newapi.ops.ui.components.FloatingBarScreen
import com.newapi.ops.ui.components.LoadMoreTrigger
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.RadioDot
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.ScrollToTopOnChange
import com.newapi.ops.ui.components.SelectionAction
import com.newapi.ops.ui.components.SelectionActionBar
import com.newapi.ops.ui.components.SelectionTopBar
import com.newapi.ops.ui.components.SkeletonList
import com.newapi.ops.ui.components.SkeletonTrailing
import com.newapi.ops.ui.components.TopBarIconButton
import com.newapi.ops.ui.components.TopBarSearchConfig
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.AppTypography
import com.newapi.ops.ui.theme.Motion

internal val BadgeSmallSemiBoldStyle = AppTypography.labelSmall.copy(
    fontSize = 10.5.sp,
    fontWeight = FontWeight.SemiBold,
)

/** 计算高亮令牌在 LazyColumn 里的滚动目标索引（开启搜索时第 0 项是搜索汇总行）。 */
internal fun tokenHighlightScrollIndex(tokens: List<Token>, targetId: Long, hasSearchSummary: Boolean): Int? {
    val idx = tokens.indexOfFirst { it.id == targetId }
    if (idx < 0) return null
    return idx + if (hasSearchSummary) 1 else 0
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TokensScreen(
    container: AppContainer,
    session: SiteSession,
    snackbarHostState: SnackbarHostState,
    onOpenDrawer: () -> Unit,
    onBlockDrawerGesture: (Boolean) -> Unit,
    onOpenDetail: (Long) -> Unit,
    onCreateToken: () -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val viewModel: TokensViewModel = viewModel(factory = TokensViewModel.factory(container, session))
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val tokenRevision by viewModel.tokenRevision.collectAsStateWithLifecycle()
    val highlight by viewModel.tokenHighlight.collectAsStateWithLifecycle()
    val highlightedTokenId = highlight?.tokenId

    val cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 0.5f, behindFraction = 0.25f) }
    val listState = rememberLazyListState(cacheWindow = cacheWindow)

    var showSortSheet by remember { mutableStateOf(false) }
    // 确认弹窗打开时冻结目标集合：弹窗显示的数量就是执行时提交的对象。
    var batchDeleteTargets by remember { mutableStateOf<Set<Long>?>(null) }

    // Back priority chain: selection > search
    BackHandler(enabled = uiState.isSearching) {
        viewModel.search.close()
    }
    BackHandler(enabled = uiState.isSelecting) {
        viewModel.clearSelection()
    }

    LaunchedEffect(uiState.isSelecting) {
        onBlockDrawerGesture(uiState.isSelecting)
    }

    LaunchedEffect(tokenRevision) {
        viewModel.onRevision(tokenRevision)
    }

    ClipboardEffect(uiState.clipboardCopy, snackbarHostState, viewModel::clearClipboardCopy)
    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)

    TokenScrollEffects(uiState, listState, highlightedTokenId)

    LoadMoreTrigger(listState, uiState.paging, viewModel::loadNextPage)

    TokensContent(
        uiState, viewModel, container, listState, highlight, snackbarHostState, showSnackbarHost, modifier,
        onOpenDrawer, onOpenDetail, onCreateToken,
        onShowSort = { showSortSheet = true },
        onDelete = { batchDeleteTargets = uiState.selectedIds },
    )

    if (showSortSheet) {
        TokenSortSheet(uiState, viewModel) { showSortSheet = false }
    }

    batchDeleteTargets?.let { targets ->
        ConfirmDialog(
            title = "删除 ${targets.size} 个令牌？",
            message = "使用所选令牌的应用将立即无法调用接口，且无法撤销。",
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

fun tokenStatusLevel(
    token: Token,
    nowSec: Long = System.currentTimeMillis() / 1000L,
): StatusLevel = when {
    token.isEffectivelyExpired(nowSec) || token.isEffectivelyExhausted(nowSec) -> StatusLevel.Crit
    token.isDisabled -> StatusLevel.Off
    token.needsAttention(nowSec) -> StatusLevel.Warn
    else -> StatusLevel.Good
}

@Composable
private fun TokenResults(
    uiState: TokensState,
    viewModel: TokensViewModel,
    container: AppContainer,
    listState: LazyListState,
    topContentPadding: Dp,
    highlight: TokenHighlightRequest?,
    onOpenDetail: (Long) -> Unit,
    onCreateToken: () -> Unit,
) {
    val isDefaultFilter = uiState.query.isBlank() && uiState.statusFilter == TokenStatusFilter.All
    RefreshableContent(
        isLoading = uiState.paging.isLoading,
        isRefreshing = uiState.paging.isRefreshing,
        error = uiState.paging.error,
        isEmpty = uiState.tokens.isEmpty(),
        onRefresh = viewModel::refresh,
        onRetry = { viewModel.reload(showSkeleton = true) },
        topContentPadding = topContentPadding,
        skeleton = { SkeletonList(trailing = SkeletonTrailing.ValueAndBar, exit = it, modifier = Modifier.padding(top = 4.dp)) },
        emptyContent = {
            EmptyState(
                title = if (isDefaultFilter) "还没有调用令牌" else "没有匹配的令牌",
                description = if (isDefaultFilter) "新建一个令牌来调用 API 模型" else "换个关键词或筛选条件试试",
                actionLabel = if (isDefaultFilter) "新建令牌" else "重置筛选",
                onAction = { if (isDefaultFilter) onCreateToken() else viewModel.resetFilters() },
            )
        },
    ) {
        TokenList(
            uiState,
            viewModel,
            container,
            listState,
            topContentPadding,
            highlight,
            onOpenDetail,
        )
    }
}

@Composable
private fun TokenBatchActions(uiState: TokensState, viewModel: TokensViewModel, onDelete: () -> Unit) {
    AnimatedVisibility(
        visible = uiState.isSelecting,
        enter = slideInVertically(Motion.moveTween(Motion.Slow)) { it },
        exit = slideOutVertically(Motion.moveTween(Motion.Slow)) { it },
    ) {
        SelectionActionBar(
            enabled = !uiState.isBatchBusy && uiState.selectedIds.isNotEmpty(),
            actions = listOf(
                SelectionAction(Icons.Outlined.PowerSettingsNew, "启用") {
                    viewModel.batchSetStatus(Token.STATUS_ENABLED)
                },
                SelectionAction(Icons.Outlined.PowerSettingsNew, "禁用") {
                    viewModel.batchSetStatus(Token.STATUS_DISABLED)
                },
                SelectionAction(Icons.Outlined.ContentCopy, "复制 Key", onClick = viewModel::batchCopyKeys),
                SelectionAction(Icons.Outlined.Delete, "删除", danger = true, onClick = onDelete),
            ),
        )
    }
}

private fun tokenSearch(uiState: TokensState, viewModel: TokensViewModel): TopBarSearchConfig {
    return TopBarSearchConfig(
        isSearching = uiState.isSearching,
        query = uiState.query,
        placeholder = "搜索名称或 Key",
        onOpen = viewModel.search::open,
        onClose = viewModel.search::close,
        onQueryChange = viewModel.search::change,
        onSearch = viewModel.search::submit,
    )
}

@Composable
private fun TokensContent(
    uiState: TokensState,
    viewModel: TokensViewModel,
    container: AppContainer,
    listState: LazyListState,
    highlight: TokenHighlightRequest?,
    snackbarHostState: SnackbarHostState,
    showSnackbarHost: Boolean,
    modifier: Modifier,
    onOpenDrawer: () -> Unit,
    onOpenDetail: (Long) -> Unit,
    onCreateToken: () -> Unit,
    onShowSort: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = AppTheme.colors
    FloatingBarScreen(
        title = "令牌",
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
        search = tokenSearch(uiState, viewModel),
        actions = {
            TopBarIconButton(
                icon = Icons.Outlined.Tune,
                contentDescription = "排序",
                badgeColor = if (uiState.hasNonDefaultSort) colors.primary else null,
                onClick = onShowSort,
            )
        },
        filters = {
            TokenStatusFilters(uiState, viewModel)
        },
        fab = { fabExpanded ->
            AppFab(
                text = "新建",
                contentDescription = "新建令牌",
                expanded = fabExpanded,
                visible = !uiState.isSelecting,
                onClick = onCreateToken,
            )
        },
        bottomBar = {
            TokenBatchActions(uiState, viewModel, onDelete)
        },
        snackbarHost = if (showSnackbarHost) {
            { AppSnackbarHost(snackbarHostState, elevated = true) }
        } else {
            null
        },
        modifier = modifier,
    ) { topContentPadding ->
        TokenResults(
            uiState,
            viewModel,
            container,
            listState,
            topContentPadding,
            highlight,
            onOpenDetail,
            onCreateToken,
        )
    }
}

@Composable
private fun TokenSortSheet(uiState: TokensState, viewModel: TokensViewModel, onDismiss: () -> Unit) {
    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "排序方式",
    ) {
        TokenSort.entries.forEach { option ->
            val selected = option == uiState.sort
            MenuRow(
                title = option.label,
                onClick = {
                    viewModel.setSort(option)
                    close()
                },
                trailing = {
                    RadioDot(selected = selected)
                },
            )
        }
    }
}

@Composable
private fun TokenScrollEffects(uiState: TokensState, listState: LazyListState, highlightedTokenId: Long?) {
    ScrollToTopOnChange(listState, listOf(uiState.sort, uiState.statusFilter, uiState.query))

    val hasSearchSummary = uiState.query.isNotBlank()
    LaunchedEffect(highlightedTokenId, uiState.tokens, hasSearchSummary) {
        val targetId = highlightedTokenId ?: return@LaunchedEffect
        val scrollIndex = tokenHighlightScrollIndex(uiState.tokens, targetId, hasSearchSummary)
        if (scrollIndex != null) {
            listState.scrollToItem(scrollIndex)
        }
    }
}

@Composable
private fun TokenStatusFilters(uiState: TokensState, viewModel: TokensViewModel) {
    val statusLabels = remember { TokenStatusFilter.entries.map { it.label } }
    FilterChipRow {
        FilterPillGroup(
            options = statusLabels,
            counts = uiState.statusCounts,
            selectedIndex = uiState.statusFilter.ordinal,
            onSelect = { viewModel.setStatusFilter(TokenStatusFilter.entries[it]) },
        )
    }
}
