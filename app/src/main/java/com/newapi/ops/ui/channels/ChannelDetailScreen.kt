package com.newapi.ops.ui.channels

import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SkeletonDetail
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.staggerIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.CompactPillButton
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.DetailButtonRow
import com.newapi.ops.ui.components.DetailCaption
import com.newapi.ops.ui.components.DetailHeader
import com.newapi.ops.ui.components.DetailKeyValueRow
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.ModelTagFlow
import com.newapi.ops.ui.components.NoteBox
import com.newapi.ops.ui.components.PillButton
import com.newapi.ops.ui.components.SubBarIconButton
import com.newapi.ops.ui.components.flashBackground
import com.newapi.ops.ui.components.rememberIsScrolled
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.TagMonoStyle
import com.newapi.ops.util.formatLatency
import com.newapi.ops.util.formatQuota
import com.newapi.ops.util.formatRelativeTime
import com.newapi.ops.util.formatUsd

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChannelDetailScreen(
    container: AppContainer,
    session: SiteSession,
    channelId: Long,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    onOpenChannel: (Long) -> Unit,
    onViewLogs: (Long) -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
    onShowMessage: (String) -> Unit = {},
) {
    val viewModel: ChannelDetailViewModel = viewModel(
        key = "channel_detail_$channelId",
        factory = ChannelDetailViewModel.factory(container, session, channelId),
    )
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val currentSite by viewModel.currentSite.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()
    val channelRevision by viewModel.channelRevision.collectAsStateWithLifecycle()

    val colors = AppTheme.colors
    val listState = rememberLazyListState()
    val scrolled = listState.rememberIsScrolled()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val siteStatus = currentSite?.id?.let { statuses[it] }

    var showMoreSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(channelRevision) {
        viewModel.onRevisionChanged(channelRevision)
    }

    LaunchedEffect(uiState.deleted) {
        if (uiState.deleted) {
            val ch = uiState.channel
            val label = ch?.let { "已删除渠道 #${it.id} ${it.name}" } ?: "已删除渠道 #$channelId"
            onShowMessage(label)
            onBack()
        }
    }

    LaunchedEffect(uiState.copiedChannelId) {
        val copiedId = uiState.copiedChannelId ?: return@LaunchedEffect
        val msg = "已复制为渠道 #$copiedId"
        viewModel.consumeCopiedId()
        uiState.message?.id?.let { viewModel.clearMessage(it) }
        onShowMessage(msg)
        onOpenChannel(copiedId)
    }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage, viewModel::onMessageAction)

    SubPageScaffold(
        title = "渠道详情",
        modifier = modifier,
        onBack = onBack,
        scrolled = scrolled,
        snackbarHostState = snackbarHostState,
        showSnackbarHost = showSnackbarHost,
        actions = {
            if (uiState.channel != null) {
                SubBarIconButton(
                    icon = Icons.Default.MoreVert,
                    contentDescription = "更多操作",
                    onClick = { showMoreSheet = true },
                )
            }
        },
    ) { innerPadding ->
        RefreshableContent(
            isLoading = uiState.isLoading,
            isRefreshing = uiState.isRefreshing,
            error = uiState.error,
            isEmpty = uiState.channel == null,
            onRefresh = { viewModel.load(initial = false) },
            onRetry = { viewModel.load(initial = true) },
            modifier = Modifier.padding(innerPadding),
            skeleton = { exit -> SkeletonDetail(modifier = Modifier.padding(horizontal = 16.dp), rows = 8, exit = exit) },
        ) {
            val enter = LocalListEnter.current
            val ch = uiState.channel ?: return@RefreshableContent
            val info = remember(ch, siteStatus, uiState.lastTestFailed) {
                ChannelDetailInfo.from(ch, siteStatus, uiState.lastTestFailed == true)
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp + navBarBottom),
            ) {
                item(key = "header", contentType = "header") {
                    DetailHeader(
                        title = info.title,
                        status = info.status,
                        level = info.level,
                        modifier = Modifier.staggerIn(enter, 0),
                        trailing = {
                            CompactPillButton(
                                text = if (uiState.isTesting) "测速中" else "测速",
                                icon = Icons.Default.Bolt,
                                loading = uiState.isTesting,
                                onClick = viewModel::testChannel,
                                contentDescription = if (uiState.isTesting) "正在测速" else "测速渠道",
                            )
                        },
                    )
                }

                if (info.note != null) {
                    item(key = "disable_note", contentType = "note") {
                        NoteBox(
                            title = info.note.first,
                            text = info.note.second,
                            icon = Icons.Outlined.ErrorOutline,
                            critical = ch.isAutoDisabled,
                            modifier = Modifier.staggerIn(enter, 1).padding(bottom = 16.dp),
                        )
                    }
                }

                item(key = "actions", contentType = "actions") {
                    DetailButtonRow(modifier = Modifier.staggerIn(enter, 1)) {
                        PillButton(
                            text = "编辑",
                            icon = Icons.Outlined.Edit,
                            onClick = { onEdit(channelId) },
                            contentDescription = "编辑渠道",
                            modifier = Modifier.weight(1f),
                        )
                        PillButton(
                            text = if (ch.isEnabled) "禁用" else "启用",
                            icon = Icons.Outlined.PowerSettingsNew,
                            primary = !ch.isEnabled,
                            loading = uiState.isToggling,
                            onClick = viewModel::toggleStatus,
                            contentDescription = if (ch.isEnabled) "禁用渠道" else "启用渠道",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                item(key = "details", contentType = "details") {
                    Column(
                        modifier = Modifier
                            .staggerIn(enter, 2)
                            .fillMaxWidth()
                            .padding(start = 4.dp, end = 4.dp, bottom = 28.dp),
                    ) {
                        // 测速完成（成功或失败）后这一行 700ms primary-soft 闪烁，给出结果落点。
                        DetailKeyValueRow(
                            label = "最近延迟",
                            value = info.latency,
                            valueColor = latencyColor(info.latencyLevel),
                            modifier = Modifier.flashBackground(
                                flashKey = ch.testTime to uiState.lastTestFailed,
                                base = colors.bg.copy(alpha = 0f),
                                shapeRadius = 8.dp,
                            ),
                        )
                        DetailKeyValueRow(label = "上次测速", value = info.lastTest)
                        DetailKeyValueRow(label = "优先级 / 权重", value = info.priorityWeight)
                        DetailKeyValueRow(
                            label = "渠道余额",
                            value = info.balance,
                            verticalPadding = 4.dp,
                            trailingAction = {
                                BalanceRefreshAction(
                                    refreshing = uiState.isRefreshingBalance,
                                    onClick = viewModel::refreshBalance,
                                )
                            },
                        )
                        DetailKeyValueRow(label = "已用额度", value = info.used)
                        DetailKeyValueRow(label = "分组", value = info.groups)
                        if (!ch.baseUrl.isNullOrBlank()) {
                            DetailKeyValueRow(label = "代理地址", value = ch.baseUrl, mono = true)
                        }
                        if (!ch.tag.isNullOrBlank()) {
                            DetailKeyValueRow(label = "标签", value = ch.tag)
                        }
                        if (!ch.testModel.isNullOrBlank()) {
                            DetailKeyValueRow(label = "测试模型", value = ch.testModel, mono = true)
                        }
                        DetailKeyValueRow(label = "失败自动禁用", value = if (ch.isAutoBanEnabled) "开启" else "关闭")
                    }
                }

                if (!ch.remark.isNullOrBlank()) {
                    item(key = "remark", contentType = "note") {
                        NoteBox(
                            text = ch.remark,
                            // 备注图标不用铅笔：正文里已有「编辑」按钮，铅笔会被读成另一个编辑入口。
                            icon = Icons.AutoMirrored.Outlined.Notes,
                            critical = false,
                            modifier = Modifier.staggerIn(enter, 3).padding(bottom = 16.dp),
                        )
                    }
                }

                item(key = "models", contentType = "models") {
                    DetailCaption(info.modelsCaption, Modifier.staggerIn(enter, 3))
                    if (ch.modelList.isEmpty()) {
                        Text(
                            text = "未配置模型",
                            color = colors.ink3,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.staggerIn(enter, 3).padding(start = 4.dp, bottom = 16.dp),
                        )
                    } else {
                        ModelTagFlow(ch.modelList, Modifier.staggerIn(enter, 3))
                    }
                }

                val mappings = ch.mappingEntries
                if (mappings.isNotEmpty()) {
                    item(key = "mappings", contentType = "mappings") {
                        DetailCaption(info.mappingCaption, Modifier.staggerIn(enter, 4).padding(top = 12.dp))
                        MappingListView(mappings, Modifier.staggerIn(enter, 4))
                    }
                }
            }
        }
    }

    if (showMoreSheet) {
        val ch = uiState.channel
        AppBottomSheet(onDismissRequest = { showMoreSheet = false }) {
            MenuRow(
                title = "复制渠道",
                subtitle = "克隆配置到新渠道（重置余额）",
                icon = Icons.Outlined.ContentCopy,
                // 复制成功后会推入新渠道详情，等弹层收完再发起。
                onClick = { close(viewModel::copyChannel) },
            )
            MenuRow(
                title = "查看该渠道的日志",
                icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                onClick = { close { onViewLogs(channelId) } },
            )
            if (ch != null) {
                MenuRow(
                    title = "删除渠道",
                    icon = Icons.Outlined.Delete,
                    danger = true,
                    onClick = { close { showDeleteConfirm = true } },
                )
            }
        }
    }

    if (showDeleteConfirm) {
        val ch = uiState.channel
        ConfirmDialog(
            title = "删除 #${ch?.id ?: channelId}？",
            message = "「${ch?.name.orEmpty()}」会被永久删除，正在用它的请求会切到同模型的其他渠道。",
            confirmText = "删除",
            danger = true,
            onConfirm = {
                showDeleteConfirm = false
                viewModel.deleteChannel()
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }
}

/** 渠道详情页一次性算好的展示文案，避免每次重组都格式化时间 / 拼接字符串。 */
private class ChannelDetailInfo(
    val title: String,
    val status: String,
    val level: StatusLevel,
    val note: Pair<String, String>?,
    val latency: String,
    val latencyLevel: StatusLevel,
    val lastTest: String,
    val priorityWeight: String,
    val balance: String,
    val used: String,
    val groups: String,
    val modelsCaption: String,
    val mappingCaption: String,
) {
    companion object {
        fun from(ch: Channel, siteStatus: SiteStatus?, testFailed: Boolean): ChannelDetailInfo {
            val level = channelStatusLevel(ch)
            val statusDesc = when {
                ch.isAutoDisabled -> "自动禁用"
                ch.isManualDisabled -> "已手动禁用"
                ch.responseTime > 0 -> "启用 · ${formatLatency(ch.responseTime)}"
                else -> "启用 · 未测速"
            }
            val timeEpoch = if (ch.disableTime > 0L) ch.disableTime else ch.testTime
            val timePrefix = if (timeEpoch > 0L) "${formatRelativeTime(timeEpoch)}。" else ""
            val rawReason = ch.disableReason
            val note = when {
                ch.isAutoDisabled ->
                    (rawReason ?: "渠道因上游错误被自动禁用") to "${timePrefix}测速通过后可以重新启用。"
                ch.isManualDisabled && !rawReason.isNullOrBlank() &&
                    !rawReason.equals("manual operation", ignoreCase = true) ->
                    "禁用原因：$rawReason" to "${timePrefix}当前不会承接请求。"
                else -> null
            }
            return ChannelDetailInfo(
                title = ch.name.ifBlank { "未命名渠道" },
                status = "$statusDesc · #${ch.id} · ${ch.typeName}",
                level = level,
                note = note,
                latency = when {
                    testFailed -> "失败"
                    ch.responseTime > 0 -> formatLatency(ch.responseTime)
                    else -> "—"
                },
                latencyLevel = if (testFailed) StatusLevel.Crit else channelLatencyLevel(ch.responseTime),
                lastTest = formatRelativeTime(ch.testTime),
                priorityWeight = "${ch.effectivePriority} / ${ch.effectiveWeight}",
                balance = if (ch.balanceUpdatedTime > 0L || ch.balance != 0.0) formatUsd(ch.balance) else "—",
                used = formatQuota(ch.usedQuota, siteStatus),
                groups = ch.groupList.joinToString("、").ifBlank { "default" },
                modelsCaption = "模型 · ${ch.modelList.size}",
                mappingCaption = "模型重定向 · ${ch.mappingEntries.size}",
            )
        }
    }
}

@Composable
private fun BalanceRefreshAction(refreshing: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(enabled = !refreshing, onClick = onClick)
            .semantics { contentDescription = if (refreshing) "正在刷新余额" else "刷新余额" },
        contentAlignment = Alignment.Center,
    ) {
        if (refreshing) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.8.dp, color = colors.primary)
        } else {
            Icon(
                imageVector = Icons.Outlined.Refresh,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** `.map-v`：只读的模型重定向列表，请求模型 ink-2 → 目标模型 ink，等宽 13sp，可换行。 */
@Composable
private fun MappingListView(
    entries: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    Column(modifier = modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 24.dp)) {
        entries.forEach { (from, to) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 30.dp)
                    .clearAndSetSemantics { contentDescription = "$from 重定向到 $to" },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = from, color = colors.ink2, style = TagMonoStyle, modifier = Modifier.weight(1f, fill = false))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.ink3,
                    modifier = Modifier.size(14.dp),
                )
                Text(text = to, color = colors.ink, style = TagMonoStyle, modifier = Modifier.weight(1f, fill = false))
            }
        }
    }
}
