package com.newapi.ops.ui.me

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.newapi.ops.BuildConfig
import com.newapi.ops.data.model.Site
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.data.preferences.ThemeMode
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.DetailKeyValueRow
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.RadioDot
import com.newapi.ops.ui.components.SubmitStateEffect
import com.newapi.ops.ui.theme.MonoTextStyle
import com.newapi.ops.ui.theme.label

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RedeemCodeSheet(
    submitState: SheetSubmitState,
    onClearServerError: () -> Unit,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var key by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    val isSubmitting = submitState.isSubmitting
    val displayError = localError ?: submitState.error

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "兑换码充值",
        subtitle = "输入管理员发放的兑换码，成功后立即到账",
    ) {
        SubmitStateEffect(submitState, onClearError = onClearServerError)
        FormTextField(
            value = key,
            onValueChange = {
                key = it
                localError = null
                onClearServerError()
            },
            placeholder = "粘贴兑换码",
            error = displayError,
            enabled = !isSubmitting,
            textStyle = MonoTextStyle,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    if (key.trim().isEmpty()) {
                        localError = "请输入兑换码"
                    } else {
                        onSubmit(key)
                    }
                },
            ),
        )
        Spacer(Modifier.height(14.dp))
        AppPrimaryButton(
            text = if (isSubmitting) "兑换中…" else "立即兑换",
            loading = isSubmitting,
            onClick = {
                if (key.trim().isEmpty()) {
                    localError = "请输入兑换码"
                } else {
                    onSubmit(key)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditProfileSheet(
    username: String,
    initialDisplayName: String,
    submitState: SheetSubmitState,
    onClearServerError: () -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var displayName by remember { mutableStateOf(initialDisplayName) }
    var localError by remember { mutableStateOf<String?>(null) }
    val isSaving = submitState.isSubmitting
    val displayError = localError ?: submitState.error

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "个人资料",
        subtitle = "@$username",
    ) {
        SubmitStateEffect(submitState, onClearError = onClearServerError)
        FormTextField(
            value = displayName,
            onValueChange = {
                displayName = it
                localError = null
                onClearServerError()
            },
            label = "显示名称",
            placeholder = "输入显示名称",
            error = displayError,
            enabled = !isSaving,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    if (displayName.trim().isEmpty()) {
                        localError = "显示名称不能为空"
                    } else {
                        onSave(displayName)
                    }
                },
            ),
        )
        Spacer(Modifier.height(14.dp))
        AppPrimaryButton(
            text = if (isSaving) "保存中…" else "保存",
            loading = isSaving,
            onClick = {
                if (displayName.trim().isEmpty()) {
                    localError = "显示名称不能为空"
                } else {
                    onSave(displayName)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThemeModeSheet(
    current: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
    onDismiss: () -> Unit,
) {
    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "外观",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ThemeMode.entries.forEach { mode ->
                MenuRow(
                    title = mode.label,
                    trailing = { RadioDot(selected = mode == current) },
                    onClick = {
                        onSelect(mode)
                        close()
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AboutSheet(
    site: Site,
    status: SiteStatus?,
    onDismiss: () -> Unit,
) {
    val siteVersion = status?.version?.ifBlank { site.version } ?: site.version

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "关于",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DetailKeyValueRow("当前站点", site.name, verticalPadding = 4.dp)
            DetailKeyValueRow("站点地址", site.hostLabel, mono = true, verticalPadding = 4.dp)
            DetailKeyValueRow("服务端版本", siteVersion.ifBlank { "未知" }, mono = true, verticalPadding = 4.dp)
            DetailKeyValueRow("客户端版本", "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", mono = true, verticalPadding = 4.dp)
        }
    }
}
