package com.newapi.ops.ui.channels

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

enum class ChannelAddMode(val apiValue: String, val label: String) {
    Single("single", "单密钥"),
    Batch("batch", "批量创建"),
    MultiToSingle("multi_to_single", "多密钥聚合"),
}

enum class MultiKeyMode(val apiValue: String, val label: String) {
    Random("random", "随机"),
    Polling("polling", "轮询");

    companion object {
        fun fromApi(raw: String?): MultiKeyMode =
            if (raw?.trim().equals(Polling.apiValue, ignoreCase = true)) Polling else Random
    }
}

enum class KeyUpdateMode(val apiValue: String, val label: String) {
    Append("append", "追加到现有密钥"),
    Replace("replace", "覆盖全部旧密钥"),
}

enum class HttpProtocol(val apiValue: String, val label: String) {
    Auto("auto", "自动"),
    Http1("http1", "HTTP/1.1");

    companion object {
        fun fromApiOrNull(raw: String): HttpProtocol? = when (raw.trim().lowercase()) {
            "", Auto.apiValue -> Auto
            Http1.apiValue -> Http1
            else -> null
        }
    }
}

enum class AwsApiType(val apiValue: String) {
    InvokeModel("invoke_model"),
    Mantle("mantle");

    companion object {
        fun fromApiOrNull(raw: String): AwsApiType? = when (raw.trim()) {
            "", InvokeModel.apiValue -> InvokeModel
            Mantle.apiValue -> Mantle
            else -> null
        }
    }
}

enum class AwsKeyType(val apiValue: String) {
    AkSk("ak_sk"),
    ApiKey("api_key");

    companion object {
        fun fromApiOrNull(raw: String): AwsKeyType? = when (raw.trim()) {
            "", AkSk.apiValue -> AkSk
            ApiKey.apiValue -> ApiKey
            else -> null
        }
    }
}

enum class VertexKeyType(val apiValue: String, val label: String) {
    Json("json", "JSON"),
    ApiKey("api_key", "API Key");

    companion object {
        fun fromApiOrNull(raw: String): VertexKeyType? = when (raw.trim()) {
            "", Json.apiValue -> Json
            ApiKey.apiValue -> ApiKey
            else -> null
        }
    }
}

enum class VertexApiVersion(val apiValue: String) {
    V1("v1"),
    V1Beta1("v1beta1");

    companion object {
        fun fromApiOrNull(raw: String): VertexApiVersion? = when (raw.trim()) {
            "", V1.apiValue -> V1
            V1Beta1.apiValue -> V1Beta1
            else -> null
        }
    }
}

data class ChannelOtherFieldMeta(
    val label: String,
    val placeholder: String,
    val requiresVertexJson: Boolean = false,
)

/** 对应后端 `setting` JSON 字符串（`dto.ChannelSettings`）的受管字段桶。 */
data class ChannelSettingValues(
    val forceFormat: Boolean = false,
    val thinkingToContent: Boolean = false,
    val passThroughBodyEnabled: Boolean = false,
    val noChargeEmptyFailure: Boolean = false,
    val systemPrompt: String = "",
    val systemPromptOverride: Boolean = false,
    val proxy: String = "",
    val httpProtocol: HttpProtocol = HttpProtocol.Auto,
    val http2ConnectionShards: Int = 1,
    val tlsInsecureSkipVerify: Boolean = false,
    val responsesWebsocketEnabled: Boolean = false,
)

/** 对应后端 `settings` JSON 字符串（`dto.ChannelOtherSettings`）的受管字段桶。 */
data class ChannelOtherSettingsValues(
    val azureResponsesVersion: String = "",
    val openrouterEnterprise: Boolean = false,
    val awsApiType: AwsApiType = AwsApiType.InvokeModel,
    val awsKeyType: AwsKeyType = AwsKeyType.AkSk,
    val vertexKeyType: VertexKeyType = VertexKeyType.Json,
    val vertexApiVersion: VertexApiVersion = VertexApiVersion.V1,
    val vertexProjectId: String = "",
    val ollamaOpenaiChat: Boolean = false,
    val allowServiceTier: Boolean = false,
    val disableStore: Boolean = false,
    val allowSafetyIdentifier: Boolean = false,
    val allowIncludeObfuscation: Boolean = false,
    val allowInferenceGeo: Boolean = false,
    val allowSpeed: Boolean = false,
    val claudeBetaQuery: Boolean = false,
    val disableTaskPollingSleep: Boolean = false,
    val upstreamModelUpdateCheckEnabled: Boolean = false,
    val upstreamModelUpdateAutoSyncEnabled: Boolean = false,
    val upstreamModelUpdateIgnoredModels: String = "",
    val advancedCustomJson: String = "",
)

