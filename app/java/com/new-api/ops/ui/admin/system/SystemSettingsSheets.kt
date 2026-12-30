package com.newapi.ops.ui.admin.system

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.SubmitStateEffect
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.FormHintStyle
import com.newapi.ops.util.formatQuota

sealed interface SettingsDraft {
    data class Name(val value: String, val error: String? = null) : SettingsDraft
    data class Checkin(val minText: String, val maxText: String, val error: String? = null) : SettingsDraft
}

@Composable
internal fun SystemNameSheet(
    draft: SettingsDraft.Name,
    submitState: SheetSubmitState,
    onChange: (SettingsDraft.Name) -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val (value, error) = draft
    val isSaving = submitState.isSubmitting
    val displayError = error ?: submitState.error

    AppBottomSheet(
        onDismissRequest = onDismiss,
        dismissEnabled = !isSaving,
        title = "修改站点名称",
    ) {
        SubmitStateEffect(submitState)
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            FormTextField(
                value = value,
                onValueChange = {
                    onChange(draft.copy(value = it, error = null))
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
                        onChange(draft.copy(error = "站点名称不能为空"))
                    } else {
                        onSave(trimmed)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun CheckinQuotaSheet(
    draft: SettingsDraft.Checkin,
    status: SiteStatus?,
    submitState: SheetSubmitState,
    onChange: (SettingsDraft.Checkin) -> Unit,
    onSave: (Long, Long) -> Unit,
    onDismiss: () -> Unit,
) {
    // 部分保存后的回读只更新比较基准，保留当前弹层里的草稿供重试。
    val (minText, maxText, error) = draft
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
        onDismissRequest = onDismiss,
        dismissEnabled = !isSaving,
        title = "签到奖励额度范围",
        subtitle = "每日签到将在此区间内随机发放额度",
    ) {
        SubmitStateEffect(submitState)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CheckinQuotaInputs(draft, isSaving, onChange)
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
                        parsedMin == null || parsedMin < 0L -> onChange(draft.copy(error = "最小额度必须为非负整数"))
                        parsedMax == null || parsedMax < parsedMin -> onChange(draft.copy(error = "最大额度不能小于最小额度"))
                        else -> onSave(parsedMin, parsedMax)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun CheckinQuotaInputs(
    draft: SettingsDraft.Checkin,
    isSaving: Boolean,
    onChange: (SettingsDraft.Checkin) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FormTextField(
            value = draft.minText,
            onValueChange = { onChange(draft.copy(minText = it, error = null)) },
            label = "最小额度",
            enabled = !isSaving,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
            modifier = Modifier.weight(1f),
        )
        FormTextField(
            value = draft.maxText,
            onValueChange = { onChange(draft.copy(maxText = it, error = null)) },
            label = "最大额度",
            enabled = !isSaving,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            modifier = Modifier.weight(1f),
        )
    }
}
