package com.newapi.ops.ui.admin.pricing

import androidx.activity.compose.BackHandler
import com.newapi.ops.ui.components.SkeletonList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppListRow
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.AppSnackbarHost
import com.newapi.ops.ui.components.BackIconButton
import com.newapi.ops.ui.components.EmptyState
import com.newapi.ops.ui.components.FilterChipRow
import com.newapi.ops.ui.components.FilterPillGroup
import com.newapi.ops.ui.components.FloatingBarScreen
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SectionHeader
import com.newapi.ops.ui.components.SegmentedControl
import com.newapi.ops.ui.components.SubmitStateEffect
import com.newapi.ops.ui.components.TopBarIconButton
import com.newapi.ops.ui.components.TopBarSearchConfig
import com.newapi.ops.ui.components.animateListItem
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.FormHintStyle
import com.newapi.ops.ui.theme.MonoTextStyle
import com.newapi.ops.ui.theme.PillInputMonoStyle
import com.newapi.ops.util.asPricingInput
import com.newapi.ops.util.formatPriceNumber
import com.newapi.ops.util.modelRatioToUsdPerMillion
import com.newapi.ops.util.parsePricingInput

private val PricingModelTitleStyle = MonoTextStyle.copy(
    fontWeight = FontWeight.Medium,
    fontSize = 14.5.sp,
    lineHeight = 22.sp,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPricingScreen(
    container: AppContainer,
    session: SiteSession,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val viewModel: ModelPricingViewModel = viewModel(factory = ModelPricingViewModel.factory(container, session))
    val uiState by viewModel.state.collectAsStateWithLifecycle()

    val colors = AppTheme.colors
    val listState = rememberLazyListState()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val filterLabels = remember { PricingFilter.entries.map { it.label } }

    var editingItem by remember { mutableStateOf<ModelPricingItem?>(null) }
    var creatingNew by remember { mutableStateOf(false) }

    BackHandler(enabled = uiState.isSearching) {
        viewModel.setSearching(false)
    }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)

    FloatingBarScreen(
        title = "模型定价",
        listState = listState,
        navigationIcon = { BackIconButton(onBack) },
        isSubPage = true,
        search = TopBarSearchConfig(
            isSearching = uiState.isSearching,
            query = uiState.query,
            placeholder = "搜索模型名称",
            onOpen = { viewModel.setSearching(true) },
            onClose = { viewModel.setSearching(false) },
            onQueryChange = viewModel::updateQuery,
            onSearch = {},
        ),
        actions = {
            TopBarIconButton(
                icon = Icons.Default.Add,
                contentDescription = "新增模型定价",
                onClick = { creatingNew = true },
            )
        },
        filters = {
            FilterChipRow {
                FilterPillGroup(
                    options = filterLabels,
                    selectedIndex = uiState.filter.ordinal,
                    onSelect = { idx -> viewModel.setFilter(PricingFilter.entries[idx]) },
                )
            }
        },
        snackbarHost = if (showSnackbarHost) {
            { AppSnackbarHost(snackbarHostState) }
        } else {
            null
        },
        modifier = modifier,
    ) { topContentPadding ->
        RefreshableContent(
            isLoading = uiState.isLoading,
            isRefreshing = uiState.isRefreshing,
            error = if (uiState.allItems.isEmpty()) uiState.error else null,
            isEmpty = uiState.sections.isEmpty(),
            onRefresh = viewModel::refresh,
            topContentPadding = topContentPadding,
            skeleton = { SkeletonList(showSummary = true, showHeader = true, exit = it, modifier = Modifier.padding(top = 4.dp)) },
            emptyContent = {
                EmptyState(
                    title = "没有匹配的模型",
                    description = if (uiState.query.isNotBlank() || uiState.filter != PricingFilter.All) {
                        "换个关键词或筛选条件试试"
                    } else {
                        "点击右上角新增模型定价"
                    },
                )
            },
        ) {
            val listEnter = LocalListEnter.current
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = topContentPadding + 4.dp, bottom = 32.dp + navBarBottom),
            ) {
                item(key = "formula_hint", contentType = "hint") {
                    Text(
                        text = "价格 = 模型倍率 × $2 / 百万 tokens，输出再乘补全倍率。右侧为每百万 tokens 输入 / 输出价",
                        color = colors.ink3,
                        style = MaterialTheme.typography.labelSmall,
                        // 与骨架的说明行（序号 0）交叉过渡。
                        modifier = Modifier.staggerIn(listEnter, 0).padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                }

                // 行序号在构建器里按同一份 sections 累加：LazyColumn 的内容 lambda 可能先于组合读到新 sections，
                // 不能依赖组合期 remember 的数组（关闭搜索、分组数变多时会越界）。
                var rowOffset = 0
                uiState.sections.forEach { section ->
                    val baseOffset = rowOffset
                    rowOffset += section.items.size
                    item(key = section.key, contentType = "header") {
                        // 分组标题与本组第一行同一序号，按从上到下的顺序入场。
                        SectionHeader(
                            title = section.title,
                            count = section.items.size,
                            alert = section.alert,
                            modifier = Modifier.animateListItem(this).staggerIn(listEnter, baseOffset),
                        )
                    }
                    itemsIndexed(
                        items = section.items,
                        key = { _, it -> "${section.key}_${it.name}" },
                        contentType = { _, _ -> "pricing" },
                    ) { idx, item ->
                        ModelPricingRow(
                            item = item,
                            onClick = { editingItem = item },
                            modifier = Modifier.animateListItem(this).staggerIn(listEnter, baseOffset + idx),
                        )
                    }
                }
            }
        }
    }

    editingItem?.let { target ->
        EditPricingSheet(
            item = target,
            isNew = false,
            submitState = uiState.editSheet,
            onClearServerError = viewModel::clearEditError,
            onSave = viewModel::saveModelPricing,
            onDismiss = { if (!uiState.isSaving) editingItem = null },
        )
    }

    if (creatingNew) {
        EditPricingSheet(
            item = null,
            isNew = true,
            submitState = uiState.editSheet,
            onClearServerError = viewModel::clearEditError,
            onSave = viewModel::saveModelPricing,
            onDismiss = { if (!uiState.isSaving) creatingNew = false },
        )
    }
}

