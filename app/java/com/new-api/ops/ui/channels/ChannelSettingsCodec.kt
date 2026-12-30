package com.newapi.ops.ui.channels

import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.ChannelCreatePayload
import com.newapi.ops.data.model.ChannelCreateRequest
import com.newapi.ops.data.model.ChannelUpdateRequest
import com.newapi.ops.data.model.FetchModelsRequest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 已有渠道 `setting` / `settings` 字段的原始解析快照。
 * - [ValidObject]：原串为空或严格合法 JSON 对象（且受管键均可无损解码），保存全部原始键值对（含本客户端未管理的未知键）。
 * - [Malformed]：原串非空且不是严格合法 JSON 对象，或受管键值类型与规格不符；保存时省略该字段以由服务端保留原值。
 */
sealed interface RawJsonSource {
    data class ValidObject(
        val raw: String?,
        val entries: Map<String, JsonElement>,
    ) : RawJsonSource

    data object Malformed : RawJsonSource

    companion object {
        val Empty: ValidObject = ValidObject(raw = null, entries = emptyMap())
    }
}

data class DecodedChannelExtended(
    val extended: ChannelExtendedConfig,
    val settingSource: RawJsonSource,
    val settingsSource: RawJsonSource,
    val preservation: RawJsonPreservation,
)

sealed interface UpstreamFetchTarget {
    data class SavedChannel(val channelId: Long) : UpstreamFetchTarget
    data class Preview(val request: FetchModelsRequest) : UpstreamFetchTarget
}

// ============================================================================
// setting / settings 解码与编码（由 SettingSpecs / OtherSettingsSpecs 驱动）
// ============================================================================

fun parseRawJsonSource(raw: String?): RawJsonSource {
    if (raw.isNullOrEmpty()) {
        return RawJsonSource.ValidObject(raw = raw, entries = emptyMap())
    }
    val obj = parseStrictJsonObject(raw)
        ?: return RawJsonSource.Malformed
    return RawJsonSource.ValidObject(raw = raw, entries = obj)
}

fun decodeChannelExtended(channel: Channel): DecodedChannelExtended {
    val parsedSetting = parseRawJsonSource(channel.setting)
    val decodedSetting = when (parsedSetting) {
        RawJsonSource.Malformed -> null
        is RawJsonSource.ValidObject -> SettingSpecs.decodeOrNull(parsedSetting.entries, ChannelSettingValues())
    }
    val settingSource = if (decodedSetting != null) parsedSetting else RawJsonSource.Malformed

    val parsedSettings = parseRawJsonSource(channel.settings)
    val decodedSettings = when (parsedSettings) {
        RawJsonSource.Malformed -> null
        is RawJsonSource.ValidObject -> OtherSettingsSpecs.decodeOrNull(parsedSettings.entries, ChannelOtherSettingsValues())
    }
    val settingsSource = if (decodedSettings != null) parsedSettings else RawJsonSource.Malformed

    val preservation = RawJsonPreservation(
        settingMalformed = settingSource == RawJsonSource.Malformed,
        settingsMalformed = settingsSource == RawJsonSource.Malformed,
    ).forChannelType(channel.type)

    val rawExtended = ChannelExtendedConfig(
        enabledOnCreate = channel.status != Channel.STATUS_MANUAL_DISABLED,
        addMode = ChannelAddMode.Single,
        multiKeyMode = MultiKeyMode.fromApi(channel.channelInfo?.multiKeyMode),
        keyUpdateMode = KeyUpdateMode.Append,
        openaiOrganization = channel.openaiOrganization.orEmpty(),
        other = channel.other,
        statusCodeMapping = channel.statusCodeMapping.orEmpty(),
        paramOverride = channel.paramOverride.orEmpty(),
        headerOverride = channel.headerOverride.orEmpty(),
        setting = decodedSetting ?: ChannelSettingValues(),
        settings = decodedSettings ?: ChannelOtherSettingsValues(),
    )
    val extended = normalizeExtendedConfig(
        type = channel.type,
        isEdit = true,
        previous = rawExtended,
        candidate = rawExtended,
        preservation = preservation,
    )

    return DecodedChannelExtended(
        extended = extended,
        settingSource = settingSource,
        settingsSource = settingsSource,
        preservation = preservation,
    )
}

