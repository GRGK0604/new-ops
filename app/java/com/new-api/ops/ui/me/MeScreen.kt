package com.newapi.ops.ui.me

import com.newapi.ops.ui.components.RollingNumber
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import com.newapi.ops.ui.components.LocalMenuBleed
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.BuildConfig
import com.newapi.ops.SiteSession
import com.newapi.ops.ui.components.AppSnackbarHost
import com.newapi.ops.ui.components.ClipboardEffect
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.DrawerMenuButton
import com.newapi.ops.ui.components.FloatingBarScreen
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.SectionLabel
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.PillButtonStyle
import com.newapi.ops.ui.theme.label
import com.newapi.ops.util.formatCompact
import com.newapi.ops.util.formatQuota

private val WalletLabelStyle = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp)
private val WalletBigStyle = TextStyle(
    fontWeight = FontWeight.SemiBold,
    fontSize = 30.sp,
    lineHeight = 38.sp,
    letterSpacing = (-0.3).sp,
    fontFeatureSettings = "tnum",
)
private val WalletSubStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum")
private val WalletActionStyle = TextStyle(fontWeight = FontWeight.Medium, fontSize = 13.5.sp, lineHeight = 20.sp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeScreen(
    container: AppContainer,
    session: SiteSession,
    snackbarHostState: SnackbarHostState,
    onOpenDrawer: () -> Unit,
    onAddSite: () -> Unit,
    onOpenUsers: () -> Unit,
    onOpenCodes: () -> Unit,
    onOpenGroups: () -> Unit,
    onOpenPricing: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    onOpenSecurity: () -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val viewModel: MeViewModel = viewModel(factory = MeViewModel.factory(container, session))
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val currentSite by viewModel.currentSite.collectAsStateWithLifecycle()
    val sites by viewModel.sites.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()

    val colors = AppTheme.colors
    val listState = rememberLazyListState()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var showSiteSwitcher by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var showRedeemSheet by remember { mutableStateOf(false) }
    var showEditProfileSheet by remember { mutableStateOf(false) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }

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
    val checkinEnabled = status?.checkinEnabled == true
    val affCode = uiState.affCode.ifBlank { user?.affCode.orEmpty() }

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
                    bottom = 8.dp + navBarBottom,
                ),
            ) {
                item(key = "profile_head", contentType = "profile") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(enabled = user != null) { showEditProfileSheet = true }
                            .padding(horizontal = 4.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(colors.primarySoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = user?.initial ?: site?.initial ?: "?",
                                color = colors.onPrimarySoft,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = user?.effectiveName ?: site?.name ?: "未登录",
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp),
                            )
                            val sub = if (user != null) {
                                "@${user.username} · ${user.roleLabel} · ${user.group.ifBlank { "default" }} 分组"
                            } else {
                                site?.hostLabel.orEmpty()
                            }
                            Text(
                                text = sub,
                                color = colors.ink2,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Normal,
                                ),
                            )
                        }
                        if (user != null) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = "编辑资料",
                                tint = colors.ink3,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                item(key = "wallet", contentType = "wallet") {
                    val walletTexts = remember(user, status) {
                        val balance = user?.let { formatQuota(it.quota, status) } ?: "--"
                        val used = user?.let { formatQuota(it.usedQuota, status) } ?: "--"
                        val req = user?.let { formatCompact(it.requestCount) } ?: "--"
                        balance to "累计消耗 $used · $req 次请求"
                    }
                    // 原型 `.wallet`：无卡片，余额大字右侧「充值」主色按钮，下一行说明，下面是胶囊按钮。
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, end = 4.dp, top = 4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clearAndSetSemantics {
                                        contentDescription = "余额 ${walletTexts.first}"
                                    },
                            ) {
                                Text(text = "余额", color = colors.ink2, style = WalletLabelStyle)
                                RollingNumber(text = walletTexts.first, color = colors.ink, style = WalletBigStyle)
                            }
                            Box(
                                modifier = Modifier
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(colors.primary)
                                    .clickable { showRedeemSheet = true }
                                    .clearAndSetSemantics {
                                        contentDescription = "充值"
                                        role = Role.Button
                                        onClick { showRedeemSheet = true; true }
                                    }
                                    .padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "充值",
                                    color = colors.onPrimary,
                                    maxLines = 1,
                                    style = PillButtonStyle,
                                )
                            }
                        }
                        RollingNumber(
                            text = walletTexts.second,
                            color = colors.ink3,
                            style = WalletSubStyle,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        if (checkinEnabled) {
                            val queryStatus = uiState.checkedInToday == null || uiState.checkinRefreshFailed
                            val querying = queryStatus && uiState.isRefreshing
                            WalletActionPill(
                                label = when {
                                    uiState.isCheckingIn -> "签到中…"
                                    querying -> "查询签到状态中…"
                                    uiState.checkinRefreshFailed -> "重试查询签到状态"
                                    queryStatus -> "查询签到状态"
                                    uiState.checkedInToday == true -> "今日已签到"
                                    else -> "每日签到"
                                },
                                icon = Icons.Outlined.CheckCircle,
                                enabled = !uiState.isCheckingIn && !querying && (queryStatus || uiState.checkedInToday != true),
                                highlighted = !queryStatus && uiState.checkedInToday == true,
                                loading = uiState.isCheckingIn || querying,
                                onClick = { if (queryStatus) viewModel.refresh() else viewModel.doCheckin() },
                                modifier = Modifier.padding(top = 16.dp),
                            )
                            if (uiState.checkinRefreshFailed) {
                                Text(
                                    text = when (uiState.checkedInToday) {
                                        true -> "刷新失败，上次查询时已签到"
                                        false -> "刷新失败，上次查询时未签到"
                                        null -> "查询失败，今日签到状态未知"
                                    },
                                    color = colors.warn,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                    }
                }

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
                        onClick = { showSiteSwitcher = true },
                    )
                }

                if (isAdmin) {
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

                item(key = "menu_theme", contentType = "menu") {
                    MenuRow(
                        title = "外观",
                        icon = Icons.Outlined.DarkMode,
                        trailingText = themeMode.label,
                        showChevron = true,
                        onClick = { showThemeSheet = true },
                    )
                }

                item(key = "menu_about", contentType = "menu") {
                    MenuRow(
                        title = "关于",
                        icon = Icons.Outlined.Info,
                        trailingText = "v${BuildConfig.VERSION_NAME}",
                        showChevron = true,
                        onClick = { if (site != null) showAboutSheet = true },
                    )
                }

                item(key = "menu_logout", contentType = "menu") {
                    MenuRow(
                        title = "退出登录",
                        icon = Icons.AutoMirrored.Filled.Logout,
                        danger = true,
                        onClick = { showLogoutConfirm = true },
                    )
                }

                if (site != null) {
                    item(key = "footer", contentType = "footer") {
                        val version = status?.version?.ifBlank { site.version } ?: site.version
                        val footer = buildString {
                            append(site.name)
                            if (version.isNotBlank()) {
                                append(" · ")
                                append(version)
                            }
                            append(" · 下拉可刷新资料")
                        }
                        Text(
                            text = footer,
                            color = colors.ink3,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 20.dp, bottom = 24.dp),
                        )
                    }
                }
            }
            }
        }
    }

    if (showRedeemSheet) {
        RedeemCodeSheet(
            submitState = uiState.redeemSheet,
            onClearServerError = viewModel::clearRedeemError,
            onSubmit = viewModel::redeemCode,
            onDismiss = { if (!uiState.isRedeeming) showRedeemSheet = false },
        )
    }

    if (showEditProfileSheet && user != null) {
        EditProfileSheet(
            username = user.username,
            initialDisplayName = user.displayName.ifBlank { user.username },
            submitState = uiState.profileSheet,
            onClearServerError = viewModel::clearProfileError,
            onSave = viewModel::updateDisplayName,
            onDismiss = { if (!uiState.isSavingProfile) showEditProfileSheet = false },
        )
    }

    if (showSiteSwitcher) {
        SiteSwitcherSheet(
            sites = sites,
            currentSiteId = site?.id,
            onSelectSite = viewModel::selectSite,
            onRemoveSite = viewModel::removeSite,
            onAddSite = onAddSite,
            onDismiss = { showSiteSwitcher = false },
        )
    }

    if (showThemeSheet) {
        ThemeModeSheet(
            current = themeMode,
            onSelect = viewModel::setThemeMode,
            onDismiss = { showThemeSheet = false },
        )
    }

    if (showAboutSheet && site != null) {
        AboutSheet(
            site = site,
            status = status,
            onDismiss = { showAboutSheet = false },
        )
    }

    if (showLogoutConfirm && site != null) {
        ConfirmDialog(
            title = "退出登录",
            message = "确定要退出「${site.name}」吗？退出后将撤销当前会话并清除本地凭证。",
            confirmText = "退出登录",
            danger = true,
            onConfirm = {
                showLogoutConfirm = false
                viewModel.logout()
            },
            onDismiss = { showLogoutConfirm = false },
        )
    }
}

@Composable
private fun WalletActionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    loading: Boolean = false,
) {
    val colors = AppTheme.colors
    // 原型 `.wallet .acts button`：36dp 内容宽度胶囊、bg-2；签到完成后变 primary-soft。
    val bg = if (highlighted) colors.primarySoft else colors.bg2
    val fg = if (highlighted) colors.onPrimarySoft else colors.ink
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                if (enabled) onClick { onClick(); true }
            }
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = fg)
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlighted) fg else colors.ink2,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(text = label, color = fg, maxLines = 1, style = WalletActionStyle)
    }
}
