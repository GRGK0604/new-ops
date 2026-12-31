package com.newapi.ops.ui.tokens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.ErrorState
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.RevealOnValidationFailure
import com.newapi.ops.ui.components.RevealTarget
import com.newapi.ops.ui.components.SavingDialog
import com.newapi.ops.ui.components.SkeletonForm
import com.newapi.ops.ui.components.StickyBottomActionBar
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.rememberListEnterAnimation
import com.newapi.ops.ui.components.revealTarget
import com.newapi.ops.ui.components.showCopiedMessage
import com.newapi.ops.ui.components.skeletonOut
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.FormHintStyle
import com.newapi.ops.util.copyToClipboard
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.launch

@Composable
fun TokenFormScreen(
    container: AppContainer,
    session: SiteSession,
    tokenId: Long?,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
    onShowMessage: (String) -> Unit = {},
) {
    val viewModel: TokenFormViewModel = viewModel(
        factory = TokenFormViewModel.factory(container, session, tokenId),
    )
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()
    TokenFormRoute(
        uiState = uiState,
        viewModel = viewModel,
        siteStatus = statuses[session.siteId],
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        modifier = modifier,
        showSnackbarHost = showSnackbarHost,
        onShowMessage = onShowMessage,
    )
}

@Composable
private fun TokenFormRoute(
    uiState: TokenFormState,
    viewModel: TokenFormViewModel,
    siteStatus: SiteStatus?,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    modifier: Modifier,
    showSnackbarHost: Boolean,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    val targets = remember { TokenFieldTargets() }

    TokenFormValidationEffect(uiState, viewModel, targets)

    fun attemptBack() {
        if (uiState.isSaving) return
        if (uiState.hasUnsavedChanges) {
            showDiscardConfirm = true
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

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)

    val created = uiState.createdResult
    if (created != null) {
        TokenCreatedSuccessView(
            created = created,
            siteStatus = siteStatus,
            snackbarHostState = snackbarHostState,
            showSnackbarHost = showSnackbarHost,
            onCopyKey = { key ->
                copyToClipboard(context, created.name, key, sensitive = true)
                scope.launch {
                    snackbarHostState.showCopiedMessage("已复制 ${created.name} 的 Key")
                }
            },
            onDone = onBack,
            modifier = modifier,
        )
        return
    }

    TokenFormBody(uiState, viewModel, siteStatus, targets, snackbarHostState, showSnackbarHost,
        modifier, ::attemptBack) { showDatePicker = true }
    if (showDatePicker) {
        TokenExpiryPicker(uiState, viewModel) { showDatePicker = false }
    }
    if (showDiscardConfirm) {
        ConfirmDialog(
            title = "放弃未保存的修改？",
            message = "离开此页面将丢失当前已填写的令牌配置。",
            confirmText = "放弃",
            cancelText = "继续编辑",
            danger = true,
            onConfirm = {
                showDiscardConfirm = false
                onBack()
            },
            onDismiss = { showDiscardConfirm = false },
        )
    }
}

@Composable
private fun TokenFormValidationEffect(
    uiState: TokenFormState,
    viewModel: TokenFormViewModel,
    targets: TokenFieldTargets,
) {
    RevealOnValidationFailure(uiState.validationTick) {
        when {
            uiState.nameError != null -> targets.nameTarget
            uiState.quotaError != null -> targets.quotaTarget
            uiState.expiryError != null -> targets.expiryTarget
            uiState.allowIpsError != null -> {
                viewModel.setAdvancedExpanded(true)
                targets.allowIpsTarget
            }
            else -> null
        }
    }
}

private class TokenFieldTargets {
    val nameTarget = RevealTarget()
    val quotaTarget = RevealTarget()
    val expiryTarget = RevealTarget()
    val allowIpsTarget = RevealTarget()
}

@Composable
private fun TokenFormBody(
    uiState: TokenFormState,
    viewModel: TokenFormViewModel,
    siteStatus: SiteStatus?,
    targets: TokenFieldTargets,
    snackbarHostState: SnackbarHostState,
    showSnackbarHost: Boolean,
    modifier: Modifier,
    onBack: () -> Unit,
    onCustomDate: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scrollState = rememberScrollState()
    val scrolled by remember(scrollState) { derivedStateOf { scrollState.value > 4 } }
    if (uiState.isSaving) SavingDialog()

    val hasBottomBar = !uiState.isLoading && uiState.error == null
    SubPageScaffold(
        title = if (uiState.isEdit) "编辑令牌" else "新建令牌",
        modifier = modifier,
        onBack = onBack,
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
        TokenFormContent(uiState, viewModel, siteStatus, targets, innerPadding, scrollState, onCustomDate)
    }
}

@Composable
private fun TokenFormContent(
    uiState: TokenFormState,
    viewModel: TokenFormViewModel,
    siteStatus: SiteStatus?,
    targets: TokenFieldTargets,
    innerPadding: PaddingValues,
    scrollState: ScrollState,
    onCustomDate: () -> Unit,
) {
    val colors = AppTheme.colors
    val enter = rememberListEnterAnimation(uiState.isLoading, hasContent = uiState.error == null)
    when {
        uiState.isLoading -> {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                SkeletonForm(fields = 6)
            }
        }
        uiState.error != null -> {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                ErrorState(
                    message = uiState.error,
                    onRetry = viewModel::loadInitial,
                )
            }
        }
        else -> {
            val draft = uiState.draft
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .staggerIn(enter, 0)
                    .verticalScroll(scrollState)
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                FormTextField(
                    value = draft.name,
                    onValueChange = viewModel::updateName,
                    label = "名称",
                    placeholder = "例如：Cursor、LobeChat、翻译插件",
                    error = uiState.nameError,
                    revealTarget = targets.nameTarget,
                )

                TokenQuotaFields(uiState, viewModel, siteStatus, targets.quotaTarget)
                TokenExpiryFields(uiState, viewModel, targets.expiryTarget, onCustomDate)
                uiState.optionsError?.let { error ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(error, modifier = Modifier.weight(1f), color = colors.crit, style = FormHintStyle)
                        TextButton(onClick = viewModel::retryOptions, enabled = !uiState.retryingOptions) {
                            Text(if (uiState.retryingOptions) "重试中…" else "重试")
                        }
                    }
                }

                TokenRestrictions(uiState, viewModel, targets.allowIpsTarget)
            }
        }
    }
    // 编辑时首屏数据到达：表单骨架整体淡出，表单整体淡入上移。
    if (!uiState.isLoading && enter.skeletonVisible(0)) {
        SkeletonForm(modifier = Modifier.padding(innerPadding).skeletonOut(enter, 0), fields = 6)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TokenExpiryPicker(
    uiState: TokenFormState,
    viewModel: TokenFormViewModel,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    val todayUtcMillis = remember {
        LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val initialMillis = remember(uiState.draft.customExpiryDate) {
        val d = uiState.draft.customExpiryDate ?: LocalDate.now().plusDays(ExpiryPreset.SevenDays.days)
        d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialMillis,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= todayUtcMillis
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val ms = pickerState.selectedDateMillis
                    if (ms != null) {
                        val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        viewModel.setCustomExpiryDate(picked)
                    }
                    onDismiss()
                },
            ) {
                Text("确定", color = colors.primary, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.ink2)
            }
        },
    ) {
        DatePicker(state = pickerState)
    }
}
