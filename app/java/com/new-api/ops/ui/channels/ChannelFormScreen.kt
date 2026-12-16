package com.newapi.ops.ui.channels

import com.newapi.ops.ui.components.rememberListEnterAnimation
import com.newapi.ops.ui.components.skeletonOut
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.components.SkeletonForm
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.key
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.onClick
import com.newapi.ops.ui.components.AdvancedSection
import com.newapi.ops.ui.components.FieldLabel
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.keepInViewWhileEditing
import com.newapi.ops.ui.components.PillButton
import com.newapi.ops.ui.components.PillTextField
import com.newapi.ops.ui.components.SelectField
import com.newapi.ops.ui.theme.FormHintStyle
import com.newapi.ops.ui.theme.FormLabelStyle
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.PillInputMonoStyle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.ChannelTypes
import com.newapi.ops.ui.admin.groups.GroupEditorSheet
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.ErrorState
import com.newapi.ops.ui.components.FormNote
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.SavingDialog
import com.newapi.ops.ui.components.SelectableChip
import com.newapi.ops.ui.components.Stepper
import com.newapi.ops.ui.components.StickyBottomActionBar
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.TextLinkAction
import com.newapi.ops.ui.components.ToggleRow
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.MonoTextStyle
import com.newapi.ops.util.formatRatio
import com.newapi.ops.util.runSuspendCatching
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelFormScreen(
    container: AppContainer,
    session: SiteSession,
    channelId: Long?,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
    onShowMessage: (String) -> Unit = {},
) {
    val viewModel: ChannelFormViewModel = viewModel(
        key = "channel_form_${channelId ?: "new"}",
        factory = ChannelFormViewModel.factory(container, session, channelId),
    )
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val colors = AppTheme.colors
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scrollState = rememberScrollState()
    val scrolled by remember(scrollState) { derivedStateOf { scrollState.value > 4 } }

    var showDiscardConfirm by remember { mutableStateOf(false) }
    var showTypePicker by remember { mutableStateOf(false) }
    var pickingMappingRowId by remember { mutableStateOf<Long?>(null) }
    var showUpstreamPicker by remember { mutableStateOf(false) }
    var showNewGroupSheet by remember { mutableStateOf(false) }
    val errorTargets = remember { ChannelFormErrorTargets() }

    // 原型 cfErr：校验失败后把第一个出错的字段滚进视口并聚焦；若位于折叠的高级选项内则先展开再滚动。
    LaunchedEffect(uiState.validationTick) {
        if (uiState.validationTick == 0) return@LaunchedEffect
        val e = uiState.errors
        val (target, focus, inAdvanced) = when {
            e.name != null -> Triple(errorTargets.name, errorTargets.nameFocus, false)
            e.baseUrl != null -> Triple(errorTargets.baseUrl, errorTargets.baseUrlFocus, false)
            e.key != null -> Triple(errorTargets.key, errorTargets.keyFocus, false)
            e.models != null -> Triple(errorTargets.models, errorTargets.modelsFocus, false)
            e.mapping != null -> Triple(errorTargets.mapping, null, false)
            e.groups != null -> Triple(errorTargets.groups, null, false)
            e.testModel != null -> Triple(errorTargets.testModel, errorTargets.testModelFocus, true)
            e.tag != null -> Triple(errorTargets.tag, errorTargets.tagFocus, true)
            else -> return@LaunchedEffect
        }
        if (inAdvanced && !uiState.advancedExpanded) {
            viewModel.setAdvancedExpanded(true)
            val waitMs = Motion.effectiveDelay(context, Motion.FormExpandScrollDelay)
            if (waitMs > 0L) delay(waitMs)
        }
        runSuspendCatching { target.bringIntoView() }
        focus?.let { runSuspendCatching { it.requestFocus() } }
    }

    fun attemptBack() {
        if (uiState.isSaving) return
        if (uiState.hasUnsavedChanges) {
            showDiscardConfirm = true
        } else {
            onBack()
        }
    }

    BackHandler { attemptBack() }

    LaunchedEffect(uiState.savedMessage) {
        val msg = uiState.savedMessage ?: return@LaunchedEffect
        onShowMessage(msg)
        onBack()
    }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage, viewModel::onMessageAction)
    if (uiState.isSaving) SavingDialog()

    val hasBottomBar = !uiState.isLoading && uiState.loadError == null
    SubPageScaffold(
        title = if (uiState.isEdit) "编辑渠道" else "新建渠道",
        modifier = modifier,
        onBack = ::attemptBack,
        scrolled = scrolled,
        snackbarHostState = snackbarHostState,
        showSnackbarHost = showSnackbarHost,
        bottomBar = if (hasBottomBar) {
            {
                StickyBottomActionBar(
                    text = if (uiState.isEdit) "保存" else "创建",
                    loading = uiState.isSaving,
                    onClick = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        viewModel.save()
                    },
                )
            }
        } else {
            null
        },
    ) { innerPadding ->
        val enter = rememberListEnterAnimation(uiState.isLoading, hasContent = uiState.loadError == null)
        when {
            uiState.isLoading -> {
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    SkeletonForm(fields = 7)
                }
            }
            uiState.loadError != null -> {
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    ErrorState(
                        message = uiState.loadError.orEmpty(),
                        onRetry = viewModel::loadInitialData,
                    )
                }
            }
            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .staggerIn(enter, 0)
                        .verticalScroll(scrollState)
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    ChannelBasicsSection(
                        state = uiState,
                        targets = errorTargets,
                        onOpenTypePicker = { showTypePicker = true },
                        onNameChange = viewModel::setName,
                        onBaseUrlChange = viewModel::setBaseUrl,
                        onRetryOption = viewModel::retryOption,
                        onKeyChange = viewModel::setKey,
                        onBatchCreateChange = viewModel::setBatchCreate,
                    )

                    ChannelModelsSection(
                        state = uiState,
                        targets = errorTargets,
                        onFillDefault = viewModel::fillDefaultModels,
                        onFetchModels = { showUpstreamPicker = true },
                        onRetryOption = viewModel::retryOption,
                        onClearModels = viewModel::clearModels,
                        onRemoveModel = viewModel::removeModel,
                        onModelInputChange = viewModel::setModelInput,
                        onAddModelsFromInput = viewModel::addModelsFromInput,
                    )

                    ModelMappingSection(
                        mode = uiState.mappingMode,
                        rows = uiState.mappingRows,
                        jsonText = uiState.mappingJson,
                        error = uiState.errors.mapping,
                        onSwitchMode = viewModel::switchMappingMode,
                        onAddRow = viewModel::addMappingRow,
                        onUpdateFrom = viewModel::updateMappingFrom,
                        onRemoveRow = viewModel::removeMappingRow,
                        onOpenPicker = { rowId -> pickingMappingRowId = rowId },
                        onUpdateJson = viewModel::updateMappingJson,
                        onApplyTemplate = viewModel::applyMappingTemplates,
                        modifier = Modifier.bringIntoViewRequester(errorTargets.mapping),
                    )

                    ChannelGroupsSection(
                        state = uiState,
                        targets = errorTargets,
                        onToggleGroup = viewModel::toggleGroup,
                        onRetryOption = viewModel::retryOption,
                        onOpenNewGroup = { showNewGroupSheet = true },
                    )

                    ChannelPriorityWeightSection(
                        priority = uiState.priority,
                        weight = uiState.weight,
                        onPriorityChange = viewModel::setPriority,
                        onWeightChange = viewModel::setWeight,
                    )

                    ChannelAdvancedSection(
                        state = uiState,
                        targets = errorTargets,
                        onToggleExpanded = viewModel::toggleAdvanced,
                        onTestModelChange = viewModel::setTestModel,
                        onAutoBanChange = viewModel::setAutoBan,
                        onTagChange = viewModel::setTag,
                        onRemarkChange = viewModel::setRemark,
                    )
                }
            }
        }
        // 编辑时首屏数据到达：表单骨架整体淡出，表单整体淡入上移。
        if (!uiState.isLoading && !enter.isSettled) {
            SkeletonForm(modifier = Modifier.padding(innerPadding).skeletonOut(enter, 0), fields = 7)
        }
    }

    if (showTypePicker) {
        ChannelTypePickerSheet(
            selectedType = uiState.type,
            defaultBaseUrls = uiState.defaultBaseUrls,
            onSelect = viewModel::setType,
            onDismiss = { showTypePicker = false },
        )
    }

    val activeMappingRow = pickingMappingRowId?.let { id ->
        uiState.mappingRows.firstOrNull { it.id == id }
    }
    if (activeMappingRow != null || showUpstreamPicker) {
        // 弹层打开期间重试默认地址可能使上游缓存失效。
        LaunchedEffect(uiState.defaultBaseUrlForType) { viewModel.loadUpstreamModels() }
    }
    if (activeMappingRow != null) {
        TargetModelPickerSheet(
            sourceModel = activeMappingRow.from,
            currentTarget = activeMappingRow.to,
            typeName = ChannelTypes.nameOf(uiState.type),
            candidates = uiState.modelCandidates,
            isLoading = uiState.isFetchingUpstream,
            onRefresh = { viewModel.loadUpstreamModels(force = true) },
            onSelect = { picked -> viewModel.updateMappingTo(activeMappingRow.id, picked) },
            onDismiss = { pickingMappingRowId = null },
        )
    }

    if (showUpstreamPicker) {
        UpstreamModelsPickerSheet(
            typeName = ChannelTypes.nameOf(uiState.type),
            currentModels = uiState.models,
            candidates = uiState.modelCandidates,
            isLoading = uiState.isFetchingUpstream,
            onRefresh = { viewModel.loadUpstreamModels(force = true) },
            onConfirm = viewModel::addPickedModels,
            onDismiss = { showUpstreamPicker = false },
        )
    }

    if (showNewGroupSheet) {
        val existingNames = remember(uiState.availableGroups) {
            uiState.availableGroups.map { it.name }.toSet()
        }
        GroupEditorSheet(
            group = null,
            existingNames = existingNames,
            submitState = uiState.newGroupSheet,
            onClearServerError = viewModel::clearNewGroupError,
            onSave = viewModel::createNewGroup,
            onDismiss = { showNewGroupSheet = false },
        )
    }

    if (showDiscardConfirm) {
        ConfirmDialog(
            title = "放弃未保存的修改？",
            message = "当前表单有未保存的改动，返回后这些内容会丢失。",
            confirmText = "放弃",
            danger = true,
            onConfirm = {
                showDiscardConfirm = false
                onBack()
            },
            onDismiss = { showDiscardConfirm = false },
        )
    }
}