/**
 * 承载渠道表单全部扩展配置的不可变强类型模型，按服务端真实存储桶拆分（顶层 / `setting` / `settings`）。
 * 通过 [ChannelFormViewModel.updateExtended] 统一更新；非法 JSON 锁桶直接整桶回退。
 */
data class ChannelExtendedConfig(
    val enabledOnCreate: Boolean = true,
    val addMode: ChannelAddMode = ChannelAddMode.Single,
    val multiKeyMode: MultiKeyMode = MultiKeyMode.Random,
    val keyUpdateMode: KeyUpdateMode = KeyUpdateMode.Append,
    val openaiOrganization: String = "",
    val other: String = "",
    val statusCodeMapping: String = "",
    val paramOverride: String = "",
    val headerOverride: String = "",
    val setting: ChannelSettingValues = ChannelSettingValues(),
    val settings: ChannelOtherSettingsValues = ChannelOtherSettingsValues(),
) {
    fun updateSetting(transform: (ChannelSettingValues) -> ChannelSettingValues): ChannelExtendedConfig =
        copy(setting = transform(setting))

    fun updateSettings(transform: (ChannelOtherSettingsValues) -> ChannelOtherSettingsValues): ChannelExtendedConfig =
        copy(settings = transform(settings))
}

/**
 * 标记已有渠道的 `setting` / `settings` 原串是否无法按规格无损解析（非法 JSON 词法或受管键值类型不符）。
 * 对应段为 true 时：界面提示并禁用该段编辑，保存时省略该字段以由服务端保留原值。
 * 若当前类型在服务端校验阶段强制依赖锁定桶里的字段（如 type 58 的 `advanced_custom`、
 * type 61 的 `task_plugin_key`），则 [saveBlockedByLockedBucket] 为 true，界面如实提示修复前无法保存。
 */
data class RawJsonPreservation(
    val settingMalformed: Boolean = false,
    val settingsMalformed: Boolean = false,
    val saveBlockedByLockedBucket: Boolean = false,
) {
    val anyMalformed: Boolean
        get() = settingMalformed || settingsMalformed

    fun forChannelType(type: Int): RawJsonPreservation = copy(
        saveBlockedByLockedBucket =
            (type == CHANNEL_TYPE_ADVANCED_CUSTOM && settingsMalformed) ||
                (type == CHANNEL_TYPE_TASK_PLUGIN && settingMalformed),
    )
}

/** 表单中全部可触发校验错误的稳定字段标识（顺序即滚动定位的优先级）。 */
enum class ChannelFormField {
    Name,
    BaseUrl,
    Other,
    AdvancedCustom,
    Key,
    Models,
    Mapping,
    Groups,
    TestModel,
    StatusCodeMapping,
    ParamOverride,
    HeaderOverride,
    Proxy,
    Tag,
}

/** 主表单之后的折叠分组，按「常用在前、冷门和有风险的在后」排列。 */
internal enum class FormSection(val title: String) {
    TestAndNotes("测速与备注"),
    Request("请求处理"),
    Overrides("覆盖规则"),
    Passthrough("字段透传"),
    UpstreamModels("上游模型检测"),
    Network("网络"),
    Risk("风险选项"),
}

// ============================================================================
// 类型集合（唯一事实来源，对照上游 constants.ts / responses-websocket.ts / channel-form.ts）
// ============================================================================

