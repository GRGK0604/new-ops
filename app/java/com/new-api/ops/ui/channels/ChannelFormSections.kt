package com.newapi.ops.ui.channels

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.components.FieldLabel
import com.newapi.ops.ui.components.FormNote
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.NoteBox
import com.newapi.ops.ui.components.RevealTarget
import com.newapi.ops.ui.components.SegmentedControl
import com.newapi.ops.ui.components.ToggleRow
import com.newapi.ops.ui.theme.MonoTextStyle
import com.newapi.ops.ui.theme.PillInputMonoStyle

// 渠道表单里「随类型出现的字段」与折叠分组。字段是否出现与分组计数只读 [ChannelFormState.visibility]，
// 写入只走 [ChannelFormViewModel.updateExtended]；这里只决定放在哪、怎么说清楚。

/** 等宽多行输入（密钥、JSON）。 */
internal val CodeInputStyle = MonoTextStyle.copy(fontSize = 13.sp, lineHeight = 20.sp)

internal val CodeKeyboard = KeyboardOptions(keyboardType = KeyboardType.Ascii)

internal typealias ExtendedUpdate = ((ChannelExtendedConfig) -> ChannelExtendedConfig) -> Unit

// ---------------------------------------------------------------------------------------------------------------
// 校验定位
// ---------------------------------------------------------------------------------------------------------------

/**
 * 校验出错时滚动 / 聚焦的目标，每个可出错字段一个（见 [RevealTarget]）。输入框经 `FormTextField(revealTarget = …)`
 * 或 `Modifier.revealFocus` 登记后才会被聚焦；分组、模型映射这类没有登记输入框的只滚动。
 */
internal class ChannelFormErrorTargets {
    private val targets = ChannelFormField.entries.associateWith { RevealTarget() }

    operator fun get(field: ChannelFormField): RevealTarget = targets.getValue(field)
}

// ---------------------------------------------------------------------------------------------------------------
// 折叠分组
// ---------------------------------------------------------------------------------------------------------------

/** 出错字段所在的折叠分组；不在折叠分组里的返回 null。 */
internal fun ChannelFormField.section(): FormSection? = when (this) {
    ChannelFormField.TestModel, ChannelFormField.Tag -> FormSection.TestAndNotes
    ChannelFormField.StatusCodeMapping, ChannelFormField.ParamOverride, ChannelFormField.HeaderOverride -> FormSection.Overrides
    ChannelFormField.Proxy -> FormSection.Network
    else -> null
}

/** 全部七个分组的统一展开状态（纯界面状态，跨配置变更与进程重建保留）。 */
@Stable
internal class FormSectionExpansion(
    private val expanded: MutableState<Set<FormSection>>,
) {
    fun isExpanded(section: FormSection): Boolean = section in expanded.value

    fun set(section: FormSection, open: Boolean) {
        expanded.value = if (open) expanded.value + section else expanded.value - section
    }

    fun toggle(section: FormSection) = set(section, !isExpanded(section))
}

private val FormSectionSetSaver = listSaver<Set<FormSection>, String>(
    save = { set -> set.map { it.name } },
    restore = { names ->
        names.mapNotNull { name -> FormSection.entries.firstOrNull { it.name == name } }.toSet()
    },
)

@Composable
internal fun rememberFormSectionExpansion(): FormSectionExpansion {
    val state = rememberSaveable(stateSaver = FormSectionSetSaver) { mutableStateOf(emptySet()) }
    return remember(state) { FormSectionExpansion(state) }
}

// ---------------------------------------------------------------------------------------------------------------
// 原有设置无法解析
// ---------------------------------------------------------------------------------------------------------------

@Composable
internal fun MalformedSettingsNote(preservation: RawJsonPreservation) {
    if (!preservation.anyMalformed) return
    val scope = when {
        preservation.settingMalformed && preservation.settingsMalformed ->
            "请求处理、网络、风险选项、字段透传、上游模型检测以及类型专属配置"
        preservation.settingMalformed -> "请求处理、网络与风险选项中的开关"
        else -> "类型专属配置、字段透传与上游模型检测"
    }
    val text = if (preservation.saveBlockedByLockedBucket) {
        "这个渠道原有的额外设置无法按预期格式解析，$scope 暂不能修改。由于服务端要求此类型保存时必须校验该配置，修复原配置前无法从本客户端保存。"
    } else {
        "这个渠道原有的额外设置无法按预期格式解析，为避免被覆盖，$scope 暂不能修改，保存时不会提交该段配置（服务端保留原值）。其他字段可以照常编辑。"
    }
    NoteBox(
        title = if (preservation.saveBlockedByLockedBucket) "需先修复额外设置" else "部分设置已锁定",
        text = text,
        icon = Icons.Outlined.Info,
        critical = preservation.saveBlockedByLockedBucket,
    )
}

