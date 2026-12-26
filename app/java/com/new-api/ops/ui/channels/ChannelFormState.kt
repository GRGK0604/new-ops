package com.newapi.ops.ui.channels

import com.newapi.ops.data.GroupInfo
import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.ChannelTypes
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.encodeToString

enum class MappingEditMode(val label: String) {
    Visual("可视化"),
    Json("JSON"),
}

data class MappingRow(
    val id: Long,
    val from: String,
    val to: String,
)

/**
 * JSON 切回可视化时按请求模型名复用既有行的 id，避免已有行重播入场动画；
 * 仅对 JSON 中新增的条目分配新 id。
 */
internal fun rebuildMappingRowsFromJson(
    parsed: Map<String, String>,
    existingRows: List<MappingRow>,
    nextId: () -> Long,
): List<MappingRow> {
    val existingIdsByFrom = buildMap<String, Long> {
        for (row in existingRows) {
            val key = row.from.trim()
            if (key.isNotEmpty() && key !in this) {
                put(key, row.id)
            }
        }
    }
    return parsed.entries.map { (k, v) ->
        MappingRow(existingIdsByFrom[k.trim()] ?: nextId(), k, v)
    }
}

data class FormErrors(
    private val messages: Map<ChannelFormField, String> = emptyMap(),
) {
    operator fun get(field: ChannelFormField): String? = messages[field]

    /** 按稳定字段顺序返回第一个出错的字段；无错误时为 null。 */
    val firstErrorField: ChannelFormField?
        get() = ChannelFormField.entries.firstOrNull { it in messages }

    /** 第一个出错字段对应的提示文案；无错误时为 null。 */
    val firstErrorMessage: String?
        get() = firstErrorField?.let { messages[it] }

    val hasAny: Boolean
        get() = messages.isNotEmpty()

    fun without(vararg fields: ChannelFormField): FormErrors {
        if (messages.isEmpty() || fields.none { it in messages }) return this
        return FormErrors(messages - fields.toSet())
    }

    fun with(field: ChannelFormField, message: String?): FormErrors =
        if (message == null) without(field) else FormErrors(messages + (field to message))
}

/** 影响「获取上游模型」连通性结果的表单字段签名；任一项变化即作废上游候选缓存。 */
data class UpstreamConnectionSignature(
    val type: Int,
    val baseUrl: String,
    val key: String,
    val proxy: String,
    val headerOverride: String,
    val advancedCustomJson: String,
    val awsKeyType: AwsKeyType,
    val vertexKeyType: VertexKeyType,
)

data class ChannelFormSnapshot(
    val type: Int,
    val name: String,
    val baseUrl: String,
    val key: String,
    val models: List<String>,
    val mappingCanonical: String,
    val selectedGroups: List<String>,
    val priority: Int,
    val weight: Int,
    val testModel: String,
    val autoBan: Boolean,
    val tag: String,
    val remark: String,
    val extended: ChannelExtendedConfig,
)

enum class ChannelFormOption(val failureHint: String) {
    DefaultUrls("默认地址加载失败，可手动填写代理地址"),
    BuiltinModels("站点内置模型加载失败，可手动添加或从上游获取"),
    Groups("分组列表加载失败，当前选项可能不完整"),
}

