package com.newapi.ops.ui.channels

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

private val RESPONSES_WEBSOCKET_TYPES = setOf(
    CHANNEL_TYPE_OPENAI, CHANNEL_TYPE_AZURE, CHANNEL_TYPE_CODEX,
    CHANNEL_TYPE_ADVANCED_CUSTOM, CHANNEL_TYPE_SUB2API, CHANNEL_TYPE_NEW_API, CHANNEL_TYPE_TASK_PLUGIN,
)

private val OPENAI_FIELD_PASSTHROUGH_TYPES = setOf(
    CHANNEL_TYPE_OPENAI, CHANNEL_TYPE_CODEX, CHANNEL_TYPE_ADVANCED_CUSTOM,
    CHANNEL_TYPE_SUB2API, CHANNEL_TYPE_NEW_API, CHANNEL_TYPE_TASK_PLUGIN,
    CHANNEL_TYPE_VLLM, CHANNEL_TYPE_SGLANG,
)

private val CLAUDE_FIELD_PASSTHROUGH_TYPES = setOf(
    CHANNEL_TYPE_ANTHROPIC, CHANNEL_TYPE_ADVANCED_CUSTOM, CHANNEL_TYPE_SUB2API,
    CHANNEL_TYPE_NEW_API, CHANNEL_TYPE_TASK_PLUGIN, CHANNEL_TYPE_VLLM, CHANNEL_TYPE_SGLANG,
)

private val FIELD_PASSTHROUGH_TYPES = OPENAI_FIELD_PASSTHROUGH_TYPES + CLAUDE_FIELD_PASSTHROUGH_TYPES

private val UPSTREAM_MODEL_UPDATE_TYPES = setOf(
    1, 4, 14, 17, 20, 23, 24, 25, 26, 27, 31, 34, 35, 40, 42, 43, 45, 47, 48,
    CHANNEL_TYPE_CODEX, CHANNEL_TYPE_ADVANCED_CUSTOM, CHANNEL_TYPE_SUB2API,
    CHANNEL_TYPE_NEW_API, CHANNEL_TYPE_TASK_PLUGIN, CHANNEL_TYPE_VLLM, CHANNEL_TYPE_SGLANG,
)

// ============================================================================
// setting / settings 声明式字段规格表（解码、编码、适用性、分组「已设置 N 项」唯一来源）
// ============================================================================

internal enum class DefaultPolicy {
    /** 原数据已含该键时写回默认值；原数据不含该键时不写入。 */
    KeepIfPresent,
    /** 等于默认值时一律删除该键。 */
    DeleteOnDefault,
}

internal class JsonFieldSpec<S, V>(
    val jsonKey: String,
    val defaultPolicy: DefaultPolicy = DefaultPolicy.KeepIfPresent,
    val section: FormSection? = null,
    val appliesTo: (type: Int, values: S) -> Boolean = { _, _ -> true },
    val get: (S) -> V,
    val set: (S, V) -> S,
    val isDefault: (V) -> Boolean,
    val decode: (JsonElement) -> V?,
    val encode: (V) -> JsonElement?,
) {
    /**
     * 键不存在时返回原 [target]；键存在但值类型与规格不符（无法无损读取）时返回 null，
     * 由调用方整桶锁定，避免按默认值回写破坏原配置。
     */
    fun decodeOrNull(entries: Map<String, JsonElement>, target: S): S? {
        val elem = entries[jsonKey] ?: return target
        val decoded = decode(elem) ?: return null
        return set(target, decoded)
    }

    fun isChangedFrom(type: Int, original: S, current: S): Boolean {
        if (!appliesTo(type, current)) return false
        val origVal = get(original)
        val currVal = get(current)
        if (origVal == currVal) return false
        if (isDefault(origVal) && isDefault(currVal)) return false
        return encode(origVal) != encode(currVal)
    }

    fun encodeInto(
        type: Int,
        values: S,
        original: Map<String, JsonElement>,
        out: MutableMap<String, JsonElement>,
    ) {
        // 不适用（界面不展示）的键一律不碰：编辑时保留原键原值，新建起点为空对象自然不写入。
        if (!appliesTo(type, values)) return
        val value = get(values)
        val keep = !isDefault(value) || (defaultPolicy == DefaultPolicy.KeepIfPresent && jsonKey in original)
        val elem = if (keep) encode(value) else null
        if (elem != null) out[jsonKey] = elem else out.remove(jsonKey)
    }

    fun isConfigured(type: Int, values: S): Boolean = appliesTo(type, values) && !isDefault(get(values))
}

