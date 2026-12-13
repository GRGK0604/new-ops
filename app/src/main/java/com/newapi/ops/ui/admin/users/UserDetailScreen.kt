package com.newapi.ops.ui.admin.users

import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.SkeletonDetail
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.staggerIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.DetailButtonRow
import com.newapi.ops.ui.components.DetailHeader
import com.newapi.ops.ui.components.DetailKeyValueList
import com.newapi.ops.ui.components.DetailMenu
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.PillButton
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SecurityVerifySheet
import com.newapi.ops.ui.components.rememberIsScrolled
import com.newapi.ops.util.formatDateTime
import com.newapi.ops.util.formatNumber
import com.newapi.ops.util.formatQuota
import com.newapi.ops.util.formatRelativeTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserDetailScreen(
    container: AppContainer,
    session: SiteSession,
    userId: Long,
    snackbarHostState: SnackbarHostState,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val viewModel: UserDetailViewModel = viewModel(
        key = "user_detail_$userId",
        factory = UserDetailViewModel.factory(container, session, userId),
    )
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val currentSite by viewModel.currentSite.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()
    val scrolled = listState.rememberIsScrolled()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val siteStatus = currentSite?.id?.let { statuses[it] }
    val me = currentSite?.user

    var showQuotaSheet by remember { mutableStateOf(false) }
    var showGroupSheet by remember { mutableStateOf(false) }
    var showEditSheet by remember { mutableStateOf(false) }
    var confirmAction by remember { mutableStateOf<String?>(null) }
    val securityVerify by viewModel.securityVerify.collectAsStateWithLifecycle()

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)

    LaunchedEffect(uiState.deletedMessage) {
        val msg = uiState.deletedMessage ?: return@LaunchedEffect
        viewModel.consumeDeleted()
        onShowMessage(msg)
        onBack()
    }

    val user = uiState.user
    val canManage = user != null && me != null && (me.isRoot || me.role > user.role)
    val isSelf = user != null && me != null && user.id == me.id

    SubPageScaffold(
        title = "用户详情",
        modifier = modifier,
        onBack = onBack,
        scrolled = scrolled,
        snackbarHostState = snackbarHostState,
        showSnackbarHost = showSnackbarHost,
    ) { innerPadding ->
        RefreshableContent(
            isLoading = uiState.isLoading,
            isRefreshing = uiState.isRefreshing,
            error = uiState.error,
            isEmpty = user == null,
            onRefresh = viewModel::refresh,
            modifier = Modifier.padding(innerPadding),
            skeleton = { exit -> SkeletonDetail(modifier = Modifier.padding(horizontal = 16.dp), rows = 8, exit = exit) },
        ) {
            val enter = LocalListEnter.current
            if (user != null) {
                val rows = remember(user, siteStatus) {
                    buildList {
                        add("当前余额" to formatQuota(user.quota, siteStatus))
                        add("累计消耗" to formatQuota(user.usedQuota, siteStatus))
                        add("请求次数" to formatNumber(user.requestCount))
                        add("分组" to user.group.ifBlank { "default" })
                        add("用户名" to "@${user.username}")
                        if (user.email.isNotBlank()) add("邮箱" to user.email)
                        add("注册时间" to if (user.createdAt > 0L) formatDateTime(user.createdAt, includeYear = true) else "—")
                        add("最近登录" to if (user.lastLoginAt > 0L) formatRelativeTime(user.lastLoginAt) else "从未")
                        if (!user.remark.isNullOrBlank()) add("备注" to user.remark)
                    }
                }
                val status = remember(user) {
                    "${if (user.isDisabled) "已禁用" else "正常"} · #${user.id} · ${user.roleLabel} · ${user.group.ifBlank { "default" }} 分组"
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp + navBarBottom),
                ) {
                        item(key = "head", contentType = "head") {
                            DetailHeader(
                                modifier = Modifier.staggerIn(enter, 0),
                                title = user.effectiveName,
                                status = status,
                                level = if (user.isDisabled) StatusLevel.Off else StatusLevel.Good,
                            )
                        }

                        if (canManage) {
                            item(key = "primary_actions", contentType = "actions") {
                                DetailButtonRow(modifier = Modifier.staggerIn(enter, 1)) {
                                    PillButton(
                                        text = "调整额度",
                                        icon = Icons.Outlined.AccountBalanceWallet,
                                        primary = true,
                                        enabled = !uiState.isBusy,
                                        onClick = { showQuotaSheet = true },
                                        modifier = Modifier.weight(1f),
                                    )
                                    PillButton(
                                        text = "修改分组",
                                        icon = Icons.Outlined.Folder,
                                        enabled = !uiState.isBusy,
                                        onClick = { showGroupSheet = true },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }

                        item(key = "stats_card", contentType = "kv") {
                            DetailKeyValueList(rows = rows, modifier = Modifier.staggerIn(enter, 2).padding(bottom = 28.dp))
                        }

                        if (canManage) {
                            item(key = "manage_menu", contentType = "menu") {
                                DetailMenu(modifier = Modifier.staggerIn(enter, 3)) {
                                    MenuRow(
                                        title = "编辑资料与密码",
                                        subtitle = "修改显示名称、备注或重置登录密码",
                                        icon = Icons.Outlined.Edit,
                                        showChevron = true,
                                        onClick = { showEditSheet = true },
                                    )
                                    if (!user.isRoot && !isSelf) {
                                        MenuRow(
                                            title = if (user.isDisabled) "启用用户" else "禁用用户",
                                            subtitle = if (user.isDisabled) "恢复登录与接口调用权限" else "禁用后无法登录，名下令牌停止工作",
                                            icon = Icons.Outlined.PowerSettingsNew,
                                            danger = !user.isDisabled,
                                            onClick = {
                                                if (user.isDisabled) {
                                                    viewModel.requestVerify(
                                                        UserVerifyRequest.Manage(
                                                            action = "enable",
                                                            title = "启用用户验证",
                                                            subtitle = "启用「${user.username}」需要安全验证",
                                                        ),
                                                    )
                                                } else {
                                                    confirmAction = "disable"
                                                }
                                            },
                                        )
                                    }
                                    if (me?.isRoot == true && !user.isRoot && !isSelf) {
                                        val isTargetAdmin = user.isAdmin
                                        MenuRow(
                                            title = if (isTargetAdmin) "取消管理员" else "设为管理员",
                                            subtitle = if (isTargetAdmin) "降级为普通用户并清除管理权限" else "授予站点管理权限",
                                            icon = Icons.Outlined.AdminPanelSettings,
                                            onClick = {
                                                confirmAction = if (isTargetAdmin) "demote" else "promote"
                                            },
                                        )
                                    }
                                    if (!user.isRoot && !isSelf) {
                                        MenuRow(
                                            title = "删除用户",
                                            subtitle = "删除账号并失效其全部令牌",
                                            icon = Icons.Outlined.Delete,
                                            danger = true,
                                            onClick = { confirmAction = "delete" },
                                        )
                                    }
                                }
                            }
                        }
                    }
            }
        }
    }

    if (showQuotaSheet && user != null) {
        AdjustQuotaSheet(
            user = user,
            status = siteStatus,
            isBusy = uiState.isBusy,
            submitState = uiState.sheet,
            onClearServerError = viewModel::clearSheetError,
            onSubmit = { mode, quotaValue -> viewModel.adjustQuota(mode, quotaValue) },
            onDismiss = { if (!uiState.isBusy) showQuotaSheet = false },
        )
    }

    if (showGroupSheet && user != null) {
        ChangeGroupSheet(
            user = user,
            groups = uiState.groups,
            submitState = uiState.sheet,
            onClearServerError = viewModel::clearSheetError,
            onSelect = viewModel::changeGroup,
            onDismiss = { showGroupSheet = false },
        )
    }

    if (showEditSheet && user != null) {
        EditUserSheet(
            user = user,
            isBusy = uiState.isBusy,
            submitState = uiState.sheet,
            onClearServerError = viewModel::clearSheetError,
            onSubmit = { displayName, remark, newPassword ->
                if (!newPassword.isNullOrEmpty()) {
                    close {
                        viewModel.requestVerify(UserVerifyRequest.UpdatePassword(displayName, remark, newPassword))
                    }
                } else {
                    viewModel.updateProfile(displayName = displayName, remark = remark)
                }
            },
            onDismiss = { if (!uiState.isBusy) showEditSheet = false },
        )
    }

    if (confirmAction != null && user != null) {
        val action = confirmAction!!
        val (title, message, okText, danger) = when (action) {
            "disable" -> Quadruple(
                "禁用 ${user.username}？",
                "禁用后该用户无法登录，名下令牌将全部停止工作。确认后需完成安全验证。",
                "禁用",
                true,
            )
            "promote" -> Quadruple(
                "将 ${user.username} 设为管理员？",
                "提升后该用户可管理站点渠道、用户与兑换码。确认后需完成安全验证。",
                "设为管理员",
                false,
            )
            "demote" -> Quadruple(
                "取消 ${user.username} 的管理员身份？",
                "降级为普通用户并清除其所有管理权限。确认后需完成安全验证。",
                "取消管理员",
                true,
            )
            else -> Quadruple(
                "删除用户 ${user.username}？",
                "删除后该账号无法恢复，其名下令牌立即失效。确认后需完成安全验证。",
                "删除",
                true,
            )
        }
        ConfirmDialog(
            title = title,
            message = message,
            confirmText = okText,
            danger = danger,
            onConfirm = {
                confirmAction = null
                viewModel.requestVerify(
                    if (action == "delete") {
                        UserVerifyRequest.Delete(user.username)
                    } else {
                        UserVerifyRequest.Manage(
                            action = action,
                            title = "${okText}验证",
                            subtitle = "对「${user.username}」执行此操作需要安全验证",
                        )
                    },
                )
            },
            onDismiss = { confirmAction = null },
        )
    }

    securityVerify?.let { verify ->
        SecurityVerifySheet(
            state = verify,
            onSubmit = viewModel::submitSecurityVerify,
            onClearError = viewModel::clearSecurityVerifyError,
            onVerified = viewModel::onSecurityVerified,
            onDismiss = viewModel::dismissSecurityVerify,
        )
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
