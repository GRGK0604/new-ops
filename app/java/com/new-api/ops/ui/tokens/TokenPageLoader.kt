package com.newapi.ops.ui.tokens

import com.newapi.ops.data.ApiException
import com.newapi.ops.SiteApis
import com.newapi.ops.data.model.TokenPage
import java.util.Locale

internal suspend fun fetchTokenPage(
    apis: SiteApis,
    page: Int,
    query: String,
    pageSize: Int,
): TokenPage {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) {
        return apis.tokenApi.list(page = page, pageSize = pageSize)
    }
    val looksLikeKey = trimmed.startsWith("sk-", ignoreCase = true)
    if (looksLikeKey) {
        val rawKey = trimmed.substring(3).trim()
        if (rawKey.isEmpty()) {
            return apis.tokenApi.list(page = page, pageSize = pageSize)
        }
        val tokenPattern = if ('%' in rawKey) rawKey else "$rawKey%"
        return try {
            apis.tokenApi.search(
                token = tokenPattern,
                page = page,
                pageSize = pageSize,
            )
        } catch (e: ApiException) {
            if ('%' in tokenPattern && ("exact" in e.message.lowercase(Locale.US) || "%" in e.message)) {
                apis.tokenApi.search(token = rawKey, page = page, pageSize = pageSize)
            } else {
                throw e
            }
        }
    }
    val keywordPattern = if ('%' in trimmed) trimmed else "%$trimmed%"
    return try {
        apis.tokenApi.search(
            keyword = keywordPattern,
            page = page,
            pageSize = pageSize,
        )
    } catch (e: ApiException) {
        if ('%' in keywordPattern && ("exact" in e.message.lowercase(Locale.US) || "%" in e.message)) {
            apis.tokenApi.search(keyword = trimmed, page = page, pageSize = pageSize)
        } else {
            throw e
        }
    }
}
