package com.newapi.ops.ui.admin.users

import com.newapi.ops.data.GroupInfo
import com.newapi.ops.data.model.AdminUser
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.util.displayAmountToQuotaOrNull

enum class QuotaAdjustMode(val apiKey: String, val label: String) {
    Add("add", "增加"),
    Subtract("subtract", "扣减"),
    Override("override", "覆盖"),
}

/**
 * 用户详情页当前打开的弹层（含草稿、提交态与错误），由 ViewModel 持有，同一时间最多一个。
 * 配置变更、安全验证取消或提交报错后都保留原草稿，避免多个弹层共用一个提交状态。
 */
sealed interface UserDetailSheet {
    val isSubmitting: Boolean

    data class AdjustQuota(
        val mode: QuotaAdjustMode = QuotaAdjustMode.Add,
        val amountText: String = "",
        override val isSubmitting: Boolean = false,
        val error: String? = null,
    ) : UserDetailSheet {
        fun resolveQuota(status: SiteStatus?): Pair<Long?, String?> {
            val parsed = amountText.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
            if (parsed == null || parsed < 0.0) return null to "请输入有效的非负金额"
            val quota = displayAmountToQuotaOrNull(parsed, status)
                ?: return null to "金额过大，请调小后再试"
            if (mode != QuotaAdjustMode.Override && quota <= 0L) return null to "增减金额必须大于 0"
            return quota to null
        }
    }

    data class ChangeGroup(
        override val isSubmitting: Boolean = false,
    ) : UserDetailSheet

    data class EditProfile(
        val displayName: String,
        val remark: String,
        val newPassword: String = "",
        override val isSubmitting: Boolean = false,
        val error: String? = null,
        /** 安全验证弹层露面后暂时隐藏，避免验证完成瞬间闪回表单；取消验证或保存失败时带原草稿恢复展示。 */
        val hidden: Boolean = false,
    ) : UserDetailSheet {
        fun validateError(): String? =
            if (newPassword.isNotEmpty() && newPassword.length < 8) "新密码至少需要 8 位" else null

        fun hiddenForVerify(): EditProfile = copy(hidden = true)

        fun restoredAfterVerifyCancel(): EditProfile = copy(isSubmitting = false, hidden = false)

        fun failed(message: String): EditProfile = copy(isSubmitting = false, hidden = false, error = message)
    }
}

/** 需要安全验证的操作。验证通过后由 ViewModel 带着凭证执行。 */
sealed interface UserVerifyRequest {
    data class Manage(val action: String, val title: String, val subtitle: String) : UserVerifyRequest
    data class Delete(val username: String) : UserVerifyRequest
    data class UpdatePassword(
        val displayName: String,
        val remark: String,
        val password: String,
    ) : UserVerifyRequest
}

data class UserDetailState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isBusy: Boolean = false,
    val error: String? = null,
    val user: AdminUser? = null,
    val groups: List<GroupInfo> = emptyList(),
    /** 当前打开的弹层（调额度、改分组、编辑资料），null 表示未打开。 */
    val activeSheet: UserDetailSheet? = null,
    /** 用户已删除：界面提示这条文案并返回上一页。 */
    val deletedMessage: String? = null,
    val message: UiMessage? = null,
)
