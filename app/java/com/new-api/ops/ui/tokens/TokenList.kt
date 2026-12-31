package com.newapi.ops.ui.tokens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newapi.ops.AppContainer
import com.newapi.ops.TokenHighlightRequest
import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.PagingCacheWindow
import com.newapi.ops.ui.components.RollingNumber
import com.newapi.ops.ui.components.animateListItem
import com.newapi.ops.ui.components.pagingFooter
import com.newapi.ops.ui.components.rememberSelectProgress
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.LabelMediumTabularStyle

@Composable
internal fun TokenList(
    uiState: TokensState,
    viewModel: TokensViewModel,
    container: AppContainer,
    listState: LazyListState,
    topContentPadding: Dp,
    highlight: TokenHighlightRequest?,
    onOpenDetail: (Long) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val selectProgress = rememberSelectProgress(uiState.isSelecting)
    val longPressHintSeen by container.uiPreferences.longPressHintSeen.collectAsStateWithLifecycle()
    val colors = AppTheme.colors
    val highlightedTokenId = highlight?.tokenId
    val listEnter = LocalListEnter.current
    LazyColumn(
        state = listState,
        cacheWindow = PagingCacheWindow,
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
