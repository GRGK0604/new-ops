package com.newapi.ops.ui.admin.users

import androidx.activity.compose.BackHandler
import com.newapi.ops.ui.components.SkeletonList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.AdminUser
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppFilterChip
import com.newapi.ops.ui.components.AppListRow
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.AppSnackbarHost
import com.newapi.ops.ui.components.BackIconButton
import com.newapi.ops.ui.components.EmptyState
import com.newapi.ops.ui.components.FieldLabel
import com.newapi.ops.ui.components.FilterChipRow
import com.newapi.ops.ui.components.FilterChipStyle
import com.newapi.ops.ui.components.FilterPillGroup
import com.newapi.ops.ui.components.FloatingBarScreen
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.LoadMoreTrigger
import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.RadioDot
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SecurityVerifySheet
import com.newapi.ops.ui.components.SegmentedControl
import com.newapi.ops.ui.components.TopBarIconButton
import com.newapi.ops.ui.components.TopBarSearchConfig
import com.newapi.ops.ui.components.animateListItem
import com.newapi.ops.ui.components.pagingFooter
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.FormHintStyle
import com.newapi.ops.ui.theme.tabular
import com.newapi.ops.util.formatQuota
import com.newapi.ops.util.formatRatio

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsersScreen(
    container: AppContainer,
    session: SiteSession,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onOpenUser: (Long) -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val viewModel: UsersViewModel = viewModel(factory = UsersViewModel.factory(container, session))
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val currentSite by viewModel.currentSite.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()
    val userRevision by viewModel.userRevision.collectAsStateWithLifecycle()

    val colors = AppTheme.colors
    val listState = rememberLazyListState()
    val siteStatus = statuses[session.siteId]
    val isRoot = currentSite?.user?.isRoot == true
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var showSortSheet by rememberSaveable { mutableStateOf(false) }
    var showRoleSheet by rememberSaveable { mutableStateOf(false) }
    var showGroupSheet by rememberSaveable { mutableStateOf(false) }
    val securityVerify by viewModel.securityVerify.collectAsStateWithLifecycle()

    BackHandler(enabled = uiState.isSearching) {
        viewModel.search.close()
    }

    LaunchedEffect(userRevision) {
        viewModel.onRevisionChanged(userRevision)
    }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)
    LoadMoreTrigger(listState, uiState.paging, viewModel::loadNextPage)

    val statusLabels = remember { UserStatusFilter.entries.map { it.label } }

    FloatingBarScreen(
        title = "用户管理",
        listState = listState,
        navigationIcon = { BackIconButton(onBack) },
        isSubPage = true,
        search = TopBarSearchConfig(
            isSearching = uiState.isSearching,
            query = uiState.query,
            placeholder = "用户名、邮箱或 ID",
            onOpen = viewModel.search::open,
            onClose = viewModel.search::close,
            onQueryChange = viewModel.search::change,
            onSearch = viewModel.search::submit,
        ),
        actions = {
            TopBarIconButton(
                icon = Icons.AutoMirrored.Outlined.Sort,
                contentDescription = "排序",
                badgeColor = if (uiState.sort != UserSort.IdDesc) colors.primary else null,
                onClick = { showSortSheet = true },
            )
            TopBarIconButton(
                icon = Icons.Default.Add,
                contentDescription = "新建用户",
                onClick = viewModel::openCreateSheet,
            )
        },
        filters = {
            FilterChipRow {
                FilterPillGroup(
                    options = statusLabels,
                    selectedIndex = uiState.statusFilter.ordinal,
                    onSelect = { idx -> viewModel.setStatusFilter(UserStatusFilter.entries[idx]) },
                )
                AppFilterChip(
                    label = if (uiState.roleFilter == UserRoleFilter.All) "角色" else uiState.roleFilter.label,
                    style = if (uiState.roleFilter != UserRoleFilter.All) FilterChipStyle.ActiveFilter else FilterChipStyle.Default,
                    trailingIcon = Icons.Default.KeyboardArrowDown,
                    onClick = { showRoleSheet = true },
                )
                AppFilterChip(
                    label = uiState.groupFilter ?: "分组",
                    style = if (!uiState.groupFilter.isNullOrBlank()) FilterChipStyle.ActiveFilter else FilterChipStyle.Default,
                    trailingIcon = Icons.Default.KeyboardArrowDown,
                    onClick = { showGroupSheet = true },
                )
            }
        },
        snackbarHost = if (showSnackbarHost) {
            { AppSnackbarHost(snackbarHostState) }
        } else {
            null
        },
        modifier = modifier,
    ) { topContentPadding ->
        RefreshableContent(
            isLoading = uiState.paging.isLoading,
            isRefreshing = uiState.paging.isRefreshing,
            error = uiState.paging.error,
            isEmpty = uiState.users.isEmpty(),
            onRefresh = viewModel::refresh,
            topContentPadding = topContentPadding,
            skeleton = { SkeletonList(exit = it, modifier = Modifier.padding(top = 4.dp)) },
            emptyContent = {
                EmptyState(
                    title = if (uiState.hasActiveFilters) "没有匹配的用户" else "暂无用户",
                    description = if (uiState.hasActiveFilters) "尝试调整搜索条件或筛选器" else null,
                    actionLabel = if (uiState.hasActiveFilters) "重置筛选" else null,
                    onAction = if (uiState.hasActiveFilters) viewModel::resetFilters else null,
                )
            },
        ) {
            val listEnter = LocalListEnter.current
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = topContentPadding + 4.dp, bottom = 32.dp + navBarBottom),
            ) {
                        item(key = "summary", contentType = "summary") {
                            Text(
                                text = "共 ${uiState.paging.totalCount} 位用户 · 右侧为余额",
                                color = colors.ink3,
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                            )
                        }

                        itemsIndexed(
                            items = uiState.users,
                            key = { _, it -> it.id },
                            contentType = { _, _ -> "user" },
                        ) { index, user ->
                            UserListRow(
                                modifier = Modifier.animateListItem(this).staggerIn(listEnter, index),
                                user = user,
                                balanceText = formatQuota(user.quota, siteStatus),
                                onClick = {
                                    if (user.isDeleted) {
                                        viewModel.showMessage("该用户已注销，无法查看详情")
                                    } else {
                                        onOpenUser(user.id)
                                    }
                                },
                            )
                        }

                        pagingFooter(
                            paging = uiState.paging,
                            onRetry = { viewModel.loadNextPage(retry = true) },
                        )
                    }
        }
    }

    if (showSortSheet) {
        AppBottomSheet(
            onDismissRequest = { showSortSheet = false },
            title = "排序方式",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                UserSort.entries.forEach { option ->
                    MenuRow(
                        title = option.label,
                        trailing = { RadioDot(selected = option == uiState.sort) },
                        onClick = {
                            viewModel.setSort(option)
                            close()
                        },
                    )
                }
            }
        }
    }

    if (showRoleSheet) {
        AppBottomSheet(
            onDismissRequest = { showRoleSheet = false },
            title = "按角色筛选",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                UserRoleFilter.entries.forEach { option ->
                    MenuRow(
                        title = option.label,
                        trailing = { RadioDot(selected = option == uiState.roleFilter) },
                        onClick = {
                            viewModel.setRoleFilter(option)
                            close()
                        },
                    )
                }
            }
        }
    }

    if (showGroupSheet) {
        AppBottomSheet(
            onDismissRequest = { showGroupSheet = false },
            title = "按分组筛选",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MenuRow(
                    title = "全部分组",
                    trailing = { RadioDot(selected = uiState.groupFilter == null) },
                    onClick = {
                        viewModel.setGroupFilter(null)
                        close()
                    },
                )
                uiState.groups.forEach { g ->
                    val sub = buildString {
                        g.ratio?.let { append("倍率 ${formatRatio(it)}") }
                        if (g.desc.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append(g.desc)
                        }
                    }
                    MenuRow(
                        title = g.name,
                        subtitle = sub.ifBlank { null },
                        trailing = { RadioDot(selected = uiState.groupFilter == g.name) },
                        onClick = {
                            viewModel.setGroupFilter(g.name)
                            close()
                        },
                    )
                }
            }
        }
    }

    uiState.createSheet?.takeIf { !it.hidden }?.let { sheet ->
        CreateUserSheet(
            canCreateAdmin = isRoot,
            state = sheet,
            onUsernameChange = viewModel::updateCreateUsername,
            onPasswordChange = viewModel::updateCreatePassword,
            onDisplayNameChange = viewModel::updateCreateDisplayName,
            onRoleChange = viewModel::updateCreateRole,
            onSubmit = viewModel::submitCreateSheet,
            onDismiss = viewModel::dismissCreateSheet,
        )
    }

    securityVerify?.let { verify ->
        SecurityVerifySheet(
            state = verify,
            onSubmit = viewModel::submitSecurityVerify,
            onClearError = viewModel::clearSecurityVerifyError,
            onDismiss = viewModel::dismissSecurityVerify,
        )
    }
}

