package com.newapi.ops.ui.tokens

import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.data.model.Token
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.util.formatExpiryUntil
import com.newapi.ops.util.formatQuota
import java.time.ZoneId
import java.util.Locale

internal fun computeStatusCounts(
    raw: List<Token>,
    totalCount: Long,
    hasMore: Boolean,
    nowSec: Long,
): List<Int> {
    val all = if (hasMore) maxOf(totalCount.toInt(), raw.size) else raw.size
    val avail = raw.count { it.isEffectivelyEnabled(nowSec) }
    val attn = raw.count { it.needsAttention(nowSec) }
    val inact = raw.size - avail
    return listOf(all, avail, attn, inact)
}

internal fun filterByStatus(list: List<Token>, filter: TokenStatusFilter, nowSec: Long): List<Token> =
    when (filter) {
        TokenStatusFilter.All -> list
        TokenStatusFilter.Available -> list.filter { it.isEffectivelyEnabled(nowSec) }
        TokenStatusFilter.Attention -> list.filter { it.needsAttention(nowSec) }
        TokenStatusFilter.Inactive -> list.filter { !it.isEffectivelyEnabled(nowSec) }
    }

internal fun applyFilterAndSort(
    list: List<Token>,
    filter: TokenStatusFilter,
    sort: TokenSort,
    nowSec: Long,
): List<Token> {
    val filtered = filterByStatus(list, filter, nowSec)
    return when (sort) {
        TokenSort.Recent -> filtered.sortedWith(
            compareByDescending<Token> { it.accessedTime }.thenByDescending { it.id },
        )
        TokenSort.Created -> filtered.sortedWith(
            compareByDescending<Token> { it.createdTime }.thenByDescending { it.id },
        )
        TokenSort.Remain -> filtered.sortedWith(
            compareBy<Token> { if (it.unlimitedQuota) Long.MAX_VALUE else it.remainQuota }
                .thenByDescending { it.id },
        )
        TokenSort.Used -> filtered.sortedWith(
            compareByDescending<Token> { it.usedQuota }.thenByDescending { it.id },
        )
        TokenSort.Name -> filtered.sortedWith(
            compareBy<Token> { it.name.lowercase(Locale.getDefault()) }.thenByDescending { it.id },
        )
    }
}

internal fun buildTokenItems(
    tokens: List<Token>,
    siteStatus: SiteStatus?,
    nowSec: Long,
    zone: ZoneId,
): List<TokenListItem> = tokens.map { tk ->
    val displayName = tk.name.ifBlank { "未命名令牌" }
    val expired = tk.isEffectivelyExpired(nowSec)
    val exhausted = tk.isEffectivelyExhausted(nowSec)
    val level = tokenStatusLevel(tk, nowSec)
    val subtitleText = when {
        expired -> "已过期"
        exhausted -> "额度用尽"
        tk.isDisabled -> "已禁用"
        else -> formatExpiryUntil(tk.expiredTime, nowSec, zone)
    }
    val quotaText = if (tk.unlimitedQuota) {
        "无限"
    } else {
        formatQuota(tk.remainQuota.coerceAtLeast(0L), siteStatus)
    }
    val isZeroQuota = !tk.unlimitedQuota && tk.remainQuota <= 0L
    val usedFraction = if (tk.unlimitedQuota) null else tk.usedFraction
    val statusWord = when (level) {
        StatusLevel.Good -> "可用"
        StatusLevel.Warn -> "需注意"
        StatusLevel.Off -> "已禁用"
        StatusLevel.Crit -> if (expired) "已过期" else "额度用尽"
        else -> tk.statusLabel
    }
    val a11y = buildString {
        append(displayName)
        append("，")
        append(statusWord)
        append("，")
        if (tk.unlimitedQuota) {
            append("无限额度")
        } else {
            append("剩余 ")
            append(quotaText)
        }
        if (subtitleText != statusWord) {
            append("，")
            append(subtitleText)
        }
    }
    TokenListItem(
        token = tk,
        displayName = displayName,
        subtitleText = subtitleText,
        quotaText = quotaText,
        isZeroQuota = isZeroQuota,
        usedFraction = usedFraction,
        level = level,
        accessibilityText = a11y,
    )
}