internal open class JsonBucketSchema<S> {
    private val _fields = mutableListOf<JsonFieldSpec<S, *>>()
    val fields: List<JsonFieldSpec<S, *>> get() = _fields

    protected fun <V> field(spec: JsonFieldSpec<S, V>): JsonFieldSpec<S, V> = spec.also { _fields += it }

    protected fun bool(
        key: String,
        get: (S) -> Boolean,
        set: (S, Boolean) -> S,
        section: FormSection? = null,
        policy: DefaultPolicy = DefaultPolicy.KeepIfPresent,
        types: Set<Int>? = null,
        appliesTo: (Int, S) -> Boolean = { t, _ -> types == null || t in types },
    ) = field(
        JsonFieldSpec(
            jsonKey = key,
            defaultPolicy = policy,
            section = section,
            appliesTo = appliesTo,
            get = get,
            set = set,
            isDefault = { !it },
            decode = { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.booleanOrNull },
            encode = ::JsonPrimitive,
        ),
    )

    protected fun str(
        key: String,
        get: (S) -> String,
        set: (S, String) -> S,
        section: FormSection? = null,
        policy: DefaultPolicy = DefaultPolicy.KeepIfPresent,
        trim: Boolean = true,
        types: Set<Int>? = null,
        appliesTo: (Int, S) -> Boolean = { t, _ -> types == null || t in types },
    ) = field(
        JsonFieldSpec(
            jsonKey = key,
            defaultPolicy = policy,
            section = section,
            appliesTo = appliesTo,
            get = get,
            set = set,
            isDefault = { (if (trim) it.trim() else it).isEmpty() },
            decode = { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content },
            encode = { JsonPrimitive(if (trim) it.trim() else it) },
        ),
    )

    protected fun <E> enum(
        key: String,
        default: E,
        apiValue: (E) -> String,
        fromApiOrNull: (String) -> E?,
        get: (S) -> E,
        set: (S, E) -> S,
        section: FormSection? = null,
        policy: DefaultPolicy = DefaultPolicy.KeepIfPresent,
        types: Set<Int>? = null,
    ) = field(
        JsonFieldSpec(
            jsonKey = key,
            defaultPolicy = policy,
            section = section,
            appliesTo = { t, _ -> types == null || t in types },
            get = get,
            set = set,
            isDefault = { it == default },
            decode = { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.let(fromApiOrNull) },
            encode = { JsonPrimitive(apiValue(it)) },
        ),
    )

    fun decodeOrNull(entries: Map<String, JsonElement>, initial: S): S? {
        var acc = initial
        for (spec in _fields) {
            acc = spec.decodeOrNull(entries, acc) ?: return null
        }
        return acc
    }

    fun hasApplicableChange(type: Int, original: S, current: S): Boolean =
        _fields.any { it.isChangedFrom(type, original, current) }

    fun hasApplicable(section: FormSection, type: Int, values: S): Boolean =
        _fields.any { it.section == section && it.appliesTo(type, values) }

    fun configuredCount(section: FormSection, type: Int, values: S): Int =
        _fields.count { it.section == section && it.isConfigured(type, values) }
}

