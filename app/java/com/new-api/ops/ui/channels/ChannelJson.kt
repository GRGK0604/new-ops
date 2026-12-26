package com.newapi.ops.ui.channels

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

internal val StrictChannelJson: Json = Json {
    isLenient = false
    ignoreUnknownKeys = false
}

internal val PrettyChannelJson: Json = Json {
    prettyPrint = true
    isLenient = false
}

private val STATUS_CODE_REGEX = Regex("^[1-5]\\d{2}$")
private val STRICT_JSON_NUMBER_REGEX = Regex("^-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?$")
private val SUPPORTED_PROXY_SCHEMES = setOf("http", "https", "socks5", "socks5h")

/**
 * `kotlinx.serialization.json` 的 `parseToJsonElement` 即使在 `isLenient = false` 下，
 * 也会把未加引号的裸字面量（如 `oops`、`NaN`）或非法数字（如 `01`）延迟成 `JsonLiteral(isString = false)`。
 * 这里递归按 RFC 8259 校验所有非字符串字面量，保证只有严格合法的 JSON 才通过解析。
 */
private fun isStrictJsonValue(element: JsonElement): Boolean = when (element) {
    JsonNull -> true
    is JsonPrimitive -> element.isString ||
        element.content == "true" ||
        element.content == "false" ||
        STRICT_JSON_NUMBER_REGEX.matches(element.content)
    is JsonArray -> element.all(::isStrictJsonValue)
    is JsonObject -> element.values.all(::isStrictJsonValue)
}

fun parseStrictJsonElement(raw: String): JsonElement? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val parsed = runCatching { StrictChannelJson.parseToJsonElement(trimmed) }.getOrNull() ?: return null
    return parsed.takeIf(::isStrictJsonValue)
}

fun parseStrictJsonObject(raw: String): JsonObject? =
    parseStrictJsonElement(raw) as? JsonObject

fun isNonEmptyJsonObjectArray(raw: String): Boolean {
    val arr = parseStrictJsonElement(raw) as? JsonArray ?: return false
    return arr.isNotEmpty() && arr.all { it is JsonObject }
}

fun parseIgnoredModels(raw: String): List<String> =
    raw.split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

/**
 * 校验状态码映射：空串合法；非空必须为合法 JSON 对象且所有键和值均为精确的 100–599 HTTP 状态码（不允许首尾空白）。
 */
fun validateStatusCodeMapping(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val obj = parseStrictJsonObject(trimmed)
        ?: return "状态码映射必须是合法的 JSON 对象"
    for ((k, v) in obj) {
        if (!STATUS_CODE_REGEX.matches(k)) {
            return "状态码映射的键「$k」无效，必须为 100–599 的 HTTP 状态码"
        }
        if (!isValidStatusCodeJsonValue(v)) {
            return "状态码映射中「$k」的目标值无效，必须为 100–599 的 HTTP 状态码"
        }
    }
    return null
}

private fun isValidStatusCodeJsonValue(value: JsonElement): Boolean {
    val primitive = value as? JsonPrimitive ?: return false
    if (primitive.isString) return STATUS_CODE_REGEX.matches(primitive.content)
    if (primitive.booleanOrNull != null) return false
    return STATUS_CODE_REGEX.matches(primitive.content)
}

/**
 * 校验 Vertex AI（type 41）的部署区域 `other`：必须为合法 JSON 对象，包含非空字符串 `"default"`，且所有值为字符串。
 */
fun validateVertexRegionJson(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return "请填写部署区域"
    val obj = parseStrictJsonObject(trimmed)
        ?: return "部署区域必须是合法的 JSON 对象，例如 {\"default\": \"us-central1\"}"
    val defaultVal = obj["default"] as? JsonPrimitive
    if (defaultVal == null || !defaultVal.isString || defaultVal.content.isBlank()) {
        return "部署区域 JSON 必须包含非空的 default 字段"
    }
    for ((k, v) in obj) {
        val prim = v as? JsonPrimitive
        if (prim == null || !prim.isString || prim.content.isBlank()) {
            return "部署区域中「$k」的值必须为非空字符串"
        }
    }
    return null
}

/**
 * 校验可选的代理地址（对照上游 channel-form.ts `isOptionalProxyURL` 与后端 `ParseProxyURLStrict`）：
 * 空串合法；非空仅允许 http / https / socks5 / socks5h，必须含有效主机名，端口 1–65535，不允许路径（单个尾 `/` 除外）、查询串或锚点。
 */
fun isValidProxyUrl(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return true
    if (trimmed.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f }) return false

    val schemeSep = trimmed.indexOf("://")
    if (schemeSep <= 0) return false
    if (trimmed.substring(0, schemeSep).lowercase() !in SUPPORTED_PROXY_SCHEMES) return false

    val authorityAndSuffix = trimmed.substring(schemeSep + 3)
    if (authorityAndSuffix.isEmpty()) return false

    val suffixIdx = authorityAndSuffix.indexOfFirst { it == '/' || it == '?' || it == '#' }
    val authority = if (suffixIdx >= 0) {
        if (authorityAndSuffix.substring(suffixIdx) != "/") return false
        authorityAndSuffix.substring(0, suffixIdx)
    } else {
        authorityAndSuffix
    }
    if (authority.isEmpty()) return false

    val atIdx = authority.lastIndexOf('@')
    val hostPort = if (atIdx >= 0) authority.substring(atIdx + 1) else authority
    if (hostPort.isEmpty()) return false

    val portText: String?
    if (hostPort.startsWith("[")) {
        val closeIdx = hostPort.indexOf(']')
        if (closeIdx <= 1) return false
        val ipv6 = hostPort.substring(1, closeIdx)
        if (!ipv6.contains(':') || ipv6.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' && it != ':' && it != '.' }) {
            return false
        }
        val tail = hostPort.substring(closeIdx + 1)
        portText = when {
            tail.isEmpty() -> null
            tail.startsWith(":") -> tail.substring(1)
            else -> return false
        }
    } else {
        val colonIdx = hostPort.indexOf(':')
        val host: String
        if (colonIdx >= 0) {
            if (hostPort.indexOf(':', colonIdx + 1) >= 0) return false
            host = hostPort.substring(0, colonIdx)
            portText = hostPort.substring(colonIdx + 1)
        } else {
            host = hostPort
            portText = null
        }
        if (host.isEmpty() || host.any { it == '[' || it == ']' || it == '@' }) return false
    }

    if (portText != null) {
        if (portText.isEmpty() || !portText.all { it.isDigit() }) return false
        val port = portText.toIntOrNull() ?: return false
        if (port !in 1..65535) return false
    }
    return true
}