data class ChannelFormState(
    val isEdit: Boolean = false,
    val channelId: Long? = null,
    val isRoot: Boolean = false,
    /** 编辑时渠道是否为多密钥渠道（来自 `channel_info.is_multi_key`）。 */
    val isMultiKeyChannel: Boolean = false,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    /** 上游模型拉取中（两个模型选择弹层共用）。 */
    val isFetchingUpstream: Boolean = false,
    /** 「新建分组」弹层的提交状态。 */
    val newGroupSheet: SheetSubmitState = SheetSubmitState(),
    val loadError: String? = null,
    val failedOptions: Set<ChannelFormOption> = emptySet(),
    val retryingOptions: Set<ChannelFormOption> = emptySet(),
    val type: Int = 1,
    val name: String = "",
    val baseUrl: String = "",
    val key: String = "",
    val models: List<String> = ChannelTypes.commonModelsFor(1),
    val modelInput: String = "",
    val mappingMode: MappingEditMode = MappingEditMode.Visual,
    val mappingRows: List<MappingRow> = emptyList(),
    val mappingJson: String = "",
    val selectedGroups: List<String> = listOf("default"),
    val priority: Int = 0,
    val weight: Int = 0,
    val testModel: String = "",
    val autoBan: Boolean = true,
    val tag: String = "",
    val remark: String = "",
    /** 扩展配置（顶层扩展 + `setting` + `settings`）。 */
    val extended: ChannelExtendedConfig = ChannelExtendedConfig(),
    /** 原 `setting` / `settings` 非法 JSON 保留状态（为 true 时提示用户且该段只读）。 */
    val rawJsonPreservation: RawJsonPreservation = RawJsonPreservation(),
    val defaultBaseUrls: Map<Int, String> = emptyMap(),
    val availableGroups: List<GroupInfo> = emptyList(),
    /** 模型选择弹层的候选；null 表示当前连接配置下还没拉取过。 */
    val modelCandidates: ModelCandidates? = null,
    val builtinModels: List<String> = emptyList(),
    val errors: FormErrors = FormErrors(),
    /** 每次校验失败加一，界面据此把第一个出错的字段滚进视口并聚焦。 */
    val validationTick: Int = 0,
    val initialSnapshot: ChannelFormSnapshot? = null,
    val savedMessage: String? = null,
    val message: UiMessage? = null,
) {
    val defaultBaseUrlForType: String?
        get() = defaultBaseUrls[type]?.takeIf { it.isNotBlank() }

    /** 当前渠道类型与上下文下各扩展字段的可见性（与提交编解码共用唯一定义）。 */
    val visibility: ChannelFormVisibility
        get() = channelFormVisibilityFor(
            type = type,
            isEdit = isEdit,
            isMultiKeyChannel = isMultiKeyChannel,
            addMode = extended.addMode,
            setting = extended.setting,
            settings = extended.settings,
        )

    /** 编辑 Vertex AI 渠道加载时的原始密钥格式；新建或非 Vertex 渠道为 null。 */
    val initialVertexKeyType: VertexKeyType?
        get() = initialSnapshot
            ?.takeIf { isEdit && it.type == CHANNEL_TYPE_VERTEX_AI }
            ?.extended?.settings?.vertexKeyType

    /** 编辑 Vertex AI 渠道时是否改变了密钥格式（此时必须提供新密钥，多密钥渠道要求覆盖）。 */
    val vertexKeyTypeChangedOnEdit: Boolean
        get() = isEdit &&
            type == CHANNEL_TYPE_VERTEX_AI &&
            !rawJsonPreservation.settingsMalformed &&
            initialVertexKeyType != null &&
            extended.settings.vertexKeyType != initialVertexKeyType

    /** 密钥输入相关的提示文案、占位、校验与多密钥换行策略的唯一来源。 */
    val keyInputSpec: ChannelKeyInputSpec
        get() = channelKeyInputSpecFor(
            type = type,
            isEdit = isEdit,
            isMultiKeyChannel = isMultiKeyChannel,
            addMode = extended.addMode,
            awsKeyType = extended.settings.awsKeyType,
            vertexKeyType = extended.settings.vertexKeyType,
            settingsMalformed = rawJsonPreservation.settingsMalformed,
            vertexKeyTypeChanged = vertexKeyTypeChangedOnEdit,
            keyUpdateMode = extended.keyUpdateMode,
        )

    fun upstreamConnectionSignature(): UpstreamConnectionSignature = UpstreamConnectionSignature(
        type = type,
        baseUrl = baseUrl.trim().ifBlank { defaultBaseUrlForType.orEmpty() },
        key = key,
        proxy = extended.setting.proxy,
        headerOverride = extended.headerOverride,
        advancedCustomJson = extended.settings.advancedCustomJson,
        awsKeyType = extended.settings.awsKeyType,
        vertexKeyType = extended.settings.vertexKeyType,
    )

    val hasUnsavedChanges: Boolean
        get() = initialSnapshot != null && currentSnapshot() != initialSnapshot

    fun currentSnapshot(): ChannelFormSnapshot {
        val canonicalMapping = when (mappingMode) {
            MappingEditMode.Visual -> mappingRows
                .filter { it.from.isNotBlank() || it.to.isNotBlank() }
                .joinToString("\n") { "${it.from.trim()}=>${it.to.trim()}" }
            MappingEditMode.Json -> {
                val raw = mappingJson.trim()
                val parsed = if (raw.isEmpty()) emptyMap() else Channel.parseModelMapping(raw)
                parsed?.entries?.joinToString("\n") { "${it.key.trim()}=>${it.value.trim()}" } ?: raw
            }
        }
        return ChannelFormSnapshot(
            type = type,
            name = name,
            baseUrl = baseUrl,
            key = key,
            models = models,
            mappingCanonical = canonicalMapping,
            selectedGroups = selectedGroups,
            priority = priority,
            weight = weight,
            testModel = testModel,
            autoBan = autoBan,
            tag = tag,
            remark = remark,
            extended = extended,
        )
    }
}