private fun <S> encodeJsonBucket(
    schema: JsonBucketSchema<S>,
    defaultValues: S,
    source: RawJsonSource,
    type: Int,
    values: S,
    isEdit: Boolean,
    onEmpty: (RawJsonSource.ValidObject) -> String?,
): String? {
    // 锁定桶（非法 JSON 或受管键值类型不符）：编辑保存时省略该字段，让服务端校验通过并保留库中原值。
    val valid = source as? RawJsonSource.ValidObject ?: return null
    if (isEdit) {
        val originalValues = schema.decodeOrNull(valid.entries, defaultValues)
            ?: return null
        // 桶内适用受管键一个都没变时，直接逐字节复用原字符串，避免无谓重序列化（排版/高精度数字原样保留）。
        if (!schema.hasApplicableChange(type, originalValues, values)) {
            return valid.raw
        }
    }
    val out = LinkedHashMap<String, JsonElement>(valid.entries)
    for (spec in schema.fields) {
        spec.encodeInto(type, values, valid.entries, out)
    }
    if (out.isEmpty()) return onEmpty(valid)
    return StrictChannelJson.encodeToString(JsonObject.serializer(), JsonObject(out))
}

/**
 * 编码 `setting`（`dto.ChannelSettings`）：
 * 全部受管键按 [SettingSpecs] 编码；未改动复用原串，锁定桶省略（返回 null）；
 * 结果为空对象时，编辑且原数据含键发 `""`（清空 GORM `*string` 列），新建省略。
 */
fun encodeChannelSetting(
    source: RawJsonSource,
    type: Int,
    values: ChannelSettingValues,
    isEdit: Boolean,
): String? = encodeJsonBucket(SettingSpecs, ChannelSettingValues(), source, type, values, isEdit) { valid ->
    when {
        !isEdit -> null
        valid.raw == null -> null
        valid.raw.isEmpty() -> ""
        valid.entries.isEmpty() -> valid.raw
        // 原来非空但所有键均被清空/移除 -> 传 "" 清空 GORM 指针列
        else -> ""
    }
}

/**
 * 编码 `settings`（`dto.ChannelOtherSettings`）：
 * 全部受管键按 [OtherSettingsSpecs] 编码；未改动复用原串，锁定桶省略（返回 null，利用 GORM 忽略非指针空串保留原值）；
 * 结果为空对象时，编辑且原数据非空发 `"{}"`（非指针列发 `""` 会被 GORM 忽略），新建省略。
 */
fun encodeChannelSettings(
    source: RawJsonSource,
    type: Int,
    values: ChannelOtherSettingsValues,
    isEdit: Boolean,
): String? = encodeJsonBucket(OtherSettingsSpecs, ChannelOtherSettingsValues(), source, type, values, isEdit) { valid ->
    when {
        !isEdit -> null
        valid.raw.isNullOrEmpty() -> ""
        // 非指针字段 settings 清空必须发 "{}"，否则 GORM 会忽略空串
        else -> "{}"
    }
}

fun buildChannelCreateRequest(
    state: ChannelFormState,
    validated: ValidatedChannelForm,
): ChannelCreateRequest {
    val visibility = state.visibility
    val ext = state.extended
    val keyValue = if (ext.addMode != ChannelAddMode.Single && state.keyInputSpec.splitLinesOnMulti) {
        validated.key.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    } else {
        validated.key
    }

    val encodedSetting = encodeChannelSetting(
        source = RawJsonSource.Empty,
        type = state.type,
        values = ext.setting,
        isEdit = false,
    )
    val encodedSettings = encodeChannelSettings(
        source = RawJsonSource.Empty,
        type = state.type,
        values = ext.settings,
        isEdit = false,
    )

    return ChannelCreateRequest(
        mode = ext.addMode.apiValue,
        multiKeyMode = if (ext.addMode == ChannelAddMode.MultiToSingle) ext.multiKeyMode.apiValue else null,
        channel = ChannelCreatePayload(
            name = validated.name,
            type = state.type,
            status = if (ext.enabledOnCreate) Channel.STATUS_ENABLED else Channel.STATUS_MANUAL_DISABLED,
            key = keyValue,
            baseUrl = validated.baseUrl,
            models = validated.modelsCsv,
            group = validated.groupCsv,
            priority = requireNotNull(state.priority),
            weight = state.weight,
            autoBan = validated.autoBanInt,
            modelMapping = validated.encodedMapping.orEmpty(),
            tag = validated.tag,
            testModel = validated.testModel,
            remark = validated.remark,
            other = if (visibility.other) ext.other.trim() else "",
            openaiOrganization = if (visibility.openaiOrganization) ext.openaiOrganization.trim().takeIf { it.isNotEmpty() } else null,
            statusCodeMapping = ext.statusCodeMapping.trim().takeIf { it.isNotEmpty() },
            paramOverride = ext.paramOverride.trim().takeIf { it.isNotEmpty() },
            headerOverride = ext.headerOverride.trim().takeIf { it.isNotEmpty() },
            setting = encodedSetting,
            settings = encodedSettings,
        ),
    )
}

