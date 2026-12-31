package com.newapi.ops.ui.tokens

import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.AdvancedSection
import com.newapi.ops.ui.components.FieldLabel
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.RevealTarget
import com.newapi.ops.ui.components.revealFocus
import com.newapi.ops.ui.components.revealTarget
import com.newapi.ops.ui.theme.FormHintStyle
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.components.SearchField
import com.newapi.ops.ui.components.SelectableChip
import com.newapi.ops.ui.components.TextLinkAction
import com.newapi.ops.ui.components.ToggleRow
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.util.formatDate
import com.newapi.ops.util.formatRatio
import com.newapi.ops.util.isTokensQuotaDisplay
import com.newapi.ops.util.quotaCurrencySymbol
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortDateFmt = DateTimeFormatter.ofPattern("M/d", Locale.US)
private val fullDateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TokenQuotaFields(
    uiState: TokenFormState,
    viewModel: TokenFormViewModel,
    siteStatus: SiteStatus?,
    quotaTarget: RevealTarget,
) {
    val draft = uiState.draft
    val isTokens = isTokensQuotaDisplay(siteStatus)
    val sym = quotaCurrencySymbol(siteStatus)
    Column(modifier = Modifier.revealTarget(quotaTarget)) {
        FieldLabel(if (uiState.isEdit) "剩余额度" else "额度")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuotaPreset.entries.forEach { preset ->
                val label = when (preset) {
                    QuotaPreset.Unlimited -> "无限额度"
                    QuotaPreset.Custom -> "自定义"
                    else -> if (isTokens) {
                        val v = TokenFormViewModel.presetDisplayAmount(preset, siteStatus)?.toLong() ?: 0L
                        if (v >= 1_000_000L) "${v / 1_000_000L}M" else "${v / 1_000L}K"
                    } else {
                        "$sym${preset.label}"
                    }
                }
                SelectableChip(
                    label = label,
                    selected = draft.quotaPreset == preset,
                    onClick = { viewModel.selectQuotaPreset(preset) },
                )
            }
        }

        AnimatedVisibility(
            visible = draft.quotaPreset == QuotaPreset.Custom,
            enter = expandVertically(Motion.moveTween(Motion.Slow)) + fadeIn(Motion.standardTween(Motion.Medium)),
            exit = shrinkVertically(Motion.moveTween(Motion.Slow)) + fadeOut(Motion.fadeOutFast()),
        ) {
            FormTextField(
                value = draft.customQuotaText,
                onValueChange = viewModel::updateCustomQuota,
                placeholder = if (isTokens) "输入额度数值（tokens）" else "输入金额（$sym）",
                error = uiState.quotaError,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (isTokens) KeyboardType.Number else KeyboardType.Decimal,
                ),
                modifier = Modifier.padding(top = 8.dp).revealFocus(quotaTarget),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TokenExpiryFields(
    uiState: TokenFormState,
    viewModel: TokenFormViewModel,
    expiryTarget: RevealTarget,
    onCustomDate: () -> Unit,
) {
    val colors = AppTheme.colors
    val draft = uiState.draft
    // 只滚动不聚焦：这一组是选择胶囊，没有输入框。
    Column(modifier = Modifier.revealTarget(expiryTarget)) {
        FieldLabel("有效期")
        val existing = uiState.existingToken
        val expiryPresets = remember(existing?.expiredTime) {
            ExpiryPreset.entries.filter { preset ->
                preset != ExpiryPreset.Keep || (existing != null && existing.expiredTime > 0L)
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            expiryPresets.forEach { preset ->
                val label = when (preset) {
                    ExpiryPreset.Keep -> {
                        val exp = existing?.expiredTime ?: -1L
                        val nowSec = System.currentTimeMillis() / 1000L
                        if (exp in 1..nowSec) "保持（已过期）" else "保持 · ${formatDate(exp)}"
                    }
                    ExpiryPreset.Custom -> {
                        val d = draft.customExpiryDate
                        if (draft.expiryPreset == ExpiryPreset.Custom && d != null) {
                            "自定义 · ${d.format(shortDateFmt)}"
                        } else {
                            "自定义日期"
                        }
                    }
                    else -> preset.label
                }
                SelectableChip(
                    label = label,
                    selected = draft.expiryPreset == preset,
                    onClick = {
                        if (preset == ExpiryPreset.Custom) {
                            onCustomDate()
                        } else {
                            viewModel.selectExpiryPreset(preset)
                        }
                    },
                )
            }
        }
        if (draft.expiryPreset == ExpiryPreset.Custom && draft.customExpiryDate != null) {
            Text(
                text = "将于 ${draft.customExpiryDate.format(fullDateFmt)} 23:59 到期（点击「自定义」可重新选择）",
                color = colors.ink3,
                style = FormHintStyle,
                modifier = Modifier.padding(start = 2.dp, top = 6.dp),
            )
        }
        if (uiState.expiryError != null) {
            Text(
                text = uiState.expiryError,
                color = colors.crit,
                style = FormHintStyle,
                modifier = Modifier.padding(start = 2.dp, top = 6.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TokenGroupFields(
    uiState: TokenFormState,
    viewModel: TokenFormViewModel,
) {
    val colors = AppTheme.colors
    val draft = uiState.draft
    if (uiState.groupOptions.isNotEmpty()) {
        Column {
            FieldLabel("分组")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                uiState.groupOptions.forEach { opt ->
                    val suffix = when {
                        opt.isAuto -> "自动"
                        opt.ratio != null -> formatRatio(opt.ratio)
                        else -> null
                    }
                    val label = if (suffix != null) "${opt.name} $suffix" else opt.name
                    SelectableChip(
                        label = label,
                        selected = draft.group == opt.name,
                        onClick = { viewModel.selectGroup(opt.name) },
                    )
                }
            }
            val selectedDesc = uiState.groupOptions
                .firstOrNull { it.name == draft.group }
                ?.desc
                ?.takeIf { it.isNotBlank() }
            if (selectedDesc != null) {
                Text(
                    text = selectedDesc,
                    color = colors.ink3,
                    style = FormHintStyle,
                    modifier = Modifier.padding(start = 2.dp, top = 6.dp),
                )
            }
        }
    }

    if (draft.group == "auto") {
        if (uiState.autoGroupCandidates.isNotEmpty()) {
            Column {
                val limitHint = if (uiState.autoGroupMaxCount > 0) "（最多 ${uiState.autoGroupMaxCount} 个）" else ""
                FieldLabel("自动分组顺序$limitHint")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    uiState.autoGroupCandidates.forEach { g ->
                        val idx = draft.selectedAutoGroups.indexOf(g)
                        SelectableChip(
                            label = if (idx >= 0) "${idx + 1}. $g" else g,
                            selected = idx >= 0,
                            onClick = { viewModel.toggleAutoGroup(g) },
                        )
                    }
                }
            }
        }
        ToggleRow(
            title = "跨分组重试",
            subtitle = "自动分组调用失败时尝试下一个可用分组",
            checked = draft.crossGroupRetry,
            onCheckedChange = viewModel::setCrossGroupRetry,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TokenModelLimits(
    uiState: TokenFormState,
    viewModel: TokenFormViewModel,
    modelSearch: String,
    onSearch: (String) -> Unit,
) {
    val colors = AppTheme.colors
    val draft = uiState.draft
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val countText = if (draft.selectedModels.isEmpty()) "不选为不限" else "已选 ${draft.selectedModels.size} 个"
            FieldLabel("限制模型 · $countText", Modifier.padding(top = 0.dp))
            if (draft.selectedModels.isNotEmpty()) {
                TextLinkAction(text = "清空", onClick = viewModel::clearModels)
            }
        }
        val filtering = modelSearch.isNotBlank()
        val shownModels = remember(uiState.availableModels, modelSearch) {
            val q = modelSearch.trim().lowercase(Locale.US)
            if (q.isEmpty()) uiState.availableModels
            else uiState.availableModels.filter { q in it.lowercase(Locale.US) }
        }
        if (uiState.availableModels.size > 10) {
            SearchField(
                query = modelSearch,
                onQueryChange = onSearch,
                placeholder = "筛选模型名称",
                trailing = {
                    // 只作用于这次筛出来的模型：没全选时全部加入，已全选时只把它们移出，其他已选不动。
                    val allShownSelected = shownModels.all { it in draft.selectedModels }
                    AnimatedVisibility(
                        visible = filtering && shownModels.isNotEmpty(),
                        enter = fadeIn(Motion.fadeInAfterExit()),
                        exit = fadeOut(Motion.fadeOutFast()),
                    ) {
                        AnimatedContent(
                            targetState = allShownSelected,
                            transitionSpec = { Motion.contentSwap() },
                            label = "model_select_shown",
                        ) { allSelected ->
                            TextLinkAction(
                                text = if (allSelected) "取消全选" else "全选",
                                onClick = { viewModel.setModelsSelected(shownModels, !allSelected) },
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        }
                    }
                },
            )
        }
        if (shownModels.isEmpty()) {
            Text(
                text = if (uiState.availableModels.isEmpty()) "暂无可选模型" else "没有匹配的模型",
                color = colors.ink3,
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                shownModels.forEach { m ->
                    SelectableChip(
                        label = m,
                        selected = m in draft.selectedModels,
                        mono = true,
                        onClick = { viewModel.toggleModel(m) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TokenRestrictions(
    uiState: TokenFormState,
    viewModel: TokenFormViewModel,
    allowIpsTarget: RevealTarget,
) {
    val draft = uiState.draft
    var modelSearch by remember { mutableStateOf("") }
    AdvancedSection(
        expanded = uiState.advancedExpanded,
        onToggle = viewModel::toggleAdvanced,
        modifier = Modifier.padding(top = 0.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            TokenGroupFields(uiState, viewModel)
            TokenModelLimits(uiState, viewModel, modelSearch) { modelSearch = it }
            FormTextField(
                value = draft.allowIps,
                onValueChange = viewModel::updateAllowIps,
                label = "IP 白名单",
                placeholder = "每行一个 IP 或 CIDR，留空不限",
                error = uiState.allowIpsError,
                singleLine = false,
                revealTarget = allowIpsTarget,
            )

            // Allow user quota query
            ToggleRow(
                title = "允许查询额度",
                subtitle = "允许调用方通过此令牌查询账户或令牌额度",
                checked = draft.allowUserQuotaQuery,
                onCheckedChange = viewModel::setAllowUserQuotaQuery,
            )
        }
    }
}
