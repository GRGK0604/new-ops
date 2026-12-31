package com.newapi.ops.ui.channels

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
internal fun ChannelList(
    uiState: ChannelsState,
    viewModel: ChannelsViewModel,
    container: AppContainer,
    listState: LazyListState,
    topContentPadding: Dp,
    onOpenDetail: (Long) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val selectProgress = rememberSelectProgress(uiState.isSelecting)
    val longPressHintSeen by container.uiPreferences.longPressHintSeen.collectAsStateWithLifecycle()
    val colors = AppTheme.colors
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
                onTest = { viewModel.testChannel(channelId) },
                modifier = Modifier.animateListItem(this).staggerIn(listEnter, index),
            )
        }

        pagingFooter(
            paging = uiState.paging,
            onRetry = { viewModel.pages.loadNextPage(retry = true) },
            showLongPressHint = !longPressHintSeen && !uiState.isSelecting,
        )
    }
}