const val CHANNEL_TYPE_OPENAI = 1
const val CHANNEL_TYPE_AZURE = 3
const val CHANNEL_TYPE_OLLAMA = 4
const val CHANNEL_TYPE_CUSTOM = 8
const val CHANNEL_TYPE_ANTHROPIC = 14
const val CHANNEL_TYPE_XUNFEI = 18
const val CHANNEL_TYPE_OPENROUTER = 20
const val CHANNEL_TYPE_AIPROXY_LIBRARY = 21
const val CHANNEL_TYPE_AWS = 33
const val CHANNEL_TYPE_CLOUDFLARE = 39
const val CHANNEL_TYPE_VERTEX_AI = 41
const val CHANNEL_TYPE_COZE = 49
const val CHANNEL_TYPE_CODEX = 57
const val CHANNEL_TYPE_ADVANCED_CUSTOM = 58
const val CHANNEL_TYPE_SUB2API = 59
const val CHANNEL_TYPE_NEW_API = 60
const val CHANNEL_TYPE_TASK_PLUGIN = 61
const val CHANNEL_TYPE_VLLM = 62
const val CHANNEL_TYPE_SGLANG = 63

const val MAX_HTTP2_CONNECTION_SHARDS = 8

// ============================================================================
// 可见性（顶层字段 + 委托规格表查询受管键与分组）
// ============================================================================

/**
 * 当前渠道类型与编辑上下文下的字段可见性，由 [channelFormVisibilityFor] 唯一产出。
 * `setting` / `settings` 受管键的适用性与折叠分组的「已设置 N 项」全部直接由 [SettingSpecs] / [OtherSettingsSpecs] 驱动。
 */
data class ChannelFormVisibility(
    val enabledOnCreate: Boolean,
    val openaiOrganization: Boolean,
    val other: Boolean,
    val otherMeta: ChannelOtherFieldMeta?,
    val addMode: Boolean,
    val allowedAddModes: List<ChannelAddMode>,
    val multiKeyMode: Boolean,
    val keyUpdateMode: Boolean,
    internal val type: Int,
    internal val setting: ChannelSettingValues,
    internal val settings: ChannelOtherSettingsValues,
) {
    @JvmName("showsSetting")
    internal fun shows(spec: JsonFieldSpec<ChannelSettingValues, *>): Boolean =
        spec.appliesTo(type, setting)

    @JvmName("showsOtherSetting")
    internal fun shows(spec: JsonFieldSpec<ChannelOtherSettingsValues, *>): Boolean =
        spec.appliesTo(type, settings)

    internal fun showsSection(section: FormSection): Boolean =
        SettingSpecs.hasApplicable(section, type, setting) ||
            OtherSettingsSpecs.hasApplicable(section, type, settings)

    internal fun configuredCount(section: FormSection): Int =
        SettingSpecs.configuredCount(section, type, setting) +
            OtherSettingsSpecs.configuredCount(section, type, settings)
}

fun otherFieldMetaFor(type: Int): ChannelOtherFieldMeta? = when (type) {
    CHANNEL_TYPE_AZURE -> ChannelOtherFieldMeta("默认 API 版本", "例如：2025-04-01-preview")
    CHANNEL_TYPE_XUNFEI -> ChannelOtherFieldMeta("模型版本", "例如：v2.1")
    CHANNEL_TYPE_AIPROXY_LIBRARY -> ChannelOtherFieldMeta("知识库 ID", "例如：123456")
    CHANNEL_TYPE_CLOUDFLARE -> ChannelOtherFieldMeta("账户 ID", "Cloudflare Account ID")
    CHANNEL_TYPE_VERTEX_AI -> ChannelOtherFieldMeta("部署区域", "{\"default\": \"us-central1\"}", requiresVertexJson = true)
    CHANNEL_TYPE_COZE -> ChannelOtherFieldMeta("代理 ID", "例如：7342866812345")
    else -> null
}

fun supportsMultiKeyAddMode(type: Int, vertexKeyType: VertexKeyType): Boolean =
    type != CHANNEL_TYPE_CODEX && !(type == CHANNEL_TYPE_VERTEX_AI && vertexKeyType == VertexKeyType.ApiKey)

