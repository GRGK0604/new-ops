package com.newapi.ops.ui.components

import kotlinx.coroutines.flow.drop
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.EaseEmphasized
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.common.PagingState

@Composable
fun LoadMoreTrigger(
    listState: LazyListState,
    paging: PagingState,
    onLoadMore: () -> Unit,
    buffer: Int = 5,
) {
    val shouldLoadMore by remember(
        listState,
        paging.hasMore,
        paging.isLoading,
        paging.isRefreshing,
        paging.isLoadingMore,
        paging.loadMoreError,
    ) {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            paging.hasMore &&
                !paging.isLoading &&
                !paging.isRefreshing &&
                !paging.isLoadingMore &&
                paging.loadMoreError == null &&
                total > 0 &&
                lastVisible >= total - buffer
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onLoadMore()
    }
}

/**
 * 列表底部：翻页骨架 / 翻页出错重试 / 「已全部加载」。
 * 底部提示走 [animateFooterItem]：等旧行淡出后再位移，不会先跳到新位置、压在淡出中的旧行上。
 * [showLongPressHint] 只在用户还没长按过任何列表时为 true（见 `UiPreferences.longPressHintSeen`），多选中不显示。
 */
fun LazyListScope.pagingFooter(
    paging: PagingState,
    onRetry: () -> Unit,
    showLongPressHint: Boolean = false,
) {
    if (paging.isLoadingMore) {
        // 原型 `loaderHTML('more')`：翻页时底部放 3 行骨架，而不是转圈。
        item(key = "paging_loading", contentType = "paging_footer") {
            SkeletonList(count = 3, showHeader = false)
        }
    } else if (paging.loadMoreError != null) {
        item(key = "paging_error", contentType = "paging_footer") {
            LoadMoreErrorFooter(
                message = paging.loadMoreError,
                onRetry = onRetry,
                modifier = animateFooterItem().staggerIn(LocalListEnter.current, FooterEnterIndex),
            )
        }
    } else if (!paging.hasMore) {
        item(key = "paging_end", contentType = "paging_footer") {
            Text(
                text = if (showLongPressHint) "已全部加载 · 长按可多选" else "已全部加载",
                color = AppTheme.colors.ink3,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                modifier = animateFooterItem()
                    .staggerIn(LocalListEnter.current, FooterEnterIndex)
                    .fillMaxWidth()
                    .padding(vertical = 18.dp),
            )
        }
    }
}

/** 底部提示等旧行 t1 淡出完再移位，否则上移途中会压在正在淡出的旧行上。 */
private fun LazyItemScope.animateFooterItem(): Modifier =
    Modifier.animateItem(
        fadeInSpec = Motion.itemFadeIn,
        placementSpec = tween(Motion.Slow, delayMillis = Motion.Fast, easing = EaseEmphasized),
        fadeOutSpec = Motion.itemFadeOut,
    )

/** 底部提示排在首屏错峰的最后一格：等所有行（和对应的骨架行离场）都过去后再淡入。 */
private const val FooterEnterIndex = ListEnterAnimation.MaxStagger

/**
 * 查询条件 [key] 变化时把列表滚回顶部。只响应进入组合之后的变化：从详情页返回时页面重新进入组合，
 * 条件没变，就保留离开时的滚动位置（直接用 `LaunchedEffect(条件)` 会在每次进入组合时都触发一次）。
 */
@Composable
fun ScrollToTopOnChange(listState: LazyListState, key: Any) {
    val currentKey by rememberUpdatedState(key)
    LaunchedEffect(listState) {
        snapshotFlow { currentKey }.drop(1).collect {
            if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                listState.scrollToItem(0)
            }
        }
    }
}