// ---------------------------------------------------------------------------------------------------------------
// 连接：代理地址之后、随类型出现的必填 / 连接参数
// ---------------------------------------------------------------------------------------------------------------

@Composable
internal fun ChannelConnectionFields(
    state: ChannelFormState,
    targets: ChannelFormErrorTargets,
    update: ExtendedUpdate,
) {
    val vis = state.visibility
    val ext = state.extended
    val settings = ext.settings
    val editable = !state.isSaving
    val settingsEditable = editable && !state.rawJsonPreservation.settingsMalformed

    val otherMeta = vis.otherMeta
    if (vis.other && otherMeta != null) {
        FormTextField(
            value = ext.other,
            onValueChange = { v -> update { it.copy(other = v) } },
            label = otherMeta.label,
            placeholder = otherMeta.placeholder,
            hint = if (otherMeta.requiresVertexJson) "JSON 对象：default 是默认区域，也可以按模型名单独指定" else null,
            error = state.errors[ChannelFormField.Other],
            enabled = editable,
            singleLine = !otherMeta.requiresVertexJson,
            textStyle = if (otherMeta.requiresVertexJson) CodeInputStyle else PillInputMonoStyle,
            keyboardOptions = CodeKeyboard,
            revealTarget = targets[ChannelFormField.Other],
        )
    }

    if (vis.shows(OtherSettingsSpecs.azureResponsesVersion)) {
        FormTextField(
            value = settings.azureResponsesVersion,
            onValueChange = { v -> update { it.updateSettings { s -> s.copy(azureResponsesVersion = v) } } },
            label = "响应 API 版本",
            placeholder = "例如：preview",
            hint = "选填，留空由服务端按代理地址类型自动决定",
            enabled = settingsEditable,
            textStyle = PillInputMonoStyle,
            keyboardOptions = CodeKeyboard,
        )
    }

    if (vis.shows(OtherSettingsSpecs.advancedCustom)) {
        val loadedBlankOnEdit = state.wasAdvancedCustomBlankOnLoad()
        FormTextField(
            value = settings.advancedCustomJson,
            onValueChange = { v -> update { it.updateSettings { s -> s.copy(advancedCustomJson = v) } } },
            label = "高级自定义路由",
            placeholder = "{\"advanced_routes\": [{\"incoming_path\": \"/v1/chat/completions\", \"upstream_path\": \"/chat\"}]}",
            hint = if (loadedBlankOnEdit) {
                "选填，留空保持原配置；如需配置请填写含 advanced_routes 的 JSON 对象"
            } else {
                "JSON 对象，用 advanced_routes 列出每条路由"
            },
            error = state.errors[ChannelFormField.AdvancedCustom],
            enabled = settingsEditable,
            singleLine = false,
            textStyle = CodeInputStyle,
            keyboardOptions = CodeKeyboard,
            revealTarget = targets[ChannelFormField.AdvancedCustom],
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------
// 密钥：决定密钥格式的选项在密钥上方，作用于密钥的选项在下方
// ---------------------------------------------------------------------------------------------------------------

@Composable
internal fun ChannelKeyBlock(
    state: ChannelFormState,
    targets: ChannelFormErrorTargets,
    onKeyChange: (String) -> Unit,
    update: ExtendedUpdate,
) {
    val vis = state.visibility
    val ext = state.extended
    val keySpec = state.keyInputSpec
    val editable = !state.isSaving
    ChannelKeyFormats(state, update)

    val allowedModes = vis.allowedAddModes
    if (vis.addMode && allowedModes.size > 1) {
        LabeledSegments(
            label = "添加方式",
            options = allowedModes.map { it.label },
            selectedIndex = allowedModes.indexOf(ext.addMode).coerceAtLeast(0),
            onSelect = { i -> update { it.copy(addMode = allowedModes[i]) } },
            hint = keySpec.addModeHint,
            enabled = editable,
        )
    }

    FormTextField(
        value = state.key,
        onValueChange = onKeyChange,
        label = "密钥",
        placeholder = keySpec.placeholder,
        hint = keySpec.formatHint,
        enabled = editable,
        singleLine = false,
        textStyle = CodeInputStyle,
        error = state.errors[ChannelFormField.Key],
        revealTarget = targets[ChannelFormField.Key],
    )

    if (vis.keyUpdateMode) {
        val mustReplaceKey = state.vertexKeyTypeChangedOnEdit
        LabeledSegments(
            label = "填写新密钥时",
            options = KeyUpdateModeLabels,
            selectedIndex = if (mustReplaceKey) KeyUpdateMode.Replace.ordinal else ext.keyUpdateMode.ordinal,
            onSelect = { i -> update { it.copy(keyUpdateMode = KeyUpdateMode.entries[i]) } },
            enabled = editable && !mustReplaceKey,
            hint = when {
                mustReplaceKey -> "切换密钥格式后必须覆盖全部旧密钥"
                state.key.isBlank() -> "没有填写新密钥时不会改动现有密钥"
                ext.keyUpdateMode == KeyUpdateMode.Replace -> "保存后旧密钥全部作废，只保留这次填写的"
                else -> "新密钥追加到现有密钥后面，重复的会去掉"
            },
        )
    }
    if (vis.multiKeyMode) {
        LabeledSegments(
            label = "多密钥使用方式",
            options = MultiKeyModeLabels,
            selectedIndex = ext.multiKeyMode.ordinal,
            onSelect = { i -> update { it.copy(multiKeyMode = MultiKeyMode.entries[i]) } },
            enabled = editable,
            hint = if (ext.multiKeyMode == MultiKeyMode.Polling) "按顺序轮流使用每个密钥" else "每次请求随机挑一个密钥",
        )
    }

    ChannelProviderFields(state, update)
}

@Composable
private fun ChannelKeyFormats(state: ChannelFormState, update: ExtendedUpdate) {
    val vis = state.visibility
    val settings = state.extended.settings
    val settingsEditable = !state.isSaving && !state.rawJsonPreservation.settingsMalformed
    if (vis.shows(OtherSettingsSpecs.awsApiType)) {
        LabeledSegments(
            label = "AWS 接口",
            options = AwsApiTypeLabels,
            selectedIndex = settings.awsApiType.ordinal,
            onSelect = { i -> update { it.updateSettings { s -> s.copy(awsApiType = AwsApiType.entries[i]) } } },
            hint = "Mantle 走 Messages API；InvokeModel 是旧版接口",
            enabled = settingsEditable,
        )
    }
    if (vis.shows(OtherSettingsSpecs.awsKeyType)) {
        LabeledSegments(
            label = "密钥格式",
            options = AwsKeyTypeLabels,
            selectedIndex = settings.awsKeyType.ordinal,
            onSelect = { i -> update { it.updateSettings { s -> s.copy(awsKeyType = AwsKeyType.entries[i]) } } },
            enabled = settingsEditable,
        )
    }
    if (vis.shows(OtherSettingsSpecs.vertexKeyType)) {
        LabeledSegments(
            label = "密钥格式",
            options = VertexKeyTypeLabels,
            selectedIndex = settings.vertexKeyType.ordinal,
            onSelect = { i -> update { it.updateSettings { s -> s.copy(vertexKeyType = VertexKeyType.entries[i]) } } },
            hint = when {
                state.vertexKeyTypeChangedOnEdit && state.isMultiKeyChannel ->
                    "已切换密钥格式，保存前请填写新密钥并覆盖全部旧密钥"
                state.vertexKeyTypeChangedOnEdit ->
                    "已切换密钥格式，保存前请填写与新格式匹配的新密钥"
                !state.isEdit && settings.vertexKeyType == VertexKeyType.ApiKey ->
                    "API Key 只能单个创建"
                else -> null
            },
            enabled = settingsEditable,
        )
    }
}

@Composable
private fun ChannelProviderFields(state: ChannelFormState, update: ExtendedUpdate) {
    val vis = state.visibility
    val ext = state.extended
    val settings = ext.settings
    val editable = !state.isSaving
    val settingsEditable = editable && !state.rawJsonPreservation.settingsMalformed
    if (vis.shows(OtherSettingsSpecs.vertexProjectId)) {
        FormTextField(
            value = settings.vertexProjectId,
            onValueChange = { v -> update { it.updateSettings { s -> s.copy(vertexProjectId = v) } } },
            label = "项目 ID",
            placeholder = "例如：my-project-123",
            hint = "选填",
            enabled = settingsEditable,
            textStyle = PillInputMonoStyle,
            keyboardOptions = CodeKeyboard,
        )
    }
    if (vis.shows(OtherSettingsSpecs.vertexApiVersion)) {
        ToggleRow(
            title = "使用 v1beta1 端点",
            subtitle = "关闭时使用 v1",
            checked = settings.vertexApiVersion == VertexApiVersion.V1Beta1,
            onCheckedChange = { on ->
                update {
                    it.updateSettings { s ->
                        s.copy(vertexApiVersion = if (on) VertexApiVersion.V1Beta1 else VertexApiVersion.V1)
                    }
                }
            },
            enabled = settingsEditable,
        )
    }
    if (vis.shows(OtherSettingsSpecs.openrouterEnterprise)) {
        ToggleRow(
            title = "企业账户",
            subtitle = "OpenRouter 企业版账户开启",
            checked = settings.openrouterEnterprise,
            onCheckedChange = { on -> update { it.updateSettings { s -> s.copy(openrouterEnterprise = on) } } },
            enabled = settingsEditable,
        )
    }
    if (vis.openaiOrganization) {
        FormTextField(
            value = ext.openaiOrganization,
            onValueChange = { v -> update { it.copy(openaiOrganization = v) } },
            label = "OpenAI 组织",
            placeholder = "org-...",
            hint = "选填",
            enabled = editable,
            textStyle = PillInputMonoStyle,
            keyboardOptions = CodeKeyboard,
        )
    }
}

private val AwsApiTypeLabels = listOf("InvokeModel", "Mantle")
private val AwsKeyTypeLabels = listOf("AK / SK", "API Key")
private val VertexKeyTypeLabels = VertexKeyType.entries.map { it.label }
private val KeyUpdateModeLabels = KeyUpdateMode.entries.map { it.label }
private val MultiKeyModeLabels = MultiKeyMode.entries.map { it.label }

@Composable
internal fun LabeledSegments(
    label: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    hint: String? = null,
    enabled: Boolean = true,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        FieldLabel(label)
        SegmentedControl(
            options = options,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
        FormNote(text = hint, isError = false)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// 新建：创建后启用
// ---------------------------------------------------------------------------------------------------------------

@Composable
internal fun EnabledOnCreateToggle(state: ChannelFormState, update: ExtendedUpdate) {
    if (!state.visibility.enabledOnCreate) return
    val on = state.extended.enabledOnCreate
    ToggleRow(
        title = "创建后立即启用",
        subtitle = if (on) "创建后马上开始承接请求" else "先建成已禁用，测速没问题再手动启用",
        checked = on,
        onCheckedChange = { v -> update { it.copy(enabledOnCreate = v) } },
        enabled = !state.isSaving,
    )
}

/** 哪个风险开关在等确认。 */
internal enum class RiskConfirm { PassThroughBody, NoChargeEmptyFailure }

/** 确认弹窗的文案；只在打开时确认，关闭不问。 */
internal fun RiskConfirm.title(): String = when (this) {
    RiskConfirm.PassThroughBody -> "开启透传请求体？"
    RiskConfirm.NoChargeEmptyFailure -> "开启无输出失败不扣费？"
}

internal fun RiskConfirm.message(): String = when (this) {
    RiskConfirm.PassThroughBody ->
        "请求体会原样转给上游，网关不再改写：模型重定向、参数覆盖、系统提示词和格式转换都会失效，客户端必须直接使用上游支持的格式。" +
            "一般只在客户端与上游格式一致、又需要保留上游特有字段时开启。"
    RiskConfirm.NoChargeEmptyFailure ->
        "上游什么都没返回时，不向用户扣费。但上游可能照样向你收费，这部分损失需要你自己承担。"
}

internal fun RiskConfirm.confirmText(): String = when (this) {
    RiskConfirm.PassThroughBody -> "开启透传"
    RiskConfirm.NoChargeEmptyFailure -> "我了解，开启"
}

internal fun RiskConfirm.apply(config: ChannelExtendedConfig): ChannelExtendedConfig = when (this) {
    RiskConfirm.PassThroughBody -> config.updateSetting { it.copy(passThroughBodyEnabled = true) }
    RiskConfirm.NoChargeEmptyFailure -> config.updateSetting { it.copy(noChargeEmptyFailure = true) }
}

@Composable
internal fun JsonField(
    field: ChannelFormField,
    targets: ChannelFormErrorTargets,
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    hint: String,
    error: String?,
    enabled: Boolean = true,
) {
    FormTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        placeholder = placeholder,
        hint = "JSON 对象，留空表示不设置。$hint",
        error = error,
        enabled = enabled,
        singleLine = false,
        textStyle = CodeInputStyle,
        keyboardOptions = CodeKeyboard,
        revealTarget = targets[field],
    )
}
