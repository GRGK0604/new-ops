package com.newapi.ops.ui.channels

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.ChannelTypes
import com.newapi.ops.ui.admin.groups.GroupDraft
import com.newapi.ops.ui.admin.groups.GroupEditorSheet
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.ErrorState
import com.newapi.ops.ui.components.FormNote
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.RevealOnValidationFailure
import com.newapi.ops.ui.components.SavingDialog
import com.newapi.ops.ui.components.SkeletonForm
import com.newapi.ops.ui.components.StickyBottomActionBar
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.rememberListEnterAnimation
import com.newapi.ops.ui.components.revealTarget
import com.newapi.ops.ui.components.skeletonOut
import com.newapi.ops.ui.components.staggerIn

private class ChannelFormDialogs {
    var showDiscardConfirm by mutableStateOf(false)
    var showTypePicker by mutableStateOf(false)
    var pickingMappingRowId by mutableStateOf<Long?>(null)
    var showUpstreamPicker by mutableStateOf(false)
    var pendingRisk by mutableStateOf<RiskConfirm?>(null)
}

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
        factory = ChannelFormViewModel.factory(container, session, channelId),
    )
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()
    val scrolled by remember(scrollState) { derivedStateOf { scrollState.value > 4 } }

    val dialogs = remember { ChannelFormDialogs() }
    val errorTargets = remember { ChannelFormErrorTargets() }
    val sections = rememberFormSectionExpansion()

    // 先展开错误字段所属的分组，再滚动聚焦。
    RevealOnValidationFailure(uiState.validationTick) {
        val field = uiState.errors.firstErrorField ?: return@RevealOnValidationFailure null
        field.section()?.let { sections.set(it, true) }
        errorTargets[field]
    }

    fun attemptBack() {
        if (uiState.isSaving) return
        if (uiState.hasUnsavedChanges) {
            dialogs.showDiscardConfirm = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = uiState.isSaving || uiState.hasUnsavedChanges) { attemptBack() }

    LaunchedEffect(uiState.savedMessage) {
        val msg = uiState.savedMessage ?: return@LaunchedEffect
        onShowMessage(msg)
        onBack()
    }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage, viewModel.models::onMessageAction)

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
            { ChannelSaveButton(uiState, viewModel::save) }
        } else {
            null
        },
    ) { innerPadding ->
        ChannelFormContent(uiState, viewModel, dialogs, sections, errorTargets, scrollState, innerPadding)
    }
    ChannelFormPickers(uiState, viewModel, dialogs)
    ChannelFormConfirmations(viewModel, dialogs, onBack)
}

@Composable
private fun ChannelSaveButton(uiState: ChannelFormState, onSave: () -> Unit) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    StickyBottomActionBar(
        text = if (uiState.isEdit) "保存" else "创建",
        loading = uiState.isSaving,
        onClick = {
            focusManager.clearFocus()
            keyboardController?.hide()
            onSave()
        },
    )
}

@Composable
private fun ChannelFormContent(
    uiState: ChannelFormState,
    viewModel: ChannelFormViewModel,
    dialogs: ChannelFormDialogs,
    sections: FormSectionExpansion,
    errorTargets: ChannelFormErrorTargets,
    scrollState: ScrollState,
    innerPadding: PaddingValues,
) {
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
                    message = uiState.loadError,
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
                MalformedSettingsNote(uiState.rawJsonPreservation)

                ChannelBasicsSection(
                    state = uiState,
                    targets = errorTargets,
                    onRetryOption = viewModel::retryOption,
                    onOpenTypePicker = { dialogs.showTypePicker = true },
                    onNameChange = viewModel::setName,
                    onBaseUrlChange = viewModel::setBaseUrl,
                )
                ChannelConnectionFields(state = uiState, targets = errorTargets, update = viewModel::updateExtended)
                ChannelKeyBlock(
                    state = uiState,
                    targets = errorTargets,
                    onKeyChange = viewModel::setKey,
                    update = viewModel::updateExtended,
                )

                ChannelModelFields(uiState, viewModel, dialogs, errorTargets)
                ChannelOtherFields(uiState, viewModel, dialogs, sections, errorTargets)
            }
        }
    }
    // 编辑时首屏数据到达：表单骨架整体淡出，表单整体淡入上移。
    if (!uiState.isLoading && enter.skeletonVisible(0)) {
        SkeletonForm(modifier = Modifier.padding(innerPadding).skeletonOut(enter, 0), fields = 7)
    }
}

