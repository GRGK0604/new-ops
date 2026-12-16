package com.newapi.ops.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class QuotaData(
    @SerialName("model_name") val modelName: String = "",
    @SerialName("created_at") val createdAt: Long = 0L,
    @SerialName("token_used") val tokenUsed: Long = 0L,
    val count: Long = 0L,
    val quota: Long = 0L,
)

@Serializable
data class LogStat(
    val quota: Long = 0L,
    val rpm: Long = 0L,
    val tpm: Long = 0L,
)