/** `setting`（`dto.ChannelSettings`）全部受管键规格，声明顺序即编码键序。 */
internal object SettingSpecs : JsonBucketSchema<ChannelSettingValues>() {
    val forceFormat = bool("force_format", { it.forceFormat }, { s, v -> s.copy(forceFormat = v) }, FormSection.Request, types = setOf(CHANNEL_TYPE_OPENAI))
    val thinkingToContent = bool("thinking_to_content", { it.thinkingToContent }, { s, v -> s.copy(thinkingToContent = v) }, FormSection.Request)
    val proxy = str("proxy", { it.proxy }, { s, v -> s.copy(proxy = v) }, FormSection.Network)
    val passThroughBodyEnabled = bool("pass_through_body_enabled", { it.passThroughBodyEnabled }, { s, v -> s.copy(passThroughBodyEnabled = v) }, FormSection.Risk)
    val responsesWebsocketEnabled = bool("responses_websocket_enabled", { it.responsesWebsocketEnabled }, { s, v -> s.copy(responsesWebsocketEnabled = v) }, FormSection.Request, types = RESPONSES_WEBSOCKET_TYPES)
    val systemPrompt = str("system_prompt", { it.systemPrompt }, { s, v -> s.copy(systemPrompt = v) }, FormSection.Request, trim = false)
    val systemPromptOverride = bool("system_prompt_override", { it.systemPromptOverride }, { s, v -> s.copy(systemPromptOverride = v) }, FormSection.Request)
    val httpProtocol = enum("http_protocol", HttpProtocol.Auto, HttpProtocol::apiValue, HttpProtocol::fromApiOrNull, { it.httpProtocol }, { s, v -> s.copy(httpProtocol = v) }, FormSection.Network, DefaultPolicy.DeleteOnDefault)
    val http2ConnectionShards = field(
        JsonFieldSpec(
            jsonKey = "http2_connection_shards",
            defaultPolicy = DefaultPolicy.DeleteOnDefault,
            section = FormSection.Network,
            get = { if (it.httpProtocol == HttpProtocol.Http1) 1 else it.http2ConnectionShards },
            set = { s, v -> s.copy(http2ConnectionShards = v) },
            isDefault = { it <= 1 },
            decode = { elem ->
                val prim = elem as? JsonPrimitive
                val n = if (prim != null && !prim.isString) prim.intOrNull else null
                when {
                    n == null || n !in 0..MAX_HTTP2_CONNECTION_SHARDS -> null
                    n == 0 -> 1
                    else -> n
                }
            },
            encode = ::JsonPrimitive,
        ),
    )
    val tlsInsecureSkipVerify = bool("tls_insecure_skip_verify", { it.tlsInsecureSkipVerify }, { s, v -> s.copy(tlsInsecureSkipVerify = v) }, FormSection.Risk, DefaultPolicy.DeleteOnDefault)
    val noChargeEmptyFailure = bool("no_charge_empty_failure", { it.noChargeEmptyFailure }, { s, v -> s.copy(noChargeEmptyFailure = v) }, FormSection.Risk, DefaultPolicy.DeleteOnDefault) { t, _ -> t != CHANNEL_TYPE_TASK_PLUGIN }
}

