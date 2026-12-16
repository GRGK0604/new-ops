package com.newapi.ops.ui.admin.pricing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.ApiException
import com.newapi.ops.data.PartialSaveException
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.state.ReadGeneration
import com.newapi.ops.util.formatPriceNumber
import com.newapi.ops.util.modelRatioToUsdPerMillion
import com.newapi.ops.util.runSuspendCatching
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

enum class PricingFilter(val label: String) {
    All("全部"),
    Unset("未设置"),
    Ratio("按倍率"),
    PerCall("按次"),
}

enum class ModelVendorGroup(val title: String) {
    Anthropic("Anthropic"),
    OpenAI("OpenAI"),
    Google("Google"),
    DeepSeek("DeepSeek"),
    Domestic("国内厂商"),
    Other("其他"),
}

data class ModelPricingItem(
    val name: String,
    val vendor: ModelVendorGroup,
    val modelRatio: Double?,
    val completionRatio: Double?,
    val modelPrice: Double?,
    val isEnabledInChannel: Boolean,
    val subtitleText: String,
    val trailingPrimaryText: String,
    val trailingSecondaryText: String?,
) {
    val isPerCall: Boolean
        get() = modelPrice != null

    val isUnset: Boolean
        get() = modelRatio == null && modelPrice == null
}

data class PricingSection(
    val key: String,
    val title: String,
    val alert: Boolean,
    val items: List<ModelPricingItem>,
)

data class ModelPricingState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val editSheet: SheetSubmitState = SheetSubmitState(),
    val error: String? = null,
    val enabledModels: Set<String> = emptySet(),
    /** 无法解析的价格选项键。非空时禁止保存，避免用空表覆盖服务端配置。 */
    val corruptKeys: List<String> = emptyList(),
    val allItems: List<ModelPricingItem> = emptyList(),
    val sections: List<PricingSection> = emptyList(),
    val query: String = "",
    val isSearching: Boolean = false,
    val filter: PricingFilter = PricingFilter.All,
    val message: UiMessage? = null,
) {
    val isSaving: Boolean
        get() = editSheet.isSubmitting
}

