package com.newapi.ops.ui.admin.system

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.LocalMenuBleed
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.NoteBox
import com.newapi.ops.ui.components.RadioDot
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SectionLabel
import com.newapi.ops.ui.components.SkeletonList
import com.newapi.ops.ui.components.SkeletonTrailing
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.ToggleRow
import com.newapi.ops.ui.components.rememberIsScrolled
import com.newapi.ops.ui.components.skeletonOut
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.util.formatQuota

@Composable
fun SystemSettingsScreen(
    container: AppContainer,
    session: SiteSession,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val viewModel: SystemSettingsViewModel = viewModel(factory = SystemSettingsViewModel.factory(container, session))
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()
    val scrolled = listState.rememberIsScrolled()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val siteStatus = statuses[session.siteId]

    var showDisplayTypeSheet by rememberSaveable { mutableStateOf(false) }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)

    SubPageScaffold(
        title = "系统设置",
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
            isEmpty = uiState.options.isEmpty(),
            onRefresh = viewModel::refresh,
            modifier = Modifier.padding(innerPadding),
            skeleton = { exit ->
                // 设置页整页一个区块：骨架整体淡出，内容整体淡入。
                SkeletonList(showHeader = true, showDot = false, trailing = SkeletonTrailing.Value, modifier = Modifier.skeletonOut(exit, 0))
            },
        ) {
            CompositionLocalProvider(LocalMenuBleed provides 12.dp) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().staggerIn(LocalListEnter.current, 0),
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 8.dp,
                        bottom = 24.dp + navBarBottom,
                    ),
                ) {
                    siteAndLoginSettings(uiState, viewModel) { showDisplayTypeSheet = true }

                    checkinSettings(uiState, viewModel, siteStatus)

                    logAndChannelSettings(uiState, viewModel)
                }
            }
        }
    }

    SettingsSheets(uiState, viewModel, siteStatus, showDisplayTypeSheet) { showDisplayTypeSheet = false }
}

private val DisplayTypeOptions = listOf(
    "USD" to "美元（USD）",
    "CNY" to "人民币（CNY）",
    "CUSTOM" to "自定义货币（CUSTOM）",
    "TOKENS" to "原始额度（TOKENS）",
)

@Composable
private fun SettingsToggle(
    uiState: SystemSettingsState,
    viewModel: SystemSettingsViewModel,
    key: String,
    title: String,
    label: String,
    subtitle: String? = null,
) {
    ToggleRow(
        title = title,
        subtitle = subtitle,
        checked = uiState.boolOf(key),
        enabled = key !in uiState.savingKeys,
        onCheckedChange = { viewModel.toggleBool(key, label) },
    )
}

private fun LazyListScope.siteAndLoginSettings(
    uiState: SystemSettingsState,
    viewModel: SystemSettingsViewModel,
    onDisplayType: () -> Unit,
) {
    val systemName = uiState.stringOf(SystemSettingsViewModel.KEY_SYSTEM_NAME)
    val displayType = uiState.stringOf(SystemSettingsViewModel.KEY_QUOTA_DISPLAY_TYPE, "USD")
    item(key = "sec_site", contentType = "header") {
        SectionLabel("站点与显示", topPadding = 8.dp, horizontalPadding = 0.dp)
    }
    item(key = "opt_sys_name", contentType = "menu") {
        MenuRow(
            title = "站点名称",
            trailingText = systemName.ifBlank { "未设置" },
            showChevron = true,
            onClick = { viewModel.setSettingsDraft(SettingsDraft.Name(systemName)) },
        )
    }
    item(key = "opt_display_type", contentType = "menu") {
        val label = DisplayTypeOptions.firstOrNull { it.first.equals(displayType, true) }?.second ?: displayType
        MenuRow(
            title = "额度显示单位",
            trailingText = label,
            showChevron = true,
            onClick = onDisplayType,
        )
    }

    item(key = "sec_auth", contentType = "header") {
        SectionLabel("注册与登录", horizontalPadding = 0.dp)
    }
    item(key = "opt_register", contentType = "toggle") {
        SettingsToggle(
            uiState, viewModel, SystemSettingsViewModel.KEY_REGISTER_ENABLED,
            "允许新用户注册", "注册",
        )
    }
    item(key = "opt_pwd_login", contentType = "toggle") {
        SettingsToggle(
            uiState, viewModel, SystemSettingsViewModel.KEY_PASSWORD_LOGIN,
            "允许密码登录", "密码登录",
        )
    }
    item(key = "opt_pwd_reg", contentType = "toggle") {
        SettingsToggle(
            uiState, viewModel, SystemSettingsViewModel.KEY_PASSWORD_REGISTER,
            "允许密码注册", "密码注册",
        )
    }
    item(key = "opt_email_verify", contentType = "toggle") {
        SettingsToggle(
            uiState, viewModel, SystemSettingsViewModel.KEY_EMAIL_VERIFICATION,
            "注册需要邮箱验证", "注册邮箱验证",
        )
    }
}

