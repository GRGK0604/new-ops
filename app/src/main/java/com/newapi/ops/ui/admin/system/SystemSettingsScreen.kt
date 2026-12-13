package com.newapi.ops.ui.admin.system

import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.components.skeletonOut
import com.newapi.ops.ui.components.SkeletonTrailing
import com.newapi.ops.ui.components.SkeletonList
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.SubmitStateEffect
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.LocalMenuBleed
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.NoteBox
import com.newapi.ops.ui.components.RadioDot
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SectionLabel
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.ToggleRow
import com.newapi.ops.ui.components.rememberIsScrolled
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.FormHintStyle
import com.newapi.ops.util.formatQuota

@OptIn(ExperimentalMaterial3Api::class)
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
    val currentSite by viewModel.currentSite.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()

    val colors = AppTheme.colors
    val listState = rememberLazyListState()
    val scrolled = listState.rememberIsScrolled()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val siteStatus = currentSite?.id?.let { statuses[it] }

    var showSystemNameSheet by remember { mutableStateOf(false) }
    var showDisplayTypeSheet by remember { mutableStateOf(false) }
    var showCheckinQuotaSheet by remember { mutableStateOf(false) }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)

    val displayTypeOptions = listOf(
        "USD" to "美元（USD）",
        "CNY" to "人民币（CNY）",
        "CUSTOM" to "自定义货币（CUSTOM）",
        "TOKENS" to "原始额度（TOKENS）",
    )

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
            val systemName = uiState.stringOf(SystemSettingsViewModel.KEY_SYSTEM_NAME)
            val displayType = uiState.stringOf(SystemSettingsViewModel.KEY_QUOTA_DISPLAY_TYPE, "USD")
            val checkinMin = uiState.longOf(SystemSettingsViewModel.KEY_CHECKIN_MIN)
            val checkinMax = uiState.longOf(SystemSettingsViewModel.KEY_CHECKIN_MAX)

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
                        item(key = "sec_site", contentType = "header") {
                            SectionLabel("站点与显示", topPadding = 8.dp, horizontalPadding = 0.dp)
                        }
                        item(key = "opt_sys_name", contentType = "menu") {
                            MenuRow(
                                title = "站点名称",
                                trailingText = systemName.ifBlank { "未设置" },
                                showChevron = true,
                                onClick = { showSystemNameSheet = true },
                            )
                        }
                        item(key = "opt_display_type", contentType = "menu") {
                            val label = displayTypeOptions.firstOrNull { it.first.equals(displayType, true) }?.second ?: displayType
                            MenuRow(
                                title = "额度显示单位",
                                trailingText = label,
                                showChevron = true,
                                onClick = { showDisplayTypeSheet = true },
                            )
                        }

                        item(key = "sec_auth", contentType = "header") {
                            SectionLabel("注册与登录", horizontalPadding = 0.dp)
                        }
                        item(key = "opt_register", contentType = "toggle") {
                            ToggleRow(
                                title = "允许新用户注册",
                                checked = uiState.boolOf(SystemSettingsViewModel.KEY_REGISTER_ENABLED),
                                enabled = SystemSettingsViewModel.KEY_REGISTER_ENABLED !in uiState.savingKeys,
                                onCheckedChange = {
                                    viewModel.toggleBool(SystemSettingsViewModel.KEY_REGISTER_ENABLED, "注册")
                                },
                            )
                        }
                        item(key = "opt_pwd_login", contentType = "toggle") {
                            ToggleRow(
                                title = "允许密码登录",
                                checked = uiState.boolOf(SystemSettingsViewModel.KEY_PASSWORD_LOGIN),
                                enabled = SystemSettingsViewModel.KEY_PASSWORD_LOGIN !in uiState.savingKeys,
                                onCheckedChange = {
                                    viewModel.toggleBool(SystemSettingsViewModel.KEY_PASSWORD_LOGIN, "密码登录")
                                },
                            )
                        }
                        item(key = "opt_pwd_reg", contentType = "toggle") {
                            ToggleRow(
                                title = "允许密码注册",
                                checked = uiState.boolOf(SystemSettingsViewModel.KEY_PASSWORD_REGISTER),
                                enabled = SystemSettingsViewModel.KEY_PASSWORD_REGISTER !in uiState.savingKeys,
                                onCheckedChange = {
                                    viewModel.toggleBool(SystemSettingsViewModel.KEY_PASSWORD_REGISTER, "密码注册")
                                },
                            )
                        }
                        item(key = "opt_email_verify", contentType = "toggle") {
                            ToggleRow(
                                title = "注册需要邮箱验证",
                                checked = uiState.boolOf(SystemSettingsViewModel.KEY_EMAIL_VERIFICATION),
                                enabled = SystemSettingsViewModel.KEY_EMAIL_VERIFICATION !in uiState.savingKeys,
                                onCheckedChange = {
                                    viewModel.toggleBool(SystemSettingsViewModel.KEY_EMAIL_VERIFICATION, "注册邮箱验证")
                                },
                            )
                        }

                        item(key = "sec_checkin", contentType = "header") {
                            SectionLabel("每日签到", horizontalPadding = 0.dp)
                        }
                        item(key = "opt_checkin_enabled", contentType = "toggle") {
                            ToggleRow(
                                title = "开启每日签到",
                                subtitle = "允许用户每日签到领取随机额度",
                                checked = uiState.boolOf(SystemSettingsViewModel.KEY_CHECKIN_ENABLED),
                                enabled = SystemSettingsViewModel.KEY_CHECKIN_ENABLED !in uiState.savingKeys,
                                onCheckedChange = {
                                    viewModel.toggleBool(SystemSettingsViewModel.KEY_CHECKIN_ENABLED, "每日签到")
                                },
                            )
                        }
                        item(key = "opt_checkin_quota", contentType = "menu") {
                            val rangeText = "${formatQuota(checkinMin, siteStatus)} ~ ${formatQuota(checkinMax, siteStatus)}"
                            MenuRow(
                                title = "签到奖励额度范围",
                                subtitle = "原始额度：$checkinMin ~ $checkinMax",
                                trailingText = rangeText,
                                showChevron = true,
                                onClick = { showCheckinQuotaSheet = true },
                            )
                        }

                        item(key = "sec_log", contentType = "header") {
                            SectionLabel("日志与数据", horizontalPadding = 0.dp)
                        }
                        item(key = "opt_data_export", contentType = "toggle") {
                            ToggleRow(
                                title = "启用数据统计导出",
                                subtitle = "供概览趋势图与数据看板汇总使用",
                                checked = uiState.boolOf(SystemSettingsViewModel.KEY_DATA_EXPORT),
                                enabled = SystemSettingsViewModel.KEY_DATA_EXPORT !in uiState.savingKeys,
                                onCheckedChange = {
                                    viewModel.toggleBool(SystemSettingsViewModel.KEY_DATA_EXPORT, "数据统计导出")
                                },
                            )
                        }
                        item(key = "opt_log_consume", contentType = "toggle") {
                            ToggleRow(
                                title = "记录消费日志",
                                subtitle = "记录每次模型调用的额度与 Token 消耗",
                                checked = uiState.boolOf(SystemSettingsViewModel.KEY_LOG_CONSUME),
                                enabled = SystemSettingsViewModel.KEY_LOG_CONSUME !in uiState.savingKeys,
                                onCheckedChange = {
                                    viewModel.toggleBool(SystemSettingsViewModel.KEY_LOG_CONSUME, "消费日志记录")
                                },
                            )
                        }

                        item(key = "sec_channel", contentType = "header") {
                            SectionLabel("渠道与分组", horizontalPadding = 0.dp)
                        }
                        item(key = "opt_auto_disable", contentType = "toggle") {
                            ToggleRow(
                                title = "自动禁用异常渠道",
                                subtitle = "上游连续失败时自动暂停调度",
                                checked = uiState.boolOf(SystemSettingsViewModel.KEY_AUTO_DISABLE_CH),
                                enabled = SystemSettingsViewModel.KEY_AUTO_DISABLE_CH !in uiState.savingKeys,
                                onCheckedChange = {
                                    viewModel.toggleBool(SystemSettingsViewModel.KEY_AUTO_DISABLE_CH, "自动禁用异常渠道")
                                },
                            )
                        }
                        item(key = "opt_auto_enable", contentType = "toggle") {
                            ToggleRow(
                                title = "自动恢复可用渠道",
                                subtitle = "定时测速通过后自动重新启用",
                                checked = uiState.boolOf(SystemSettingsViewModel.KEY_AUTO_ENABLE_CH),
                                enabled = SystemSettingsViewModel.KEY_AUTO_ENABLE_CH !in uiState.savingKeys,
                                onCheckedChange = {
                                    viewModel.toggleBool(SystemSettingsViewModel.KEY_AUTO_ENABLE_CH, "自动恢复渠道")
                                },
                            )
                        }
                        item(key = "opt_auto_group", contentType = "toggle") {
                            ToggleRow(
                                title = "默认使用自动分组",
                                subtitle = "新建令牌默认选择 auto 分组",
                                checked = uiState.boolOf(SystemSettingsViewModel.KEY_DEFAULT_AUTO_GROUP),
                                enabled = SystemSettingsViewModel.KEY_DEFAULT_AUTO_GROUP !in uiState.savingKeys,
                                onCheckedChange = {
                                    viewModel.toggleBool(SystemSettingsViewModel.KEY_DEFAULT_AUTO_GROUP, "默认自动分组")
                                },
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
            }
        }
    }

    if (showSystemNameSheet) {
        SystemNameSheet(
            initial = uiState.stringOf(SystemSettingsViewModel.KEY_SYSTEM_NAME),
            submitState = uiState.sheet,
            onClearServerError = viewModel::clearSheetError,
            onSave = { name ->
                viewModel.updateString(
                    key = SystemSettingsViewModel.KEY_SYSTEM_NAME,
                    newValue = name,
                    successMessage = "站点名称已更新为「$name」",
                    fromSheet = true,
                )
            },
            onDismiss = { if (!uiState.sheet.isSubmitting) showSystemNameSheet = false },
        )
    }

    if (showDisplayTypeSheet) {
        val currentType = uiState.stringOf(SystemSettingsViewModel.KEY_QUOTA_DISPLAY_TYPE, "USD")
        AppBottomSheet(
            onDismissRequest = { showDisplayTypeSheet = false },
            title = "额度显示单位",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                displayTypeOptions.forEach { (code, label) ->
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

    if (showCheckinQuotaSheet) {
        CheckinQuotaSheet(
            initialMin = uiState.longOf(SystemSettingsViewModel.KEY_CHECKIN_MIN),
            initialMax = uiState.longOf(SystemSettingsViewModel.KEY_CHECKIN_MAX),
            status = siteStatus,
            submitState = uiState.sheet,
            onClearServerError = viewModel::clearSheetError,
            onSave = viewModel::updateCheckinQuotaRange,
            onDismiss = { if (!uiState.sheet.isSubmitting) showCheckinQuotaSheet = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SystemNameSheet(
    initial: String,
    submitState: SheetSubmitState,
    onClearServerError: () -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember(initial) { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    val isSaving = submitState.isSubmitting
    val displayError = error ?: submitState.error

    AppBottomSheet(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = "修改站点名称",
    ) {
        SubmitStateEffect(submitState, onClearError = onClearServerError)
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            FormTextField(
                value = value,
                onValueChange = {
                    value = it
                    error = null
                    onClearServerError()
                },
                label = "站点名称",
                placeholder = "例如 New API",
                error = displayError,
                enabled = !isSaving,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )
            AppPrimaryButton(
                text = if (isSaving) "保存中…" else "保存",
                loading = isSaving,
                onClick = {
                    val trimmed = value.trim()
                    if (trimmed.isEmpty()) {
                        error = "站点名称不能为空"
                    } else {
                        onSave(trimmed)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CheckinQuotaSheet(
    initialMin: Long,
    initialMax: Long,
    status: SiteStatus?,
    submitState: SheetSubmitState,
    onClearServerError: () -> Unit,
    onSave: (Long, Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var minText by remember(initialMin) { mutableStateOf(initialMin.toString()) }
    var maxText by remember(initialMax) { mutableStateOf(initialMax.toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    val isSaving = submitState.isSubmitting
    val displayError = error ?: submitState.error

    val parsedMin = minText.trim().toLongOrNull()
    val parsedMax = maxText.trim().toLongOrNull()
    val preview = remember(parsedMin, parsedMax, status) {
        if (parsedMin != null && parsedMax != null && parsedMin >= 0L && parsedMax >= parsedMin) {
            "折合 ${formatQuota(parsedMin, status)} ~ ${formatQuota(parsedMax, status)}"
        } else {
            "填写原始额度整数（默认 500,000 = $1.00）"
        }
    }

    AppBottomSheet(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = "签到奖励额度范围",
        subtitle = "每日签到将在此区间内随机发放额度",
    ) {
        SubmitStateEffect(submitState, onClearError = onClearServerError)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FormTextField(
                    value = minText,
                    onValueChange = {
                        minText = it
                        error = null
                        onClearServerError()
                    },
                    label = "最小额度",
                    enabled = !isSaving,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.weight(1f),
                )
                FormTextField(
                    value = maxText,
                    onValueChange = {
                        maxText = it
                        error = null
                        onClearServerError()
                    },
                    label = "最大额度",
                    enabled = !isSaving,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = displayError ?: preview,
                color = if (displayError != null) AppTheme.colors.crit else AppTheme.colors.ink2,
                style = FormHintStyle,
            )
            AppPrimaryButton(
                text = if (isSaving) "保存中…" else "保存",
                loading = isSaving,
                onClick = {
                    when {
                        parsedMin == null || parsedMin < 0L -> error = "最小额度必须为非负整数"
                        parsedMax == null || parsedMax < parsedMin -> error = "最大额度不能小于最小额度"
                        else -> onSave(parsedMin, parsedMax)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
