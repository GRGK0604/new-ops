package com.newapi.ops.ui.admin.codes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.newapi.ops.util.quotaCurrencySymbol
import com.newapi.ops.util.quotaCurrencyUnitLabel

@OptIn(ExperimentalMaterial3Api::class)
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
        SubmitStateEffect(submitState, onClearError = {})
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
                    color = colors.ink2,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                )
            }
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CreateRedemptionSheet(
    status: SiteStatus?,
    submitState: SheetSubmitState,
    onClearServerError: () -> Unit,
    onSubmit: (name: String, count: Int, quota: Long, expiredTime: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    var name by remember { mutableStateOf("活动兑换码") }
    var count by remember { mutableIntStateOf(5) }
    var amountText by remember { mutableStateOf("10") }
    var expiryIndex by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val isCreating = submitState.isSubmitting
    val displayError = error ?: submitState.error

    val expiryPresets = listOf(
        "永不过期" to 0L,
        "7 天" to 7L * 86_400L,
        "30 天" to 30L * 86_400L,
        "90 天" to 90L * 86_400L,
    )
    val symbol = quotaCurrencySymbol(status)
    val quickAmounts = remember(status?.quotaDisplayType) {
        if (status?.quotaDisplayType.equals("TOKENS", ignoreCase = true)) {
            listOf(100_000, 500_000, 1_000_000, 5_000_000)
        } else {
            listOf(5, 10, 20, 50, 100)
        }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "批量生成兑换码",
    ) {
        SubmitStateEffect(submitState, onClearError = onClearServerError)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FormTextField(
                value = name,
                onValueChange = {
                    if (it.length <= 20) name = it
                    error = null
                    onClearServerError()
                },
                label = "名称（1–20 字）",
                placeholder = "例如 活动兑换码",
                enabled = !isCreating,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            FormTextField(
                value = amountText,
                onValueChange = {
                    amountText = it
                    error = null
                    onClearServerError()
                },
                label = "单个面额（${quotaCurrencyUnitLabel(status)}）",
                placeholder = "10",
                enabled = !isCreating,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                quickAmounts.forEach { v ->
                    val label = if (symbol.isNotEmpty()) "$symbol$v" else formatNumber(v.toLong())
                    SelectableChip(
                        label = label,
                        selected = amountText.trim().toDoubleOrNull() == v.toDouble(),
                        enabled = !isCreating,
                        onClick = {
                            amountText = v.toString()
                            error = null
                        },
                    )
                }
            }

            Column {
                FieldLabel("生成数量（1–100）")
                Stepper(
                    value = count,
                    onValueChange = { count = it },
                    minValue = 1,
                    maxValue = 100,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Column {
                FieldLabel("有效期")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    expiryPresets.forEachIndexed { idx, (label, _) ->
                        SelectableChip(
                            label = label,
                            selected = idx == expiryIndex,
                            enabled = !isCreating,
                            onClick = { expiryIndex = idx },
                        )
                    }
                }
            }

            if (displayError != null) {
                Text(
                    text = displayError,
                    color = colors.crit,
                    style = FormHintStyle,
                )
            }

            Spacer(Modifier.height(4.dp))
            AppPrimaryButton(
                text = if (isCreating) "生成中…" else "生成 $count 个兑换码",
                loading = isCreating,
                onClick = {
                    val n = name.trim()
                    val amt = amountText.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
                    val quota = amt?.let { displayAmountToQuotaOrNull(it, status) }
                    when {
                        n.isEmpty() || n.length > 20 -> error = "名称长度需为 1–20 个字符"
                        amt == null || amt <= 0.0 -> error = "请输入大于 0 的面额"
                        quota == null -> error = "面额过大，请调小后再试"
                        quota <= 0L -> error = "请输入大于 0 的面额"
                        else -> {
                            val offset = expiryPresets[expiryIndex].second
                            val exp = if (offset > 0L) (System.currentTimeMillis() / 1000L) + offset else 0L
                            onSubmit(n, count, quota, exp)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
