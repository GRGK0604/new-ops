package com.newapi.ops.ui.channels

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppSheetScope
import com.newapi.ops.ui.theme.AppTheme

/**
 * 原型 `.sheet.tall` 目标模型选择（单选）：固定高度，搜索框吸顶，列表占满剩余高度。
 * 选中项只把文字变 primary / 600 + 右侧对勾；命中片段 primary / 600，无底色。
 */
@Composable
internal fun TargetModelPickerSheet(
    sourceModel: String,
    currentTarget: String,
    typeName: String,
    candidates: ModelCandidates?,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val trimmed = query.trim()
    val models = candidates?.models.orEmpty()
    val filtered = remember(models, trimmed) { filterModels(models, trimmed) }
    val exactExists = remember(models, trimmed) { trimmed.isNotEmpty() && trimmed in models }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        tall = true,
        title = "选择实际调用的模型",
        subtitle = if (sourceModel.isNotBlank()) "请求「${sourceModel.trim()}」时改为调用" else "$typeName · 上游模型列表",
    ) {
        ModelCandidatesBody(
            query = query,
            onQueryChange = { query = it },
            searchPlaceholder = "搜索，或直接输入模型名",
            onSearch = {
                val first = if (trimmed.isNotEmpty() && !exactExists) trimmed else filtered.firstOrNull()
                if (first.isNullOrBlank()) return@ModelCandidatesBody
                onSelect(first)
                close()
            },
            candidates = candidates,
            isLoading = isLoading,
            countText = when {
                trimmed.isNotEmpty() -> "匹配 ${filtered.size} 个"
                candidates?.fromUpstream == false -> "共 ${models.size} 个内置候选"
                else -> "共 ${models.size} 个候选模型"
            },
            onRefresh = onRefresh,
        ) {
            if (trimmed.isNotEmpty() && !exactExists) {
                item(key = "custom_use", contentType = "custom") {
                    CustomModelChoice(trimmed, onSelect)
                }
            }
            modelChoices(filtered, trimmed, currentTarget) { model ->
                onSelect(model)
                close()
            }
            if (filtered.isEmpty()) {
                item(key = "no_hits", contentType = "hint") {
                    val hint = if (trimmed.isNotEmpty()) "列表中没有包含「$trimmed」的模型，可点上方直接使用"
                    else "上游没有返回模型，可以在搜索框直接输入模型名"
                    PickerHint(hint)
                }
            }
        }
    }
}

@Composable
private fun AppSheetScope.CustomModelChoice(trimmed: String, onSelect: (String) -> Unit) {
    val colors = AppTheme.colors
    PickerRow(
        onClick = {
            onSelect(trimmed)
            close()
        },
        description = "直接使用 $trimmed",
    ) {
        Icon(Icons.Default.Add, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
        Text(
            text = "直接使用「$trimmed」",
            color = colors.primary,
            style = PickerCustomRowStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
