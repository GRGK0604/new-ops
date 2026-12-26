package com.newapi.ops.ui.channels

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.AppSheetScope
import com.newapi.ops.ui.components.SearchField
import com.newapi.ops.ui.components.SelectionCheckCircle
import com.newapi.ops.ui.components.ShimmerBlock
import com.newapi.ops.ui.components.TextLinkAction
import com.newapi.ops.ui.components.bleedHorizontally
import com.newapi.ops.ui.components.rememberShimmerPhase
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.FormHintStyle
import com.newapi.ops.ui.theme.MonoTextStyle
import com.newapi.ops.ui.theme.Motion
import java.util.Locale

private val PickerRowMonoStyle = MonoTextStyle.copy(fontSize = 14.sp, lineHeight = 20.sp)
private val PickerRowMonoSelectedStyle = PickerRowMonoStyle.copy(fontWeight = FontWeight.SemiBold)
internal val PickerCustomRowStyle = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp)
internal val PickerCountStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum")
private val PickerAddedTagStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)

/**
 * 原型 `.sheet.tall` 目标模型选择（单选）：固定高度，搜索框吸顶，列表占满剩余高度。
 * 选中项只把文字变 primary / 600 + 右侧对勾；命中片段 primary / 600，无底色。
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val colors = AppTheme.colors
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

internal fun LazyListScope.modelChoices(
    filtered: List<String>,
    trimmed: String,
    current: String?,
    onSelect: (String) -> Unit,
) {
    items(items = filtered, key = { "model:$it" }, contentType = { "model" }) { model ->
        val colors = AppTheme.colors
        val isCurrent = model == current
        val text = remember(model, trimmed, colors.primary) { highlightMatch(model, trimmed, colors.primary) }
        PickerRow(
            onClick = { onSelect(model) },
            description = if (isCurrent) "$model，当前选中" else model,
        ) {
            Text(
                text = text,
                color = if (isCurrent) colors.primary else colors.ink,
                style = if (isCurrent) PickerRowMonoSelectedStyle else PickerRowMonoStyle,
                modifier = Modifier.weight(1f),
            )
            if (isCurrent) {
                Icon(Icons.Default.Check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * 「获取上游」多选：勾选要加入渠道的模型，确认后只追加选中的。
 * 已在渠道里的模型标「已添加」、不可勾选，也不计入确认数量；全选 / 清空只作用于当前搜索可见的项。
 * 勾选集合只由本弹层写入；确认时由 [ChannelModelEditor.addPickedModels] 更新表单。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpstreamModelsPickerSheet(
    typeName: String,
    currentModels: List<String>,
    candidates: ModelCandidates?,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    val trimmed = query.trim()
    val models = candidates?.models.orEmpty()
    val existing = remember(currentModels) { currentModels.toHashSet() }
    val filtered = remember(models, trimmed) { filterModels(models, trimmed) }
    val visibleAddable = remember(filtered, existing) { filtered.filter { it !in existing } }
    val addCount = remember(currentModels, models, selected) { modelsToAdd(currentModels, models, selected).size }
    val addedCount = remember(models, existing) { models.count { it in existing } }
    val fromUpstream = candidates?.fromUpstream != false

    AppBottomSheet(
        onDismissRequest = onDismiss,
        tall = true,
        title = "选择要加入的模型",
        subtitle = if (fromUpstream) "$typeName · 上游模型列表" else "$typeName · 获取上游失败，以下为内置候选",
    ) {
        ModelCandidatesBody(
            query = query,
            onQueryChange = { query = it },
            searchPlaceholder = "搜索模型",
            onSearch = {},
            candidates = candidates,
            isLoading = isLoading,
            countText = buildString {
                append(
                    when {
                        trimmed.isNotEmpty() -> "匹配 ${filtered.size} 个"
                        fromUpstream -> "上游共 ${models.size} 个"
                        else -> "共 ${models.size} 个内置候选"
                    },
                )
                if (trimmed.isEmpty() && addedCount > 0) append(" · 已添加 $addedCount 个")
            },
            onRefresh = onRefresh,
        ) {
            items(items = filtered, key = { "model:$it" }, contentType = { "model" }) { model ->
                CandidateRow(model, trimmed, model in existing, model in selected) {
                    selected = if (model in selected) selected - model else selected + model
                }
            }
            if (filtered.isEmpty()) {
                item(key = "no_hits", contentType = "hint") {
                    PickerHint(
                        if (trimmed.isNotEmpty()) {
                            "没有包含「$trimmed」的模型"
                        } else {
                            "上游没有返回模型，可以重新获取，或在表单里手动添加"
                        },
                    )
                }
            }
        }

        ModelSelectionActions(visibleAddable, selected, addCount, isLoading, { selected = it }) {
            onConfirm(selected)
            close()
        }
    }
}

@Composable
private fun CandidateRow(
    model: String,
    trimmed: String,
    alreadyAdded: Boolean,
    picked: Boolean,
    toggle: () -> Unit,
) {
    val colors = AppTheme.colors
    val checked = alreadyAdded || picked
    val text = remember(model, trimmed, colors.primary) { highlightMatch(model, trimmed, colors.primary) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = !alreadyAdded, onClick = toggle)
            .clearAndSetSemantics {
                contentDescription = model
                role = Role.Checkbox
                stateDescription = when {
                    alreadyAdded -> "已添加"
                    checked -> "已勾选"
                    else -> "未勾选"
                }
                if (alreadyAdded) disabled() else onClick { toggle(); true }
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SelectionCheckCircle(
            selected = checked,
            modifier = if (alreadyAdded) Modifier.alpha(0.38f) else Modifier,
        )
        Text(
            text = text,
            color = if (alreadyAdded) colors.ink3 else colors.ink,
            style = PickerRowMonoStyle,
            modifier = Modifier.weight(1f),
        )
        if (alreadyAdded) {
            Text(text = "已添加", color = colors.ink3, style = PickerAddedTagStyle)
        }
    }
}

@Composable
private fun ModelSelectionActions(
    visibleAddable: List<String>,
    selected: Set<String>,
    addCount: Int,
    isLoading: Boolean,
    onSelectionChange: (Set<String>) -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val canSelectMore = visibleAddable.isNotEmpty() && !selected.containsAll(visibleAddable)
        val canClear = visibleAddable.any { it in selected }
        TextLinkAction(
            text = "全选",
            color = if (canSelectMore) colors.primary else colors.ink3,
            onClick = { if (canSelectMore) onSelectionChange(selectAllVisible(selected, visibleAddable)) },
        )
        TextLinkAction(
            text = "清空",
            color = if (canClear) colors.primary else colors.ink3,
            onClick = { if (canClear) onSelectionChange(selected - visibleAddable.toSet()) },
        )
        Spacer(Modifier.weight(1f))
        AppPrimaryButton(
            text = if (addCount > 0) "加入 $addCount 个" else "加入",
            enabled = addCount > 0 && !isLoading,
            large = false,
            onClick = onConfirm,
        )
    }
}

/**
 * 两个模型选择弹层共用的主体：搜索框、数量 + 重新获取、失败说明、骨架 / 列表切换。
 * 拉取失败时列表是内置候选而不是上游结果，用醒目的说明标出，并把「重新获取」改成「重试」。
 */
