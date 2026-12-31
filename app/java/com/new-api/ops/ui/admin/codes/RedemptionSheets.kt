package com.newapi.ops.ui.admin.codes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.model.Redemption
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.AppSecondaryButton
import com.newapi.ops.ui.components.AppSheetScope
import com.newapi.ops.ui.components.FieldLabel
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.SelectableChip
import com.newapi.ops.ui.components.Stepper
import com.newapi.ops.ui.components.SubmitStateEffect
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.FormHintStyle
import com.newapi.ops.ui.theme.tabular
import com.newapi.ops.util.displayAmountToQuotaOrNull
import com.newapi.ops.util.formatDateTime
import com.newapi.ops.util.formatNumber
import com.newapi.ops.util.formatQuota
import com.newapi.ops.util.isTokensQuotaDisplay
import com.newapi.ops.util.quotaCurrencySymbol
import com.newapi.ops.util.quotaCurrencyUnitLabel

@Composable
internal fun RedemptionDetailSheet(
    item: Redemption,
    status: SiteStatus?,
    isToggling: Boolean,
    submitState: SheetSubmitState,
    onCopy: AppSheetScope.() -> Unit,
    onToggle: () -> Unit,
    onDelete: AppSheetScope.() -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    val sub = buildString {
        append(formatQuota(item.quota, status))
        append(" · ")
        append(item.statusLabel())
        if (item.createdTime > 0L) {
            append(" · 创建于 ")
            append(formatDateTime(item.createdTime))
        }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = item.name.ifBlank { "兑换码 #${item.id}" },
        subtitle = sub,
    ) {
        SubmitStateEffect(submitState)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.bg2)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Text(
                    text = item.key,
                    color = colors.ink,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                )
            }
            RedemptionTimes(item)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AppPrimaryButton(
                    text = "复制兑换码",
                    onClick = { onCopy() },
                    large = false,
                    modifier = Modifier.weight(1f),
                )
                if (item.status != 3) {
                    AppSecondaryButton(
                        text = if (isToggling) "处理中…" else if (item.status == 1) "禁用" else "启用",
                        onClick = { onToggle() },
                        enabled = !isToggling,
                        large = false,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            MenuRow(
                title = "删除兑换码",
                icon = Icons.Outlined.Delete,
                danger = true,
                onClick = { onDelete() },
            )
        }
    }
}

data class CodeDraft(
    val name: String = "活动兑换码",
    val count: Int = 5,
    val amountText: String = "10",
    val expiryIndex: Int = 0,
    val error: String? = null,
)

@Composable
internal fun CreateRedemptionSheet(
    draft: CodeDraft,
    status: SiteStatus?,
    submitState: SheetSubmitState,
    onChange: (CodeDraft) -> Unit,
    onSubmit: (name: String, count: Int, quota: Long, expiredTime: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    val isCreating = submitState.isSubmitting
    val displayError = draft.error ?: submitState.error

    val expiryPresets = listOf(
        "永不过期" to 0L,
        "7 天" to 7L * 86_400L,
        "30 天" to 30L * 86_400L,
        "90 天" to 90L * 86_400L,
    )
    val symbol = quotaCurrencySymbol(status)
    val isTokens = isTokensQuotaDisplay(status)
    val quickAmounts = remember(isTokens) {
        if (isTokens) {
            listOf(100_000, 500_000, 1_000_000, 5_000_000)
        } else {
            listOf(5, 10, 20, 50, 100)
        }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        dismissEnabled = !isCreating,
        title = "批量生成兑换码",
    ) {
        SubmitStateEffect(submitState)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            RedemptionFields(draft, status, isCreating, quickAmounts, symbol, expiryPresets, onChange)
            displayError?.let { Text(it, color = colors.crit, style = FormHintStyle) }
            RedemptionSubmitAction(draft, status, isCreating, expiryPresets, onChange, onSubmit)
        }
    }
}

