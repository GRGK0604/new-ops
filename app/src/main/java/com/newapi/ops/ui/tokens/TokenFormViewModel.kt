package com.newapi.ops.ui.tokens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.data.model.Token
import com.newapi.ops.data.model.TokenSaveRequest
import com.newapi.ops.data.model.UserGroupOption
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.util.isTokensQuotaDisplay
import com.newapi.ops.util.displayAmountToQuotaOrNull
import com.newapi.ops.util.quotaDisplayValue
import com.newapi.ops.util.runSuspendCatching
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

enum class QuotaPreset(val label: String, val amount: Double?) {
    Unlimited("无限", null),
    Small("5", 5.0),
    Medium("20", 20.0),
    Large("100", 100.0),
    Custom("自定义", null),
}

enum class ExpiryPreset(val label: String, val days: Long?) {
    Keep("保持当前", null),
    Never("永不过期", -1L),
    OneDay("1 天", 1L),
    SevenDays("7 天", 7L),
    ThirtyDays("30 天", 30L),
    Custom("自定义", null),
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
    val quotaEdited: Boolean = false,
    val advancedExpanded: Boolean = false,
    val groupOptions: List<UserGroupOption> = emptyList(),
    val autoGroupCandidates: List<String> = emptyList(),
    val autoGroupMaxCount: Int = 0,
    val availableModels: List<String> = emptyList(),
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

class TokenFormViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
    private val tokenId: Long?,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis

    private val _state = MutableStateFlow(TokenFormState(isEdit = tokenId != null))
    val state: StateFlow<TokenFormState> = _state.asStateFlow()

    val currentSite = container.siteStore.siteFlow(siteId, viewModelScope)
    val statuses = container.statuses

    init {
        loadInitial()
    }


    private fun currentSiteStatus(): SiteStatus? =
        siteId.takeIf { it.isNotBlank() }?.let { container.statusFor(it) }

    fun loadInitial() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            try {
                val siteStatus = currentSiteStatus()
                val loaded = coroutineScope {
                    val tokenDef = async { tokenId?.let { apis.tokenApi.getById(it) } }
                    val groupsDef = async { runSuspendCatching { apis.tokenApi.getSelfGroups() }.getOrDefault(emptyList()) }
                    val modelsDef = async { runSuspendCatching { apis.tokenApi.getUserModels() }.getOrDefault(emptyList()) }
                    val autoDef = async { runSuspendCatching { apis.tokenApi.getAutoGroups() }.getOrNull() }
                    Quad(tokenDef.await(), groupsDef.await(), modelsDef.await(), autoDef.await())
                }

                val existing = loaded.first
                val groups = loaded.second
                val models = loaded.third
                val autoInfo = loaded.fourth

                val defaultGroup = when {
                    existing != null && existing.group.isNotBlank() -> existing.group
                    groups.any { it.name == "default" } -> "default"
                    groups.isNotEmpty() -> groups.first().name
                    else -> "default"
                }

                val draft = if (existing != null) {
                    val (qPreset, qText) = if (existing.unlimitedQuota) {
                        QuotaPreset.Unlimited to ""
                    } else {
                        val disp = quotaDisplayValue(existing.remainQuota.coerceAtLeast(0L), siteStatus)
                        val formatted = if (isTokensDisplay(siteStatus)) {
                            existing.remainQuota.coerceAtLeast(0L).toString()
                        } else {
                            String.format(Locale.US, "%.6f", disp).trimEnd('0').trimEnd('.')
                        }
                        QuotaPreset.Custom to formatted
                    }
                    val ePreset = if (existing.expiredTime > 0L) ExpiryPreset.Keep else ExpiryPreset.Never
                    TokenFormDraft(
                        name = existing.name,
                        quotaPreset = qPreset,
                        customQuotaText = qText,
                        expiryPreset = ePreset,
                        customExpiryDate = existing.expiredTime.takeIf { it > 0L }?.let {
                            Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault()).toLocalDate()
                        },
                        group = defaultGroup,
                        crossGroupRetry = existing.crossGroupRetry,
                        selectedAutoGroups = existing.autoGroups.orEmpty(),
                        selectedModels = existing.modelList,
                        allowIps = existing.allowIps.orEmpty(),
                        allowUserQuotaQuery = existing.allowUserQuotaQuery,
                    )
                } else {
                    TokenFormDraft(group = defaultGroup)
                }

