package com.newapi.ops.data.model

import com.newapi.ops.data.AppJson
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.decodeStructure
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

@Serializable
data class ChannelInfo(
    @SerialName("is_multi_key") val isMultiKey: Boolean = false,
    @SerialName("multi_key_mode") val multiKeyMode: String = "",
)

@Serializable
data class Channel(
    val id: Long = 0L,
    val type: Int = 1,
    val status: Int = 1,
    val name: String = "",
    val weight: Int? = 0,
    val priority: Long? = null,
    @SerialName("test_time") val testTime: Long = 0L,
    @SerialName("response_time") val responseTime: Int = 0,
    @SerialName("base_url") val baseUrl: String? = null,
    val other: String = "",
    val balance: Double = 0.0,
    @SerialName("balance_updated_time") val balanceUpdatedTime: Long = 0L,
    val models: String = "",
    val group: String = "default",
    @SerialName("used_quota") val usedQuota: Long = 0L,
    @SerialName("model_mapping") val modelMapping: String? = null,
    @SerialName("status_code_mapping") val statusCodeMapping: String? = null,
    @SerialName("auto_ban") val autoBan: Int? = 1,
    @SerialName("other_info") val otherInfo: String = "",
    val tag: String? = null,
    @SerialName("test_model") val testModel: String? = null,
    @SerialName("openai_organization") val openaiOrganization: String? = null,
    val setting: String? = null,
    val settings: String = "",
    @SerialName("param_override") val paramOverride: String? = null,
    @SerialName("header_override") val headerOverride: String? = null,
    val remark: String? = null,
    @SerialName("channel_info") val channelInfo: ChannelInfo? = null,
) {
    val typeName: String
        get() = ChannelTypes.nameOf(type)

    val modelList: List<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        models.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    val groupList: List<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        group.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    val isEnabled: Boolean
        get() = status == STATUS_ENABLED

    val isManualDisabled: Boolean
        get() = status == STATUS_MANUAL_DISABLED

    val isAutoDisabled: Boolean
        get() = status == STATUS_AUTO_DISABLED

    val effectiveWeight: Int
        get() = (weight ?: 0).coerceAtLeast(0)

    val isAutoBanEnabled: Boolean
        get() = (autoBan ?: 1) != 0

    private val parsedOtherInfo: JsonObject? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (otherInfo.isBlank()) {
            null
        } else {
            runCatching { AppJson.parseToJsonElement(otherInfo).jsonObject }.getOrNull()
        }
    }

    val disableReason: String? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        parsedOtherInfo?.get("status_reason")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    }

    val cleanDisableReason: String? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        disableReason?.replace("，已自动禁用", "")?.trim()?.takeIf { it.isNotEmpty() }
    }

    val disableTime: Long by lazy(LazyThreadSafetyMode.PUBLICATION) {
        parsedOtherInfo?.get("status_time")?.jsonPrimitive?.longOrNull ?: 0L
    }

    val parsedMapping: List<Pair<String, String>>? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        parseModelMapping(modelMapping)
    }

    val mappingEntries: List<Pair<String, String>>
        get() = parsedMapping.orEmpty()

    fun toUpdateRequest(
        name: String = this.name,
        type: Int = this.type,
        key: String? = null,
        baseUrl: String? = this.baseUrl,
        models: String = this.models,
        group: String = this.group,
        priority: Long? = this.priority,
        weight: Int = this.weight ?: 0,
        autoBan: Int = this.autoBan ?: 1,
        modelMapping: String? = this.modelMapping,
        statusCodeMapping: String? = this.statusCodeMapping,
        tag: String? = this.tag,
        testModel: String? = this.testModel,
        remark: String? = this.remark,
        other: String = this.other,
        openaiOrganization: String? = this.openaiOrganization,
        setting: String? = this.setting,
        settings: String? = this.settings,
        paramOverride: String? = this.paramOverride,
        headerOverride: String? = this.headerOverride,
        multiKeyMode: String? = null,
        keyMode: String? = null,
    ): ChannelUpdateRequest = ChannelUpdateRequest(
        id = id,
        type = type,
        name = name,
        key = key?.takeIf { it.isNotBlank() },
        baseUrl = baseUrl.orEmpty(),
        models = models,
        group = group,
        priority = priority,
        weight = weight,
        autoBan = autoBan,
        modelMapping = modelMapping,
        statusCodeMapping = statusCodeMapping.orEmpty(),
        tag = tag.orEmpty(),
        testModel = testModel.orEmpty(),
        remark = remark.orEmpty(),
        other = other,
        openaiOrganization = openaiOrganization,
        setting = setting,
        settings = settings,
        paramOverride = paramOverride,
        headerOverride = headerOverride,
        multiKeyMode = multiKeyMode,
        keyMode = keyMode,
    )

    companion object {
        const val STATUS_ENABLED = 1
        const val STATUS_MANUAL_DISABLED = 2
        const val STATUS_AUTO_DISABLED = 3

        fun parseModelMapping(raw: String?): List<Pair<String, String>>? {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching { Json.decodeFromString(ModelMappingDecoder, raw) }.getOrNull()
        }
    }
}