@Composable
private fun ModelPricingRow(
    item: ModelPricingItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    AppListRow(
        title = item.name,
        titleStyle = PricingModelTitleStyle,
        subtitle = item.subtitleText,
        subtitleIsError = item.isUnset,
        trailingPrimary = item.trailingPrimaryText,
        trailingPrimaryColor = if (item.isUnset) colors.crit else colors.ink,
        trailingSecondary = item.trailingSecondaryText,
        status = when {
            item.isUnset -> StatusLevel.Crit
            item.isEnabledInChannel -> StatusLevel.Good
            else -> StatusLevel.None
        },
        onClick = onClick,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditPricingSheet(
    item: ModelPricingItem?,
    isNew: Boolean,
    submitState: SheetSubmitState,
    onClearServerError: () -> Unit,
    onSave: (name: String, perCall: Boolean, ratio: Double?, comp: Double?, price: Double?) -> Unit,
    onDismiss: () -> Unit,
) {
    var modelName by remember(item) { mutableStateOf(item?.name.orEmpty()) }
    var modeIndex by remember(item) { mutableIntStateOf(if (item?.isPerCall == true) 1 else 0) }
    var ratioText by remember(item) {
        mutableStateOf(item?.modelRatio?.asPricingInput().orEmpty())
    }
    var completionText by remember(item) {
        mutableStateOf(item?.completionRatio?.asPricingInput() ?: "1")
    }
    var priceText by remember(item) {
        mutableStateOf(item?.modelPrice?.asPricingInput().orEmpty())
    }
    var error by remember(item) { mutableStateOf<String?>(null) }
    val isSaving = submitState.isSubmitting
    val displayError = error ?: submitState.error

    val parsedRatio = ratioText.parsePricingInput()
    val parsedComp = completionText.ifBlank { "1" }.parsePricingInput()
    val parsedPrice = priceText.parsePricingInput()

    val preview = remember(modeIndex, parsedRatio, parsedComp, parsedPrice) {
        if (modeIndex == 0) {
            if (parsedRatio != null && parsedComp != null) {
                val input = modelRatioToUsdPerMillion(parsedRatio)
                "输入 $${formatPriceNumber(input)} · 输出 $${formatPriceNumber(input * parsedComp)} / 百万 tokens"
            } else {
                "填写倍率后会换算为每百万 tokens 价格（$ = 倍率 × 2）"
            }
        } else {
            if (parsedPrice != null) {
                "每次调用固定扣费 $${formatPriceNumber(parsedPrice)}"
            } else {
                "填写每次调用的美元价格"
            }
        }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = if (isNew) "新增模型定价" else item?.name.orEmpty(),
        subtitle = "保存后对新请求立即生效",
    ) {
        SubmitStateEffect(submitState, onClearError = onClearServerError)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (isNew) {
                FormTextField(
                    value = modelName,
                    onValueChange = {
                        modelName = it
                        error = null
                        onClearServerError()
                    },
                    label = "模型名称",
                    placeholder = "例如 gpt-5",
                    enabled = !isSaving,
                    textStyle = PillInputMonoStyle,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
            }

            SegmentedControl(
                options = listOf("按倍率", "按次"),
                selectedIndex = modeIndex,
                onSelect = {
                    modeIndex = it
                    error = null
                    onClearServerError()
                },
                modifier = Modifier.fillMaxWidth(),
            )

            if (modeIndex == 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FormTextField(
                        value = ratioText,
                        onValueChange = {
                            ratioText = it
                            error = null
                            onClearServerError()
                        },
                        label = "模型倍率",
                        placeholder = "例如 1.5",
                        enabled = !isSaving,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    FormTextField(
                        value = completionText,
                        onValueChange = {
                            completionText = it
                            error = null
                            onClearServerError()
                        },
                        label = "补全倍率",
                        placeholder = "例如 4",
                        enabled = !isSaving,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Done,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                FormTextField(
                    value = priceText,
                    onValueChange = {
                        priceText = it
                        error = null
                        onClearServerError()
                    },
                    label = "单次价格（美元）",
                    placeholder = "例如 0.04",
                    enabled = !isSaving,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                )
            }

            Text(
                text = displayError ?: preview,
                color = if (displayError != null) AppTheme.colors.crit else AppTheme.colors.ink2,
                style = FormHintStyle,
            )

            Spacer(Modifier.height(4.dp))
            AppPrimaryButton(
                text = if (isSaving) "保存中…" else "保存定价",
                loading = isSaving,
                onClick = {
                    val trimmedName = modelName.trim()
                    if (trimmedName.isEmpty()) {
                        error = "请填写模型名称"
                        return@AppPrimaryButton
                    }
                    if (modeIndex == 0) {
                        if (parsedRatio == null) {
                            error = "模型倍率必须为有限非负数"
                            return@AppPrimaryButton
                        }
                        if (parsedComp == null) {
                            error = "补全倍率必须为有限非负数"
                            return@AppPrimaryButton
                        }
                        onSave(trimmedName, false, parsedRatio, parsedComp, null)
                    } else {
                        if (parsedPrice == null) {
                            error = "单次价格必须为有限非负数"
                            return@AppPrimaryButton
                        }
                        onSave(trimmedName, true, null, null, parsedPrice)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