@Composable
private fun RedemptionFields(
    draft: CodeDraft,
    status: SiteStatus?,
    isCreating: Boolean,
    quickAmounts: List<Int>,
    symbol: String,
    expiryPresets: List<Pair<String, Long>>,
    onChange: (CodeDraft) -> Unit,
) {
    FormTextField(
        value = draft.name,
        onValueChange = { if (it.length <= 20) onChange(draft.copy(name = it, error = null)) },
        label = "名称（1–20 字）", placeholder = "例如 活动兑换码", enabled = !isCreating,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
    )
    FormTextField(
        value = draft.amountText,
        onValueChange = { onChange(draft.copy(amountText = it, error = null)) },
        label = "单个面额（${quotaCurrencyUnitLabel(status)}）", placeholder = "10", enabled = !isCreating,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        quickAmounts.forEach { value ->
            SelectableChip(
                label = if (symbol.isNotEmpty()) "$symbol$value" else formatNumber(value.toLong()),
                selected = draft.amountText.trim().toDoubleOrNull() == value.toDouble(),
                enabled = !isCreating,
                onClick = { onChange(draft.copy(amountText = value.toString(), error = null)) },
            )
        }
    }
    Column {
        FieldLabel("生成数量（1–100）")
        Stepper(
            value = draft.count,
            onValueChange = { onChange(draft.copy(count = it, error = null)) },
            minValue = if (isCreating) draft.count else 1,
            maxValue = if (isCreating) draft.count else 100,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    Column {
        FieldLabel("有效期")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            expiryPresets.forEachIndexed { index, (label, _) ->
                SelectableChip(
                    label = label,
                    selected = index == draft.expiryIndex,
                    enabled = !isCreating,
                    onClick = { onChange(draft.copy(expiryIndex = index, error = null)) },
                )
            }
        }
    }
}

@Composable
private fun RedemptionSubmitAction(
    draft: CodeDraft,
    status: SiteStatus?,
    isCreating: Boolean,
    expiryPresets: List<Pair<String, Long>>,
    onChange: (CodeDraft) -> Unit,
    onSubmit: (String, Int, Long, Long) -> Unit,
) {
    Spacer(Modifier.height(4.dp))
    AppPrimaryButton(
        text = if (isCreating) "生成中…" else "生成 ${draft.count} 个兑换码",
        loading = isCreating,
        onClick = {
            val name = draft.name.trim()
            val amount = draft.amountText.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
            val quota = amount?.let { displayAmountToQuotaOrNull(it, status) }
            when {
                name.isEmpty() || name.length > 20 -> onChange(draft.copy(error = "名称长度需为 1–20 个字符"))
                amount == null || amount <= 0.0 -> onChange(draft.copy(error = "请输入大于 0 的面额"))
                quota == null -> onChange(draft.copy(error = "面额过大，请调小后再试"))
                quota <= 0L -> onChange(draft.copy(error = "请输入大于 0 的面额"))
                else -> {
                    val offset = expiryPresets[draft.expiryIndex].second
                    val expiry = if (offset > 0L) System.currentTimeMillis() / 1000L + offset else 0L
                    onSubmit(name, draft.count, quota, expiry)
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RedemptionTimes(item: Redemption) {
    if (item.expiredTime > 0L || item.redeemedTime > 0L) {
        val meta = buildString {
            if (item.expiredTime > 0L) {
                append("过期时间：${formatDateTime(item.expiredTime, includeYear = true)}")
            }
            if (item.redeemedTime > 0L) {
                if (isNotEmpty()) append("\n")
                append("兑换时间：${formatDateTime(item.redeemedTime, includeYear = true)}")
                if (item.usedUserId > 0L) append("（用户 #${item.usedUserId}）")
            }
        }
        Text(
            text = meta,
            color = AppTheme.colors.ink2,
            style = MaterialTheme.typography.labelSmall.tabular(),
        )
    }
}
