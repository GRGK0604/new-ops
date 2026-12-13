package com.newapi.ops.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class QuotaData(
    val id: Long = 0L,
    @SerialName("user_id") val userId: Long = 0L,
    val username: String = "",
    @SerialName("model_name") val modelName: String = "",
    @SerialName("created_at") val createdAt: Long = 0L,
    @SerialName("use_group") val useGroup: String = "",
    @SerialName("token_id") val tokenId: Long = 0L,
    @SerialName("channel_id") val channelId: Long = 0L,
    @SerialName("node_name") val nodeName: String = "",
    @SerialName("token_used") val tokenUsed: Long = 0L,
    val count: Long = 0L,
    val quota: Long = 0L,
    @SerialName("cache_read_tokens") val cacheReadTokens: Long = 0L,
    @SerialName("cache_creation_tokens") val cacheCreationTokens: Long = 0L,
)

@Serializable
data class LogStat(
    val quota: Long = 0L,
    val rpm: Long = 0L,
    val tpm: Long = 0L,
)

@Serializable
data class LogCountPage(
    val page: Int = 1,
    @SerialName("page_size") val pageSize: Int = 1,
    val total: Long = 0L,
)