fun buildChannelUpdateRequest(
    existing: Channel,
    state: ChannelFormState,
    validated: ValidatedChannelForm,
    settingSource: RawJsonSource,
    settingsSource: RawJsonSource,
): ChannelUpdateRequest {
    val visibility = state.visibility
    val ext = state.extended

    val encodedSetting = encodeChannelSetting(
        source = settingSource,
        type = state.type,
        values = ext.setting,
        isEdit = true,
    )
    val encodedSettings = encodeChannelSettings(
        source = settingsSource,
        type = state.type,
        values = ext.settings,
        isEdit = true,
    )

    val rawNewKey = validated.key.takeIf { it.isNotBlank() }
    val isMultiKeyVertexJson = state.isMultiKeyChannel &&
        state.type == CHANNEL_TYPE_VERTEX_AI &&
        ext.settings.vertexKeyType == VertexKeyType.Json &&
        !state.rawJsonPreservation.settingsMalformed
    val newKey = if (rawNewKey != null && isMultiKeyVertexJson) {
        encodeVertexMultiKeyForUpdate(rawNewKey)
    } else {
        rawNewKey
    }

    // 隐藏的顶层可空字段一律省略保留原值；唯一例外是确实从 OpenAI 切换成别的类型时显式清空组织 ID。
    val openaiOrg = when {
        visibility.openaiOrganization -> resolveNullableStringForUpdate(ext.openaiOrganization.trim(), existing.openaiOrganization)
        existing.type == CHANNEL_TYPE_OPENAI -> resolveNullableStringForUpdate("", existing.openaiOrganization)
        else -> null
    }

    return existing.toUpdateRequest(
        name = validated.name,
        type = state.type,
        key = newKey,
        baseUrl = validated.baseUrl,
        models = validated.modelsCsv,
        group = validated.groupCsv,
        priority = state.priority,
        weight = state.weight,
        autoBan = validated.autoBanInt,
        modelMapping = validated.encodedMapping ?: existing.modelMapping,
        statusCodeMapping = ext.statusCodeMapping.trim(),
        tag = validated.tag,
        testModel = validated.testModel,
        remark = validated.remark,
        other = if (visibility.other) ext.other.trim() else existing.other,
        openaiOrganization = openaiOrg,
        setting = encodedSetting,
        settings = encodedSettings,
        paramOverride = resolveNullableStringForUpdate(ext.paramOverride.trim(), existing.paramOverride),
        headerOverride = resolveNullableStringForUpdate(ext.headerOverride.trim(), existing.headerOverride),
        multiKeyMode = if (visibility.multiKeyMode) ext.multiKeyMode.apiValue else null,
        keyMode = if (visibility.keyUpdateMode && newKey != null) ext.keyUpdateMode.apiValue else null,
    )
}

/**
 * 编辑 Vertex AI（JSON 密钥）多密钥渠道时，统一编码成紧凑无换行的 JSON 数组：
 * - 单对象包装为单元素数组 `[{...}]`，避免追加或覆盖时被服务端按换行拆成多个碎片；
 * - 对象数组同样紧凑序列化，避免覆盖后下次追加时元素内换行被按行拆分。
 */
private fun encodeVertexMultiKeyForUpdate(rawKey: String): String =
    when (val parsed = parseStrictJsonElement(rawKey)) {
        is JsonObject -> StrictChannelJson.encodeToString(JsonArray.serializer(), JsonArray(listOf(parsed)))
        is JsonArray -> StrictChannelJson.encodeToString(JsonArray.serializer(), parsed)
        else -> rawKey
    }

private fun resolveNullableStringForUpdate(
    trimmed: String,
    original: String?,
): String? = if (trimmed.isEmpty() && original == null) null else trimmed