fun channelFormVisibilityFor(
    type: Int,
    isEdit: Boolean,
    isMultiKeyChannel: Boolean = false,
    addMode: ChannelAddMode = ChannelAddMode.Single,
    setting: ChannelSettingValues = ChannelSettingValues(),
    settings: ChannelOtherSettingsValues = ChannelOtherSettingsValues(),
): ChannelFormVisibility {
    val otherMeta = otherFieldMetaFor(type)
    val allowedAddModes = if (supportsMultiKeyAddMode(type, settings.vertexKeyType)) {
        ChannelAddMode.entries
    } else {
        listOf(ChannelAddMode.Single)
    }
    val canMultiToSingle = !isEdit &&
        addMode == ChannelAddMode.MultiToSingle &&
        ChannelAddMode.MultiToSingle in allowedAddModes

    return ChannelFormVisibility(
        enabledOnCreate = !isEdit,
        openaiOrganization = type == CHANNEL_TYPE_OPENAI,
        other = otherMeta != null,
        otherMeta = otherMeta,
        addMode = !isEdit,
        allowedAddModes = allowedAddModes,
        multiKeyMode = canMultiToSingle || (isEdit && isMultiKeyChannel),
        keyUpdateMode = isEdit && isMultiKeyChannel,
        type = type,
        setting = setting,
        settings = settings,
    )
}

// ============================================================================
// 密钥输入规格（提示文案、占位、校验、多密钥换行策略的唯一来源）
// ============================================================================

data class ChannelKeyInputSpec(
    val addModeHint: String,
    val placeholder: String,
    val formatHint: String?,
    val splitLinesOnMulti: Boolean,
    val validate: (String) -> String?,
)

fun channelKeyInputSpecFor(
    type: Int,
    isEdit: Boolean,
    isMultiKeyChannel: Boolean = false,
    addMode: ChannelAddMode = ChannelAddMode.Single,
    awsKeyType: AwsKeyType = AwsKeyType.AkSk,
    vertexKeyType: VertexKeyType = VertexKeyType.Json,
    settingsMalformed: Boolean = false,
    vertexKeyTypeChanged: Boolean = false,
    keyUpdateMode: KeyUpdateMode = KeyUpdateMode.Append,
): ChannelKeyInputSpec {
    val isVertex = type == CHANNEL_TYPE_VERTEX_AI && !(isEdit && settingsMalformed)
    val isVertexJson = isVertex && vertexKeyType == VertexKeyType.Json
    val isVertexApiKey = isVertex && vertexKeyType == VertexKeyType.ApiKey
    val requireNewVertexKey = isEdit && isVertex && vertexKeyTypeChanged
    val isMultiCreate = !isEdit && addMode != ChannelAddMode.Single

    val addModeHint = when {
        isVertexJson && addMode == ChannelAddMode.Batch -> "粘贴 JSON 数组 [{...}, {...}]，每个对象建一个渠道"
        isVertexJson && addMode == ChannelAddMode.MultiToSingle -> "粘贴 JSON 数组 [{...}, {...}]，合成一个渠道轮换使用"
        addMode == ChannelAddMode.Batch -> "每行一个密钥，各建一个渠道"
        addMode == ChannelAddMode.MultiToSingle -> "每行一个密钥，合成一个渠道轮换使用"
        else -> "一个密钥，建一个渠道"
    }

    val placeholder = when {
        requireNewVertexKey && isVertexJson && isMultiKeyChannel -> "已切换为 JSON，请填写新的服务账号 JSON 或数组"
        requireNewVertexKey && isVertexJson -> "已切换为 JSON，请填写新的服务账号 JSON 密钥"
        requireNewVertexKey -> "已切换为 API Key，请填写新的 API Key"
        isEdit -> "已保存，留空则不修改"
        isVertexJson && isMultiCreate -> "粘贴服务账号 JSON 数组，例如 [{...}, {...}]"
        isVertexJson -> "粘贴服务账号的 JSON 密钥"
        isMultiCreate -> "每行一个密钥"
        type == CHANNEL_TYPE_AWS && awsKeyType == AwsKeyType.ApiKey -> "APIKey|Region"
        type == CHANNEL_TYPE_AWS -> "AccessKey|SecretAccessKey|Region"
        type == CHANNEL_TYPE_VERTEX_AI -> "API Key"
        else -> "sk-..."
    }

    val formatHint = when {
        type == CHANNEL_TYPE_AWS && awsKeyType == AwsKeyType.ApiKey -> "格式：APIKey|Region"
        type == CHANNEL_TYPE_AWS -> "格式：AccessKey|SecretAccessKey|Region"
        isVertexJson && isMultiCreate -> "格式：非空的 JSON 对象数组 [{...}, {...}]"
        isVertexJson && isEdit && isMultiKeyChannel -> "格式：服务账号 JSON 对象，或多个对象组成的 JSON 数组 [{...}, {...}]"
        isVertexJson && isEdit -> "格式：服务账号 JSON 对象"
        else -> null
    }

    return ChannelKeyInputSpec(
        addModeHint = addModeHint,
        placeholder = placeholder,
        formatHint = formatHint,
        splitLinesOnMulti = !isVertexJson,
        validate = { raw ->
            val trimmed = raw.trim()
            when {
                !isEdit && trimmed.isEmpty() -> "请填写密钥"
                requireNewVertexKey && trimmed.isEmpty() -> "切换 Vertex 密钥格式后必须填写与新格式匹配的新密钥"
                trimmed.isEmpty() -> null
                requireNewVertexKey && isMultiKeyChannel && keyUpdateMode != KeyUpdateMode.Replace ->
                    "多密钥渠道切换密钥格式时必须覆盖全部旧密钥，不能追加"
                isVertexJson && isMultiCreate ->
                    if (isNonEmptyJsonObjectArray(trimmed)) null else "Vertex AI 批量/多密钥模式需要非空的 JSON 对象数组，例如 [{...}, {...}]"
                isVertexJson && isEdit && isMultiKeyChannel ->
                    if (parseStrictJsonObject(trimmed) != null || isNonEmptyJsonObjectArray(trimmed)) null else "Vertex AI 服务账号密钥必须是合法的 JSON 对象或 JSON 对象数组"
                isVertexJson ->
                    if (parseStrictJsonObject(trimmed) != null) null else "Vertex AI 服务账号密钥必须是合法的 JSON 对象"
                isVertexApiKey -> {
                    val parsed = parseStrictJsonElement(trimmed)
                    if (parsed is JsonObject || parsed is JsonArray) {
                        "API Key 模式下请填写 Vertex API Key，不能填写服务账号 JSON"
                    } else {
                        null
                    }
                }
                else -> null
            }
        },
    )
}

