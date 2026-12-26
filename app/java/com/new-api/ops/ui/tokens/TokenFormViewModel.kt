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
import com.newapi.ops.data.model.TokenAutoGroupsResponse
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
import java.util.concurrent.TimeUnit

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

class TokenFormViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
    private val tokenId: Long?,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis

    private val _state = MutableStateFlow(TokenFormState(isEdit = tokenId != null))
    val state: StateFlow<TokenFormState> = _state.asStateFlow()

    val statuses = container.statuses

    init {
        loadInitial()
    }


    private fun currentSiteStatus(): SiteStatus? =
        siteId.takeIf { it.isNotBlank() }?.let { container.statusFor(it) }

    private suspend fun loadOptions() = coroutineScope {
        val groups = async { runSuspendCatching { apis.tokenApi.getSelfGroups() }.getOrNull() }
        val models = async { runSuspendCatching { apis.tokenApi.getUserModels() }.getOrNull() }
        val auto = async { runSuspendCatching { apis.tokenApi.getAutoGroups() }.getOrNull() }
        TokenOptions(groups.await(), models.await(), auto.await())
    }

    fun retryOptions() {
        if (_state.value.retryingOptions || _state.value.isSaving) return
        viewModelScope.launch {
            _state.update { it.copy(retryingOptions = true) }
            val options = loadOptions()
            _state.update { it.withOptions(options) }
        }
    }

    fun loadInitial() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            try {
                val siteStatus = currentSiteStatus()
                val (existing, options) = coroutineScope {
                    val token = async { tokenId?.let { apis.tokenApi.getById(it) } }
                    val options = loadOptions()
                    token.await() to options
                }
                val groups = options.groups.orEmpty()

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

                _state.update {
                    it.copy(
                        isLoading = false,
                        error = null,
                        existingToken = existing,
                        draft = draft,
                        initialDraft = draft,
                        advancedExpanded = hasAdvanced,
                    ).withOptions(options)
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
            it.copy(
                draft = it.draft.copy(quotaPreset = preset),
                quotaError = null,
            )
        }
    }

    fun updateCustomQuota(value: String) {
        _state.update {
            it.copy(
                draft = it.draft.copy(customQuotaText = value),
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

    fun setModelsSelected(models: List<String>, selected: Boolean) {
        if (models.isEmpty()) return
        _state.update { st ->
            val current = st.draft.selectedModels
            val next = if (selected) {
                current + models.filter { it !in current }.distinct()
            } else {
                val removing = models.toSet()
                current.filter { it !in removing }
            }
            if (next == current) st else st.copy(draft = st.draft.copy(selectedModels = next))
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

        // 原始展示值可能经过舍入。切回初始输入时直接使用原值，不做有损的反向换算。
        val existing = st.existingToken
        val unlimited = draft.quotaPreset == QuotaPreset.Unlimited
        val remainQuota = if (unlimited) {
            0L
        } else if (existing != null && draft.quotaPreset == st.initialDraft.quotaPreset &&
            draft.customQuotaText.trim() == st.initialDraft.customQuotaText
        ) {
            existing.remainQuota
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
            if (!allowZero && quota == 0L) {
                _state.update { it.copy(quotaError = "额度换算后为 0，请调大后再试", validationTick = it.validationTick + 1) }
                return
            }
            quota
        }
        // PUT 总会写额度。切回原额度（包括等值的预设或不同写法）也要重新 GET，避免加回已消费值。
        // GET 与 PUT 间的竞争窗口仍需服务端支持部分更新才能消除。
        val keepOriginalQuota = existing != null && unlimited == existing.unlimitedQuota &&
            (unlimited || remainQuota == existing.remainQuota)

        val nowSec = System.currentTimeMillis() / 1000L
        val expiredTime: Long = when (val preset = draft.expiryPreset) {
            ExpiryPreset.Keep -> st.existingToken?.expiredTime ?: -1L
            ExpiryPreset.Never -> -1L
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
            else -> nowSec + TimeUnit.DAYS.toSeconds(preset.days)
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
                    val fixedExpired = old?.isExpired == true && (expiredTime == -1L || expiredTime > nowSec)
                    val fixedExhausted = old?.isExhausted == true && (sent.unlimitedQuota || sent.remainQuota > 0L)
                    val enableFailed = (fixedExpired || fixedExhausted) && runSuspendCatching {
                        apis.tokenApi.setStatus(tokenId, Token.STATUS_ENABLED)
                    }.getOrNull()?.isEnabled != true
                    session.notifyTokensChanged()
                    _state.update {
                        it.copy(
                            isSaving = false,
                            initialDraft = draft,
                            savedMessage = if (enableFailed) "令牌配置已保存，但重新启用失败，请稍后重试" else "已保存「$name」",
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
        private val IPV4_OCTET = Regex("0|[1-9][0-9]{0,2}")
        private val IPV6_GROUP = Regex("[0-9a-fA-F]{1,4}")

        private fun isValidIpv4(host: String): Boolean {
            val octets = host.split('.')
            return octets.size == 4 && octets.all { IPV4_OCTET.matches(it) && it.toInt() <= 255 }
        }

        // 只解析地址字面量，不做 DNS 查询。IPv6 末尾的点分 IPv4 占两个 16 位分组。
        private fun isValidIpv6(host: String): Boolean {
            val address = if ('.' in host) {
                if (!isValidIpv4(host.substringAfterLast(':'))) return false
                host.substringBeforeLast(':') + ":0:0"
            } else {
                host
            }
            val halves = address.split("::")
            if (halves.size > 2) return false
            val groups = halves.filter { it.isNotEmpty() }.flatMap { it.split(':') }
            val validSize = if (halves.size == 2) groups.size < 8 else groups.size == 8
            return validSize && groups.all { IPV6_GROUP.matches(it) }
        }

        private fun isValidIpOrCidr(entry: String): Boolean {
            val host = entry.substringBefore('/')
            if (host.length !in 2..45) return false
            val ipv6 = ':' in host
            if ('/' in entry) {
                val prefix = entry.substringAfter('/')
                val max = if (ipv6) 128 else 32
                if (prefix.length !in 1..3 || prefix.any { it !in '0'..'9' } || prefix.toInt() > max) return false
            }
            return if (ipv6) isValidIpv6(host) else isValidIpv4(host)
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

private data class TokenOptions(
    val groups: List<UserGroupOption>?,
    val models: List<String>?,
    val auto: TokenAutoGroupsResponse?,
)

private fun TokenFormState.withOptions(options: TokenOptions): TokenFormState {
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
