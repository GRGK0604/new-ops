package com.newapi.ops.util

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

const val CLEARTEXT_REJECTED_MESSAGE = "仅支持 HTTPS，请先为站点配置 HTTPS，再填写 https:// 地址"

fun isAllowedSiteUrl(rawUrl: String): Boolean = rawUrl.toHttpUrlOrNull()?.isHttps == true

fun normalizeBaseUrl(raw: String): String {
    var url = raw.trim()
    if (url.isEmpty()) return ""
    if ("://" !in url && !url.startsWith("http:", ignoreCase = true)) {
        url = "https://$url"
    }
    url = url.trimEnd('/')
    if (url.endsWith("/api", ignoreCase = true)) {
        url = url.dropLast(4).trimEnd('/')
    }
    return url
}