@Composable
private fun UserListRow(
    user: AdminUser,
    balanceText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sub = buildString {
        if (user.displayName.isNotBlank() && user.displayName != user.username) {
            append("@${user.username} · ")
        }
        append(user.roleLabel)
        append(" · ")
        append(user.group.ifBlank { "default" })
        append(" 分组")
        when {
            user.isDeleted -> append(" · 已注销")
            user.isDisabled -> append(" · 已禁用")
        }
    }
    AppListRow(
        title = user.effectiveName,
        idLabel = "#${user.id}",
        subtitle = sub,
        subtitleIsError = user.isDisabled,
        trailingPrimary = balanceText,
        trailingSecondary = if (user.isDeleted) "已注销" else null,
        status = if (user.isDisabled || user.isDeleted) StatusLevel.Off else StatusLevel.Good,
        onClick = onClick,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateUserSheet(
    canCreateAdmin: Boolean,
    state: CreateUserSheetState,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onDisplayNameChange: (String) -> Unit,
    onRoleChange: (Int) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isCreating = state.isSubmitting
    val roleIndex = if (canCreateAdmin && state.role >= 10) 1 else 0

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "新建用户",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FormTextField(
                value = state.username,
                onValueChange = onUsernameChange,
                label = "用户名",
                placeholder = "用于登录的唯一标识",
                enabled = !isCreating,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            FormTextField(
                value = state.password,
                onValueChange = onPasswordChange,
                label = "密码",
                placeholder = "至少 8 位字符",
                enabled = !isCreating,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next,
                ),
            )
            FormTextField(
                value = state.displayName,
                onValueChange = onDisplayNameChange,
                label = "显示名称（可选）",
                placeholder = "留空则默认与用户名相同",
                enabled = !isCreating,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )

            if (canCreateAdmin) {
                Column {
                    FieldLabel("角色")
                    SegmentedControl(
                        options = listOf("普通用户", "管理员"),
                        selectedIndex = roleIndex,
                        onSelect = { if (!isCreating) onRoleChange(if (it == 1) 10 else 1) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (roleIndex == 1) {
                        Text(
                            text = "创建管理员账号需要额外进行安全验证",
                            color = AppTheme.colors.ink3,
                            style = FormHintStyle,
                            modifier = Modifier.padding(start = 2.dp, top = 6.dp),
                        )
                    }
                }
            }

            if (state.error != null) {
                Text(
                    text = state.error,
                    color = AppTheme.colors.crit,
                    style = FormHintStyle,
                )
            }

            Spacer(Modifier.height(4.dp))
            AppPrimaryButton(
                text = if (isCreating) "创建中…" else if (roleIndex == 1) "下一步：安全验证" else "创建用户",
                loading = isCreating,
                onClick = onSubmit,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
