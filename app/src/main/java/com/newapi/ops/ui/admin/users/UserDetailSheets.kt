package com.newapi.ops.ui.admin.users

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.data.model.AdminUser
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.AppSheetScope
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.RadioDot
import com.newapi.ops.ui.components.SegmentedControl
import com.newapi.ops.ui.components.SelectableChip
import com.newapi.ops.ui.components.SubmitStateEffect
import com.newapi.ops.util.displayAmountToQuotaOrNull
import com.newapi.ops.util.formatNumber
import com.newapi.ops.util.formatQuota
import com.newapi.ops.util.formatRatio
import com.newapi.ops.util.quotaCurrencySymbol
import com.newapi.ops.util.quotaCurrencyUnitLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdjustQuotaSheet(
    user: AdminUser,
    status: SiteStatus?,
    isBusy: Boolean,
    submitState: SheetSubmitState,
    onClearServerError: () -> Unit,
    onSubmit: (mode: String, quotaValue: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val modes = listOf("add" to "增加", "subtract" to "扣减", "override" to "覆盖")
    var modeIndex by remember { mutableIntStateOf(0) }
    var amountText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val displayError = error ?: submitState.error

    val parsedAmount = amountText.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
    val convertedQuota = parsedAmount?.let { displayAmountToQuotaOrNull(it, status) }
    val modeKey = modes[modeIndex].first
    val symbol = quotaCurrencySymbol(status)
    val quickValues = remember(status?.quotaDisplayType) {
        if (status?.quotaDisplayType.equals("TOKENS", ignoreCase = true)) {
            listOf(100_000, 500_000, 1_000_000, 5_000_000)
        } else {
            listOf(5, 10, 50, 100)
        }
    }

    val previewText = remember(modeKey, convertedQuota, user.quota, status) {
        if (convertedQuota == null) {
            "输入金额后会显示调整后的余额"
        } else {
            val next = when (modeKey) {
                "add" -> user.quota + convertedQuota
                "subtract" -> (user.quota - convertedQuota).coerceAtLeast(0L)
                else -> convertedQuota.coerceAtLeast(0L)
            }
            "调整后余额：${formatQuota(next, status)}"
        }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "调整额度",
        subtitle = "${user.username} · 当前余额 ${formatQuota(user.quota, status)}",
    ) {
        SubmitStateEffect(submitState, onClearError = onClearServerError)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SegmentedControl(
                options = modes.map { it.second },
                selectedIndex = modeIndex,
                onSelect = {
                    modeIndex = it
                    error = null
                    onClearServerError()
                },
                modifier = Modifier.fillMaxWidth(),
            )
            FormTextField(
                value = amountText,
                onValueChange = {
                    amountText = it
                    error = null
                    onClearServerError()
                },
                label = "金额（${quotaCurrencyUnitLabel(status)}）",
                placeholder = "0.00",
                error = displayError,
                hint = previewText,
                enabled = !isBusy,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                quickValues.forEach { preset ->
                    val label = if (symbol.isNotEmpty()) "$symbol$preset" else formatNumber(preset.toLong())
                    SelectableChip(
                        label = label,
                        selected = amountText.trim().toDoubleOrNull() == preset.toDouble(),
                        enabled = !isBusy,
                        onClick = {
                            amountText = preset.toString()
                            error = null
                            onClearServerError()
                        },
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            AppPrimaryButton(
                text = if (isBusy) "提交中…" else "确认调整",
                loading = isBusy,
                onClick = {
                    val v = parsedAmount
                    if (v == null || v < 0.0) {
                        error = "请输入有效的非负金额"
                        return@AppPrimaryButton
                    }
                    val quota = displayAmountToQuotaOrNull(v, status)
                    if (quota == null) {
                        error = "金额过大，请调小后再试"
                        return@AppPrimaryButton
                    }
                    if (modeKey != "override" && quota <= 0L) {
                        error = "增减金额必须大于 0"
                        return@AppPrimaryButton
                    }
                    onSubmit(modeKey, quota)
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChangeGroupSheet(
    user: AdminUser,
    groups: List<GroupInfo>,
    submitState: SheetSubmitState,
    onClearServerError: () -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val currentGroup = user.group.ifBlank { "default" }
    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "修改分组",
        subtitle = user.username,
    ) {
        SubmitStateEffect(submitState, onClearError = onClearServerError)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (groups.isEmpty()) {
                MenuRow(
                    title = "default",
                    trailing = { RadioDot(selected = currentGroup == "default") },
                    onClick = { onSelect("default") },
                )
            } else {
                groups.forEach { g ->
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
                        trailing = { RadioDot(selected = currentGroup == g.name) },
                        onClick = { onSelect(g.name) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditUserSheet(
    user: AdminUser,
    isBusy: Boolean,
    submitState: SheetSubmitState,
    onClearServerError: () -> Unit,
    onSubmit: AppSheetScope.(displayName: String, remark: String, newPassword: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var displayName by remember(user) { mutableStateOf(user.displayName) }
    var remark by remember(user) { mutableStateOf(user.remark.orEmpty()) }
    var newPassword by remember(user) { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val displayError = error ?: submitState.error

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "编辑资料与密码",
        subtitle = "@${user.username}",
    ) {
        SubmitStateEffect(submitState, onClearError = onClearServerError)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FormTextField(
                value = displayName,
                onValueChange = {
                    displayName = it
                    onClearServerError()
                },
                label = "显示名称",
                placeholder = user.username,
                enabled = !isBusy,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            FormTextField(
                value = remark,
                onValueChange = {
                    remark = it
                    onClearServerError()
                },
                label = "管理员备注",
                placeholder = "仅管理员可见",
                enabled = !isBusy,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            FormTextField(
                value = newPassword,
                onValueChange = {
                    newPassword = it
                    error = null
                    onClearServerError()
                },
                label = "重置密码（留空则不修改）",
                placeholder = "至少 8 位字符",
                error = displayError,
                hint = if (newPassword.isNotEmpty()) "修改密码需要安全验证，提交后将弹出验证窗口" else null,
                enabled = !isBusy,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
            )
            Spacer(Modifier.height(4.dp))
            AppPrimaryButton(
                text = if (isBusy) "保存中…" else if (newPassword.isNotEmpty()) "下一步：安全验证" else "保存修改",
                loading = isBusy,
                onClick = {
                    if (newPassword.isNotEmpty() && newPassword.length < 8) {
                        error = "新密码至少需要 8 位"
                        return@AppPrimaryButton
                    }
                    onSubmit(displayName.trim(), remark.trim(), newPassword.takeIf { it.isNotEmpty() })
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
