package com.newapi.ops.ui.tokens

import com.newapi.ops.data.model.Token
import com.newapi.ops.data.model.TokenAutoGroupsResponse
import com.newapi.ops.data.model.UserGroupOption
import com.newapi.ops.ui.common.UiMessage
import java.time.LocalDate

enum class QuotaPreset(val label: String, val amount: Double?) {
    Unlimited("无限", null),
    Small("5", 5.0),
    Medium("20", 20.0),
    Large("100", 100.0),
    Custom("自定义", null),
}

enum class ExpiryPreset(val label: String, val days: Long = 0L) {
    Keep("保持当前"),
    Never("永不过期"),
    OneDay(1L),
    SevenDays(7L),
    ThirtyDays(30L),
    Custom("自定义");

    constructor(days: Long) : this("$days 天", days)
}

data class TokenFormDraft(
    val name: String = "",
    val quotaPreset: QuotaPreset = QuotaPreset.Unlimited,
    val customQuotaText: String = "",
    val expiryPreset: ExpiryPreset = ExpiryPreset.Never,
    val customExpiryDate: LocalDate? = null,
    val group: String = "default",
    val crossGroupRetry: Boolean = false,
    val selectedAutoGroups: List<String> = emptyList(),
    val selectedModels: List<String> = emptyList(),
    val allowIps: String = "",
    val allowUserQuotaQuery: Boolean = true,
)

data class CreatedTokenResult(
    val id: Long?,
    val name: String,
    val fullKey: String?,
    val unlimitedQuota: Boolean,
    val remainQuota: Long,
    val expiredTime: Long,
)

data class TokenFormState(
    val isEdit: Boolean = false,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val error: String? = null,
    val existingToken: Token? = null,
    val draft: TokenFormDraft = TokenFormDraft(),
    val initialDraft: TokenFormDraft = TokenFormDraft(),
    val advancedExpanded: Boolean = false,
    val groupOptions: List<UserGroupOption> = emptyList(),
    val autoGroupCandidates: List<String> = emptyList(),
    val autoGroupMaxCount: Int = 0,
    val availableModels: List<String> = emptyList(),
    val optionsError: String? = null,
    val retryingOptions: Boolean = false,
    val nameError: String? = null,
    val quotaError: String? = null,
    val expiryError: String? = null,
    val allowIpsError: String? = null,
    /** 每次校验失败加一，界面据此把出错字段滚进视口并聚焦。 */
    val validationTick: Int = 0,
    val savedMessage: String? = null,
    val createdResult: CreatedTokenResult? = null,
    val message: UiMessage? = null,
) {
    val hasUnsavedChanges: Boolean
        get() = createdResult == null && draft != initialDraft
}

internal data class TokenOptions(
    val groups: List<UserGroupOption>?,
    val models: List<String>?,
    val auto: TokenAutoGroupsResponse?,
)

internal fun TokenFormState.withOptions(options: TokenOptions): TokenFormState {
    val failed = buildList {
        if (options.groups == null) add("分组")
        if (options.models == null) add("模型")
        if (options.auto == null) add("自动分组")
    }
    val groups = options.groups ?: groupOptions
    return copy(
        groupOptions = if ((isEdit || groups.isNotEmpty()) && draft.group.isNotBlank() && groups.none { it.name == draft.group }) {
            groups + UserGroupOption(name = draft.group)
        } else groups,
        autoGroupCandidates = (options.auto?.groups ?: autoGroupCandidates).union(draft.selectedAutoGroups).toList(),
        autoGroupMaxCount = options.auto?.maxCount ?: autoGroupMaxCount,
        availableModels = ((options.models ?: availableModels) + draft.selectedModels).distinct().sorted(),
        optionsError = if (failed.isEmpty()) null else failed.joinToString("、") + "选项加载失败",
        retryingOptions = false,
    )
}
