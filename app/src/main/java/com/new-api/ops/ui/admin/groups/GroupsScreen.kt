package com.newapi.ops.ui.admin.groups

import com.newapi.ops.ui.components.SkeletonList
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.animateListItem
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.theme.FormHintStyle
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.ui.components.AppListRow
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.EmptyState
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.StickyBottomActionBar
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.rememberIsScrolled
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.util.formatRatio

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupsScreen(
    container: AppContainer,
    session: SiteSession,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onViewChannels: (String) -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val viewModel: GroupsViewModel = viewModel(factory = GroupsViewModel.factory(container, session))
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val currentSite by viewModel.currentSite.collectAsStateWithLifecycle()

    val colors = AppTheme.colors
    val listState = rememberLazyListState()
    val scrolled = listState.rememberIsScrolled()
    val isRoot = currentSite?.user?.isRoot == true
    val canEdit = isRoot && uiState.hasFullConfig

    var editingGroup by remember { mutableStateOf<GroupInfo?>(null) }
    var showCreateSheet by remember { mutableStateOf(false) }
    var groupToDelete by remember { mutableStateOf<GroupInfo?>(null) }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)

    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val hasBottomBar = canEdit && !uiState.isLoading && uiState.error == null

    SubPageScaffold(
        title = "分组与倍率",
        modifier = modifier,
        onBack = onBack,
        scrolled = scrolled,
        snackbarHostState = snackbarHostState,
        showSnackbarHost = showSnackbarHost,
        bottomBar = if (hasBottomBar) {
            {
                StickyBottomActionBar(
                    text = "新建分组",
                    icon = Icons.Default.Add,
                    loading = false,
                    onClick = { showCreateSheet = true },
                )
            }
        } else {
            null
        },
    ) { innerPadding ->
        RefreshableContent(
            isLoading = uiState.isLoading,
            isRefreshing = uiState.isRefreshing,
            error = uiState.error,
            isEmpty = uiState.groups.isEmpty(),
            onRefresh = viewModel::refresh,
            skeleton = { SkeletonList(showSummary = true, showDot = false, exit = it, modifier = Modifier.padding(top = 6.dp)) },
            modifier = Modifier.padding(innerPadding),
            emptyContent = {
                EmptyState(
                    title = "暂无分组",
                    description = if (isRoot) null else "站点暂未配置分组",
                    actionLabel = if (canEdit) "新建分组" else null,
                    onAction = if (canEdit) ({ showCreateSheet = true }) else null,
                )
            },
        ) {
            val listEnter = LocalListEnter.current
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = 6.dp,
                    bottom = if (hasBottomBar) 24.dp else 24.dp + navBarBottom,
                ),
            ) {
                        item(key = "hint", contentType = "hint") {
                            val hintText = if (isRoot && !canEdit) {
                                "未获取完整分组配置，仅支持查看。请下拉刷新重试。"
                            } else if (isRoot) {
                                "分组决定计费倍率和能用哪些渠道。用户创建令牌时只能选「用户可选」的分组。"
                            } else {
                                "当前账号为普通管理员，仅支持查看分组和筛选对应渠道，修改分组配置需要超级管理员权限。"
                            }
                            // 原型 `.hint`：无底色的说明文字。
                            Text(
                                text = hintText,
                                color = colors.ink3,
                                style = FormHintStyle,
                                modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 2.dp, bottom = 10.dp),
                            )
                        }

                        itemsIndexed(
                            items = uiState.groups,
                            key = { _, g -> g.name },
                            contentType = { _, _ -> "group" },
                        ) { index, g ->
                            val chLabel = uiState.channelCountLabel(g.name)
                            val userLabel = uiState.userCountLabel(g.name)
                            val sub = buildString {
                                append("$chLabel 个渠道 · $userLabel 位用户")
                                if (g.desc.isNotBlank()) {
                                    append(" · ")
                                    append(g.desc)
                                }
                            }
                            AppListRow(
                                title = g.name,
                                idLabel = if (g.usable) "用户可选" else null,
                                subtitle = sub,
                                trailingPrimary = g.ratio?.let { formatRatio(it) } ?: "—",
                                leading = { Spacer(Modifier.width(8.dp)) },
                                onClick = { editingGroup = g },
                                modifier = Modifier.animateListItem(this).staggerIn(listEnter, index),
                            )
                        }
                    }
        }
    }

    editingGroup?.let { target ->
        val group = uiState.groups.firstOrNull { it.name == target.name } ?: target
        val chLabel = uiState.channelCountLabel(group.name)
        val userLabel = uiState.userCountLabel(group.name)
        GroupEditorSheet(
            group = group,
            existingNames = uiState.groups.map { it.name }.toSet(),
            channelCountLabel = chLabel,
            userCountLabel = userLabel,
            readOnly = !canEdit || group.ratio == null || group !in uiState.groups,
            submitState = uiState.sheet,
            onClearServerError = viewModel::clearSheetError,
            onViewChannels = {
                close { onViewChannels(group.name) }
            },
            onDelete = {
                if (group.name == "default") {
                    viewModel.showSheetError("default 是兜底分组，不能删除")
                } else {
                    close { groupToDelete = group }
                }
            },
            onSave = { _, ratio, desc, usable ->
                viewModel.updateGroup(name = group.name, ratio = ratio, desc = desc, usable = usable)
            },
            onDismiss = { if (!uiState.isSaving) editingGroup = null },
        )
    }

    if (showCreateSheet && canEdit) {
        GroupEditorSheet(
            group = null,
            existingNames = uiState.groups.map { it.name }.toSet(),
            channelCountLabel = "0",
            userCountLabel = "0",
            readOnly = false,
            submitState = uiState.sheet,
            onClearServerError = viewModel::clearSheetError,
            onViewChannels = {},
            onDelete = {},
            onSave = { name, ratio, desc, usable ->
                viewModel.createGroup(name = name, ratio = ratio, desc = desc, usable = usable)
            },
            onDismiss = { if (!uiState.isSaving) showCreateSheet = false },
        )
    }

    groupToDelete?.takeIf { canEdit && it in uiState.groups }?.let { target ->
        val chLabel = uiState.channelCountLabel(target.name)
        val userLabel = uiState.userCountLabel(target.name)
        val impact = if (chLabel != "0" || userLabel != "0") {
            "当前有 $chLabel 个渠道、$userLabel 位用户使用该分组。删除分组配置后，相关渠道和用户不会自动迁移，请及时调整它们的分组。"
        } else {
            "当前没有渠道和用户使用该分组，删除后将从系统选项中移除。"
        }
        ConfirmDialog(
            title = "删除分组「${target.name}」？",
            message = impact,
            confirmText = "删除",
            danger = true,
            onConfirm = {
                groupToDelete = null
                viewModel.deleteGroup(target.name)
            },
            onDismiss = { groupToDelete = null },
        )
    }
}