@Composable
private fun ChannelModelFields(
    uiState: ChannelFormState,
    viewModel: ChannelFormViewModel,
    dialogs: ChannelFormDialogs,
    errorTargets: ChannelFormErrorTargets,
) {
    ChannelModelsSection(
        state = uiState,
        targets = errorTargets,
        onRetryOption = viewModel::retryOption,
        onFillDefault = viewModel.models::fillDefaultModels,
        onFetchModels = { dialogs.showUpstreamPicker = true },
        onClearModels = viewModel.models::clearModels,
        onRemoveModel = viewModel.models::removeModel,
        onModelInputChange = viewModel.models::setModelInput,
        onAddModelsFromInput = viewModel.models::addModelsFromInput,
    )

    val original = uiState.initialSnapshot?.mapping
    if (original?.error != null && original == uiState.mappingDraft()) {
        FormNote(text = "原模型映射格式异常。未修改时将保留原值，清空后保存会删除映射。", isError = false)
    }
    ModelMappingSection(
        mode = uiState.mappingMode,
        rows = uiState.mappingRows,
        jsonText = uiState.mappingJson,
        error = uiState.errors[ChannelFormField.Mapping],
        onSwitchMode = viewModel.models::switchMappingMode,
        onAddRow = viewModel.models::addMappingRow,
        onUpdateFrom = viewModel.models::updateMappingFrom,
        onRemoveRow = viewModel.models::removeMappingRow,
        onOpenPicker = { rowId -> dialogs.pickingMappingRowId = rowId },
        onUpdateJson = viewModel.models::updateMappingJson,
        onApplyTemplate = viewModel.models::applyMappingTemplates,
        modifier = Modifier.revealTarget(errorTargets[ChannelFormField.Mapping]),
    )
}

@Composable
private fun ChannelOtherFields(
    uiState: ChannelFormState,
    viewModel: ChannelFormViewModel,
    dialogs: ChannelFormDialogs,
    sections: FormSectionExpansion,
    errorTargets: ChannelFormErrorTargets,
) {
    ChannelGroupsSection(
        state = uiState,
        targets = errorTargets,
        onRetryOption = viewModel::retryOption,
        onToggleGroup = viewModel::toggleGroup,
        onOpenNewGroup = { viewModel.setGroupDraft(GroupDraft()) },
    )

    ChannelPriorityWeightSection(
        priority = uiState.priority ?: 0L,
        weight = uiState.weight,
        onPriorityChange = viewModel::setPriority,
        onWeightChange = viewModel::setWeight,
    )

    EnabledOnCreateToggle(state = uiState, update = viewModel::updateExtended)

    ChannelExtendedSections(
        state = uiState,
        targets = errorTargets,
        sections = sections,
        update = viewModel::updateExtended,
        onRequestRisk = { dialogs.pendingRisk = it },
    ) {
        TestAndNotesFields(
            state = uiState,
            targets = errorTargets,
            onTestModelChange = viewModel::setTestModel,
            onAutoBanChange = viewModel::setAutoBan,
            onTagChange = viewModel::setTag,
            onRemarkChange = viewModel::setRemark,
        )
    }
}

@Composable
private fun ChannelFormPickers(
    uiState: ChannelFormState,
    viewModel: ChannelFormViewModel,
    dialogs: ChannelFormDialogs,
) {
    if (dialogs.showTypePicker) {
        ChannelTypePickerSheet(
            selectedType = uiState.type,
            defaultBaseUrls = uiState.defaultBaseUrls,
            onSelect = viewModel::setType,
            onDismiss = { dialogs.showTypePicker = false },
        )
    }

    val activeMappingRow = dialogs.pickingMappingRowId?.let { id ->
        uiState.mappingRows.firstOrNull { it.id == id }
    }
    if (activeMappingRow != null || dialogs.showUpstreamPicker) {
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
            onSelect = { picked -> viewModel.models.updateMappingTo(activeMappingRow.id, picked) },
            onDismiss = { dialogs.pickingMappingRowId = null },
        )
    }

    if (dialogs.showUpstreamPicker) {
        UpstreamModelsPickerSheet(
            typeName = ChannelTypes.nameOf(uiState.type),
            currentModels = uiState.models,
            candidates = uiState.modelCandidates,
            isLoading = uiState.isFetchingUpstream,
            onRefresh = { viewModel.loadUpstreamModels(force = true) },
            onConfirm = viewModel.models::addPickedModels,
            onDismiss = { dialogs.showUpstreamPicker = false },
        )
    }

    uiState.groupDraft?.let { draft ->
        val existingNames = remember(uiState.availableGroups) {
            uiState.availableGroups.map { it.name }.toSet()
        }
        GroupEditorSheet(
            draft = draft,
            existingNames = existingNames,
            submitState = uiState.newGroupSheet,
            onChange = viewModel::setGroupDraft,
            onSave = viewModel::createNewGroup,
            onDismiss = { viewModel.setGroupDraft(null) },
        )
    }
}

@Composable
private fun ChannelFormConfirmations(
    viewModel: ChannelFormViewModel,
    dialogs: ChannelFormDialogs,
    onBack: () -> Unit,
) {
    dialogs.pendingRisk?.let { risk ->
        ConfirmDialog(
            title = risk.title(),
            message = risk.message(),
            confirmText = risk.confirmText(),
            danger = true,
            onConfirm = {
                dialogs.pendingRisk = null
                viewModel.updateExtended { risk.apply(it) }
            },
            onDismiss = { dialogs.pendingRisk = null },
        )
    }

    if (dialogs.showDiscardConfirm) {
        ConfirmDialog(
            title = "放弃未保存的修改？",
            message = "当前表单有未保存的改动，返回后这些内容会丢失。",
            confirmText = "放弃",
            danger = true,
            onConfirm = {
                dialogs.showDiscardConfirm = false
                onBack()
            },
            onDismiss = { dialogs.showDiscardConfirm = false },
        )
    }
}
