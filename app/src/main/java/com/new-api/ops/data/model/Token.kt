package com.newapi.ops.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Token(
    val id: Long = 0L,
    @SerialName("user_id") val userId: Long = 0L,
    val key: String = "",
    val status: Int = STATUS_ENABLED,
    val name: String = "",
    @SerialName("created_time") val createdTime: Long = 0L,
    @SerialName("accessed_time") val accessedTime: Long = 0L,
    @SerialName("expired_time") val expiredTime: Long = -1L,
    @SerialName("remain_quota") val remainQuota: Long = 0L,
    @SerialName("unlimited_quota") val unlimitedQuota: Boolean = false,
    @SerialName("model_limits_enabled") val modelLimitsEnabled: Boolean = false,
    @SerialName("model_limits") val modelLimits: String = "",
    @SerialName("allow_ips") val allowIps: String? = null,
    @SerialName("used_quota") val usedQuota: Long = 0L,
    val group: String = "",
    @SerialName("cross_group_retry") val crossGroupRetry: Boolean = false,
    @SerialName("auto_groups") val autoGroups: List<String>? = null,
    @SerialName("allow_user_quota_query") val allowUserQuotaQuery: Boolean = true,
) {
    val isEnabled: Boolean
        get() = status == STATUS_ENABLED

    val isDisabled: Boolean
        get() = status == STATUS_DISABLED

    val isExpired: Boolean
        get() = status == STATUS_EXPIRED

    val isExhausted: Boolean
        get() = status == STATUS_EXHAUSTED

    val displayMaskedKey: String
        get() = formatFullTokenKey(key)

    val modelList: List<String>
        get() = if (!modelLimitsEnabled) {
            emptyList()
        } else {
            modelLimits.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        }

    val allowIpList: List<String>
        get() = allowIps.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }

    val totalQuota: Long?
        get() = if (unlimitedQuota) null else usedQuota + remainQuota.coerceAtLeast(0L)

    val usedFraction: Float?
        get() {
            val total = totalQuota ?: return null
            if (total <= 0L) return if (remainQuota <= 0L) 1f else 0f
            return (usedQuota.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }

    val statusLabel: String
        get() = when (status) {
            STATUS_ENABLED -> "启用"
            STATUS_DISABLED -> "已禁用"
            STATUS_EXPIRED -> "已过期"
            STATUS_EXHAUSTED -> "已耗尽"
            else -> "未知"
        }

    fun isExpiredAt(nowSec: Long = System.currentTimeMillis() / 1000L): Boolean =
        status == STATUS_EXPIRED || (expiredTime > 0L && expiredTime <= nowSec)

    fun isExhaustedNow(): Boolean =
        status == STATUS_EXHAUSTED || (!unlimitedQuota && remainQuota <= 0L)

    fun isEffectivelyExpired(nowSec: Long = System.currentTimeMillis() / 1000L): Boolean =
        isExpired || (!isDisabled && expiredTime > 0L && expiredTime <= nowSec)

    fun isEffectivelyExhausted(nowSec: Long = System.currentTimeMillis() / 1000L): Boolean =
        !isEffectivelyExpired(nowSec) && (isExhausted || (!isDisabled && !unlimitedQuota && remainQuota <= 0L))

    fun isEffectivelyEnabled(nowSec: Long = System.currentTimeMillis() / 1000L): Boolean =
        isEnabled && !isEffectivelyExpired(nowSec) && !isEffectivelyExhausted(nowSec)

    fun needsAttention(nowSec: Long = System.currentTimeMillis() / 1000L): Boolean {
        if (!isEffectivelyEnabled(nowSec)) return false
        val total = totalQuota
        val lowQuota = total != null && total > 0L && remainQuota.toDouble() / total.toDouble() < 0.1
        val expiringSoon = expiredTime > 0L && (expiredTime - nowSec) in 1L..(7L * 86_400L)
        return lowQuota || expiringSoon
    }

    companion object {
        const val STATUS_ENABLED = 1
        const val STATUS_DISABLED = 2
        const val STATUS_EXPIRED = 3
        const val STATUS_EXHAUSTED = 4

        fun formatFullTokenKey(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            return if (trimmed.startsWith("sk-")) trimmed else "sk-$trimmed"
        }
    }
}

@Serializable
data class TokenPage(
    val page: Int = 1,
    @SerialName("page_size") val pageSize: Int = 20,
    val total: Long = 0L,
    val items: List<Token> = emptyList(),
)

@Serializable
data class TokenSaveRequest(
    val id: Long? = null,
    val name: String,
    @SerialName("expired_time") val expiredTime: Long = -1L,
    @SerialName("remain_quota") val remainQuota: Long = 0L,
    @SerialName("unlimited_quota") val unlimitedQuota: Boolean = false,
    @SerialName("model_limits_enabled") val modelLimitsEnabled: Boolean = false,
    @SerialName("model_limits") val modelLimits: String = "",
    @SerialName("allow_ips") val allowIps: String = "",
    val group: String = "",
    @SerialName("cross_group_retry") val crossGroupRetry: Boolean = false,
    @SerialName("auto_groups") val autoGroups: List<String>? = null,
    @SerialName("allow_user_quota_query") val allowUserQuotaQuery: Boolean = true,
)

@Serializable
data class TokenStatusRequest(
    val id: Long,
    val status: Int,
)

@Serializable
data class TokenBatchRequest(
    val ids: List<Long>,
)

@Serializable
data class TokenKeyResponse(
    val key: String = "",
)

@Serializable
data class TokenBatchKeysResponse(
    val keys: Map<String, String> = emptyMap(),
)

@Serializable
data class TokenAutoGroupsResponse(
    val groups: List<String> = emptyList(),
    @SerialName("max_count") val maxCount: Int = 0,
)

data class UserGroupOption(
    val name: String,
    val ratio: Double? = null,
    val isAuto: Boolean = false,
    val desc: String = "",
)