private fun LazyListScope.checkinSettings(
    uiState: SystemSettingsState,
    viewModel: SystemSettingsViewModel,
    siteStatus: SiteStatus?,
) {
    val checkinMin = uiState.longOf(SystemSettingsViewModel.KEY_CHECKIN_MIN)
    val checkinMax = uiState.longOf(SystemSettingsViewModel.KEY_CHECKIN_MAX)
    item(key = "sec_checkin", contentType = "header") {
        SectionLabel("每日签到", horizontalPadding = 0.dp)
    }
    item(key = "opt_checkin_enabled", contentType = "toggle") {
        SettingsToggle(
            uiState, viewModel, SystemSettingsViewModel.KEY_CHECKIN_ENABLED,
            "开启每日签到", "每日签到", "允许用户每日签到领取随机额度",
        )
    }
    item(key = "opt_checkin_quota", contentType = "menu") {
        val rangeText = "${formatQuota(checkinMin, siteStatus)} ~ ${formatQuota(checkinMax, siteStatus)}"
        MenuRow(
            title = "签到奖励额度范围",
            subtitle = "原始额度：$checkinMin ~ $checkinMax",
            trailingText = rangeText,
            showChevron = true,
            onClick = {
                viewModel.setSettingsDraft(
                    SettingsDraft.Checkin(
                        checkinMin.toString(),
                        checkinMax.toString(),
                    ),
                )
            },
        )
    }
}

private fun LazyListScope.logAndChannelSettings(
    uiState: SystemSettingsState,
    viewModel: SystemSettingsViewModel,
) {
    item(key = "sec_log", contentType = "header") {
        SectionLabel("日志与数据", horizontalPadding = 0.dp)
    }
    item(key = "opt_data_export", contentType = "toggle") {
        SettingsToggle(
            uiState, viewModel, SystemSettingsViewModel.KEY_DATA_EXPORT,
            "启用数据统计导出", "数据统计导出", "供概览趋势图与数据看板汇总使用",
        )
    }
    item(key = "opt_log_consume", contentType = "toggle") {
        SettingsToggle(
            uiState, viewModel, SystemSettingsViewModel.KEY_LOG_CONSUME,
            "记录消费日志", "消费日志记录", "记录每次模型调用的额度与 Token 消耗",
        )
    }

    item(key = "sec_channel", contentType = "header") {
        SectionLabel("渠道与分组", horizontalPadding = 0.dp)
    }
    item(key = "opt_auto_disable", contentType = "toggle") {
        SettingsToggle(
            uiState, viewModel, SystemSettingsViewModel.KEY_AUTO_DISABLE_CH,
            "自动禁用异常渠道", "自动禁用异常渠道", "上游连续失败时自动暂停调度",
        )
    }
    item(key = "opt_auto_enable", contentType = "toggle") {
        SettingsToggle(
            uiState, viewModel, SystemSettingsViewModel.KEY_AUTO_ENABLE_CH,
            "自动恢复可用渠道", "自动恢复渠道", "定时测速通过后自动重新启用",
        )
    }
    item(key = "opt_auto_group", contentType = "toggle") {
        SettingsToggle(
            uiState, viewModel, SystemSettingsViewModel.KEY_DEFAULT_AUTO_GROUP,
            "默认使用自动分组", "默认自动分组", "新建令牌默认选择 auto 分组",
        )
    }

    item(key = "web_note", contentType = "note") {
        Spacer(Modifier.height(16.dp))
        NoteBox(
            text = "支付网关、OAuth 密钥、SMTP 邮件服务等复杂配置，请前往网页端「系统设置」进行修改。",
            icon = Icons.Outlined.Settings,
            critical = false,
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SettingsSheets(
    uiState: SystemSettingsState,
    viewModel: SystemSettingsViewModel,
    siteStatus: SiteStatus?,
    showDisplayTypeSheet: Boolean,
    onDismiss: () -> Unit,
) {
    (uiState.settingsDraft as? SettingsDraft.Name)?.let { draft ->
        SystemNameSheet(
            draft = draft,
            submitState = uiState.sheet,
            onChange = viewModel::setSettingsDraft,
            onSave = { name ->
                viewModel.updateString(
                    key = SystemSettingsViewModel.KEY_SYSTEM_NAME,
                    newValue = name,
                    successMessage = "站点名称已更新为「$name」",
                    fromSheet = true,
                )
            },
            onDismiss = { viewModel.setSettingsDraft(null) },
        )
    }

    if (showDisplayTypeSheet) {
        val currentType = uiState.stringOf(SystemSettingsViewModel.KEY_QUOTA_DISPLAY_TYPE, "USD")
        AppBottomSheet(
            onDismissRequest = onDismiss,
            title = "额度显示单位",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                DisplayTypeOptions.forEach { (code, label) ->
                    val selected = currentType.equals(code, ignoreCase = true)
                    MenuRow(
                        title = label,
                        trailing = { RadioDot(selected = selected) },
                        onClick = {
                            if (!selected) {
                                viewModel.updateString(
                                    key = SystemSettingsViewModel.KEY_QUOTA_DISPLAY_TYPE,
                                    newValue = code,
                                    successMessage = "额度显示单位已切换为 $label",
                                )
                            }
                            close()
                        },
                    )
                }
            }
        }
    }

    (uiState.settingsDraft as? SettingsDraft.Checkin)?.let { draft ->
        CheckinQuotaSheet(
            draft = draft,
            status = siteStatus,
            submitState = uiState.sheet,
            onChange = viewModel::setSettingsDraft,
            onSave = viewModel::updateCheckinQuotaRange,
            onDismiss = { viewModel.setSettingsDraft(null) },
        )
    }
}