/** 校验出错时滚动 / 聚焦的目标。 */
@OptIn(ExperimentalFoundationApi::class)
private class ChannelFormErrorTargets {
    val name = BringIntoViewRequester()
    val baseUrl = BringIntoViewRequester()
    val key = BringIntoViewRequester()
    val models = BringIntoViewRequester()
    val mapping = BringIntoViewRequester()
    val groups = BringIntoViewRequester()
    val testModel = BringIntoViewRequester()
    val tag = BringIntoViewRequester()
    val nameFocus = FocusRequester()
    val baseUrlFocus = FocusRequester()
    val keyFocus = FocusRequester()
    val modelsFocus = FocusRequester()
    val testModelFocus = FocusRequester()
    val tagFocus = FocusRequester()
}

@Composable
private fun FormOptionRetry(
    state: ChannelFormState,
    option: ChannelFormOption,
    onRetry: (ChannelFormOption) -> Unit,
) {
    if (option !in state.failedOptions) return
    val colors = AppTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 2.dp, top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(option.failureHint, color = colors.warn, style = FormHintStyle, modifier = Modifier.weight(1f))
        if (option in state.retryingOptions) {
            Text("重试中…", color = colors.ink3, style = FormHintStyle)
        } else {
            TextLinkAction(text = "重试", onClick = { onRetry(option) })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelBasicsSection(
    state: ChannelFormState,
    targets: ChannelFormErrorTargets,
    onOpenTypePicker: () -> Unit,
    onNameChange: (String) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onRetryOption: (ChannelFormOption) -> Unit,
    onKeyChange: (String) -> Unit,
    onBatchCreateChange: (Boolean) -> Unit,
) {
    SelectField(
        label = "类型",
        text = ChannelTypes.nameOf(state.type),
        onClick = onOpenTypePicker,
    )

    FormTextField(
        value = state.name,
        onValueChange = onNameChange,
        label = "名称",
        placeholder = "例如：OpenAI 官方 A",
        error = state.errors.name,
        focusRequester = targets.nameFocus,
        bringIntoView = targets.name,
        keepInViewWhileEditing = true,
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        FormTextField(
            value = state.baseUrl,
            onValueChange = onBaseUrlChange,
            label = "代理地址",
            placeholder = state.defaultBaseUrlForType ?: "例如：https://api.example.com",
            error = state.errors.baseUrl,
            hint = when {
                ChannelFormOption.DefaultUrls in state.failedOptions -> null
                state.defaultBaseUrlForType != null -> "留空使用官方默认地址"
                else -> "自定义接口请填写完整地址"
            },
            textStyle = PillInputMonoStyle,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            focusRequester = targets.baseUrlFocus,
            bringIntoView = targets.baseUrl,
            keepInViewWhileEditing = true,
        )
        FormOptionRetry(state, ChannelFormOption.DefaultUrls, onRetryOption)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        FormTextField(
            value = state.key,
            onValueChange = onKeyChange,
            label = "密钥",
            placeholder = when {
                state.isEdit -> "已保存，留空则不修改"
                state.batchCreate -> "每行一个密钥"
                else -> "sk-..."
            },
            singleLine = false,
            textStyle = KeyInputStyle,
            error = state.errors.key,
            focusRequester = targets.keyFocus,
            bringIntoView = targets.key,
        )
        if (!state.isEdit) {
            Spacer(Modifier.height(10.dp))
            ToggleRow(
                title = "批量创建",
                subtitle = "每行一个密钥，各建一个渠道",
                checked = state.batchCreate,
                onCheckedChange = onBatchCreateChange,
            )
        }
    }
}

private val KeyInputStyle = MonoTextStyle.copy(fontSize = 13.sp, lineHeight = 20.sp)

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ChannelModelsSection(
    state: ChannelFormState,
    targets: ChannelFormErrorTargets,
    onFillDefault: () -> Unit,
    onFetchModels: () -> Unit,
    onRetryOption: (ChannelFormOption) -> Unit,
    onClearModels: () -> Unit,
    onRemoveModel: (String) -> Unit,
    onModelInputChange: (String) -> Unit,
    onAddModelsFromInput: () -> Unit,
) {
    val colors = AppTheme.colors
    // 首次组合时已有的模型不播放 tagIn；之后加入的才播放。
    val knownModels = remember { state.models.toHashSet() }
    Column(modifier = Modifier.fillMaxWidth().bringIntoViewRequester(targets.models)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "模型 · ${state.models.size}",
                color = colors.ink2,
                style = FormLabelStyle,
                modifier = Modifier.padding(start = 2.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextLinkAction(text = "填入默认", onClick = onFillDefault)
                TextLinkAction(text = "获取上游", onClick = onFetchModels)
                TextLinkAction(
                    text = "清空",
                    color = if (state.models.isEmpty()) colors.ink3 else colors.primary,
                    onClick = { if (state.models.isNotEmpty()) onClearModels() },
                )
            }
        }
        FormOptionRetry(state, ChannelFormOption.BuiltinModels, onRetryOption)

        if (state.models.isEmpty()) {
            Text(
                text = "还没有模型，可以填入默认、从上游获取或手动添加",
                color = colors.ink3,
                style = FormHintStyle,
                modifier = Modifier.padding(start = 2.dp, bottom = 10.dp),
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 10.dp),
            ) {
                state.models.forEach { model ->
                    key(model) {
                        val isNew = remember { knownModels.add(model) }
                        RemovableModelChip(model = model, animateIn = isNew, onRemove = { onRemoveModel(model) })
                    }
                }
            }
        }

        // 输入框、「添加」与下方错误提示作为一组：聚焦时一起滚到键盘和保存栏上方。
        Column(modifier = Modifier.fillMaxWidth().keepInViewWhileEditing()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PillTextField(
                    value = state.modelInput,
                    onValueChange = onModelInputChange,
                    placeholder = "模型名",
                    mono = true,
                    isError = state.errors.models != null,
                    focusRequester = targets.modelsFocus,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onAddModelsFromInput() }),
                    modifier = Modifier.weight(1f),
                )
                PillButton(text = "添加", onClick = onAddModelsFromInput)
            }
            FormNote(text = state.errors.models, isError = true)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ChannelGroupsSection(
    state: ChannelFormState,
    targets: ChannelFormErrorTargets,
    onToggleGroup: (String) -> Unit,
    onRetryOption: (ChannelFormOption) -> Unit,
    onOpenNewGroup: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().bringIntoViewRequester(targets.groups)) {
        FieldLabel("分组")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.availableGroups.forEach { grp ->
                SelectableChip(
                    label = grp.name,
                    badge = grp.ratio?.let(::formatRatio),
                    selected = grp.name in state.selectedGroups,
                    onClick = { onToggleGroup(grp.name) },
                )
            }
            if (state.isRoot) {
                NewGroupChip(onClick = onOpenNewGroup)
            }
        }
        FormNote(text = state.errors.groups, isError = true)
        FormOptionRetry(state, ChannelFormOption.Groups, onRetryOption)
    }
}

