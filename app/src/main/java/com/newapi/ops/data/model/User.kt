package com.newapi.ops.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class SelfUser(
    val id: Long = 0L,
    val username: String = "",
    @SerialName("display_name") val displayName: String = "",
    val role: Int = 1,
    val status: Int = 1,
    val email: String = "",
    val quota: Long = 0L,
    @SerialName("used_quota") val usedQuota: Long = 0L,
    @SerialName("request_count") val requestCount: Long = 0L,
    val group: String = "default",
    @SerialName("aff_code") val affCode: String = "",
    @SerialName("aff_count") val affCount: Long = 0L,
    @SerialName("aff_quota") val affQuota: Long = 0L,
    @SerialName("aff_history_quota") val affHistoryQuota: Long = 0L,
    @SerialName("inviter_id") val inviterId: Long = 0L,
    @SerialName("has_password") val hasPassword: Boolean = true,
) {
    val effectiveName: String
        get() = displayName.ifBlank { username }

    val initial: String
        get() = effectiveName.firstOrNull()?.uppercase() ?: "?"

    val isAdmin: Boolean
        get() = role >= 10

    val isRoot: Boolean
        get() = role >= 100

    val roleLabel: String
        get() = userRoleLabel(role)
}

fun userRoleLabel(role: Int): String = when {
    role >= 100 -> "超级管理员"
    role >= 10 -> "管理员"
    role >= 1 -> "普通用户"
    else -> "访客"
}

@Serializable
data class AdminUser(
    val id: Long = 0L,
    val username: String = "",
    @SerialName("display_name") val displayName: String = "",
    val role: Int = 1,
    val status: Int = 1,
    val email: String = "",
    val quota: Long = 0L,
    @SerialName("used_quota") val usedQuota: Long = 0L,
    @SerialName("request_count") val requestCount: Long = 0L,
    val group: String = "default",
    @SerialName("aff_code") val affCode: String = "",
    @SerialName("aff_count") val affCount: Long = 0L,
    @SerialName("aff_quota") val affQuota: Long = 0L,
    @SerialName("aff_history_quota") val affHistoryQuota: Long = 0L,
    @SerialName("inviter_id") val inviterId: Long = 0L,
    @SerialName("created_at") val createdAt: Long = 0L,
    @SerialName("last_login_at") val lastLoginAt: Long = 0L,
    val remark: String? = null,
    @SerialName("DeletedAt") val deletedAt: String? = null,
) {
    val effectiveName: String
        get() = displayName.ifBlank { username }

    val initial: String
        get() = effectiveName.firstOrNull()?.uppercase() ?: "?"

    val isDeleted: Boolean
        get() = !deletedAt.isNullOrBlank()

    val isEnabled: Boolean
        get() = status == 1 && !isDeleted

    val isDisabled: Boolean
        get() = status == 2 && !isDeleted

    val isAdmin: Boolean
        get() = role >= 10

    val isRoot: Boolean
        get() = role >= 100

    val roleLabel: String
        get() = userRoleLabel(role)
}

@Serializable
data class AdminUserPage(
    val page: Int = 1,
    @SerialName("page_size") val pageSize: Int = 20,
    val total: Long = 0L,
    val items: List<AdminUser>? = null,
) {
    val safeItems: List<AdminUser>
        get() = items.orEmpty()
}

@Serializable
data class CreateUserRequest(
    val username: String,
    val password: String,
    @SerialName("display_name") val displayName: String? = null,
    val role: Int = 1,
)

@Serializable
data class UpdateUserRequest(
    val id: Long,
    val username: String,
    @SerialName("display_name") val displayName: String,
    val group: String,
    val remark: String,
    val password: String? = null,
)

@Serializable
data class ManageUserRequest(
    val id: Long,
    val action: String,
    val mode: String? = null,
    val value: Long? = null,
)

@Serializable
data class UpdateSelfRequest(
    val username: String,
    @SerialName("display_name") val displayName: String,
)

@Serializable
data class TopupRequest(
    val key: String,
)

@Serializable
data class CheckinRecord(
    @SerialName("checkin_date") val checkinDate: String = "",
    @SerialName("quota_awarded") val quotaAwarded: Long = 0L,
)

@Serializable
data class CheckinStats(
    @SerialName("total_quota") val totalQuota: Long = 0L,
    @SerialName("total_checkins") val totalCheckins: Long = 0L,
    @SerialName("checkin_count") val checkinCount: Long = 0L,
    @SerialName("checked_in_today") val checkedInToday: Boolean = false,
    val records: List<CheckinRecord>? = null,
)

@Serializable
data class CheckinStatus(
    val enabled: Boolean = false,
    @SerialName("min_quota") val minQuota: Long = 0L,
    @SerialName("max_quota") val maxQuota: Long = 0L,
    val stats: CheckinStats? = null,
)

@Serializable
data class CheckinResult(
    @SerialName("quota_awarded") val quotaAwarded: Long = 0L,
    @SerialName("checkin_date") val checkinDate: String = "",
)

@Serializable
data class TwoFaStatus(
    val enabled: Boolean = false,
    val locked: Boolean = false,
    @SerialName("backup_codes_remaining") val backupCodesRemaining: Int? = null,
)

@Serializable
data class RevokeSessionResult(
    @SerialName("revoked_sid") val revokedSid: String = "",
    val current: Boolean = false,
)

@Serializable
data class RevokeOthersResult(
    @SerialName("revoked_count") val revokedCount: Int = 0,
)

@Serializable
data class SecurityVerifyMethods(
    val scope: String = "",
    val methods: List<VerificationMethod> = emptyList(),
    @SerialName("password_encryption_enabled") val passwordEncryptionEnabled: Boolean = false,
)

@Serializable
data class SecurityVerifyRequest(
    val method: String,
    val scope: String,
    val context: JsonObject? = null,
    val code: String? = null,
    val password: String? = null,
    @SerialName("password_encrypted") val passwordEncrypted: String? = null,
    @SerialName("encryption_key_id") val encryptionKeyId: String? = null,
)

@Serializable
data class SecurityProof(
    @SerialName("proof_token") val proofToken: String = "",
    @SerialName("expires_at") val expiresAt: Long = 0L,
    val method: String = "",
    val scope: String = "",
)