// Map 解码会静默覆盖同名键。按出现顺序保留每一对，让表单统一校验解码和去空白后的模型名。
private object ModelMappingDecoder : DeserializationStrategy<List<Pair<String, String>>> {
    override val descriptor = MapSerializer(String.serializer(), String.serializer()).descriptor

    override fun deserialize(decoder: Decoder): List<Pair<String, String>> = decoder.decodeStructure(descriptor) {
        val entries = mutableListOf<Pair<String, String>>()
        while (true) {
            val keyIndex = decodeElementIndex(descriptor)
            if (keyIndex == CompositeDecoder.DECODE_DONE) break
            val key = decodeStringElement(descriptor, keyIndex)
            val valueIndex = decodeElementIndex(descriptor)
            require(valueIndex == keyIndex + 1)
            entries.add(key to decodeStringElement(descriptor, valueIndex))
        }
        entries
    }
}

@Serializable
data class ChannelPage(
    val items: List<Channel> = emptyList(),
    val total: Long = 0L,
    @SerialName("type_counts") val typeCounts: Map<String, Int> = emptyMap(),
)

@Serializable
data class ChannelCreatePayload(
    val name: String,
    val type: Int,
    val status: Int,
    val key: String,
    @SerialName("base_url") val baseUrl: String,
    val models: String,
    val group: String,
    val priority: Long,
    val weight: Int,
    @SerialName("auto_ban") val autoBan: Int,
    @SerialName("model_mapping") val modelMapping: String,
    val tag: String,
    @SerialName("test_model") val testModel: String,
    val remark: String,
    val other: String,
    @SerialName("openai_organization") val openaiOrganization: String? = null,
    @SerialName("status_code_mapping") val statusCodeMapping: String? = null,
    @SerialName("param_override") val paramOverride: String? = null,
    @SerialName("header_override") val headerOverride: String? = null,
    val setting: String? = null,
    val settings: String? = null,
)

@Serializable
data class ChannelCreateRequest(
    val mode: String,
    @SerialName("multi_key_mode") val multiKeyMode: String? = null,
    val channel: ChannelCreatePayload,
)

@Serializable
data class ChannelCreateResult(
    val ids: List<Long> = emptyList(),
    val id: Long? = null,
)

@Serializable
data class ChannelUpdateRequest(
    val id: Long,
    val type: Int,
    val name: String,
    val key: String? = null,
    @SerialName("base_url") val baseUrl: String,
    val models: String,
    val group: String,
    val priority: Long?,
    val weight: Int,
    @SerialName("auto_ban") val autoBan: Int,
    @SerialName("model_mapping") val modelMapping: String?,
    @SerialName("status_code_mapping") val statusCodeMapping: String,
    val tag: String,
    @SerialName("test_model") val testModel: String,
    val remark: String,
    val other: String,
    @SerialName("openai_organization") val openaiOrganization: String? = null,
    val setting: String? = null,
    val settings: String? = null,
    @SerialName("param_override") val paramOverride: String? = null,
    @SerialName("header_override") val headerOverride: String? = null,
    @SerialName("multi_key_mode") val multiKeyMode: String? = null,
    @SerialName("key_mode") val keyMode: String? = null,
)

@Serializable
data class ChannelStatusRequest(
    val status: Int,
)

@Serializable
data class ChannelBatchStatusRequest(
    val ids: List<Long>,
    val status: Int,
)

@Serializable
data class ChannelBatchIdsRequest(
    val ids: List<Long>,
)

@Serializable
data class ChannelCopyRequest(
    val suffix: String,
    @SerialName("reset_balance") val resetBalance: Boolean,
)

@Serializable
data class ChannelCopyResult(
    val id: Long = 0L,
)

@Serializable
data class ChannelTestResult(
    val time: Double = 0.0,
) {
    val latencyMs: Int
        get() = (time * 1000.0).toInt().coerceAtLeast(1)
}