/**
 * 表单草稿更新守卫：保存进行中（`isSaving == true`）冻结一切修改入口，
 * 避免请求在途时的后续输入在保存成功后被当成已保存而静默丢失；保存失败后恢复可编辑。
 */
internal inline fun applyFormEdit(
    prev: ChannelFormState,
    transform: (ChannelFormState) -> ChannelFormState,
): ChannelFormState = if (prev.isSaving) prev else transform(prev)

internal suspend fun runFormSave(
    state: MutableStateFlow<ChannelFormState>,
    submitted: ChannelFormState,
    onSaved: () -> Unit = {},
    submit: suspend (ChannelFormState) -> String,
) {
    state.update { it.copy(isSaving = true, errors = FormErrors()) }
    try {
        val msg = submit(submitted)
        onSaved()
        state.update {
            it.copy(
                isSaving = false,
                initialSnapshot = submitted.currentSnapshot(),
                savedMessage = msg,
            )
        }
    } catch (e: CancellationException) {
        state.update { it.copy(isSaving = false) }
        throw e
    } catch (e: Exception) {
        state.update {
            it.copy(
                isSaving = false,
                message = UiMessage(shortenServerMessage(e.message ?: "保存渠道失败")),
            )
        }
    }
}

internal fun ChannelFormState.withChannel(
    channel: Channel,
    decoded: DecodedChannelExtended,
    rows: List<MappingRow>,
): ChannelFormState {
    val entries = channel.mappingEntries
    val rawMap = if (entries.isNotEmpty()) {
        PrettyChannelJson.encodeToString(entries.toMap())
    } else {
        ""
    }
    return copy(
        isMultiKeyChannel = channel.channelInfo?.isMultiKey == true,
        type = channel.type,
        name = channel.name,
        baseUrl = channel.baseUrl.orEmpty(),
        key = "",
        models = channel.modelList,
        mappingMode = MappingEditMode.Visual,
        mappingRows = rows,
        mappingJson = rawMap,
        selectedGroups = channel.groupList.ifEmpty { listOf("default") },
        priority = channel.effectivePriority,
        weight = channel.effectiveWeight,
        testModel = channel.testModel.orEmpty(),
        autoBan = channel.isAutoBanEnabled,
        tag = channel.tag.orEmpty(),
        remark = channel.remark.orEmpty(),
        extended = decoded.extended,
        rawJsonPreservation = decoded.preservation,
    )
}
