package com.newapi.ops.util

import com.newapi.ops.BuildConfig
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

// 站点地址规则：规范化与明文 HTTP 限制。

const val CLEARTEXT_REJECTED_MESSAGE = "请使用 HTTPS 地址；仅局域网地址允许 HTTP"

fun isPrivateHost(host: String): Boolean {
    val normalized = host.trim().trim('[', ']').lowercase(Locale.US).trimEnd('.')
    if (normalized.isEmpty()) return false
    if (normalized == "localhost" || normalized == "::1" || normalized.endsWith(".local")) {
        return true
    }
    val parts = normalized.split('.')
    if (parts.size != 4) return false
    val octets = parts.map { part ->
        val n = part.toIntOrNull() ?: return false
        if (n !in 0..255) return false
        n
    }
    val a = octets[0]
    val b = octets[1]
    return a == 127 ||
        a == 10 ||
        (a == 172 && b in 16..31) ||
        (a == 192 && b == 168)
}

fun isAllowedSiteUrl(
    rawUrl: String,
    allowPublicCleartext: Boolean = BuildConfig.DEBUG,
): Boolean {
    val parsed = rawUrl.toHttpUrlOrNull() ?: return false
    return when (parsed.scheme.lowercase(Locale.US)) {
        "https" -> true
        "http" -> allowPublicCleartext || isPrivateHost(parsed.host)
        else -> false
    }
}

fun normalizeBaseUrl(raw: String): String {
    var url = raw.trim()
    if (url.isEmpty()) return ""
    if (!url.startsWith("http://", ignoreCase = true) &&
        !url.startsWith("https://", ignoreCase = true)
    ) {
        url = "https://$url"
    }
    url = url.trimEnd('/')
    if (url.endsWith("/api", ignoreCase = true)) {
        url = url.dropLast(4).trimEnd('/')
    }
    return url
}