class ModelPricingViewModel(
    private val json: Json,
    private val operations: PricingOperations,
    /** 解码与投影的计算线程；测试里换成受控 dispatcher 才能确定性地推进时序。 */
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val _state = MutableStateFlow(ModelPricingState())
    val state: StateFlow<ModelPricingState> = _state.asStateFlow()

    private val reads = ReadGeneration()

    /** 在途的整页读取；新的读或写开始时取消它，旧结果不再有机会回填。 */
    private var loadJob: Job? = null

    /** 同步生效的保存闸门：连点只提交一次，保存期间也不并发读回旧值。 */
    private var saveInFlight = false

    init {
        load(showSkeleton = true)
    }

    fun refresh() {
        // 保存（含部分保存后的权威重读）结束前不并发读回旧值，结束后用户再刷新。
        if (saveInFlight) return
        load(showSkeleton = false)
    }

    fun setSearching(open: Boolean) {
        if (!open && _state.value.query.isNotEmpty()) {
            _state.update { cur ->
                val secs = buildSections(cur.allItems, "", cur.filter)
                cur.copy(isSearching = false, query = "", sections = secs)
            }
        } else {
            _state.update { it.copy(isSearching = open) }
        }
    }

    fun updateQuery(q: String) {
        _state.update { cur ->
            val secs = buildSections(cur.allItems, q, cur.filter)
            cur.copy(query = q, sections = secs)
        }
    }

    fun setFilter(filter: PricingFilter) {
        if (_state.value.filter == filter) return
        _state.update { cur ->
            val secs = buildSections(cur.allItems, cur.query, filter)
            cur.copy(filter = filter, sections = secs)
        }
    }

    private fun load(showSkeleton: Boolean) {
        val token = reads.startRead()
        loadJob?.cancel()
        loadJob = viewModelScope.launch { performLoad(token, showSkeleton) }
    }

    /**
     * 整页读取本身。结果只在这代读仍是最新时写回：期间开始过写或有更新的读，
     * 这份结果都可能早于服务端的修改，直接丢弃；也不清 loading，那份加载态已归新的请求。
     */
    private suspend fun performLoad(token: Long, showSkeleton: Boolean) {
        _state.update {
            it.copy(
                isLoading = showSkeleton && it.allItems.isEmpty(),
                isRefreshing = !showSkeleton,
                error = if (showSkeleton) null else it.error,
            )
        }
        try {
            val curSnapshot = _state.value
            val prep = coroutineScope {
                val optionsDef = async { operations.getOptionsMap() }
                val enabledDef = async {
                    runSuspendCatching { operations.getEnabledModels() }.getOrDefault(emptyList())
                }
                val options = optionsDef.await()
                val enabled = enabledDef.await().map { it.trim() }.filter { it.isNotEmpty() }.toSet()

                withContext(computeDispatcher) {
                    val tables = decodePricingTables(json, options)
                    val items = buildItems(tables.ratios, tables.completions, tables.prices, enabled)
                    LoadPrep(
                        tables = tables,
                        enabled = enabled,
                        items = items,
                        sections = buildSections(items, curSnapshot.query, curSnapshot.filter),
                    )
                }
            }
            if (!reads.isCurrent(token)) return
            val corruptChanged = prep.tables.corruptKeys != curSnapshot.corruptKeys
            _state.update { st ->
                val sections = if (st.query == curSnapshot.query && st.filter == curSnapshot.filter) {
                    prep.sections
                } else {
                    buildSections(prep.items, st.query, st.filter)
                }
                st.copy(
                    isLoading = false,
                    isRefreshing = false,
                    error = null,
                    enabledModels = prep.enabled,
                    corruptKeys = prep.tables.corruptKeys,
                    allItems = prep.items,
                    sections = sections,
                    message = if (corruptChanged && prep.tables.corruptKeys.isNotEmpty()) {
                        UiMessage(corruptPricingMessage(prep.tables.corruptKeys))
                    } else {
                        st.message
                    },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!reads.isCurrent(token)) return
            val msg = shortenServerMessage(e.message ?: "加载模型定价失败")
            _state.update {
                it.copy(
                    isLoading = false,
                    isRefreshing = false,
                    error = if (it.allItems.isEmpty()) msg else null,
                    message = if (it.allItems.isNotEmpty()) UiMessage(msg) else null,
                )
            }
        }
    }

    /**
     * 写操作开始与完成时的同步收口：作废在途旧读并取消它们的请求，同时收回它们留下的加载态。
     * 服务端被改过之后，之前发出的读不能再把旧值画回来。
     */
    private fun beginWrite() {
        reads.invalidate()
        loadJob?.cancel()
        loadJob = null
        _state.update { it.copy(isLoading = false, isRefreshing = false) }
    }

    fun saveModelPricing(
        modelName: String,
        perCall: Boolean,
        modelRatio: Double?,
        completionRatio: Double?,
        modelPrice: Double?,
    ) {
        val name = modelName.trim()
        if (name.isEmpty() || saveInFlight) return
        // 闸门在提交前同步生效：连点只会有一次请求，也挡住保存期间并发的整页刷新。
        saveInFlight = true
        beginWrite()
        _state.update { it.copy(editSheet = it.editSheet.started()) }
        viewModelScope.launch {
            try {
                if (perCall && modelPrice == null) throw ApiException("请输入单次价格")
                if (!perCall && modelRatio == null) throw ApiException("请输入模型倍率")
                if (listOfNotNull(modelRatio, completionRatio, modelPrice).any { !it.isFinite() || it < 0.0 }) {
                    throw ApiException("价格和倍率必须为有限非负数")
                }

                // 保存前重读最新原文，只在最新的表上合并这一个模型；其他管理员在这期间改过的模型不受影响。
                val latest = decodePricingTables(json, operations.getOptionsMap())
                if (latest.corruptKeys.isNotEmpty()) {
                    _state.update { it.copy(corruptKeys = latest.corruptKeys) }
                    throw ApiException(corruptPricingMessage(latest.corruptKeys))
                }
                val next = mergeModelPricing(latest, name, perCall, modelRatio, completionRatio, modelPrice)
                val writes = PricingKeys.ALL
                    .filter { key -> next.mapFor(key) != latest.mapFor(key) }
                    .map { key ->
                        key to json.encodeToString<Map<String, Double>>(next.mapFor(key).toSortedMap().toMap())
                    }
                operations.updateOptionsInOrder(writes)
                // 服务端已经改过：此刻之前发出的读全部作废。
                beginWrite()

                val enabled = _state.value.enabledModels
                val rebuilt = withContext(computeDispatcher) {
                    buildItems(next.ratios, next.completions, next.prices, enabled)
                }
                _state.update { st ->
                    val secs = buildSections(rebuilt, st.query, st.filter)
                    st.copy(
                        corruptKeys = emptyList(),
                        allItems = rebuilt,
                        sections = secs,
                        editSheet = st.editSheet.succeeded(),
                    )
                }
                val msg = if (writes.isNotEmpty()) "已更新 $name 的定价" else "$name 的定价未变化"
                emitMessage(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PartialSaveException) {
                // 服务端已经写入了一部分：先把权威值重读回来（此时保存闸门还关着，用户重试插不进来），
                // 再说明哪些没保存。这样这次恢复读不会在用户重试之后把旧值画回去。
                performLoad(reads.startRead(), showSkeleton = false)
                _state.update { it.copy(editSheet = it.editSheet.failed(e.describe(::pricingKeyLabel))) }
            } catch (e: Exception) {
                _state.update { it.copy(editSheet = it.editSheet.failed(shortenServerMessage(e.message ?: "保存定价失败"))) }
            } finally {
                saveInFlight = false
                _state.update { it.copy(editSheet = it.editSheet.idle()) }
            }
        }
    }

    fun clearEditError() {
        _state.update { it.copy(editSheet = it.editSheet.clearedError()) }
    }

    private fun buildItems(
        ratios: Map<String, Double>,
        completions: Map<String, Double>,
        prices: Map<String, Double>,
        enabled: Set<String>,
    ): List<ModelPricingItem> {
        val allNames = (ratios.keys + completions.keys + prices.keys + enabled).toSet()
        return allNames.map { name ->
            val r = ratios[name]
            val c = completions[name]
            val p = prices[name]
            val isEnabled = name in enabled
            val unset = r == null && p == null
            val perCall = p != null

            val subtitle = when {
                unset -> "渠道已启用但未设置价格，调用可能失败"
                perCall -> if (isEnabled) "按次计费 · 渠道已启用" else "按次计费"
                else -> {
                    val rv = r ?: 0.0
                    val cv = c ?: 1.0
                    buildString {
                        append("倍率 ${formatPriceNumber(rv)} · 补全 ×${formatPriceNumber(cv)}")
                        if (isEnabled) append(" · 已启用")
                    }
                }
            }
            val (trailingPrimary, trailingSecondary) = when {
                unset -> "未设置" to "点击配置"
                perCall -> "$${formatPriceNumber(p ?: 0.0)}" to "每次调用"
                else -> {
                    val rv = r ?: 0.0
                    val cv = c ?: 1.0
                    val inputPerM = modelRatioToUsdPerMillion(rv)
                    val outputPerM = inputPerM * cv
                    "$${formatPriceNumber(inputPerM)} / $${formatPriceNumber(outputPerM)}" to null
                }
            }

            ModelPricingItem(
                name = name,
                vendor = classifyModelVendor(name),
                modelRatio = r,
                completionRatio = c,
                modelPrice = p,
                isEnabledInChannel = isEnabled,
                subtitleText = subtitle,
                trailingPrimaryText = trailingPrimary,
                trailingSecondaryText = trailingSecondary,
            )
        }.sortedWith(
            compareByDescending<ModelPricingItem> { it.isUnset }
                .thenByDescending { it.isEnabledInChannel }
                .thenBy { it.name.lowercase(Locale.US) },
        )
    }

    private fun buildSections(
        allItems: List<ModelPricingItem>,
        query: String,
        filter: PricingFilter,
    ): List<PricingSection> {
        val q = query.trim().lowercase(Locale.US)
        val filtered = allItems.filter { item ->
            val matchFilter = when (filter) {
                PricingFilter.All -> true
                PricingFilter.Unset -> item.isUnset
                PricingFilter.Ratio -> !item.isUnset && !item.isPerCall
                PricingFilter.PerCall -> item.isPerCall
            }
            matchFilter && (q.isEmpty() || q in item.name.lowercase(Locale.US))
        }
        if (filtered.isEmpty()) return emptyList()

        val out = ArrayList<PricingSection>(7)
        val unset = filtered.filter { it.isUnset }
        if (unset.isNotEmpty()) {
            out.add(
                PricingSection(
                    key = "header_unset",
                    title = "已启用但未设置价格",
                    alert = true,
                    items = unset,
                ),
            )
        }

        val pricedByVendor = filtered.filterNot { it.isUnset }.groupBy { it.vendor }
        for (vendor in ModelVendorGroup.entries) {
            val groupItems = pricedByVendor[vendor]
            if (!groupItems.isNullOrEmpty()) {
                out.add(
                    PricingSection(
                        key = "header_${vendor.name}",
                        title = vendor.title,
                        alert = false,
                        items = groupItems,
                    ),
                )
            }
        }
        return out
    }

    fun clearMessage(id: Long) {
        _state.update { cur -> if (cur.message?.id == id) cur.copy(message = null) else cur }
    }

    private fun emitMessage(text: String) {
        _state.update { it.copy(message = UiMessage(text)) }
    }

    private data class LoadPrep(
        val tables: PricingTables,
        val enabled: Set<String>,
        val items: List<ModelPricingItem>,
        val sections: List<PricingSection>,
    )

    companion object {
        private fun pricingKeyLabel(key: String): String = when (key) {
            PricingKeys.MODEL_RATIO -> "模型倍率"
            PricingKeys.COMPLETION_RATIO -> "补全倍率"
            PricingKeys.MODEL_PRICE -> "按次价格"
            else -> key
        }
        private val OPENAI_REASONING_REGEX = Regex("^o[134](?:$|[-_].*)")
        private val DOMESTIC_PREFIXES = listOf(
            "qwen", "qwq", "qvq", "wanx", "tongyi",
            "glm", "chatglm", "cogview", "cogvideo", "charglm",
            "kimi", "moonshot",
            "doubao", "ernie", "hunyuan",
            "yi-", "minimax", "abab",
            "spark", "baichuan", "step-", "internlm", "sensechat", "hailuo", "kling", "seed-",
        )

        fun classifyModelVendor(modelName: String): ModelVendorGroup {
            val lower = modelName.trim().lowercase(Locale.US)
            val base = lower.substringAfterLast('/').substringAfterLast(':')
            return when {
                base.startsWith("claude") || lower.startsWith("anthropic.") || lower.startsWith("anthropic/") ->
                    ModelVendorGroup.Anthropic
                base.startsWith("gpt-") ||
                    base.startsWith("chatgpt-") ||
                    OPENAI_REASONING_REGEX.matches(base) ||
                    base.startsWith("text-embedding-") ||
                    base.startsWith("dall-e") ||
                    base.startsWith("whisper") ||
                    base.startsWith("tts-") ||
                    base.startsWith("sora") ||
                    base.startsWith("codex") ||
                    base.startsWith("omni-moderation") ||
                    base.startsWith("text-moderation") ||
                    base.startsWith("babbage") ||
                    base.startsWith("davinci") ||
                    lower.startsWith("openai/") ->
                    ModelVendorGroup.OpenAI
                base.startsWith("gemini") ||
                    base.startsWith("gemma") ||
                    base.startsWith("palm") ||
                    base.startsWith("learnlm") ||
                    base.startsWith("imagen") ||
                    base.startsWith("veo") ||
                    base.startsWith("text-embedding-00") ||
                    lower.startsWith("google/") ->
                    ModelVendorGroup.Google
                base.startsWith("deepseek") || lower.startsWith("deepseek") ->
                    ModelVendorGroup.DeepSeek
                DOMESTIC_PREFIXES.any { base.startsWith(it) } ||
                    lower.startsWith("qwen/") ||
                    lower.startsWith("thudm/") ||
                    lower.startsWith("zhipu") ||
                    lower.startsWith("moonshotai/") ||
                    lower.startsWith("01-ai/") ||
                    lower.startsWith("tencent/") ||
                    lower.startsWith("baichuan-inc/") ||
                    lower.startsWith("minimax") ->
                    ModelVendorGroup.Domestic
                else -> ModelVendorGroup.Other
            }
        }

        /**
         * 界面只传 [container] 与 [session]：具体 API 调用在这里组装成 [PricingOperations]，
         * ViewModel 自己不持有容器或会话。
         */
        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val apis = session.apis
                ModelPricingViewModel(
                    json = container.json,
                    operations = PricingOperations(
                        getOptionsMap = { apis.optionApi.getOptionsMap() },
                        getEnabledModels = { apis.channelApi.getEnabledModels() },
                        updateOptionsInOrder = { writes -> apis.optionApi.updateOptionsInOrder(writes) },
                    ),
                )
            }
        }
    }
}
