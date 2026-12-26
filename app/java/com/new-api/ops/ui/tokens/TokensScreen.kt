package com.newapi.ops.ui.tokens

import com.newapi.ops.ui.components.RollingNumber
import com.newapi.ops.ui.components.ScrollToTopOnChange
import com.newapi.ops.ui.components.SkeletonTrailing
import com.newapi.ops.ui.components.SkeletonList
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.Token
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
import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.RadioDot
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SelectionAction
import com.newapi.ops.ui.components.SelectionActionBar
import com.newapi.ops.ui.components.StatusSelectSlot
import com.newapi.ops.ui.components.rememberSelectProgress
import com.newapi.ops.ui.components.SelectionTopBar
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.components.TopBarIconButton
import com.newapi.ops.ui.components.TopBarSearchConfig
import com.newapi.ops.ui.components.pagingFooter
import com.newapi.ops.ui.components.animateListItem
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.AppTypography
import com.newapi.ops.ui.theme.LabelMediumTabularStyle
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.RowValueStyle

private val BadgeSmallSemiBoldStyle = AppTypography.labelSmall.copy(
    fontSize = 10.5.sp,
    fontWeight = FontWeight.SemiBold,
)

/** 计算高亮令牌在 LazyColumn 里的滚动目标索引（开启搜索时第 0 项是搜索汇总行）。 */
internal fun tokenHighlightScrollIndex(tokens: List<Token>, targetId: Long, hasSearchSummary: Boolean): Int? {
    val idx = tokens.indexOfFirst { it.id == targetId }
    if (idx < 0) return null
    return idx + if (hasSearchSummary) 1 else 0
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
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

    val colors = AppTheme.colors
    val haptic = LocalHapticFeedback.current
    val cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 0.5f, behindFraction = 0.25f) }
    val listState = rememberLazyListState(cacheWindow = cacheWindow)
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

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

    ScrollToTopOnChange(listState, listOf(uiState.sort, uiState.statusFilter, uiState.query))

    val hasSearchSummary = uiState.query.isNotBlank()
    LaunchedEffect(highlightedTokenId, uiState.tokens, hasSearchSummary) {
        val targetId = highlightedTokenId ?: return@LaunchedEffect
        val scrollIndex = tokenHighlightScrollIndex(uiState.tokens, targetId, hasSearchSummary)
        if (scrollIndex != null) {
            listState.scrollToItem(scrollIndex)
        }
    }

    LoadMoreTrigger(listState, uiState.paging, viewModel::loadNextPage)

    val statusLabels = remember { TokenStatusFilter.entries.map { it.label } }
    val selectProgress = rememberSelectProgress(uiState.isSelecting)
    val longPressHintSeen by container.uiPreferences.longPressHintSeen.collectAsStateWithLifecycle()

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
        search = TopBarSearchConfig(
            isSearching = uiState.isSearching,
            query = uiState.query,
            placeholder = "搜索名称或 Key",
            onOpen = viewModel.search::open,
            onClose = viewModel.search::close,
            onQueryChange = viewModel.search::change,
            onSearch = viewModel.search::submit,
        ),
        actions = {
            TopBarIconButton(
                icon = Icons.Outlined.Tune,
                contentDescription = "排序",
                badgeColor = if (uiState.hasNonDefaultSort) colors.primary else null,
                onClick = { showSortSheet = true },
            )
        },
        filters = {
            FilterChipRow {
                FilterPillGroup(
                    options = statusLabels,
                    counts = uiState.statusCounts,
                    selectedIndex = uiState.statusFilter.ordinal,
                    onSelect = { viewModel.setStatusFilter(TokenStatusFilter.entries[it]) },
                )
            }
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
                        SelectionAction(Icons.Outlined.Delete, "删除", danger = true, onClick = { batchDeleteTargets = uiState.selectedIds }),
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
            val listEnter = LocalListEnter.current
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = topContentPadding + 4.dp, bottom = 88.dp + navBarBottom),
            ) {
                        if (uiState.query.isNotBlank()) {
                            item(key = "search_summary", contentType = "summary") {
                                RollingNumber(
                                    // 不筛状态时用服务端总命中数，不随翻页跳变；筛了本地状态时服务端总数不适用，仍用已筛出的条数。
                                    text = if (uiState.statusFilter == TokenStatusFilter.All) {
                                        "找到 ${uiState.paging.totalCount} 个令牌"
                                    } else {
                                        "找到 ${uiState.tokens.size} 个令牌"
                                    },
                                    color = colors.ink2,
                                    style = LabelMediumTabularStyle,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                                )
                            }
                        }

                        itemsIndexed(
                            items = uiState.items,
                            key = { _, it -> it.token.id },
                            contentType = { _, _ -> "token" },
                        ) { index, item ->
                            val tokenId = item.token.id
                            TokenRow(
                                item = item,
                                isHighlighted = highlightedTokenId == tokenId,
                                isSelecting = uiState.isSelecting,
                                isSelected = tokenId in uiState.selectedIds,
                                selectProgress = selectProgress,
                                onClick = {
                                    val shownHighlight = highlight
                                    if (shownHighlight != null && shownHighlight.tokenId == tokenId) {
                                        viewModel.clearHighlight(shownHighlight.id)
                                    }
                                    if (uiState.isSelecting) {
                                        viewModel.toggleSelection(tokenId)
                                    } else {
                                        onOpenDetail(tokenId)
                                    }
                                },
                                onLongClick = {
                                    if (!uiState.isSelecting) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        container.uiPreferences.markLongPressHintSeen()
                                        viewModel.startSelection(tokenId)
                                    }
                                },
                                modifier = Modifier.animateListItem(this).staggerIn(listEnter, index),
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
        AppBottomSheet(
            onDismissRequest = { showSortSheet = false },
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TokenRow(
    item: TokenListItem,
    isHighlighted: Boolean,
    isSelecting: Boolean,
    isSelected: Boolean,
    selectProgress: () -> Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val rowBg = if (isSelecting || isHighlighted) {
        animateColorAsState(
            targetValue = when {
                isSelected -> colors.primarySoft
                isHighlighted -> colors.primarySoft.copy(alpha = 0.55f)
                else -> colors.primarySoft.copy(alpha = 0f)
            },
            animationSpec = Motion.standardTween(Motion.Medium),
            label = "tk_row_bg",
        ).value
    } else {
        Color.Transparent
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .defaultMinSize(minHeight = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(rowBg)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .clearAndSetSemantics {
                contentDescription = item.accessibilityText
                role = if (isSelecting) Role.Checkbox else Role.Button
                if (isSelecting) {
                    selected = isSelected
                }
                onClick(label = if (isSelecting) "选择令牌" else "查看令牌详情") { onClick(); true }
                if (!isSelecting) {
                    onLongClick(label = "进入多选") { onLongClick(); true }
                }
            }
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusSelectSlot(
            level = item.level,
            selected = isSelected,
            selectProgress = selectProgress,
            modifier = Modifier.align(Alignment.Top),
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.displayName,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isHighlighted) {
                    Text(
                        text = "新建",
                        color = colors.onPrimarySoft,
                        style = BadgeSmallSemiBoldStyle,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.primarySoft)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }

            Text(
                text = item.subtitleText,
                color = colors.ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Column(
            modifier = Modifier.widthIn(min = 56.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                text = item.quotaText,
                color = if (item.isZeroQuota) colors.crit else colors.ink,
                maxLines = 1,
                textAlign = TextAlign.End,
                style = RowValueStyle,
            )
            val fraction = item.usedFraction
            if (fraction != null) {
                val barColor = when (item.level) {
                    StatusLevel.Crit -> colors.crit
                    StatusLevel.Warn -> colors.warn
                    else -> colors.ink3
                }
                val trackColor = colors.bg3
                Box(
                    modifier = Modifier
                        .padding(vertical = 6.dp)
                        .size(width = 56.dp, height = 3.dp)
                        .drawBehind {
                            val r = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                            drawRoundRect(color = trackColor, cornerRadius = r)
                            val fillW = (size.width * fraction.coerceIn(0f, 1f))
                            if (fillW > 0f) {
                                drawRoundRect(
                                    color = barColor,
                                    size = Size(fillW, size.height),
                                    cornerRadius = r,
                                )
                            }
                        },
                )
            }
        }
    }
}


