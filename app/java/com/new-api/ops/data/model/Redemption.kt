package com.newapi.ops.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Redemption(
    val id: Long = 0L,
    val key: String = "",
    val status: Int = 1,
    val name: String = "",
    val quota: Long = 0L,
    @SerialName("created_time") val createdTime: Long = 0L,
    @SerialName("redeemed_time") val redeemedTime: Long = 0L,
    @SerialName("used_user_id") val usedUserId: Long = 0L,
    @SerialName("expired_time") val expiredTime: Long = 0L,
) {
    fun isExpired(nowSec: Long = System.currentTimeMillis() / 1000L): Boolean =
        status == 1 && expiredTime > 0L && expiredTime <= nowSec

    fun isUnused(nowSec: Long = System.currentTimeMillis() / 1000L): Boolean =
        status == 1 && !isExpired(nowSec)

    fun statusLabel(nowSec: Long = System.currentTimeMillis() / 1000L): String = when {
        status == 3 -> "已使用"
        status == 2 -> "已禁用"
        isExpired(nowSec) -> "已过期"
        status == 1 -> "未使用"
        else -> "未知"
    }

    val maskedKey: String
        get() = if (key.length > 12) "${key.take(6)}…${key.takeLast(4)}" else key
}

@Serializable
data class RedemptionPage(
    val total: Long = 0L,
    val items: List<Redemption>? = null,
) {
    val safeItems: List<Redemption>
        get() = items.orEmpty()
}

@Serializable
data class CreateRedemptionRequest(
    val name: String,
    val count: Int,
    val quota: Long,
    @SerialName("expired_time") val expiredTime: Long = 0L,
)

class GeneratedCodesResult(
    val name: String,
    val quota: Long,
    val requestedCount: Int,
    val codes: List<String>,
    val warning: String?,
)

@Serializable
data class UpdateRedemptionStatusRequest(
    val id: Long,
    val status: Int,
)

@Serializable
data class BatchRedemptionIdsRequest(
    val ids: List<Long>,
)
