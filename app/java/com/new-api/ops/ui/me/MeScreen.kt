package com.newapi.ops.ui.me

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.Site
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.AppSnackbarHost
import com.newapi.ops.ui.components.ClipboardEffect
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.DrawerMenuButton
import com.newapi.ops.ui.components.FloatingBarScreen
import com.newapi.ops.ui.components.LocalMenuBleed
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.SectionLabel
import com.newapi.ops.util.formatQuota

@Composable
fun MeScreen(
    container: AppContainer,
    session: SiteSession,
    snackbarHostState: SnackbarHostState,
    onOpenDrawer: () -> Unit,
    onAddSite: () -> Unit,
    onRemoveSite: (Site) -> Unit,
    onOpenUsers: () -> Unit,
    onOpenCodes: () -> Unit,
    onOpenGroups: () -> Unit,
    onOpenPricing: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    onOpenSecurity: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val viewModel: MeViewModel = viewModel(factory = MeViewModel.factory(container, session))
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val currentSite by viewModel.currentSite.collectAsStateWithLifecycle()
    val sites by viewModel.sites.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()

    LaunchedEffect(viewModel) {
        viewModel.refresh(silentIfCached = true)
    }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)
    ClipboardEffect(uiState.clipboardCopy, snackbarHostState, viewModel::clearClipboardCopy)

    val site = currentSite
    val user = site?.user
    val status = site?.id?.let { statuses[it] }
    val isAdmin = user?.isAdmin == true
    val isRoot = user?.isRoot == true

    FloatingBarScreen(
        title = "我的",
        listState = listState,
        navigationIcon = { DrawerMenuButton(onOpenDrawer) },
        snackbarHost = if (showSnackbarHost) {
            { AppSnackbarHost(snackbarHostState) }
        } else {
            null
        },
        modifier = modifier,
    ) { topContentPadding ->
        MeList(uiState, viewModel, listState, topContentPadding) {
            accountItems(site, sites, status, uiState, viewModel)

            if (isAdmin) {
                adminMenu(
                    isRoot,
                    onOpenUsers,
                    onOpenCodes,
                    onOpenGroups,
                    onOpenPricing,
                    onOpenSystemSettings,
                )
            }

            generalMenu(uiState, onOpenSecurity, onOpenAppSettings) { viewModel.setDialog(MeDialog.Logout) }
        }
    }

    MeDialogs(uiState, viewModel, site, sites, onAddSite, onRemoveSite)
}

private fun LazyListScope.siteMenu(
    site: Site?,
    sites: List<Site>,
    status: SiteStatus?,
    uiState: MeUiState,
    viewModel: MeViewModel,
    onSwitch: () -> Unit,
) {
    val user = site?.user
    val affCode = uiState.affCode.ifBlank { user?.affCode.orEmpty() }
    item(key = "menu_aff", contentType = "menu") {
        Spacer(Modifier.height(20.dp))
        MenuRow(
            title = "邀请码",
            subtitle = if (user != null && user.affCount > 0L) {
                "已邀请 ${user.affCount} 人 · 累计奖励 ${formatQuota(user.affHistoryQuota, status)}"
            } else {
                null
            },
            icon = Icons.Outlined.ContentCopy,
            trailingText = affCode.ifBlank { if (uiState.isLoadingAff) "获取中…" else "点击获取" },
            onClick = viewModel::copyAffCode,
        )
    }

    item(key = "section_site", contentType = "header") {
        SectionLabel("站点管理")
    }

    item(key = "menu_site", contentType = "menu") {
        MenuRow(
            title = "切换站点",
            subtitle = site?.let { "${it.name} · ${it.hostLabel}" },
            icon = Icons.Outlined.SwapHoriz,
            trailingText = "${sites.size} 个",
            showChevron = true,
            onClick = onSwitch,
        )
    }
}

private fun LazyListScope.adminMenu(
    isRoot: Boolean,
    onOpenUsers: () -> Unit,
    onOpenCodes: () -> Unit,
    onOpenGroups: () -> Unit,
    onOpenPricing: () -> Unit,
    onOpenSystemSettings: () -> Unit,
) {
    item(key = "section_admin", contentType = "header") {
        SectionLabel("管理")
    }
    item(key = "admin_users", contentType = "menu") {
        MenuRow(
            title = "用户管理",
            subtitle = "查询用户、调整额度、修改分组与状态",
            icon = Icons.Outlined.Group,
            showChevron = true,
            onClick = onOpenUsers,
        )
    }
    item(key = "admin_codes", contentType = "menu") {
        MenuRow(
            title = "兑换码管理",
            subtitle = "批量生成、启停、清理失效兑换码",
            icon = Icons.Outlined.ConfirmationNumber,
            showChevron = true,
            onClick = onOpenCodes,
        )
    }
    item(key = "admin_groups", contentType = "menu") {
        MenuRow(
            title = "分组与倍率",
            subtitle = if (isRoot) "管理分组计费倍率与用户可选范围" else "查看分组倍率与对应渠道（只读）",
            icon = Icons.Outlined.Folder,
            showChevron = true,
            onClick = onOpenGroups,
        )
    }
    if (isRoot) {
        item(key = "admin_pricing", contentType = "menu") {
            MenuRow(
                title = "模型定价",
                subtitle = "配置模型倍率、补全倍率与按次计费",
                icon = Icons.Outlined.LocalOffer,
                showChevron = true,
                onClick = onOpenPricing,
            )
        }
        item(key = "admin_system", contentType = "menu") {
            MenuRow(
                title = "系统设置",
                subtitle = "注册登录、签到、日志与渠道自动化开关",
                icon = Icons.Outlined.Settings,
                showChevron = true,
                onClick = onOpenSystemSettings,
            )
        }
    }
}

