package com.newapi.ops.ui.channels

import com.newapi.ops.data.AppJson
import com.newapi.ops.data.model.Channel
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class ValidatedChannelForm(
    val name: String,
    val baseUrl: String,
    val key: String,
    val modelsCsv: String,
    val groupCsv: String,
    val autoBanInt: Int,
    val encodedMapping: String,
    val testModel: String,
    val tag: String,
    val remark: String,
)

sealed interface ChannelFormValidationResult {
    data class Valid(val data: ValidatedChannelForm) : ChannelFormValidationResult
    data class Invalid(val errors: FormErrors) : ChannelFormValidationResult
}

/**
 * 编辑已有的高级自定义渠道时，加载得到的 `settings` 是否本来就不含 `advanced_custom`。
 * 为 true 时留空允许继续保存并由 [encodeChannelSettings] 原样保留原 `settings`（避免仅改名被拦截）；
 * 新建、从其他类型切入 58、或把原本已有的路由清空时仍按必填校验。
 */
internal fun ChannelFormState.wasAdvancedCustomBlankOnLoad(): Boolean =
    isEdit && initialSnapshot?.let { init ->
        init.type == CHANNEL_TYPE_ADVANCED_CUSTOM && init.extended.settings.advancedCustomJson.isBlank()
    } == true

fun validateChannelForm(
    state: ChannelFormState,
    json: Json = AppJson,
): ChannelFormValidationResult {
    val trimmedName = state.name.trim()
    val trimmedBaseUrl = state.baseUrl.trim()
    val trimmedKey = state.key.trim()
    val models = state.models.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val groups = state.selectedGroups.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val trimmedTestModel = state.testModel.trim()
    val trimmedTag = state.tag.trim()

    val errorMap = LinkedHashMap<ChannelFormField, String>()

    if (trimmedName.isEmpty()) errorMap[ChannelFormField.Name] = "请填写渠道名称"
    if (state.type == CHANNEL_TYPE_CUSTOM && trimmedBaseUrl.isEmpty()) {
        errorMap[ChannelFormField.BaseUrl] = "自定义类型需要填写代理地址"
    }

    validateConnection(state, errorMap)
    state.keyInputSpec.validate(state.key)?.let { errorMap[ChannelFormField.Key] = it }
    if (models.isEmpty()) errorMap[ChannelFormField.Models] = "至少添加一个模型"
    if (groups.isEmpty()) errorMap[ChannelFormField.Groups] = "至少选择一个分组"

    if (trimmedTestModel.isNotEmpty() && trimmedTestModel.any { it.isWhitespace() || it == ',' || it == '，' }) {
        errorMap[ChannelFormField.TestModel] = "测试模型只能填写单个模型名"
    }
    if (trimmedTag.length > 64) {
        errorMap[ChannelFormField.Tag] = "标签不能超过 64 个字符"
    }

    validateOverrides(state, errorMap)
    val encodedMapping = encodeMapping(state, json, errorMap)

    val errors = FormErrors(errorMap)
    if (errors.hasAny) {
        return ChannelFormValidationResult.Invalid(errors)
    }

    return ChannelFormValidationResult.Valid(
        ValidatedChannelForm(
            name = trimmedName,
            baseUrl = trimmedBaseUrl,
            key = trimmedKey,
            modelsCsv = models.joinToString(","),
            groupCsv = groups.joinToString(","),
            autoBanInt = if (state.autoBan) 1 else 0,
            encodedMapping = encodedMapping,
            testModel = trimmedTestModel,
            tag = trimmedTag,
            remark = state.remark.trim(),
        ),
    )
}

private fun validateConnection(state: ChannelFormState, errorMap: MutableMap<ChannelFormField, String>) {
    val visibility = state.visibility
    val ext = state.extended
    if (visibility.other) {
        val trimmedOther = ext.other.trim()
        val otherErr = if (state.type == CHANNEL_TYPE_VERTEX_AI) {
            validateVertexRegionJson(trimmedOther)
        } else if (trimmedOther.isEmpty()) {
            "请填写${visibility.otherMeta?.label ?: "渠道特有配置"}"
        } else {
            null
        }
        if (otherErr != null) errorMap[ChannelFormField.Other] = otherErr
    }

    if (visibility.shows(OtherSettingsSpecs.advancedCustom) && !state.rawJsonPreservation.settingsMalformed) {
        val trimmedAdvanced = ext.settings.advancedCustomJson.trim()
        val advancedErr = when {
            trimmedAdvanced.isEmpty() && !state.wasAdvancedCustomBlankOnLoad() -> "高级自定义渠道必须填写高级自定义路由 JSON"
            trimmedAdvanced.isNotEmpty() && parseStrictJsonObject(trimmedAdvanced) == null -> "高级自定义路由必须是合法的 JSON 对象"
            else -> null
        }
        if (advancedErr != null) errorMap[ChannelFormField.AdvancedCustom] = advancedErr
    }
}

private fun validateOverrides(state: ChannelFormState, errorMap: MutableMap<ChannelFormField, String>) {
    val ext = state.extended
    validateStatusCodeMapping(ext.statusCodeMapping)?.let { errorMap[ChannelFormField.StatusCodeMapping] = it }
    if (ext.paramOverride.trim().isNotEmpty() && parseStrictJsonObject(ext.paramOverride) == null) {
        errorMap[ChannelFormField.ParamOverride] = "参数覆盖必须是合法的 JSON 对象"
    }
    if (ext.headerOverride.trim().isNotEmpty() && parseStrictJsonObject(ext.headerOverride) == null) {
        errorMap[ChannelFormField.HeaderOverride] = "请求头覆盖必须是合法的 JSON 对象"
    }

    if (!state.rawJsonPreservation.settingMalformed &&
        ext.setting.proxy.trim().isNotEmpty() &&
        !isValidProxyUrl(ext.setting.proxy)
    ) {
        errorMap[ChannelFormField.Proxy] = "代理地址格式无效，仅支持 http/https/socks5/socks5h 且不能包含路径"
    }
}

private fun encodeMapping(
    state: ChannelFormState,
    json: Json,
    errorMap: MutableMap<ChannelFormField, String>,
): String = when (state.mappingMode) {
        MappingEditMode.Json -> {
            val raw = state.mappingJson.trim()
            if (raw.isEmpty()) {
                ""
            } else {
                val parsed = Channel.parseModelMapping(raw)
                if (parsed == null) {
                    errorMap[ChannelFormField.Mapping] = "模型重定向不是有效的 JSON（值必须为字符串）"
                    ""
                } else if (parsed.isEmpty()) {
                    ""
                } else {
                    json.encodeToString(parsed)
                }
            }
        }
        MappingEditMode.Visual -> {
            val out = LinkedHashMap<String, String>()
            var mappingErr: String? = null
            for ((idx, row) in state.mappingRows.withIndex()) {
                val from = row.from.trim()
                val to = row.to.trim()
                if (from.isEmpty() && to.isEmpty()) continue
                if (from.isEmpty()) {
                    mappingErr = "第 ${idx + 1} 条映射缺少请求模型名"
                    break
                }
                if (to.isEmpty()) {
                    mappingErr = "「$from」还没选择实际调用的模型"
                    break
                }
                if (from in out) {
                    mappingErr = "「$from」重复映射了"
                    break
                }
                out[from] = to
            }
            if (mappingErr != null) {
                errorMap[ChannelFormField.Mapping] = mappingErr
                ""
            } else if (out.isNotEmpty()) {
                json.encodeToString(out)
            } else {
                ""
            }
        }
    }
