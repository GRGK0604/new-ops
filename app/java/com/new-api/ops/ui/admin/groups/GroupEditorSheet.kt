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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.AppSecondaryButton
import com.newapi.ops.ui.components.AppSheetScope
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.ToggleRow
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.PillInputMonoStyle
import com.newapi.ops.util.asPricingInput
import com.newapi.ops.util.parsePricingInput
import java.util.Locale
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.components.SubmitStateEffect

private val GROUP_NAME_REGEX = Regex("^[a-z0-9_-]+$")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupEditorSheet(
    group: GroupInfo?,
    existingNames: Set<String>,
    submitState: SheetSubmitState,
    onClearServerError: () -> Unit,
    onSave: (name: String, ratio: Double, desc: String, usable: Boolean) -> Unit,
    onDismiss: () -> Unit,
    channelCountLabel: String = "",
    userCountLabel: String = "",
    readOnly: Boolean = false,
    onViewChannels: AppSheetScope.() -> Unit = {},
    onDelete: AppSheetScope.() -> Unit = {},
) {
    val isNew = group == null
    var name by remember(group) { mutableStateOf(group?.name.orEmpty()) }
    // 部分保存后回读同一组时保留草稿；切换只读状态时必须重新取值。
    var ratioText by remember(group?.name, readOnly) {
        mutableStateOf(if (isNew) "1" else group?.ratio?.asPricingInput().orEmpty())
    }
    var desc by remember(group?.name, readOnly) { mutableStateOf(group?.desc.orEmpty()) }
    var usable by remember(group?.name, readOnly) { mutableStateOf(group?.usable == true) }
    var error by remember(group) { mutableStateOf<String?>(null) }
    val isSaving = submitState.isSubmitting
    val displayError = error ?: submitState.error

    val parsedRatio = ratioText.parsePricingInput()
    val ratioPreview = remember(parsedRatio, readOnly) {
        when {
            parsedRatio == null -> if (readOnly) "未获取到有效倍率，仅支持查看" else "倍率必须为有限非负数"
            parsedRatio == 0.0 -> "倍率为 0：这个分组的请求不扣费"
            else -> String.format(Locale.US, "原价 $1.00 的请求，这个分组扣 $%.2f", parsedRatio)
        }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = if (isNew) "新建分组" else group.name,
        subtitle = if (isNew) null else "$channelCountLabel 个渠道 · $userCountLabel 位用户",
    ) {
        SubmitStateEffect(submitState, onClearError = onClearServerError)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (isNew) {
                FormTextField(
                    value = name,
                    onValueChange = {
                        name = it.lowercase(Locale.US)
                        error = null
                        onClearServerError()
                    },
                    label = "分组名称",
                    placeholder = "例如 enterprise",
                    hint = "只能用小写字母、数字、- 和 _，创建后不能修改",
                    enabled = !isSaving,
                    textStyle = PillInputMonoStyle,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
            }

            val ratioInvalid = parsedRatio == null
            FormTextField(
                value = ratioText,
                onValueChange = {
                    ratioText = it
                    error = null
                    onClearServerError()
                },
                label = "倍率",
                placeholder = if (isNew) "1" else "—",
                hint = if (ratioInvalid) null else ratioPreview,
                error = if (ratioInvalid) ratioPreview else null,
                enabled = !readOnly && !isSaving,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Next,
                ),
            )

            FormTextField(
                value = desc,
                onValueChange = {
                    desc = it
                    onClearServerError()
                },
                label = "分组说明",
                placeholder = "可选，开启用户可选时展示给用户",
                enabled = !readOnly && !isSaving,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )

            ToggleRow(
                title = "用户可选",
                subtitle = "允许用户在创建令牌或切换分组时选择",
                checked = usable,
                onCheckedChange = {
                    usable = it
                    onClearServerError()
                },
                enabled = !readOnly && !isSaving,
            )

            if (!isNew) {
                MenuRow(
                    title = "查看这个分组的渠道",
                    icon = Icons.Outlined.Dns,
                    trailingText = channelCountLabel,
                    showChevron = true,
                    onClick = { onViewChannels() },
                )
            }

            if (displayError != null) {
                Text(
                    text = displayError,
                    color = AppTheme.colors.crit,
                    style = MaterialTheme.typography.labelSmall,
                )
            }

            if (!readOnly) {
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!isNew) {
                        AppSecondaryButton(
                            text = "删除",
                            onClick = { onDelete() },
                            enabled = !isSaving,
                            large = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    AppPrimaryButton(
                        text = if (isSaving) "保存中…" else if (isNew) "创建" else "保存",
                        loading = isSaving,
                        onClick = {
                            val trimmedName = name.trim()
                            if (isNew) {
                                when {
                                    trimmedName.isEmpty() -> {
                                        error = "请填写分组名称"
                                        return@AppPrimaryButton
                                    }
                                    !GROUP_NAME_REGEX.matches(trimmedName) -> {
                                        error = "名称只能用小写字母、数字、- 和 _"
                                        return@AppPrimaryButton
                                    }
                                    trimmedName in existingNames -> {
                                        error = "分组「$trimmedName」已存在"
                                        return@AppPrimaryButton
                                    }
                                }
                            }
                            if (parsedRatio == null) {
                                error = "倍率必须为有限非负数"
                                return@AppPrimaryButton
                            }
                            onSave(trimmedName, parsedRatio, desc.trim(), usable)
                        },
                        modifier = Modifier.weight(if (isNew) 1f else 1.6f),
                    )
                }
            }
        }
    }
}