@Composable
private fun AppSheetScope.ModelCandidatesBody(
    query: String,
    onQueryChange: (String) -> Unit,
    searchPlaceholder: String,
    onSearch: () -> Unit,
    candidates: ModelCandidates?,
    isLoading: Boolean,
    countText: String,
    onRefresh: () -> Unit,
    listContent: LazyListScope.() -> Unit,
) {
    val colors = AppTheme.colors
    val density = LocalDensity.current
    val swapOffsetPx = remember(density) { with(density) { 4.dp.roundToPx() } }
    // 首次打开时请求还没发出、候选为 null，同样显示骨架。
    val loading = isLoading || candidates == null
    val failed = !loading && candidates?.fromUpstream == false

    SearchField(
        query = query,
        onQueryChange = onQueryChange,
        placeholder = searchPlaceholder,
        onSearch = onSearch,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (loading) "正在获取上游模型列表…" else countText,
            color = colors.ink3,
            style = PickerCountStyle,
        )
        if (!loading) {
            TextLinkAction(text = if (failed) "重试" else "重新获取", onClick = onRefresh)
        }
    }
    if (failed) {
        Text(
            text = "获取上游失败：${candidates?.error ?: "未知错误"}。下面是内置候选模型，不是上游返回的。",
            color = colors.warn,
            style = FormHintStyle,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.bg2)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }

    AnimatedContent(
        targetState = loading,
        transitionSpec = { Motion.swapInContent(swapOffsetPx) },
        label = "picker_loading",
        modifier = Modifier
            .weight(1f)
            .bleedHorizontally(12.dp),
    ) { showSkeleton ->
        if (showSkeleton) {
            ModelPickerSkeleton()
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize(), content = listContent)
        }
    }
}

@Composable
internal fun PickerHint(text: String) {
    Text(
        text = text,
        color = AppTheme.colors.ink3,
        style = FormHintStyle,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
    )
}

/** `.mp-r`：最小 44dp、12dp 圆角、左右 12dp。 */
@Composable
internal fun PickerRow(
    onClick: () -> Unit,
    description: String,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick { onClick(); true }
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

private val PickerSkeletonWidths = floatArrayOf(0.62f, 0.46f, 0.78f, 0.54f, 0.70f, 0.38f, 0.82f, 0.58f, 0.66f)

/** `.mp-sk`：9 行单条骨架，每行 44dp。 */
@Composable
private fun ModelPickerSkeleton() {
    val phase = rememberShimmerPhase()
    Column(modifier = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "正在加载模型列表" }) {
        PickerSkeletonWidths.forEach { w ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                ShimmerBlock(phase, Modifier.fillMaxWidth(w).height(12.dp))
            }
        }
    }
}

private fun highlightMatch(
    text: String,
    query: String,
    highlight: Color,
): AnnotatedString {
    if (query.isBlank()) return AnnotatedString(text)
    val idx = text.lowercase(Locale.US).indexOf(query.lowercase(Locale.US))
    if (idx < 0) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text.substring(0, idx))
        withStyle(SpanStyle(color = highlight, fontWeight = FontWeight.SemiBold)) {
            append(text.substring(idx, idx + query.length))
        }
        append(text.substring(idx + query.length))
    }
}
