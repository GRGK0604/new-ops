package com.newapi.ops.ui.admin.users

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.data.model.AdminUser
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.RadioDot
import com.newapi.ops.ui.components.SegmentedControl
import com.newapi.ops.ui.components.SelectableChip
import com.newapi.ops.util.displayAmountToQuotaOrNull
import com.newapi.ops.util.formatNumber
import com.newapi.ops.util.formatQuota
import com.newapi.ops.util.formatRatio
import com.newapi.ops.util.isTokensQuotaDisplay
import com.newapi.ops.util.quotaCurrencySymbol
import com.newapi.ops.util.quotaCurrencyUnitLabel

@Composable
internal fun AdjustQuotaSheet(
    user: AdminUser,
    status: SiteStatus?,
    state: UserDetailSheet.AdjustQuota,
    onModeChange: (QuotaAdjustMode) -> Unit,
    onAmountChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val modeLabels = remember { QuotaAdjustMode.entries.map { it.label } }
    val isSubmitting = state.isSubmitting
    val parsedAmount = state.amountText.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
    val convertedQuota = parsedAmount?.let { displayAmountToQuotaOrNull(it, status) }
    val symbol = quotaCurrencySymbol(status)

    val previewText = remember(state.mode, convertedQuota, user.quota, status) {
        if (convertedQuota == null) {
            "输入金额后会显示调整后的余额"
        } else {
            val next = when (state.mode) {
                QuotaAdjustMode.Add -> user.quota + convertedQuota
                QuotaAdjustMode.Subtract -> (user.quota - convertedQuota).coerceAtLeast(0L)
                QuotaAdjustMode.Override -> convertedQuota.coerceAtLeast(0L)
            }
            "调整后余额：${formatQuota(next, status)}"
        }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        dismissEnabled = !isSubmitting,
        title = "调整额度",
        subtitle = "${user.username} · 当前余额 ${formatQuota(user.quota, status)}",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SegmentedControl(
                options = modeLabels,
                selectedIndex = state.mode.ordinal,
                onSelect = { if (!isSubmitting) onModeChange(QuotaAdjustMode.entries[it]) },
                modifier = Modifier.fillMaxWidth(),
            )
            FormTextField(
                value = state.amountText,
                onValueChange = onAmountChange,
                label = "金额（${quotaCurrencyUnitLabel(status)}）",
                placeholder = "0.00",
                error = state.error,
                hint = previewText,
                enabled = !isSubmitting,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
            )
            QuotaPresets(state, status, symbol, onAmountChange)
            Spacer(Modifier.height(4.dp))
            AppPrimaryButton(
                text = if (isSubmitting) "提交中…" else "确认调整",
                loading = isSubmitting,
                onClick = onSubmit,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun ChangeGroupSheet(
    user: AdminUser,
    groups: List<GroupInfo>,
    isSubmitting: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val currentGroup = user.group.ifBlank { "default" }
    AppBottomSheet(
        onDismissRequest = onDismiss,
        dismissEnabled = !isSubmitting,
        title = "修改分组",
        subtitle = user.username,
    ) {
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

@Composable
internal fun EditUserSheet(
    user: AdminUser,
    state: UserDetailSheet.EditProfile,
    onDisplayNameChange: (String) -> Unit,
    onRemarkChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isSubmitting = state.isSubmitting

    AppBottomSheet(
        onDismissRequest = onDismiss,
        dismissEnabled = !isSubmitting,
        title = "编辑资料与密码",
        subtitle = "@${user.username}",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FormTextField(
                value = state.displayName,
                onValueChange = onDisplayNameChange,
                label = "显示名称",
                placeholder = user.username,
                enabled = !isSubmitting,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            FormTextField(
                value = state.remark,
                onValueChange = onRemarkChange,
                label = "管理员备注",
                placeholder = "仅管理员可见",
                enabled = !isSubmitting,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            FormTextField(
                value = state.newPassword,
                onValueChange = onPasswordChange,
                label = "重置密码（留空则不修改）",
                placeholder = "至少 8 位字符",
                error = state.error,
                hint = if (state.newPassword.isNotEmpty()) "修改密码需要安全验证，提交后将弹出验证窗口" else null,
                enabled = !isSubmitting,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
            )
            Spacer(Modifier.height(4.dp))
            AppPrimaryButton(
                text = if (isSubmitting) "保存中…" else if (state.newPassword.isNotEmpty()) "下一步：安全验证" else "保存修改",
                loading = isSubmitting,
                onClick = onSubmit,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun QuotaPresets(
    state: UserDetailSheet.AdjustQuota,
    status: SiteStatus?,
    symbol: String,
    onAmountChange: (String) -> Unit,
) {
    val isTokens = isTokensQuotaDisplay(status)
    val quickValues = remember(isTokens) {
        if (isTokens) {
            listOf(100_000, 500_000, 1_000_000, 5_000_000)
        } else {
            listOf(5, 10, 50, 100)
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        quickValues.forEach { preset ->
            val label = if (symbol.isNotEmpty()) "$symbol$preset" else formatNumber(preset.toLong())
            SelectableChip(
                label = label,
                selected = state.amountText.trim().toDoubleOrNull() == preset.toDouble(),
                enabled = !state.isSubmitting,
                onClick = { onAmountChange(preset.toString()) },
            )
        }
    }
}