/**
 * 构造「获取上游模型」请求目标：
 * - 编辑已保存的高级自定义渠道（未填新密钥）走 `POST /api/channel/fetch_models` 并传 `channel_id` 以复用已保存密钥、同时预览表单里的路由/地址/代理/请求头改动；
 * - 编辑其他已保存渠道（未填新密钥）走 `GET /api/channel/fetch_models/:id`（服务端 `POST` 传非 58 类型的 `channel_id` 会报错）；
 * - 新建或编辑时填了新密钥走 `POST /api/channel/fetch_models`，带上 `base_url`、`proxy`、`header_override`、`advanced_custom`、`task_plugin_key`；缺少必要密钥时返回 null。
 */
fun buildUpstreamFetchTarget(
    state: ChannelFormState,
    editingChannelType: Int? = null,
    settingSource: RawJsonSource = RawJsonSource.Empty,
): UpstreamFetchTarget? {
    val effectiveKey = resolveFetchKey(state)

    val isSavedAdvancedCustomEdit = state.isEdit &&
        state.channelId != null &&
        editingChannelType == CHANNEL_TYPE_ADVANCED_CUSTOM &&
        state.type == CHANNEL_TYPE_ADVANCED_CUSTOM &&
        effectiveKey.isEmpty()

    if (isSavedAdvancedCustomEdit) return buildSavedAdvancedFetchTarget(state)

    if (state.isEdit && state.channelId != null && effectiveKey.isEmpty()) {
        return UpstreamFetchTarget.SavedChannel(state.channelId)
    }

    if (effectiveKey.isEmpty() && state.type != CHANNEL_TYPE_ADVANCED_CUSTOM) {
        return null
    }

    return buildPreviewFetchTarget(state, effectiveKey, settingSource)
}

private fun resolveFetchKey(state: ChannelFormState): String {
    val raw = state.key.trim()
    if (state.type == CHANNEL_TYPE_CODEX || raw.isEmpty()) return raw
    val spec = state.keyInputSpec
    if (spec.splitLinesOnMulti) return raw.lineSequence().first().trim()
    spec.validate(raw)?.let { throw IllegalArgumentException(it) }
    return when (val parsed = parseStrictJsonElement(raw)) {
        is JsonArray -> parsed.first().toString()
        else -> raw
    }
}

private fun buildSavedAdvancedFetchTarget(state: ChannelFormState): UpstreamFetchTarget.Preview =
    UpstreamFetchTarget.Preview(
        FetchModelsRequest(
            channelId = state.channelId,
            type = state.type,
            key = "",
            baseUrl = state.baseUrl.trim(),
            advancedCustom = state.extended.settings.advancedCustomJson.trim()
                .takeUnless { state.rawJsonPreservation.settingsMalformed },
            headerOverride = state.extended.headerOverride.trim(),
            proxy = state.extended.setting.proxy.trim()
                .takeUnless { state.rawJsonPreservation.settingMalformed },
        ),
    )

private fun buildPreviewFetchTarget(
    state: ChannelFormState,
    effectiveKey: String,
    settingSource: RawJsonSource,
): UpstreamFetchTarget.Preview {
    val effectiveBaseUrl = state.baseUrl.trim().ifBlank { state.defaultBaseUrlForType.orEmpty() }
    val taskPluginKey = if (state.type == CHANNEL_TYPE_TASK_PLUGIN) {
        ((settingSource as? RawJsonSource.ValidObject)?.entries?.get("task_plugin_key") as? JsonPrimitive)
            ?.takeIf { it.isString && it.content.isNotBlank() }?.content
    } else null
    return UpstreamFetchTarget.Preview(
        FetchModelsRequest(
            type = state.type,
            key = effectiveKey,
            baseUrl = effectiveBaseUrl.takeIf { it.isNotBlank() },
            taskPluginKey = taskPluginKey,
            advancedCustom = state.extended.settings.advancedCustomJson.trim().takeIf {
                state.visibility.shows(OtherSettingsSpecs.advancedCustom) &&
                    !state.rawJsonPreservation.settingsMalformed && it.isNotEmpty()
            },
            headerOverride = state.extended.headerOverride.trim().takeIf { it.isNotEmpty() },
            proxy = state.extended.setting.proxy.trim().takeUnless {
                state.rawJsonPreservation.settingMalformed
            }?.takeIf { it.isNotEmpty() },
        ),
    )
}