@Composable
private fun ChannelPriorityWeightSection(
    priority: Int,
    weight: Int,
    onPriorityChange: (Int) -> Unit,
    onWeightChange: (Int) -> Unit,
) {
    val colors = AppTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                FieldLabel("优先级")
                Stepper(
                    value = priority,
                    onValueChange = onPriorityChange,
                    minValue = -99,
                    maxValue = 99,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                FieldLabel("权重")
                Stepper(
                    value = weight,
                    onValueChange = onWeightChange,
                    minValue = 0,
                    maxValue = 100,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Text(
            text = "优先级高的渠道先用；同一优先级内按权重分配。",
            color = colors.ink3,
            style = FormHintStyle,
            modifier = Modifier.padding(start = 2.dp, top = 6.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelAdvancedSection(
    state: ChannelFormState,
    targets: ChannelFormErrorTargets,
    onToggleExpanded: () -> Unit,
    onTestModelChange: (String) -> Unit,
    onAutoBanChange: (Boolean) -> Unit,
    onTagChange: (String) -> Unit,
    onRemarkChange: (String) -> Unit,
) {
    AdvancedSection(
        expanded = state.advancedExpanded,
        onToggle = onToggleExpanded,
        modifier = Modifier.padding(top = 0.dp),
    ) {
        FormTextField(
            value = state.testModel,
            onValueChange = onTestModelChange,
            label = "测试模型",
            placeholder = state.models.firstOrNull() ?: "默认使用第一个模型",
            textStyle = PillInputMonoStyle,
            error = state.errors.testModel,
            focusRequester = targets.testModelFocus,
            bringIntoView = targets.testModel,
            keepInViewWhileEditing = true,
        )
        Spacer(Modifier.height(10.dp))
        ToggleRow(
            title = "失败时自动禁用",
            subtitle = "上游返回鉴权失败或额度耗尽时自动停用",
            checked = state.autoBan,
            onCheckedChange = onAutoBanChange,
        )
        Spacer(Modifier.height(18.dp))
        FormTextField(
            value = state.tag,
            onValueChange = onTagChange,
            label = "标签",
            placeholder = "可选，用于批量管理",
            error = state.errors.tag,
            focusRequester = targets.tagFocus,
            bringIntoView = targets.tag,
            keepInViewWhileEditing = true,
        )
        Spacer(Modifier.height(18.dp))
        FormTextField(
            value = state.remark,
            onValueChange = onRemarkChange,
            label = "备注",
            placeholder = "仅管理员可见",
            singleLine = false,
        )
    }
}
