package com.newapi.ops.ui.channels

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PowerSettingsNew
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.ActiveConditionRow
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.DetailButtonRow
import com.newapi.ops.ui.components.DetailCaption
import com.newapi.ops.ui.components.DetailHeader
import com.newapi.ops.ui.components.DetailKeyValueRow
import com.newapi.ops.ui.components.FilterCondition
import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.ModelTagFlow
import com.newapi.ops.ui.components.NoteBox
import com.newapi.ops.ui.components.PillButton
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SkeletonDetail
import com.newapi.ops.ui.components.SubBarIconButton
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.bleedHorizontally
import com.newapi.ops.ui.components.flashBackground
import com.newapi.ops.ui.components.rememberIsScrolled
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.theme.AppTheme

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
        factory = ChannelDetailViewModel.factory(container, session, channelId),
    )
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()
    val channelRevision by viewModel.channelRevision.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()
    val scrolled = listState.rememberIsScrolled()
    val siteStatus = statuses[session.siteId]

    var showMoreSheet by remember { mutableStateOf(false) }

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
        ChannelDetailContent(
            uiState, viewModel, siteStatus, listState, channelId, onEdit, Modifier.padding(innerPadding),
        )
    }
    ChannelMenu(channelId, uiState, viewModel, showMoreSheet, { showMoreSheet = false }, onViewLogs)
}

@Composable
private fun ChannelDetailContent(
    uiState: ChannelDetailState,
    viewModel: ChannelDetailViewModel,
    siteStatus: SiteStatus?,
    listState: LazyListState,
    channelId: Long,
    onEdit: (Long) -> Unit,
    modifier: Modifier,
) {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    RefreshableContent(
        isLoading = uiState.isLoading,
        isRefreshing = uiState.isRefreshing,
        error = uiState.error,
        isEmpty = uiState.channel == null,
        onRefresh = { viewModel.load(initial = false) },
        onRetry = { viewModel.load(initial = true) },
        modifier = modifier,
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
                ChannelHeader(info, uiState, viewModel, ch.modelList.isNotEmpty())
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
                ChannelProperties(ch, info, uiState, viewModel)
            }
            channelNotes(ch, info)
        }
    }
}

@Composable
private fun ChannelHeader(
    info: ChannelDetailInfo,
    uiState: ChannelDetailState,
    viewModel: ChannelDetailViewModel,
    hasModels: Boolean,
) {
    val enter = LocalListEnter.current
    // 测速选项条：展开时返回先收起它（控件自身注册返回键处理）。
    var testOptionsExpanded by remember { mutableStateOf(false) }
    var showTestModelPicker by remember { mutableStateOf(false) }
    var showTestEndpointPicker by remember { mutableStateOf(false) }

    val endpoint = uiState.testEndpoint
    val testModel = uiState.testModel
    val testConditions = remember(endpoint, testModel, viewModel) {
        buildList {
            if (testModel != null) {
                add(FilterCondition("model", "", testModel) { viewModel.setTestModel(null) })
            }
            if (endpoint != ChannelTestEndpoint.Auto) {
                add(FilterCondition("endpoint", "", endpoint.label) { viewModel.setTestEndpoint(ChannelTestEndpoint.Auto) })
            }
        }
    }
    Column(modifier = Modifier.staggerIn(enter, 0)) {
        DetailHeader(
            title = info.title,
            status = info.status,
            level = info.level,
            bottomPadding = 12.dp,
            titleHidden = testOptionsExpanded,
            trailing = {
                TestControls(
                    isTesting = uiState.isTesting,
                    expanded = testOptionsExpanded,
                    endpoint = endpoint,
                    model = testModel,
                    hasModels = hasModels,
                    onTest = viewModel::testChannel,
                    onToggleExpand = { testOptionsExpanded = !testOptionsExpanded },
                    onCollapse = { testOptionsExpanded = false },
                    onPickModel = { showTestModelPicker = true },
                    onPickEndpoint = { showTestEndpointPicker = true },
                )
            },
        )
        // 非默认的测试模型 / 协议：和列表筛选条下的额外条件同一种 primary-soft 胶囊，点一下回到默认。
        ActiveConditionRow(
            conditions = testConditions,
            modifier = Modifier.bleedHorizontally(8.dp),
        )
        Spacer(Modifier.height(12.dp))
    }
    TestOptionSheets(
        uiState = uiState,
        viewModel = viewModel,
        showTestModelPicker = showTestModelPicker,
        showTestEndpointPicker = showTestEndpointPicker,
        onModelDismiss = { showTestModelPicker = false },
        onEndpointDismiss = { showTestEndpointPicker = false },
        onCollapse = { testOptionsExpanded = false },
    )
}

@Composable
private fun TestOptionSheets(
    uiState: ChannelDetailState,
    viewModel: ChannelDetailViewModel,
    showTestModelPicker: Boolean,
    showTestEndpointPicker: Boolean,
    onModelDismiss: () -> Unit,
    onEndpointDismiss: () -> Unit,
    onCollapse: () -> Unit,
) {
    val collapseIfReady = {
        val latest = viewModel.state.value
        if (shouldCollapseTestOptions(
                hasModels = !latest.channel?.modelList.isNullOrEmpty(),
                model = latest.testModel,
                endpoint = latest.testEndpoint,
            )
        ) {
            onCollapse()
        }
    }

    if (showTestModelPicker) {
        val ch = uiState.channel
        TestModelPickerSheet(
            models = ch?.modelList.orEmpty(),
            current = uiState.testModel,
            channelTestModel = ch?.testModel,
            onSelect = { picked ->
                viewModel.setTestModel(picked)
                collapseIfReady()
            },
            onDismiss = onModelDismiss,
        )
    }

    if (showTestEndpointPicker) {
        TestEndpointPickerSheet(
            current = uiState.testEndpoint,
            onSelect = { picked ->
                viewModel.setTestEndpoint(picked)
                collapseIfReady()
            },
            onDismiss = onEndpointDismiss,
        )
    }
}

@Composable
private fun ChannelProperties(
    ch: Channel,
    info: ChannelDetailInfo,
    uiState: ChannelDetailState,
    viewModel: ChannelDetailViewModel,
) {
    val colors = AppTheme.colors
    val enter = LocalListEnter.current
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

@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.channelNotes(ch: Channel, info: ChannelDetailInfo) {
    if (!ch.remark.isNullOrBlank()) {
        item(key = "remark", contentType = "note") {
            val enter = LocalListEnter.current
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
        val colors = AppTheme.colors
        val enter = LocalListEnter.current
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
            val enter = LocalListEnter.current
            DetailCaption(info.mappingCaption, Modifier.staggerIn(enter, 4).padding(top = 12.dp))
            MappingListView(mappings, Modifier.staggerIn(enter, 4))
        }
    }
}

@Composable
private fun ChannelMenu(
    channelId: Long,
    uiState: ChannelDetailState,
    viewModel: ChannelDetailViewModel,
    showMoreSheet: Boolean,
    onDismiss: () -> Unit,
    onViewLogs: (Long) -> Unit,
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    if (showMoreSheet) {
        val ch = uiState.channel
        AppBottomSheet(onDismissRequest = onDismiss) {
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
