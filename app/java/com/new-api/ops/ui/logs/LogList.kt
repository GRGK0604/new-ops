package com.newapi.ops.ui.logs

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.model.AuditCategory
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.EmptyState
import com.newapi.ops.ui.components.ListEnterAnimation
import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.PagingCacheWindow
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SectionHeader
import com.newapi.ops.ui.components.SkeletonList
import com.newapi.ops.ui.components.TimeRangeStripState
import com.newapi.ops.ui.components.animateListItem
import com.newapi.ops.ui.components.pagingFooter
import com.newapi.ops.ui.components.staggerIn

private fun LazyListScope.logSummary(
    uiState: LogsState,
    viewModel: LogsViewModel,
    siteStatus: SiteStatus?,
    rangeStrip: TimeRangeStripState,
    listEnter: ListEnterAnimation?,
) {
    val isEmpty = uiState.isListEmpty
    val hasAnyFilter = uiState.hasAnyFilter
    val showingAudit = uiState.showingAudit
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
}

private fun LazyListScope.auditSections(
    uiState: LogsState,
    viewModel: LogsViewModel,
    listEnter: ListEnterAnimation?,
    onOpenAuditDetail: (String) -> Unit,
) {
    var rowOffset = 0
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

private fun LazyListScope.usageSections(
    uiState: LogsState,
    viewModel: LogsViewModel,
    listEnter: ListEnterAnimation?,
    promptPainter: Painter,
    completionPainter: Painter,
    cachePainter: Painter,
    onOpenDetail: (String) -> Unit,
) {
    var rowOffset = 0
    uiState.sections.forEach { section ->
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
}

@Composable
internal fun LogList(
    uiState: LogsState,
    viewModel: LogsViewModel,
    listState: LazyListState,
    siteStatus: SiteStatus?,
    rangeStrip: TimeRangeStripState,
    topContentPadding: Dp,
    onOpenDetail: (String) -> Unit,
    onOpenAuditDetail: (String) -> Unit,
) {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val promptPainter = rememberVectorPainter(Icons.Rounded.ArrowUpward)
    val completionPainter = rememberVectorPainter(Icons.Rounded.ArrowDownward)
    val cachePainter = rememberVectorPainter(Icons.Outlined.Schedule)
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
        LazyColumn(
            state = listState,
            cacheWindow = PagingCacheWindow,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = topContentPadding, bottom = 28.dp + navBarBottom),
        ) {
            logSummary(uiState, viewModel, siteStatus, rangeStrip, listEnter)

            // Row offset for staggerIn, computed from the same sections this builder iterates.
            if (uiState.showingAudit) {
                auditSections(uiState, viewModel, listEnter, onOpenAuditDetail)
            } else {
                usageSections(
                    uiState,
                    viewModel,
                    listEnter,
                    promptPainter,
                    completionPainter,
                    cachePainter,
                    onOpenDetail,
                )
            }

            if (!uiState.isListEmpty) {
                pagingFooter(
                    paging = uiState.paging,
                    onRetry = { viewModel.loadNextPage(retry = true) },
                )
            }
        }
    }
}
