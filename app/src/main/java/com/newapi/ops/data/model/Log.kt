package com.newapi.ops.data.model

import com.newapi.ops.data.AppJson
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

@Serializable
data class LogEntry(
    val id: Long = 0L,
    @SerialName("user_id") val userId: Long = 0L,
    @SerialName("created_at") val createdAt: Long = 0L,
    val type: Int = 0,
    val content: String = "",
    val username: String = "",
    @SerialName("token_name") val tokenName: String = "",
    @SerialName("model_name") val modelName: String = "",
    val quota: Long = 0L,
    @SerialName("prompt_tokens") val promptTokens: Long = 0L,
    @SerialName("completion_tokens") val completionTokens: Long = 0L,
    @SerialName("use_time") val useTime: Int = 0,
    @SerialName("is_stream") val isStream: Boolean = false,
    val channel: Long = 0L,
    @SerialName("channel_name") val channelName: String = "",
    @SerialName("token_id") val tokenId: Long = 0L,
    val group: String = "",
    val ip: String = "",
    val other: String = "",
    @SerialName("request_id") val requestId: String = "",
    @SerialName("upstream_request_id") val upstreamRequestId: String = "",
) {
    val isError: Boolean
        get() = type == LogType.Error.code

    val isConsume: Boolean
        get() = type == LogType.Consume.code

    val typeLabel: String
        get() = LogType.labelOf(type)

    val parsedOther: LogOther by lazy { LogOther.parse(other) }
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class LogOther(
    @SerialName("model_ratio") val modelRatio: Double? = null,
    @SerialName("group_ratio") val groupRatio: Double? = null,
    @SerialName("completion_ratio") val completionRatio: Double? = null,
    @SerialName("model_price") val modelPrice: Double? = null,
    @SerialName("cache_ratio") val cacheRatio: Double? = null,
    // 日志里服务端写的是 `cache_creation_ratio`（service/text_quota.go、log_info_generate.go）；
    // `create_cache_ratio` 是定价配置接口的键名，保留为别名兼容。
    @SerialName("cache_creation_ratio") @JsonNames("create_cache_ratio") val createCacheRatio: Double? = null,
    @SerialName("user_group_ratio") val userGroupRatio: Double? = null,
    val frt: Double? = null,
    @SerialName("cache_tokens") val cacheTokens: Long? = null,
    @SerialName("cache_creation_tokens") val cacheCreationTokens: Long? = null,
    @SerialName("is_model_mapped") val isModelMapped: Boolean = false,
    @SerialName("upstream_model_name") val upstreamModelName: String? = null,
    @SerialName("request_path") val requestPath: String? = null,
    @SerialName("billing_source") val billingSource: String? = null,
    /** `tiered_expr` 表示按表达式分档计费，此时倍率不再对应固定单价。 */
    @SerialName("billing_mode") val billingMode: String? = null,
    @SerialName("matched_tier") val matchedTier: String? = null,
) {
    val isTieredBilling: Boolean
        get() = billingMode == "tiered_expr"

    val validFrtMs: Long?
        get() = frt?.takeIf { it > 0.0 }?.toLong()

    val validModelPrice: Double?
        get() = modelPrice?.takeIf { it >= 0.0 }

    val validUserGroupRatio: Double?
        get() = userGroupRatio?.takeIf { it >= 0.0 }

    val hasRatioOrMappingInfo: Boolean
        get() = (isModelMapped && !upstreamModelName.isNullOrBlank()) ||
            !upstreamModelName.isNullOrBlank() ||
            modelRatio != null ||
            completionRatio != null ||
            groupRatio != null ||
            validUserGroupRatio != null ||
            validModelPrice != null ||
            cacheRatio != null ||
            createCacheRatio != null ||
            !requestPath.isNullOrBlank()

    companion object {
        val Empty = LogOther()

        fun parse(raw: String): LogOther {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || !trimmed.startsWith("{")) return Empty
            return runCatching { AppJson.decodeFromString<LogOther>(trimmed) }.getOrDefault(Empty)
        }
    }
}

@Serializable
data class LogPage(
    val page: Int = 1,
    @SerialName("page_size") val pageSize: Int = 20,
    val total: Long = 0L,
    val items: List<LogEntry> = emptyList(),
)

enum class LogType(val code: Int, val label: String) {
    All(0, "全部"),
    Consume(2, "消费"),
    Error(5, "错误"),
    Topup(1, "充值"),
    Manage(3, "管理"),
    System(4, "系统"),
    Refund(6, "退款"),
    Login(7, "登录");

    companion object {
        val PrimaryOptions = listOf(All, Consume, Error)

        /**
         * 筛选面板里额外的类型。不含「管理」「登录」：新版服务端把这两类写进独立的审计日志
         * （`model/log.go` 的 `RecordLogWithAdminInfo` / `RecordLoginLog` 转调 `RecordAuditLog`），
         * 普通日志表里不再出现，改由日志页一级筛选「管理」查看。升级前留下的旧记录仍会出现在「全部」里。
         */
        val ExtraOptions = listOf(Topup, System, Refund)

        /** 筛选面板的类型选项。 */
        val SheetOptions = PrimaryOptions + ExtraOptions

        fun labelOf(code: Int): String =
            entries.firstOrNull { it.code == code && it != All }?.label ?: "日志"
    }
}

data class LogQueryFilter(
    val type: Int = 0,
    val startTimestamp: Long? = null,
    val endTimestamp: Long? = null,
    val modelName: String? = null,
    val modelNameFuzzy: Boolean = false,
    val tokenName: String? = null,
    val channel: Long? = null,
    val group: String? = null,
    val username: String? = null,
    val requestId: String? = null,
)