private fun LazyListScope.generalMenu(
    uiState: MeUiState,
    onOpenSecurity: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onLogout: () -> Unit,
) {
    item(key = "section_general", contentType = "header") {
        SectionLabel("通用")
    }

    item(key = "menu_security", contentType = "menu") {
        val secTrailing = when {
            uiState.twoFaStatus?.locked == true -> "已锁定"
            uiState.twoFaStatus?.enabled == true -> "两步验证已开启"
            uiState.twoFaStatus != null -> "两步验证未开启"
            uiState.twoFaRefreshFailed -> "两步验证状态未知"
            else -> null
        }
        MenuRow(
            title = "账号安全",
            subtitle = when {
                !uiState.twoFaRefreshFailed -> "两步验证状态与登录设备管理"
                uiState.twoFaStatus == null -> "获取失败，下拉重试"
                else -> "上次结果，下拉重试"
            },
            icon = Icons.Outlined.Shield,
            trailingText = secTrailing,
            showChevron = true,
            onClick = onOpenSecurity,
        )
    }

    item(key = "menu_app_settings", contentType = "menu") {
        MenuRow(
            title = "应用设置",
            subtitle = "主题外观、站点管理与关于",
            icon = Icons.Outlined.Tune,
            showChevron = true,
            onClick = onOpenAppSettings,
        )
    }

    item(key = "menu_logout", contentType = "menu") {
        MenuRow(
            title = "退出登录",
            icon = Icons.AutoMirrored.Filled.Logout,
            danger = true,
            onClick = onLogout,
        )
    }
}

@Composable
private fun MeList(
    uiState: MeUiState,
    viewModel: MeViewModel,
    listState: LazyListState,
    topContentPadding: Dp,
    content: LazyListScope.() -> Unit,
) {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val pullState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = uiState.isRefreshing,
        onRefresh = { viewModel.refresh(silentIfCached = false) },
        state = pullState,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullState,
                isRefreshing = uiState.isRefreshing,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topContentPadding),
            )
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        CompositionLocalProvider(LocalMenuBleed provides 12.dp) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = topContentPadding + 6.dp,
                    bottom = 24.dp + navBarBottom,
                ),
                content = content,
            )
        }
    }
}

@Composable
private fun MeDialogs(
    uiState: MeUiState,
    viewModel: MeViewModel,
    site: Site?,
    sites: List<Site>,
    onAddSite: () -> Unit,
    onRemoveSite: (Site) -> Unit,
) {
    val dialog = uiState.dialog
    val onDismiss = { viewModel.setDialog(null) }
    val user = site?.user
    if (dialog is MeDialog.Redeem) {
        RedeemCodeSheet(
            code = dialog.code,
            submitState = uiState.sheet,
            onChange = { viewModel.setDialog(dialog.copy(code = it)) },
            onSubmit = viewModel::redeemCode,
            onDismiss = onDismiss,
        )
    }

    if (dialog is MeDialog.Profile && user != null) {
        EditProfileSheet(
            username = user.username,
            displayName = dialog.displayName,
            submitState = uiState.sheet,
            onChange = { viewModel.setDialog(dialog.copy(displayName = it)) },
            onSave = viewModel::updateDisplayName,
            onDismiss = onDismiss,
        )
    }

    if (dialog == MeDialog.Sites) {
        SiteSwitcherSheet(
            sites = sites,
            currentSiteId = site?.id,
            onSelectSite = viewModel::selectSite,
            onRemoveSite = onRemoveSite,
            onAddSite = onAddSite,
            onDismiss = onDismiss,
        )
    }

    if (dialog == MeDialog.Logout && site != null) {
        ConfirmDialog(
            title = "退出登录",
            message = "确定要退出「${site.name}」吗？退出后将撤销当前会话并清除本地凭证。",
            confirmText = "退出登录",
            danger = true,
            onConfirm = {
                onDismiss()
                viewModel.logout()
            },
            onDismiss = onDismiss,
        )
    }
}

private fun LazyListScope.accountItems(
    site: Site?,
    sites: List<Site>,
    status: SiteStatus?,
    uiState: MeUiState,
    viewModel: MeViewModel,
) {
    item(key = "profile_head", contentType = "profile") {
        ProfileHeader(site) {
            site?.user?.let { viewModel.setDialog(MeDialog.Profile(it.effectiveName)) }
        }
    }

    item(key = "wallet", contentType = "wallet") {
        MeWallet(site?.user, status, uiState, viewModel) {
            viewModel.setDialog(MeDialog.Redeem())
        }
    }

    siteMenu(site, sites, status, uiState, viewModel) { viewModel.setDialog(MeDialog.Sites) }
}
