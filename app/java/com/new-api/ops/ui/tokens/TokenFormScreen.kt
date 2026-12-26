package com.newapi.ops.ui.tokens

import com.newapi.ops.ui.components.rememberListEnterAnimation
import com.newapi.ops.ui.components.skeletonOut
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.components.SkeletonForm
import androidx.activity.compose.BackHandler
import com.newapi.ops.ui.components.AdvancedSection
import com.newapi.ops.ui.components.FieldLabel
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.RevealOnValidationFailure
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.ErrorState
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.SavingDialog
import com.newapi.ops.ui.components.SearchField
import com.newapi.ops.ui.components.SelectableChip
import com.newapi.ops.ui.components.StickyBottomActionBar
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.TextLinkAction
import com.newapi.ops.ui.components.ToggleRow
import com.newapi.ops.ui.components.showCopiedMessage
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.util.copyToClipboard
import com.newapi.ops.util.formatDate
import com.newapi.ops.util.formatRatio
import com.newapi.ops.util.quotaCurrencySymbol
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortDateFmt = DateTimeFormatter.ofPattern("M/d", Locale.US)
private val fullDateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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

    val colors = AppTheme.colors
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val scrolled by remember(scrollState) { derivedStateOf { scrollState.value > 4 } }
    val siteStatus = statuses[session.siteId]

    var showDiscardConfirm by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var modelSearch by remember { mutableStateOf("") }
    val nameTarget = remember { RevealTarget() }
    val quotaTarget = remember { RevealTarget() }
    val expiryTarget = remember { RevealTarget() }
    val allowIpsTarget = remember { RevealTarget() }

    // 校验失败：把出错字段滚进视口并聚焦；若位于折叠的高级选项内，这里只负责展开，等展开走完再滚动聚焦。
    RevealOnValidationFailure(uiState.validationTick) {
        when {
            uiState.nameError != null -> nameTarget
            uiState.quotaError != null -> quotaTarget
            uiState.expiryError != null -> expiryTarget
            uiState.allowIpsError != null -> {
                viewModel.setAdvancedExpanded(true)
                allowIpsTarget
            }
            else -> null
        }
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

    if (uiState.isSaving) SavingDialog()

    val hasBottomBar = !uiState.isLoading && uiState.error == null
    SubPageScaffold(
        title = if (uiState.isEdit) "编辑令牌" else "新建令牌",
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
                        message = uiState.error.orEmpty(),
                        onRetry = viewModel::loadInitial,
                    )
                }
            }
            else -> {
                val draft = uiState.draft
                val isTokens = TokenFormViewModel.isTokensDisplay(siteStatus)
                val sym = quotaCurrencySymbol(siteStatus)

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
                        revealTarget = nameTarget,
                    )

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
                                            showDatePicker = true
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
                                text = uiState.expiryError.orEmpty(),
                                color = colors.crit,
                                style = FormHintStyle,
                                modifier = Modifier.padding(start = 2.dp, top = 6.dp),
                            )
                        }
                    }

                    uiState.optionsError?.let { error ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(error, modifier = Modifier.weight(1f), color = colors.crit, style = FormHintStyle)
                            TextButton(onClick = viewModel::retryOptions, enabled = !uiState.retryingOptions) {
                                Text(if (uiState.retryingOptions) "重试中…" else "重试")
                            }
                        }
                    }

                    AdvancedSection(
                        expanded = uiState.advancedExpanded,
                        onToggle = viewModel::toggleAdvanced,
                        modifier = Modifier.padding(top = 0.dp),
                    ) {
                      Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            // Group selection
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

                            // Model limits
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
                                        onQueryChange = { modelSearch = it },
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

                            // IP allowlist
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
            }
        }
        // 编辑时首屏数据到达：表单骨架整体淡出，表单整体淡入上移。
        if (!uiState.isLoading && !enter.isSettled) {
            SkeletonForm(modifier = Modifier.padding(innerPadding).skeletonOut(enter, 0), fields = 6)
        }
    }

    if (showDatePicker) {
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
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val ms = pickerState.selectedDateMillis
                        if (ms != null) {
                            val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                            viewModel.setCustomExpiryDate(picked)
                        }
                        showDatePicker = false
                    },
                ) {
                    Text("确定", color = colors.primary, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("取消", color = colors.ink2)
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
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