/**
 * 唯一归一化入口：处理联动字段，并在 `setting` / `settings` 原串非法时整桶回退，防止静默覆盖原串。
 */
fun normalizeExtendedConfig(
    type: Int,
    isEdit: Boolean,
    previous: ChannelExtendedConfig,
    candidate: ChannelExtendedConfig,
    preservation: RawJsonPreservation = RawJsonPreservation(),
    isMultiKeyChannel: Boolean = false,
    initialVertexKeyType: VertexKeyType? = null,
): ChannelExtendedConfig {
    val setting = if (preservation.settingMalformed) {
        previous.setting
    } else {
        val shards = if (candidate.setting.httpProtocol == HttpProtocol.Http1) {
            1
        } else {
            candidate.setting.http2ConnectionShards.coerceIn(1, MAX_HTTP2_CONNECTION_SHARDS)
        }
        candidate.setting.copy(http2ConnectionShards = shards)
    }

    val settings = if (preservation.settingsMalformed) {
        previous.settings
    } else {
        candidate.settings.copy(
            upstreamModelUpdateAutoSyncEnabled =
                candidate.settings.upstreamModelUpdateCheckEnabled &&
                    candidate.settings.upstreamModelUpdateAutoSyncEnabled,
        )
    }

    val addMode = if (!isEdit && !supportsMultiKeyAddMode(type, settings.vertexKeyType)) {
        ChannelAddMode.Single
    } else {
        candidate.addMode
    }

    val vertexKeyTypeChanged = isEdit &&
        type == CHANNEL_TYPE_VERTEX_AI &&
        !preservation.settingsMalformed &&
        initialVertexKeyType != null &&
        settings.vertexKeyType != initialVertexKeyType
    val keyUpdateMode = if (isMultiKeyChannel && vertexKeyTypeChanged) {
        KeyUpdateMode.Replace
    } else {
        candidate.keyUpdateMode
    }

    return candidate.copy(
        addMode = addMode,
        keyUpdateMode = keyUpdateMode,
        setting = setting,
        settings = settings,
    )
}