                val hasAdvanced = existing != null && (
                    existing.modelList.isNotEmpty() ||
                        existing.allowIpList.isNotEmpty() ||
                        existing.group != "default" ||
                        !existing.allowUserQuotaQuery
                    )

                val mergedGroups = if (existing != null && existing.group.isNotBlank() && groups.none { it.name == existing.group }) {
                    groups + UserGroupOption(name = existing.group)
                } else {
                    groups
                }

                val mergedModels = (models + draft.selectedModels).distinct().sorted()

                _state.update {
                    it.copy(
                        isLoading = false,
                        error = null,
                        existingToken = existing,
                        draft = draft,
                        initialDraft = draft,
                        quotaEdited = false,
                        advancedExpanded = hasAdvanced,
                        groupOptions = mergedGroups,
                        autoGroupCandidates = autoInfo?.groups.orEmpty(),
                        autoGroupMaxCount = autoInfo?.maxCount ?: 0,
                        availableModels = mergedModels,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(isLoading = false, error = e.message ?: "加载令牌配置失败") }
            }
        }
    }

    fun updateName(value: String) {
        _state.update {
            it.copy(
                draft = it.draft.copy(name = value.take(50)),
                nameError = null,
            )
        }
    }

    fun selectQuotaPreset(preset: QuotaPreset) {
        _state.update {
            val changed = preset != it.draft.quotaPreset
            it.copy(
                draft = it.draft.copy(quotaPreset = preset),
                quotaEdited = it.quotaEdited || changed,
                quotaError = null,
            )
        }
    }

    fun updateCustomQuota(value: String) {
        _state.update {
            val changed = value != it.draft.customQuotaText
            it.copy(
                draft = it.draft.copy(customQuotaText = value),
                quotaEdited = it.quotaEdited || changed,
                quotaError = null,
            )
        }
    }

    fun selectExpiryPreset(preset: ExpiryPreset) {
        _state.update {
            it.copy(
                draft = it.draft.copy(expiryPreset = preset),
                expiryError = null,
            )
        }
    }

    fun setCustomExpiryDate(date: LocalDate) {
        _state.update {
            it.copy(
                draft = it.draft.copy(
                    expiryPreset = ExpiryPreset.Custom,
                    customExpiryDate = date,
                ),
                expiryError = null,
            )
        }
    }

    fun toggleAdvanced() {
        _state.update { it.copy(advancedExpanded = !it.advancedExpanded) }
    }

    fun setAdvancedExpanded(expanded: Boolean) {
        _state.update { it.copy(advancedExpanded = expanded) }
    }

    fun selectGroup(group: String) {
        _state.update {
            it.copy(
                draft = it.draft.copy(group = group),
            )
        }
    }

    fun setCrossGroupRetry(enabled: Boolean) {
        _state.update { it.copy(draft = it.draft.copy(crossGroupRetry = enabled)) }
    }

    fun toggleAutoGroup(group: String) {
        _state.update { st ->
            val current = st.draft.selectedAutoGroups
            val next = if (group in current) {
                current - group
            } else {
                val max = st.autoGroupMaxCount
                if (max > 0 && current.size >= max) {
                    return@update st.copy(message = UiMessage("最多选择 $max 个自动分组"))
                }
                current + group
            }
            st.copy(draft = st.draft.copy(selectedAutoGroups = next))
        }
    }

    fun toggleModel(model: String) {
        _state.update { st ->
            val current = st.draft.selectedModels
            val next = if (model in current) current - model else current + model
            st.copy(draft = st.draft.copy(selectedModels = next))
        }
    }

    fun clearModels() {
        _state.update { it.copy(draft = it.draft.copy(selectedModels = emptyList())) }
    }

    fun updateAllowIps(value: String) {
        _state.update { it.copy(draft = it.draft.copy(allowIps = value), allowIpsError = null) }
    }

    fun setAllowUserQuotaQuery(enabled: Boolean) {
        _state.update { it.copy(draft = it.draft.copy(allowUserQuotaQuery = enabled)) }
    }

    fun clearMessage(id: Long) {
        _state.update { if (it.message?.id == id) it.copy(message = null) else it }
    }

    fun save() {
        val st = _state.value
        if (st.isSaving) return
        val draft = st.draft
        val siteStatus = currentSiteStatus()

        val name = draft.name.trim()
        if (name.isEmpty()) {
            _state.update { it.copy(nameError = "请输入令牌名称", validationTick = it.validationTick + 1) }
            return
        }

        // 服务端的 PUT /api/token/ 总会写 remain_quota。额度没被编辑时，提交前重新 GET 一次，
        // 用最新的 remain_quota 和 unlimited 发送，避免把打开页面后已消费的额度加回去。
        // 最后一次 GET 与 PUT 之间仍有极短的竞争窗口，彻底消除需要服务端支持部分更新。
        val existing = st.existingToken
        val keepOriginalQuota = st.isEdit && existing != null && !st.quotaEdited
        val unlimited = if (keepOriginalQuota) existing.unlimitedQuota else draft.quotaPreset == QuotaPreset.Unlimited
        val remainQuota: Long = if (keepOriginalQuota) {
            existing.remainQuota
        } else if (unlimited) {
            0L
        } else {
            val amount = when (draft.quotaPreset) {
                QuotaPreset.Custom -> draft.customQuotaText.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
                else -> presetDisplayAmount(draft.quotaPreset, siteStatus)
            }
            val allowZero = st.isEdit
            if (amount == null || amount < 0.0 || (!allowZero && amount == 0.0)) {
                _state.update {
                    it.copy(
                        quotaError = if (allowZero) "请填写不小于 0 的额度" else "请填写大于 0 的额度",
                        validationTick = it.validationTick + 1,
                    )
                }
                return
            }
            // 边界检查：换算越界（数值过大）时拒绝提交，不让取整饱和成一个意外的额度。
            val quota = displayAmountToQuota(amount, siteStatus)
            if (quota == null) {
                _state.update { it.copy(quotaError = "额度过大，请调小后再试", validationTick = it.validationTick + 1) }
                return
            }
            quota
        }

        val nowSec = System.currentTimeMillis() / 1000L
        val expiredTime: Long = when (draft.expiryPreset) {
            ExpiryPreset.Keep -> st.existingToken?.expiredTime ?: -1L
            ExpiryPreset.Never -> -1L
            ExpiryPreset.OneDay -> nowSec + 86_400L
            ExpiryPreset.SevenDays -> nowSec + 7L * 86_400L
            ExpiryPreset.ThirtyDays -> nowSec + 30L * 86_400L
            ExpiryPreset.Custom -> {
                val date = draft.customExpiryDate
                if (date == null) {
                    _state.update { it.copy(expiryError = "请选择到期日期", validationTick = it.validationTick + 1) }
                    return
                }
                val endOfDay = date.atTime(23, 59, 59)
                    .atZone(ZoneId.systemDefault())
                    .toEpochSecond()
                if (endOfDay <= nowSec) {
                    _state.update { it.copy(expiryError = "到期日期需要晚于今天", validationTick = it.validationTick + 1) }
                    return
                }
                endOfDay
            }
        }

        val models = draft.selectedModels.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val ipLines = draft.allowIps
            .lines()
            .map { it.trim().trimEnd(',') }
            .filter { it.isNotEmpty() }
        for ((idx, ipLine) in ipLines.withIndex()) {
            if (!isValidIpOrCidr(ipLine)) {
                val msg = "第 ${idx + 1} 行不是有效的 IP 或 CIDR"
                _state.update {
                    it.copy(
                        allowIpsError = msg,
                        validationTick = it.validationTick + 1,
                        message = UiMessage(msg),
                    )
                }
                return
            }
        }
        val cleanedIps = ipLines.joinToString("\n")
        val isAutoGroup = draft.group == "auto"

        val request = TokenSaveRequest(
            id = tokenId,
            name = name,
            expiredTime = expiredTime,
            remainQuota = remainQuota,
            unlimitedQuota = unlimited,
            modelLimitsEnabled = models.isNotEmpty(),
            modelLimits = models.joinToString(","),
            allowIps = cleanedIps,
            group = draft.group,
            crossGroupRetry = isAutoGroup && draft.crossGroupRetry,
            autoGroups = if (isAutoGroup) draft.selectedAutoGroups else null,
            allowUserQuotaQuery = draft.allowUserQuotaQuery,
        )

        viewModelScope.launch {
            _state.update {
                it.copy(
                    isSaving = true,
                    nameError = null,
                    quotaError = null,
                    expiryError = null,
                    allowIpsError = null,
                )
            }
            try {
                if (st.isEdit && tokenId != null) {
                    val sent = if (keepOriginalQuota) {
                        val latest = apis.tokenApi.getById(tokenId)
                        request.copy(remainQuota = latest.remainQuota, unlimitedQuota = latest.unlimitedQuota)
                    } else {
                        request
                    }
                    apis.tokenApi.update(sent)
                    val old = st.existingToken
                    if (old != null) {
                        val fixedExpired = old.isExpired && (expiredTime == -1L || expiredTime > nowSec)
                        val fixedExhausted = old.isExhausted && (sent.unlimitedQuota || sent.remainQuota > 0L)
                        if (fixedExpired || fixedExhausted) {
                            runSuspendCatching { apis.tokenApi.setStatus(tokenId, Token.STATUS_ENABLED) }
                        }
                    }
                    session.notifyTokensChanged()
                    _state.update {
                        it.copy(
                            isSaving = false,
                            initialDraft = draft,
                            quotaEdited = false,
                            savedMessage = "已保存「$name」",
                        )
                    }
                } else {
                    val beforeIds: Set<Long>? = runSuspendCatching {
                        apis.tokenApi.list(page = 1, pageSize = 30).items.map { it.id }.toSet()
                    }.getOrNull()

                    apis.tokenApi.create(request)

                    val created = if (beforeIds != null) {
                        val afterItems = runSuspendCatching {
                            apis.tokenApi.list(page = 1, pageSize = 30).items
                        }.getOrNull()
                        val newItems = afterItems?.filter { it.id !in beforeIds }.orEmpty()
                        if (newItems.size == 1 && newItems[0].name == name) newItems[0] else null
                    } else {
                        null
                    }

                    val revealedKey = created?.let {
                        runSuspendCatching { apis.tokenApi.revealKey(it.id) }.getOrNull()
                            ?.takeIf { k -> k.isNotBlank() }
                    }

                    session.notifyTokensChanged(highlightTokenId = created?.id)
                    _state.update {
                        it.copy(
                            isSaving = false,
                            initialDraft = draft,
                            createdResult = CreatedTokenResult(
                                id = created?.id,
                                name = name,
                                fullKey = revealedKey,
                                unlimitedQuota = unlimited,
                                remainQuota = remainQuota,
                                expiredTime = expiredTime,
                            ),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isSaving = false,
                        message = UiMessage(shortenServerMessage(e.message ?: "保存令牌失败")),
                    )
                }
            }
        }
    }

    companion object {
        private val IPV4_PART = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})(/(\\d{1,2}))?$")
        private val IPV6_CHARS = Regex("^[0-9a-fA-F:]+(/(\\d{1,3}))?$")

        private fun isValidIpOrCidr(entry: String): Boolean {
            val v4 = IPV4_PART.matchEntire(entry)
            if (v4 != null) {
                val octetsOk = (1..4).all { (v4.groupValues[it].toIntOrNull() ?: -1) in 0..255 }
                val prefixStr = v4.groupValues[6]
                val prefixOk = prefixStr.isEmpty() || (prefixStr.toIntOrNull() ?: -1) in 0..32
                return octetsOk && prefixOk
            }
            val v6 = IPV6_CHARS.matchEntire(entry) ?: return false
            val host = entry.substringBefore('/')
            if (':' !in host) return false
            val prefixStr = v6.groupValues[2]
            return prefixStr.isEmpty() || (prefixStr.toIntOrNull() ?: -1) in 0..128
        }

        fun isTokensDisplay(status: SiteStatus?): Boolean = isTokensQuotaDisplay(status)

        fun presetDisplayAmount(preset: QuotaPreset, status: SiteStatus?): Double? {
            val base = preset.amount ?: return null
            return if (isTokensDisplay(status)) base * 100_000.0 else base
        }

        /** 令牌额度不能为负；换算失败（非有限数或越界）返回 null。换算本身走公共的 [displayAmountToQuotaOrNull]。 */
        fun displayAmountToQuota(displayAmount: Double, status: SiteStatus?): Long? =
            displayAmountToQuotaOrNull(displayAmount, status)?.coerceAtLeast(0L)

        fun factory(container: AppContainer, session: SiteSession, tokenId: Long?): ViewModelProvider.Factory = viewModelFactory {
            initializer { TokenFormViewModel(container, session, tokenId) }
        }
    }
}

private data class Quad<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
)
