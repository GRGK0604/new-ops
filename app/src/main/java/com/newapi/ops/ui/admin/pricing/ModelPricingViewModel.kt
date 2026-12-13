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
import com.newapi.ops.util.formatPriceNumber
import com.newapi.ops.util.runSuspendCatching
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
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
    val modelRatios: Map<String, Double> = emptyMap(),
    val completionRatios: Map<String, Double> = emptyMap(),
    val modelPrices: Map<String, Double> = emptyMap(),
    val enabledModels: Set<String> = emptySet(),
    /** 无法解析的价格选项键。非空时禁止保存，避免用空表覆盖服务端配置。 */
    val corruptKeys: List<String> = emptyList(),
    val allItems: List<ModelPricingItem> = emptyList(),
    val sections: List<PricingSection> = emptyList(),
    val totalFilteredCount: Int = 0,
    val query: String = "",
    val isSearching: Boolean = false,
    val filter: PricingFilter = PricingFilter.All,
    val message: UiMessage? = null,
) {
    val isSaving: Boolean
        get() = editSheet.isSubmitting
}

class ModelPricingViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis

    private val _state = MutableStateFlow(ModelPricingState())
    val state: StateFlow<ModelPricingState> = _state.asStateFlow()

    init {
        load(showSkeleton = true)
    }

    fun refresh() = load(showSkeleton = false)

    fun setSearching(open: Boolean) {
        if (!open && _state.value.query.isNotEmpty()) {
            _state.update { cur ->
                val (secs, count) = buildSections(cur.allItems, "", cur.filter)
                cur.copy(isSearching = false, query = "", sections = secs, totalFilteredCount = count)
            }
        } else {
            _state.update { it.copy(isSearching = open) }
        }
    }

    fun updateQuery(q: String) {
        _state.update { cur ->
            val (secs, count) = buildSections(cur.allItems, q, cur.filter)
            cur.copy(query = q, sections = secs, totalFilteredCount = count)
        }
    }

    fun setFilter(filter: PricingFilter) {
        if (_state.value.filter == filter) return
        _state.update { cur ->
            val (secs, count) = buildSections(cur.allItems, cur.query, filter)
            cur.copy(filter = filter, sections = secs, totalFilteredCount = count)
        }
    }

    private fun load(showSkeleton: Boolean) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isLoading = showSkeleton && it.allItems.isEmpty(),
                    isRefreshing = !showSkeleton,
                    error = if (showSkeleton) null else it.error,
                )
            }
            try {
                coroutineScope {
                    val optionsDef = async { apis.optionApi.getOptionsMap() }
                    val enabledDef = async {
                        runSuspendCatching { apis.channelApi.getEnabledModels() }.getOrDefault(emptyList())
                    }
                    val options = optionsDef.await()
                    val enabled = enabledDef.await().map { it.trim() }.filter { it.isNotEmpty() }.toSet()

                    val curSnapshot = _state.value
                    val (tables, items, sectionPair) = withContext(Dispatchers.Default) {
                        val t = decodePricingTables(container.json, options)
                        val built = buildItems(t.ratios, t.completions, t.prices, enabled)
                        val secs = buildSections(built, curSnapshot.query, curSnapshot.filter)
                        LoadPrep(t, built, secs)
                    }
                    val corruptChanged = tables.corruptKeys != curSnapshot.corruptKeys
                    _state.update { st ->
                        val (secs, count) = if (st.query == curSnapshot.query && st.filter == curSnapshot.filter) {
                            sectionPair
                        } else {
                            buildSections(items, st.query, st.filter)
                        }
                        st.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = null,
                            modelRatios = tables.ratios,
                            completionRatios = tables.completions,
                            modelPrices = tables.prices,
                            enabledModels = enabled,
                            corruptKeys = tables.corruptKeys,
                            allItems = items,
                            sections = secs,
                            totalFilteredCount = count,
                            message = if (corruptChanged && tables.corruptKeys.isNotEmpty()) {
                                UiMessage(corruptPricingMessage(tables.corruptKeys))
                            } else {
                                st.message
                            },
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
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
    }

    fun saveModelPricing(
        modelName: String,
        perCall: Boolean,
        modelRatio: Double?,
        completionRatio: Double?,
        modelPrice: Double?,
    ) {
        val name = modelName.trim()
        if (name.isEmpty() || _state.value.isSaving) return
        viewModelScope.launch {
            _state.update { it.copy(editSheet = it.editSheet.started()) }
            try {
                if (perCall && modelPrice == null) throw ApiException("请输入单次价格")
                if (!perCall && modelRatio == null) throw ApiException("请输入模型倍率")

                // 保存前重读最新原文，只在最新的表上合并这一个模型；其他管理员在这期间改过的模型不受影响。
                val latest = decodePricingTables(container.json, apis.optionApi.getOptionsMap())
                if (latest.corruptKeys.isNotEmpty()) {
                    _state.update { it.copy(corruptKeys = latest.corruptKeys) }
                    throw ApiException(corruptPricingMessage(latest.corruptKeys))
                }
                val next = mergeModelPricing(latest, name, perCall, modelRatio, completionRatio, modelPrice)
                val writes = PricingKeys.ALL
                    .filter { key -> next.mapFor(key) != latest.mapFor(key) }
                    .map { key ->
                        key to container.json.encodeToString<Map<String, Double>>(next.mapFor(key).toSortedMap().toMap())
                    }
                apis.optionApi.updateOptionsInOrder(writes)

                val enabled = _state.value.enabledModels
                val rebuilt = withContext(Dispatchers.Default) {
                    buildItems(next.ratios, next.completions, next.prices, enabled)
                }
                _state.update { st ->
                    val (secs, count) = buildSections(rebuilt, st.query, st.filter)
                    st.copy(
                        modelRatios = next.ratios,
                        completionRatios = next.completions,
                        modelPrices = next.prices,
                        corruptKeys = emptyList(),
                        allItems = rebuilt,
                        sections = secs,
                        totalFilteredCount = count,
                        editSheet = st.editSheet.succeeded(),
                    )
                }
                val msg = if (writes.isNotEmpty()) "已更新 $name 的定价" else "$name 的定价未变化"
                emitMessage(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PartialSaveException) {
                // 服务端已经写入了一部分：重新读取权威值显示出来，再说明哪些没保存。
                load(showSkeleton = false)
                _state.update { it.copy(editSheet = it.editSheet.failed(e.describe(::pricingKeyLabel))) }
            } catch (e: Exception) {
                _state.update { it.copy(editSheet = it.editSheet.failed(shortenServerMessage(e.message ?: "保存定价失败"))) }
            } finally {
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
                    val inputPerM = rv * 2.0
                    val outputPerM = rv * 2.0 * cv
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
    ): Pair<List<PricingSection>, Int> {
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
        if (filtered.isEmpty()) return emptyList<PricingSection>() to 0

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
        return out to filtered.size
    }

    fun clearMessage(id: Long) {
        _state.update { cur -> if (cur.message?.id == id) cur.copy(message = null) else cur }
    }

    private fun emitMessage(text: String) {
        _state.update { it.copy(message = UiMessage(text)) }
    }

    private data class LoadPrep(
        val tables: PricingTables,
        val items: List<ModelPricingItem>,
        val sections: Pair<List<PricingSection>, Int>,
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

        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { ModelPricingViewModel(container, session) }
        }
    }
}
