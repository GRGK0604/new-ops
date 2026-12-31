package com.newapi.ops.ui.admin.groups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.AppSecondaryButton
import com.newapi.ops.ui.components.AppSheetScope
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.SubmitStateEffect
import com.newapi.ops.ui.components.ToggleRow
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.PillInputMonoStyle
import com.newapi.ops.util.asPricingInput
import com.newapi.ops.util.parsePricingInput
import java.util.Locale

data class GroupDraft(
    val name: String = "",
    val ratioText: String = "1",
    val desc: String = "",
    val usable: Boolean = false,
    val error: String? = null,
    val isNew: Boolean = true,
) {
    companion object {
        fun from(group: GroupInfo) = GroupDraft(
            name = group.name,
            ratioText = group.ratio?.asPricingInput().orEmpty(),
            desc = group.desc,
            usable = group.usable,
            isNew = false,
        )
    }
}

private val GROUP_NAME_REGEX = Regex("^[a-z0-9_-]+$")

@Composable
fun GroupEditorSheet(
    draft: GroupDraft,
    existingNames: Set<String>,
    submitState: SheetSubmitState,
    onChange: (GroupDraft) -> Unit,
    onSave: (name: String, ratio: Double, desc: String, usable: Boolean) -> Unit,
    onDismiss: () -> Unit,
    channelCountLabel: String = "",
    userCountLabel: String = "",
    readOnly: Boolean = false,
    configError: String? = null,
    onRetryConfig: (() -> Unit)? = null,
    onViewChannels: AppSheetScope.() -> Unit = {},
    onDelete: (AppSheetScope.() -> Unit)? = null,
) {
    val isNew = draft.isNew
    val isSaving = submitState.isSubmitting
    val displayError = draft.error ?: submitState.error

    val parsedRatio = draft.ratioText.parsePricingInput()
    val ratioPreview = remember(parsedRatio, readOnly) {
        when {
            parsedRatio == null -> if (readOnly) "缺少有效倍率，无法编辑" else "倍率必须为有限非负数"
            parsedRatio == 0.0 -> "倍率为 0：这个分组的请求不扣费"
            else -> String.format(Locale.US, "原价 $1.00 的请求，这个分组扣 $%.2f", parsedRatio)
        }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        dismissEnabled = !isSaving,
        title = if (isNew) "新建分组" else draft.name,
        subtitle = if (isNew) null else "$channelCountLabel 个渠道 · $userCountLabel 位用户",
    ) {
        SubmitStateEffect(submitState)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GroupEditorFields(draft, isNew, isSaving, readOnly, ratioPreview, parsedRatio, onChange)
            if (!isNew) GroupChannelLink(channelCountLabel, onViewChannels)
            displayError?.let { Text(it, color = AppTheme.colors.crit, style = MaterialTheme.typography.labelSmall) }
            if (configError != null) {
                Text("读取分组配置失败，$configError", color = AppTheme.colors.crit, style = MaterialTheme.typography.labelSmall)
                AppSecondaryButton(
                    text = if (onRetryConfig == null) "正在重新加载…" else "重新加载分组配置",
                    onClick = { onRetryConfig?.invoke() },
                    enabled = onRetryConfig != null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            GroupEditorActions(
                draft = draft,
                isNew = isNew,
                isSaving = isSaving,
                readOnly = readOnly,
                existingNames = existingNames,
                parsedRatio = parsedRatio,
                onChange = onChange,
                onSave = onSave,
                onDelete = onDelete,
            )
        }
    }
}

@Composable
private fun GroupEditorFields(
    draft: GroupDraft,
    isNew: Boolean,
    isSaving: Boolean,
    readOnly: Boolean,
    ratioPreview: String,
    parsedRatio: Double?,
    onChange: (GroupDraft) -> Unit,
) {
    if (isNew) FormTextField(
        value = draft.name,
        onValueChange = { onChange(draft.copy(name = it.lowercase(Locale.US), error = null)) },
        label = "分组名称",
        placeholder = "例如 enterprise",
        hint = "只能用小写字母、数字、- 和 _，创建后不能修改",
        enabled = !isSaving,
        textStyle = PillInputMonoStyle,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
    )
    FormTextField(
        value = draft.ratioText,
        onValueChange = { onChange(draft.copy(ratioText = it, error = null)) },
        label = "倍率",
        placeholder = if (isNew) "1" else "—",
        hint = ratioPreview.takeUnless { parsedRatio == null },
        error = ratioPreview.takeIf { parsedRatio == null },
        enabled = !readOnly && !isSaving,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
    )
    FormTextField(
        value = draft.desc,
        onValueChange = { onChange(draft.copy(desc = it, error = null)) },
        label = "分组说明",
        placeholder = "可选，开启用户可选时展示给用户",
        enabled = !readOnly && !isSaving,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
    )
    ToggleRow(
        title = "用户可选",
        subtitle = "允许用户在创建令牌或切换分组时选择",
        checked = draft.usable,
        onCheckedChange = { onChange(draft.copy(usable = it, error = null)) },
        enabled = !readOnly && !isSaving,
    )
}

@Composable
private fun AppSheetScope.GroupChannelLink(channelCountLabel: String, onViewChannels: AppSheetScope.() -> Unit) {
    MenuRow(
        title = "查看这个分组的渠道",
        icon = Icons.Outlined.Dns,
        trailingText = channelCountLabel,
        showChevron = true,
        onClick = { onViewChannels() },
    )
}

@Composable
private fun AppSheetScope.GroupEditorActions(
    draft: GroupDraft,
    isNew: Boolean,
    isSaving: Boolean,
    readOnly: Boolean,
    existingNames: Set<String>,
    parsedRatio: Double?,
    onChange: (GroupDraft) -> Unit,
    onSave: (String, Double, String, Boolean) -> Unit,
    onDelete: (AppSheetScope.() -> Unit)?,
) {
    if (readOnly && onDelete == null) return
    Spacer(Modifier.height(2.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        onDelete?.let {
            AppSecondaryButton("删除", { onDelete() }, enabled = !isSaving, large = true, modifier = Modifier.weight(1f))
        }
        if (!readOnly) AppPrimaryButton(
            text = if (isSaving) "保存中…" else if (isNew) "创建" else "保存",
            loading = isSaving,
            onClick = {
                val trimmedName = draft.name.trim()
                when {
                    isNew && trimmedName.isEmpty() -> onChange(draft.copy(error = "请填写分组名称"))
                    isNew && !GROUP_NAME_REGEX.matches(trimmedName) -> onChange(draft.copy(error = "名称只能用小写字母、数字、- 和 _"))
                    isNew && trimmedName in existingNames -> onChange(draft.copy(error = "分组「$trimmedName」已存在"))
                    parsedRatio == null -> onChange(draft.copy(error = "倍率必须为有限非负数"))
                    else -> onSave(trimmedName, parsedRatio, draft.desc.trim(), draft.usable)
                }
            },
            modifier = Modifier.weight(if (isNew) 1f else 1.6f),
        )
    }
}