@Serializable
data class ChannelBalanceResult(
    val balance: Double = 0.0,
)

@Serializable
data class FetchModelsRequest(
    @SerialName("channel_id") val channelId: Long? = null,
    val type: Int,
    val key: String = "",
    @SerialName("base_url") val baseUrl: String? = null,
    @SerialName("task_plugin_key") val taskPluginKey: String? = null,
    @SerialName("advanced_custom") val advancedCustom: String? = null,
    @SerialName("header_override") val headerOverride: String? = null,
    val proxy: String? = null,
)

@Serializable
data class ChannelBuiltinModel(
    val id: String = "",
)

data class ChannelTypeOption(
    val id: Int,
    val name: String,
)

object ChannelTypes {
    private val names: Map<Int, String> = linkedMapOf(
        1 to "OpenAI",
        14 to "Anthropic",
        24 to "Gemini",
        43 to "DeepSeek",
        3 to "Azure",
        33 to "AWS",
        41 to "VertexAI",
        17 to "Ali",
        20 to "OpenRouter",
        40 to "SiliconFlow",
        25 to "Moonshot",
        26 to "ZhipuV4",
        16 to "Zhipu",
        45 to "VolcEngine",
        54 to "Doubao",
        48 to "xAI",
        42 to "Mistral",
        35 to "MiniMax",
        34 to "Cohere",
        27 to "Perplexity",
        8 to "Custom",
        60 to "New API",
        4 to "Ollama",
        62 to "vLLM",
        63 to "SGLang",
        39 to "Cloudflare",
        46 to "BaiduV2",
        15 to "Baidu",
        23 to "Tencent",
        18 to "Xunfei",
        31 to "LingYiWanWu",
        19 to "360",
        38 to "Jina",
        37 to "Dify",
        49 to "Coze",
        47 to "Xinference",
        56 to "Replicate",
        57 to "ChatGPT Subscription (Codex)",
        58 to "Advanced Custom",
        59 to "Sub2API",
        61 to "Task Plugin",
        2 to "Midjourney",
        5 to "MidjourneyPlus",
        6 to "OpenAIMax",
        7 to "OhMyGPT",
        9 to "AILS",
        10 to "AIProxy",
        11 to "PaLM",
        12 to "API2GPT",
        13 to "AIGC2D",
        21 to "AIProxyLibrary",
        22 to "FastGPT",
        36 to "SunoAPI",
        44 to "MokaAI",
        50 to "Kling",
        51 to "Jimeng",
        52 to "Vidu",
        53 to "Submodel",
        55 to "Sora",
        0 to "Unknown",
    )

    val selectableOptions: List<ChannelTypeOption> =
        names.entries.filter { it.key != 0 }.map { ChannelTypeOption(it.key, it.value) }

    fun nameOf(typeId: Int): String = names[typeId] ?: "类型 #$typeId"

    fun commonModelsFor(typeId: Int): List<String> = when (typeId) {
        1, 3 -> listOf("gpt-5", "gpt-5-mini", "gpt-4.1", "gpt-4o", "o4-mini")
        14 -> listOf("claude-opus-4-1", "claude-sonnet-4-5", "claude-haiku-4-5")
        24, 41 -> listOf("gemini-2.5-pro", "gemini-2.5-flash")
        43 -> listOf("deepseek-chat", "deepseek-reasoner")
        17 -> listOf("qwen3-max", "qwen-plus", "qwen-turbo")
        25 -> listOf("kimi-k2", "moonshot-v1-8k")
        16, 26 -> listOf("glm-4.5", "glm-4-plus")
        33 -> listOf("anthropic.claude-sonnet-4-5-20250929-v1:0")
        48 -> listOf("grok-4", "grok-3")
        else -> emptyList()
    }

    fun mappingTemplatesFor(typeId: Int): List<Pair<String, String>> = when (typeId) {
        1, 3 -> listOf("gpt-4o" to "gpt-4.1", "gpt-4o-mini" to "gpt-5-mini")
        14 -> listOf("claude-3-5-sonnet" to "claude-sonnet-4-5", "claude-3-opus" to "claude-opus-4-1")
        33 -> listOf("claude-sonnet-4-5" to "anthropic.claude-sonnet-4-5-20250929-v1:0")
        24 -> listOf("gemini-pro" to "gemini-2.5-pro")
        else -> listOf("gpt-3.5-turbo" to "gpt-4o-mini")
    }
}
