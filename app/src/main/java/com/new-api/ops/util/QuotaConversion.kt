package com.newapi.ops.util

import com.newapi.ops.data.model.SiteStatus
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

// 额度与展示金额之间的换算：币种、汇率、quota_per_unit 只在这里解释，格式化与各表单都走这里。

internal fun resolveDisplayType(status: SiteStatus?): String =
    status?.quotaDisplayType?.uppercase(Locale.US)?.ifBlank {
        if (status.displayInCurrency) "USD" else "TOKENS"
    } ?: "USD"

internal fun resolvePerUnit(status: SiteStatus?): Double =
    (status?.quotaPerUnit ?: 500000.0).takeIf { it > 0.0 } ?: 500000.0

internal fun resolveExchangeRate(displayType: String, status: SiteStatus?): Double = when (displayType) {
    "CNY" -> (status?.usdExchangeRate ?: 7.3).takeIf { it > 0.0 } ?: 7.3
    "CUSTOM" -> (status?.customCurrencyExchangeRate ?: 1.0).takeIf { it > 0.0 } ?: 1.0
    else -> 1.0
}

fun isTokensQuotaDisplay(status: SiteStatus?): Boolean =
    resolveDisplayType(status) == "TOKENS"

fun quotaDisplayValue(quota: Long, status: SiteStatus? = null): Double {
    val displayType = resolveDisplayType(status)
    if (displayType == "TOKENS") return quota.toDouble()
    return (quota / resolvePerUnit(status)) * resolveExchangeRate(displayType, status)
}

fun quotaCurrencySymbol(status: SiteStatus? = null): String = when (resolveDisplayType(status)) {
    "CNY" -> "¥"
    "CUSTOM" -> status?.customCurrencySymbol?.ifBlank { "$" } ?: "$"
    "TOKENS" -> ""
    else -> "$"
}

fun quotaCurrencyUnitLabel(status: SiteStatus? = null): String = when (resolveDisplayType(status)) {
    "CNY" -> "人民币（¥）"
    "CUSTOM" -> "自定义货币（${status?.customCurrencySymbol?.ifBlank { "$" } ?: "$"}）"
    "TOKENS" -> "Tokens"
    else -> "美元（$）"
}

/**
 * 展示金额换算成内部额度（按站点的展示币种、汇率与 quota_per_unit）。
 * 非有限数或换算后超出 Long 范围时返回 null；表单边界应据此拒绝，而不是让 `roundToLong` 抛错或饱和。
 */
fun displayAmountToQuotaOrNull(amount: Double, status: SiteStatus? = null): Long? {
    if (!amount.isFinite()) return null
    val displayType = resolveDisplayType(status)
    val raw = if (displayType == "TOKENS") {
        amount
    } else {
        (amount / resolveExchangeRate(displayType, status)) * resolvePerUnit(status)
    }
    if (!raw.isFinite() || abs(raw) >= Long.MAX_VALUE.toDouble()) return null
    return raw.roundToLong()
}

/** 同 [displayAmountToQuotaOrNull]，越界时按原行为饱和；输入已校验为有限数的调用处使用。 */
fun displayAmountToQuota(amount: Double, status: SiteStatus? = null): Long {
    val displayType = resolveDisplayType(status)
    val quota = if (displayType == "TOKENS") {
        amount
    } else {
        (amount / resolveExchangeRate(displayType, status)) * resolvePerUnit(status)
    }
    return quota.roundToLong()
}

/**
 * 模型倍率 1 对应的美元单价（每 1M tokens）。
 * 服务端：`setting/ratio_setting/model_ratio.go` 注释「1 === $0.002 / 1K tokens」，
 * `common/constants.go` 的 `QuotaPerUnit = 500 * 1000.0`；`service/text_quota.go` 按
 * `tokens × model_ratio × group_ratio` 计额度，额度 / QuotaPerUnit 即美元，故 1M tokens × 1 / 500000 = $2。
 * 补全、缓存读取、缓存写入都是在输入 token 上再乘各自的倍率（同文件 promptQuota / completionQuota 一段）。
 */
const val USD_PER_MILLION_TOKENS_AT_RATIO_1 = 2.0

/** 把模型倍率换成服务端配置的美元输入单价（$ / 1M tokens），不含分组倍率，也不按站点展示币种折算。 */
fun modelRatioToUsdPerMillion(modelRatio: Double): Double = modelRatio * USD_PER_MILLION_TOKENS_AT_RATIO_1