/** `settings`（`dto.ChannelOtherSettings`）全部受管键规格，声明顺序即编码键序。 */
internal object OtherSettingsSpecs : JsonBucketSchema<ChannelOtherSettingsValues>() {
    val vertexKeyType = enum("vertex_key_type", VertexKeyType.Json, VertexKeyType::apiValue, VertexKeyType::fromApiOrNull, { it.vertexKeyType }, { s, v -> s.copy(vertexKeyType = v) }, types = setOf(CHANNEL_TYPE_VERTEX_AI))
    val vertexProjectId = str("vertex_project_id", { it.vertexProjectId }, { s, v -> s.copy(vertexProjectId = v) }, policy = DefaultPolicy.DeleteOnDefault) { t, s -> t == CHANNEL_TYPE_VERTEX_AI && s.vertexKeyType == VertexKeyType.ApiKey }
    val vertexApiVersion = enum("vertex_api_version", VertexApiVersion.V1, VertexApiVersion::apiValue, VertexApiVersion::fromApiOrNull, { it.vertexApiVersion }, { s, v -> s.copy(vertexApiVersion = v) }, types = setOf(CHANNEL_TYPE_VERTEX_AI))
    val azureResponsesVersion = str("azure_responses_version", { it.azureResponsesVersion }, { s, v -> s.copy(azureResponsesVersion = v) }, policy = DefaultPolicy.DeleteOnDefault, types = setOf(CHANNEL_TYPE_AZURE))
    val openrouterEnterprise = bool("openrouter_enterprise", { it.openrouterEnterprise }, { s, v -> s.copy(openrouterEnterprise = v) }, types = setOf(CHANNEL_TYPE_OPENROUTER))
    val awsKeyType = enum("aws_key_type", AwsKeyType.AkSk, AwsKeyType::apiValue, AwsKeyType::fromApiOrNull, { it.awsKeyType }, { s, v -> s.copy(awsKeyType = v) }, types = setOf(CHANNEL_TYPE_AWS))
    val awsApiType = enum("aws_api_type", AwsApiType.InvokeModel, AwsApiType::apiValue, AwsApiType::fromApiOrNull, { it.awsApiType }, { s, v -> s.copy(awsApiType = v) }, types = setOf(CHANNEL_TYPE_AWS))
    val allowServiceTier = bool("allow_service_tier", { it.allowServiceTier }, { s, v -> s.copy(allowServiceTier = v) }, FormSection.Passthrough, types = FIELD_PASSTHROUGH_TYPES)
    val disableStore = bool("disable_store", { it.disableStore }, { s, v -> s.copy(disableStore = v) }, FormSection.Passthrough, types = OPENAI_FIELD_PASSTHROUGH_TYPES)
    val allowSafetyIdentifier = bool("allow_safety_identifier", { it.allowSafetyIdentifier }, { s, v -> s.copy(allowSafetyIdentifier = v) }, FormSection.Passthrough, types = OPENAI_FIELD_PASSTHROUGH_TYPES)
    val allowIncludeObfuscation = bool("allow_include_obfuscation", { it.allowIncludeObfuscation }, { s, v -> s.copy(allowIncludeObfuscation = v) }, FormSection.Passthrough, types = OPENAI_FIELD_PASSTHROUGH_TYPES)
    val allowInferenceGeo = bool("allow_inference_geo", { it.allowInferenceGeo }, { s, v -> s.copy(allowInferenceGeo = v) }, FormSection.Passthrough, types = FIELD_PASSTHROUGH_TYPES)
    val allowSpeed = bool("allow_speed", { it.allowSpeed }, { s, v -> s.copy(allowSpeed = v) }, FormSection.Passthrough, types = CLAUDE_FIELD_PASSTHROUGH_TYPES)
    val claudeBetaQuery = bool("claude_beta_query", { it.claudeBetaQuery }, { s, v -> s.copy(claudeBetaQuery = v) }, FormSection.Passthrough, types = setOf(CHANNEL_TYPE_ANTHROPIC))
    val ollamaOpenaiChat = bool("ollama_openai_chat", { it.ollamaOpenaiChat }, { s, v -> s.copy(ollamaOpenaiChat = v) }, FormSection.Request, types = setOf(CHANNEL_TYPE_OLLAMA))
    val disableTaskPollingSleep = bool("disable_task_polling_sleep", { it.disableTaskPollingSleep }, { s, v -> s.copy(disableTaskPollingSleep = v) }, FormSection.Request)
    val upstreamModelUpdateCheckEnabled = bool("upstream_model_update_check_enabled", { it.upstreamModelUpdateCheckEnabled }, { s, v -> s.copy(upstreamModelUpdateCheckEnabled = v) }, FormSection.UpstreamModels, types = UPSTREAM_MODEL_UPDATE_TYPES)
    val upstreamModelUpdateAutoSyncEnabled = bool("upstream_model_update_auto_sync_enabled", { it.upstreamModelUpdateCheckEnabled && it.upstreamModelUpdateAutoSyncEnabled }, { s, v -> s.copy(upstreamModelUpdateAutoSyncEnabled = v) }, FormSection.UpstreamModels, types = UPSTREAM_MODEL_UPDATE_TYPES)
    val upstreamModelUpdateIgnoredModels = field(
        JsonFieldSpec(
            jsonKey = "upstream_model_update_ignored_models",
            section = FormSection.UpstreamModels,
            appliesTo = { t, _ -> t in UPSTREAM_MODEL_UPDATE_TYPES },
            get = { it.upstreamModelUpdateIgnoredModels },
            set = { s, v -> s.copy(upstreamModelUpdateIgnoredModels = v) },
            isDefault = { parseIgnoredModels(it).isEmpty() },
            decode = { elem ->
                val arr = elem as? JsonArray
                if (arr != null && arr.all { it is JsonPrimitive && it.isString }) {
                    arr.joinToString(",") { (it as JsonPrimitive).content }
                } else {
                    null
                }
            },
            encode = { JsonArray(parseIgnoredModels(it).map(::JsonPrimitive)) },
        ),
    )
    val advancedCustom = field(
        JsonFieldSpec(
            jsonKey = "advanced_custom",
            defaultPolicy = DefaultPolicy.DeleteOnDefault,
            appliesTo = { t, _ -> t == CHANNEL_TYPE_ADVANCED_CUSTOM },
            get = { it.advancedCustomJson },
            set = { s, v -> s.copy(advancedCustomJson = v) },
            isDefault = { parseStrictJsonObject(it) == null },
            decode = { (it as? JsonObject)?.let { o -> PrettyChannelJson.encodeToString(JsonObject.serializer(), o) } },
            encode = ::parseStrictJsonObject,
        ),
    )
}
