package com.newapi.ops.ui.channels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.ApiException
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.ChannelCreatePayload
import com.newapi.ops.data.model.ChannelCreateRequest
import com.newapi.ops.data.model.ChannelTypes
import com.newapi.ops.data.model.FetchModelsRequest
import com.newapi.ops.ui.common.UiAction
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.util.runSuspendCatching
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.newapi.ops.ui.common.SheetSubmitState

enum class MappingEditMode(val label: String) {
    Visual("可视化"),
    Json("JSON"),
}

data class MappingRow(
    val id: Long,
    val from: String,
    val to: String,
)

data class FormErrors(
    val name: String? = null,
    val baseUrl: String? = null,
    val key: String? = null,
    val models: String? = null,
    val groups: String? = null,
    val mapping: String? = null,
    val testModel: String? = null,
    val tag: String? = null,
)

data class ChannelFormSnapshot(
    val type: Int,
    val name: String,
    val baseUrl: String,
    val key: String,
    val batchCreate: Boolean,
    val models: List<String>,
    val mappingCanonical: String,
    val selectedGroups: List<String>,
    val priority: Int,
    val weight: Int,
    val testModel: String,
    val autoBan: Boolean,
    val tag: String,
    val remark: String,
)

enum class ChannelFormOption(val failureHint: String) {
    DefaultUrls("默认地址加载失败，可手动填写代理地址"),
    BuiltinModels("站点内置模型加载失败，可手动添加或从上游获取"),
    Groups("分组列表加载失败，当前选项可能不完整"),
}

data class ChannelFormState(
    val isEdit: Boolean = false,
    val isRoot: Boolean = false,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    /** 上游模型拉取中（两个模型选择弹层共用）。 */
    val isFetchingUpstream: Boolean = false,
    /** 「新建分组」弹层的提交状态。 */
    val newGroupSheet: SheetSubmitState = SheetSubmitState(),
    val loadError: String? = null,
    val failedOptions: Set<ChannelFormOption> = emptySet(),
    val retryingOptions: Set<ChannelFormOption> = emptySet(),
    val type: Int = 1,
    val name: String = "",
    val baseUrl: String = "",
    val key: String = "",
    val batchCreate: Boolean = false,
    val models: List<String> = ChannelTypes.commonModelsFor(1),
    val modelInput: String = "",
    val mappingMode: MappingEditMode = MappingEditMode.Visual,
    val mappingRows: List<MappingRow> = emptyList(),
    val mappingJson: String = "",
    val selectedGroups: List<String> = listOf("default"),
    val priority: Int = 0,
    val weight: Int = 0,
    val testModel: String = "",
    val autoBan: Boolean = true,
    val tag: String = "",
    val remark: String = "",
    val advancedExpanded: Boolean = false,
    val defaultBaseUrls: Map<Int, String> = emptyMap(),
    val availableGroups: List<GroupInfo> = emptyList(),
    /** 模型选择弹层的候选；null 表示当前连接配置下还没拉取过。 */
    val modelCandidates: ModelCandidates? = null,
    val builtinModels: List<String> = emptyList(),
    val errors: FormErrors = FormErrors(),
    /** 每次校验失败加一，界面据此把第一个出错的字段滚进视口并聚焦。 */
    val validationTick: Int = 0,
    val initialSnapshot: ChannelFormSnapshot? = null,
    val savedMessage: String? = null,
    val message: UiMessage? = null,
) {
    val defaultBaseUrlForType: String?
        get() = defaultBaseUrls[type]?.takeIf { it.isNotBlank() }

    val hasUnsavedChanges: Boolean
        get() = initialSnapshot != null && currentSnapshot() != initialSnapshot

    fun currentSnapshot(): ChannelFormSnapshot {
        val canonicalMapping = when (mappingMode) {
            MappingEditMode.Visual -> mappingRows
                .filter { it.from.isNotBlank() || it.to.isNotBlank() }
                .joinToString("\n") { "${it.from.trim()}=>${it.to.trim()}" }
            MappingEditMode.Json -> {
                val raw = mappingJson.trim()
                val parsed = if (raw.isEmpty()) emptyMap() else Channel.parseModelMapping(raw)
                parsed?.entries?.joinToString("\n") { "${it.key.trim()}=>${it.value.trim()}" } ?: raw
            }
        }
        return ChannelFormSnapshot(
            type = type,
            name = name,
            baseUrl = baseUrl,
            key = key,
            batchCreate = batchCreate,
            models = models,
            mappingCanonical = canonicalMapping,
            selectedGroups = selectedGroups,
            priority = priority,
            weight = weight,
            testModel = testModel,
            autoBan = autoBan,
            tag = tag,
            remark = remark,
        )
    }
}

/** 提示按钮对应的动作（纯数据）。 */
private sealed interface ChannelFormAction : UiAction {
    data class RestoreModels(val models: List<String>) : ChannelFormAction
}

class ChannelFormViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
    private val channelId: Long?,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis

    private val isEdit = channelId != null
    private val isRoot = container.siteStore.getSite(siteId)?.user?.isRoot == true
    private var editingChannel: Channel? = null
    private var initialLoadJob: Job? = null
    private var nextMappingRowId = 1L


    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    private val _state = MutableStateFlow(
        ChannelFormState(
            isEdit = isEdit,
            isRoot = isRoot,
            isLoading = true,
        ),
    )
    val state: StateFlow<ChannelFormState> = _state.asStateFlow()

    init {
        loadInitialData()
    }

    // null 表示请求失败，区别于站点确实没有配置选项。
    private suspend fun fetchDefaultUrls() = runSuspendCatching { apis.channelApi.getDefaultBaseUrls() }.getOrNull()
    private suspend fun fetchGroups() = runSuspendCatching { apis.groupApi.getGroups(isRoot) }.getOrNull()
    private suspend fun fetchBuiltinModels() = runSuspendCatching { apis.channelApi.getBuiltinModels().map { it.id } }.getOrNull()

    fun loadInitialData() {
        if (initialLoadJob?.isActive == true || _state.value.initialSnapshot != null) return
        initialLoadJob = viewModelScope.launch {
            _state.update { it.copy(isLoading = true, loadError = null) }
            try {
                coroutineScope {
                    val baseUrlsDeferred = async { fetchDefaultUrls() }
                    val groupsDeferred = async { fetchGroups() }
                    val channelDeferred = async {
                        if (channelId != null) apis.channelApi.getById(channelId) else null
                    }
                    val builtinDeferred = async { fetchBuiltinModels() }

                    val defaultUrls = baseUrlsDeferred.await()
                    val groups = groupsDeferred.await()
                    val channel = channelDeferred.await()
                    val builtin = builtinDeferred.await()
                    editingChannel = channel

                    val failed = buildSet {
                        if (defaultUrls == null) add(ChannelFormOption.DefaultUrls)
                        if (groups == null) add(ChannelFormOption.Groups)
                        if (builtin == null) add(ChannelFormOption.BuiltinModels)
                    }
                    val allGroups = mergeGroups(groups.orEmpty(), channel?.groupList.orEmpty())

                    _state.update { prev ->
                        val populated = if (channel != null) {
                            val entries = channel.mappingEntries
                            val rows = entries.map { (k, v) -> MappingRow(nextMappingRowId++, k, v) }
                            val rawMap = if (entries.isNotEmpty()) {
                                prettyJson.encodeToString(entries.toMap())
                            } else {
                                ""
                            }
                            prev.copy(
                                type = channel.type,
                                name = channel.name,
                                baseUrl = channel.baseUrl.orEmpty(),
                                key = "",
                                batchCreate = false,
                                models = channel.modelList,
                                mappingMode = MappingEditMode.Visual,
                                mappingRows = rows,
                                mappingJson = rawMap,
                                selectedGroups = channel.groupList.ifEmpty { listOf("default") },
                                priority = channel.effectivePriority,
                                weight = channel.effectiveWeight,
                                testModel = channel.testModel.orEmpty(),
                                autoBan = channel.isAutoBanEnabled,
                                tag = channel.tag.orEmpty(),
                                remark = channel.remark.orEmpty(),
                            )
                        } else {
                            val defaultGroup = allGroups.firstOrNull { it.name == "default" }?.name
                                ?: allGroups.firstOrNull()?.name
                                ?: "default"
                            prev.copy(selectedGroups = listOf(defaultGroup))
                        }
                        populated.copy(
                            isLoading = false,
                            loadError = null,
                            failedOptions = failed,
                            defaultBaseUrls = defaultUrls.orEmpty(),
                            availableGroups = allGroups,
                            builtinModels = builtin.orEmpty(),
                            initialSnapshot = populated.currentSnapshot(),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isLoading = false,
                        loadError = e.message ?: "加载渠道表单失败",
                    )
                }
            }
        }
    }

    /** 只更新失败的选项，保留请求期间的输入、选择、校验结果和初始快照。 */
    fun retryOption(option: ChannelFormOption) {
        val current = _state.value
        if (option !in current.failedOptions || option in current.retryingOptions) return
        _state.update { it.copy(retryingOptions = it.retryingOptions + option) }
        viewModelScope.launch {
            try {
                when (option) {
                    ChannelFormOption.DefaultUrls -> {
                        val urls = fetchDefaultUrls() ?: return@launch
                        val draft = _state.value
                        val usesDefault = draft.baseUrl.isBlank() && draft.key.isNotBlank()
                        if (usesDefault && urls[draft.type] != draft.defaultBaseUrlForType) {
                            invalidateUpstream()
                        }
                        _state.update { it.copy(defaultBaseUrls = urls) }
                    }
                    ChannelFormOption.BuiltinModels -> {
                        val models = fetchBuiltinModels() ?: return@launch
                        _state.update { st ->
                            val candidates = st.modelCandidates
                            st.copy(
                                builtinModels = models,
                                modelCandidates = if (candidates?.fromUpstream == false) {
                                    candidates.copy(models = st.fallbackModels(models))
                                } else {
                                    candidates
                                },
                            )
                        }
                    }
                    ChannelFormOption.Groups -> {
                        val groups = fetchGroups() ?: return@launch
                        _state.update { st ->
                            // 重试期间可能新建了分组，不能用旧请求的结果覆盖。
                            val available = (groups + st.availableGroups).distinctBy { it.name }
                            st.copy(availableGroups = mergeGroups(available, st.selectedGroups))
                        }
                    }
                }
                _state.update { it.copy(failedOptions = it.failedOptions - option) }
            } finally {
                _state.update { it.copy(retryingOptions = it.retryingOptions - option) }
            }
        }
    }

    /**
     * 上游模型缓存绑定到（类型、地址、密钥）这一份连接配置的版本：任何一项变化都让版本加一、
     * 作废缓存并取消在途的拉取；在途请求回来时版本不符就丢弃。失败结果不进缓存。
     */
    private var connectionVersion = 0L
    private var upstreamCacheVersion = -1L
    private var upstreamJob: Job? = null

    private fun invalidateUpstream() {
        connectionVersion++
        upstreamCacheVersion = -1L
        upstreamJob?.cancel()
        _state.update { it.copy(modelCandidates = null, isFetchingUpstream = false) }
    }

    fun setType(newType: Int) {
        val cur = _state.value
        if (cur.type == newType) return
        invalidateUpstream()
        val prevDefaults = ChannelTypes.commonModelsFor(cur.type)
        val shouldReplaceModels = !isEdit && (cur.models.isEmpty() || cur.models == prevDefaults)
        val nextModels = if (shouldReplaceModels) ChannelTypes.commonModelsFor(newType) else cur.models
        _state.update {
            it.copy(
                type = newType,
                models = nextModels,
                errors = it.errors.copy(baseUrl = null),
                message = if (shouldReplaceModels && nextModels.isNotEmpty()) {
                    UiMessage(text = "已切换为 ${ChannelTypes.nameOf(newType)} 常用模型")
                } else {
                    it.message
                },
            )
        }
    }

    fun setName(v: String) = _state.update { it.copy(name = v, errors = it.errors.copy(name = null)) }
    fun setBaseUrl(v: String) {
        if (v != _state.value.baseUrl) invalidateUpstream()
        _state.update { it.copy(baseUrl = v, errors = it.errors.copy(baseUrl = null)) }
    }

    fun setKey(v: String) {
        if (v != _state.value.key) invalidateUpstream()
        _state.update { it.copy(key = v, errors = it.errors.copy(key = null)) }
    }
    fun setBatchCreate(v: Boolean) = _state.update { it.copy(batchCreate = v) }
    fun setModelInput(v: String) {
        if (v.contains(',') || v.contains('，')) {
            _state.update { it.copy(modelInput = v) }
            addModelsFromInput()
        } else {
            _state.update { it.copy(modelInput = v) }
        }
    }
    fun setPriority(v: Int) = _state.update { it.copy(priority = v.coerceIn(-99, 99)) }
    fun setWeight(v: Int) = _state.update { it.copy(weight = v.coerceIn(0, 100)) }
    fun setTestModel(v: String) = _state.update { it.copy(testModel = v, errors = it.errors.copy(testModel = null)) }
    fun setAutoBan(v: Boolean) = _state.update { it.copy(autoBan = v) }
    fun setTag(v: String) = _state.update { it.copy(tag = v, errors = it.errors.copy(tag = null)) }
    fun setRemark(v: String) = _state.update { it.copy(remark = v) }
    fun toggleAdvanced() = _state.update { it.copy(advancedExpanded = !it.advancedExpanded) }
    fun setAdvancedExpanded(expanded: Boolean) = _state.update { it.copy(advancedExpanded = expanded) }

    // ---- Models ----

    fun addModelsFromInput() {
        val raw = _state.value.modelInput
        val parsed = raw.split(Regex("[\\s,，]+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (parsed.isEmpty()) return
        val existing = _state.value.models.toSet()
        val added = parsed.distinct().filter { it !in existing }
        _state.update {
            it.copy(
                models = it.models + added,
                modelInput = "",
                errors = it.errors.copy(models = null),
                message = if (added.size < parsed.distinct().size) {
                    UiMessage(
                        text = if (added.isNotEmpty()) "新增 ${added.size} 个模型，其余已在列表中" else "该模型已在列表中",
                    )
                } else {
                    it.message
                },
            )
        }
    }

    fun removeModel(model: String) {
        _state.update { it.copy(models = it.models - model) }
    }

    fun fillDefaultModels() {
        val cur = _state.value
        val defaults = ChannelTypes.commonModelsFor(cur.type)
        if (defaults.isEmpty()) {
            _state.update { it.copy(message = UiMessage(text = "该类型暂无预设默认模型，可点击获取模型")) }
            return
        }
        val existing = cur.models.toSet()
        val added = defaults.filter { it !in existing }
        _state.update {
            it.copy(
                models = it.models + added,
                errors = it.errors.copy(models = null),
                message = UiMessage(
                    text = if (added.isNotEmpty()) "已填入 ${added.size} 个默认模型" else "默认模型都已在列表里了",
                ),
            )
        }
    }

    fun onMessageAction(action: UiAction) {
        when (action) {
            is ChannelFormAction.RestoreModels ->
                _state.update { st -> st.copy(models = action.models, errors = st.errors.copy(models = null)) }
        }
    }

    fun clearModels() {
        val prev = _state.value.models
        if (prev.isEmpty()) return
        _state.update {
            it.copy(
                models = emptyList(),
                message = UiMessage(
                    text = "已清空 ${prev.size} 个模型",
                    actionLabel = "撤销",
                    action = ChannelFormAction.RestoreModels(prev),
                ),
            )
        }
    }

    /**
     * 「获取上游」多选弹层确认：只追加选中、属于当前候选、且还不在列表里的模型。
     * 模型列表只在这里和其他表单操作里写入，弹层只持有自己的勾选集合。
     */
    fun addPickedModels(picked: Set<String>) {
        _state.update { st ->
            val candidates = st.modelCandidates?.models ?: return@update st
            val added = modelsToAdd(st.models, candidates, picked)
            if (added.isEmpty()) return@update st
            st.copy(
                models = st.models + added,
                errors = st.errors.copy(models = null),
                message = UiMessage(text = "已加入 ${added.size} 个模型"),
            )
        }
    }

    private fun ChannelFormState.fallbackModels(builtin: List<String>) =
        builtinModelCandidates(models, ChannelTypes.commonModelsFor(type), builtin)

    /**
     * 两个模型选择弹层共用的上游拉取。成功结果按连接配置版本缓存；[force] 跳过缓存。
     * 失败时写入内置候选（[ModelCandidates.fromUpstream] = false）让弹层可用，但不进缓存，下次打开会重新拉取。
     */
    fun loadUpstreamModels(force: Boolean = false) {
        val cur = _state.value
        val version = connectionVersion
        if (!force && cur.modelCandidates != null && upstreamCacheVersion == version) return
        if (cur.isFetchingUpstream) return
        upstreamJob = viewModelScope.launch {
            _state.update { it.copy(isFetchingUpstream = true) }
            try {
                val fetched = fetchUpstreamModelsInternal().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                if (version != connectionVersion) return@launch
                upstreamCacheVersion = version
                _state.update {
                    it.copy(
                        isFetchingUpstream = false,
                        modelCandidates = ModelCandidates(models = fetched, fromUpstream = true),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (version != connectionVersion) return@launch
                upstreamCacheVersion = -1L
                val shortErr = shortenServerMessage(e.message ?: "请检查地址和密钥")
                _state.update {
                    it.copy(
                        isFetchingUpstream = false,
                        modelCandidates = ModelCandidates(
                            models = it.fallbackModels(it.builtinModels),
                            fromUpstream = false,
                            error = shortErr,
                        ),
                    )
                }
            }
        }
    }

    private suspend fun fetchUpstreamModelsInternal(): List<String> {
        val cur = _state.value
        val firstKey = cur.key.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        return if (isEdit && channelId != null && firstKey.isBlank()) {
            apis.channelApi.fetchModels(channelId)
        } else {
            if (firstKey.isBlank()) {
                throw ApiException("请先填写密钥再获取上游模型")
            }
            val effectiveBaseUrl = cur.baseUrl.trim().ifBlank { cur.defaultBaseUrlForType.orEmpty() }
            apis.channelApi.fetchModels(
                FetchModelsRequest(
                    type = cur.type,
                    key = firstKey,
                    baseUrl = effectiveBaseUrl.takeIf { it.isNotBlank() },
                ),
            )
        }
    }

    // ---- Model Mapping Editor ----

    fun switchMappingMode(target: MappingEditMode) {
        val cur = _state.value
        if (cur.mappingMode == target) return
        if (target == MappingEditMode.Json) {
            val complete = cur.mappingRows.filter { it.from.isNotBlank() && it.to.isNotBlank() }
            val incompleteCount = cur.mappingRows.count {
                (it.from.isNotBlank() || it.to.isNotBlank()) && !(it.from.isNotBlank() && it.to.isNotBlank())
            }
            val map = LinkedHashMap<String, String>()
            complete.forEach { map[it.from.trim()] = it.to.trim() }
            val jsonText = if (map.isNotEmpty()) prettyJson.encodeToString(map) else ""
            _state.update {
                it.copy(
                    mappingMode = MappingEditMode.Json,
                    mappingJson = jsonText,
                    errors = it.errors.copy(mapping = null),
                    message = if (incompleteCount > 0) {
                        UiMessage(text = "$incompleteCount 条未填完整的映射未带入 JSON")
                    } else {
                        it.message
                    },
                )
            }
        } else {
            val raw = cur.mappingJson.trim()
            val parsed = if (raw.isEmpty()) emptyMap() else Channel.parseModelMapping(raw)
            if (parsed == null) {
                _state.update {
                    it.copy(
                        errors = it.errors.copy(mapping = "JSON 格式有误（必须为字符串键值对象），改好后才能切回可视化"),
                        message = UiMessage(text = "JSON 格式有误，改好后才能切回可视化"),
                    )
                }
                return
            }
            val rows = parsed.entries.map { (k, v) -> MappingRow(nextMappingRowId++, k, v) }
            _state.update {
                it.copy(
                    mappingMode = MappingEditMode.Visual,
                    mappingRows = rows,
                    errors = it.errors.copy(mapping = null),
                )
            }
        }
    }

    fun addMappingRow() {
        _state.update {
            it.copy(
                mappingRows = it.mappingRows + MappingRow(nextMappingRowId++, "", ""),
                errors = it.errors.copy(mapping = null),
            )
        }
    }

    fun updateMappingFrom(rowId: Long, from: String) {
        _state.update { st ->
            st.copy(
                mappingRows = st.mappingRows.map { if (it.id == rowId) it.copy(from = from) else it },
                errors = st.errors.copy(mapping = null),
            )
        }
    }

    fun updateMappingTo(rowId: Long, to: String) {
        _state.update { st ->
            st.copy(
                mappingRows = st.mappingRows.map { if (it.id == rowId) it.copy(to = to) else it },
                errors = st.errors.copy(mapping = null),
            )
        }
    }

    fun removeMappingRow(rowId: Long) {
        _state.update { st ->
            st.copy(
                mappingRows = st.mappingRows.filterNot { it.id == rowId },
                errors = st.errors.copy(mapping = null),
            )
        }
    }

    fun updateMappingJson(text: String) {
        _state.update { it.copy(mappingJson = text, errors = it.errors.copy(mapping = null)) }
    }

    fun applyMappingTemplates() {
        val cur = _state.value
        val templates = ChannelTypes.mappingTemplatesFor(cur.type)
        if (cur.mappingMode == MappingEditMode.Json) {
            val raw = cur.mappingJson.trim()
            val parsed = if (raw.isEmpty()) linkedMapOf() else Channel.parseModelMapping(raw)?.toMutableMap()
            if (parsed == null) {
                _state.update { it.copy(message = UiMessage(text = "JSON 格式有误，先改好再填模板")) }
                return
            }
            var added = 0
            for ((k, v) in templates) {
                if (k !in parsed) {
                    parsed[k] = v
                    added++
                }
            }
            _state.update {
                it.copy(
                    mappingJson = prettyJson.encodeToString(parsed),
                    errors = it.errors.copy(mapping = null),
                    message = UiMessage(
                        text = if (added > 0) "已填入 $added 条示例映射" else "示例映射已在列表中",
                    ),
                )
            }
        } else {
            val cleaned = cur.mappingRows.filter { it.from.isNotBlank() || it.to.isNotBlank() }
            val existingFrom = cleaned.map { it.from.trim() }.toSet()
            val toAdd = templates.filter { it.first !in existingFrom }
                .map { MappingRow(nextMappingRowId++, it.first, it.second) }
            _state.update {
                it.copy(
                    mappingRows = cleaned + toAdd,
                    errors = it.errors.copy(mapping = null),
                    message = UiMessage(
                        text = if (toAdd.isNotEmpty()) "已填入 ${toAdd.size} 条示例映射，按需修改" else "示例映射已在列表中",
                    ),
                )
            }
        }
    }

    // ---- Groups ----

    fun toggleGroup(groupName: String) {
        _state.update { st ->
            val next = if (groupName in st.selectedGroups) {
                st.selectedGroups - groupName
            } else {
                st.selectedGroups + groupName
            }
            st.copy(selectedGroups = next, errors = st.errors.copy(groups = null))
        }
    }

    fun createNewGroup(name: String, ratio: Double, desc: String, usable: Boolean) {
        if (_state.value.newGroupSheet.isSubmitting) return
        viewModelScope.launch {
            _state.update { it.copy(newGroupSheet = it.newGroupSheet.started()) }
            try {
                val created = apis.groupApi.createGroup(
                    name = name,
                    ratio = ratio,
                    desc = desc,
                    usable = usable,
                )
                _state.update { st ->
                    val nextGroups = (st.availableGroups.filterNot { it.name == created.name } + created)
                        .sortedWith(compareBy<GroupInfo> { it.name != "default" }.thenBy { it.name })
                    val nextSelected = if (created.name in st.selectedGroups) {
                        st.selectedGroups
                    } else {
                        st.selectedGroups + created.name
                    }
                    st.copy(
                        newGroupSheet = st.newGroupSheet.succeeded(),
                        availableGroups = nextGroups,
                        selectedGroups = nextSelected,
                        errors = st.errors.copy(groups = null),
                        message = UiMessage(text = "已创建分组「${created.name}」"),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 错误显示在弹层里：提示条会被模态弹层挡住。
                val shortErr = shortenServerMessage(e.message ?: "未知错误")
                _state.update { it.copy(newGroupSheet = it.newGroupSheet.failed("创建分组失败：$shortErr")) }
            } finally {
                _state.update { it.copy(newGroupSheet = it.newGroupSheet.idle()) }
            }
        }
    }

    fun clearNewGroupError() {
        _state.update { it.copy(newGroupSheet = it.newGroupSheet.clearedError()) }
    }

    // ---- Save ----

    fun save() {
        val cur = _state.value
        if (cur.isSaving) return

        val trimmedName = cur.name.trim()
        val trimmedBaseUrl = cur.baseUrl.trim()
        val trimmedKey = cur.key.trim()
        val models = cur.models.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val groups = cur.selectedGroups.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        var nameErr: String? = null
        var baseUrlErr: String? = null
        var keyErr: String? = null
        var modelsErr: String? = null
        var groupsErr: String? = null
        var mappingErr: String? = null
        var testModelErr: String? = null
        var tagErr: String? = null

        val trimmedTestModel = cur.testModel.trim()
        val trimmedTag = cur.tag.trim()
        if (trimmedName.isEmpty()) nameErr = "请填写渠道名称"
        if (cur.type == 8 && trimmedBaseUrl.isEmpty()) baseUrlErr = "自定义类型需要填写代理地址"
        if (!isEdit && trimmedKey.isEmpty()) keyErr = "请填写密钥"
        if (models.isEmpty()) modelsErr = "至少添加一个模型"
        if (groups.isEmpty()) groupsErr = "至少选择一个分组"
        if (trimmedTestModel.isNotEmpty() && trimmedTestModel.any { it.isWhitespace() || it == ',' || it == '，' }) {
            testModelErr = "测试模型只能填写单个模型名"
        }
        if (trimmedTag.length > 64) {
            tagErr = "标签不能超过 64 个字符"
        }

        val encodedMapping = when (cur.mappingMode) {
            MappingEditMode.Json -> {
                val raw = cur.mappingJson.trim()
                if (raw.isEmpty()) {
                    ""
                } else {
                    val parsed = Channel.parseModelMapping(raw)
                    if (parsed == null) {
                        mappingErr = "模型重定向不是有效的 JSON（值必须为字符串）"
                        ""
                    } else if (parsed.isEmpty()) {
                        ""
                    } else {
                        container.json.encodeToString(parsed)
                    }
                }
            }
            MappingEditMode.Visual -> {
                val out = LinkedHashMap<String, String>()
                for ((idx, row) in cur.mappingRows.withIndex()) {
                    val from = row.from.trim()
                    val to = row.to.trim()
                    if (from.isEmpty() && to.isEmpty()) continue
                    if (from.isEmpty()) {
                        mappingErr = "第 ${idx + 1} 条映射缺少请求模型名"
                        break
                    }
                    if (to.isEmpty()) {
                        mappingErr = "「$from」还没选择实际调用的模型"
                        break
                    }
                    if (from in out) {
                        mappingErr = "「$from」重复映射了"
                        break
                    }
                    out[from] = to
                }
                if (mappingErr == null && out.isNotEmpty()) {
                    container.json.encodeToString(out)
                } else {
                    ""
                }
            }
        }

        val errors = FormErrors(
            name = nameErr,
            baseUrl = baseUrlErr,
            key = keyErr,
            models = modelsErr,
            groups = groupsErr,
            mapping = mappingErr,
            testModel = testModelErr,
            tag = tagErr,
        )
        val firstError = listOfNotNull(
            nameErr,
            baseUrlErr,
            keyErr,
            modelsErr,
            mappingErr,
            groupsErr,
            testModelErr,
            tagErr,
        ).firstOrNull()
        if (firstError != null) {
            _state.update {
                it.copy(
                    errors = errors,
                    validationTick = it.validationTick + 1,
                    message = UiMessage(text = firstError),
                )
            }
            return
        }

        val modelsCsv = models.joinToString(",")
        val groupCsv = groups.joinToString(",")
        val autoBanInt = if (cur.autoBan) 1 else 0
        val submittedSnapshot = cur.currentSnapshot()

        viewModelScope.launch {
            _state.update { it.copy(isSaving = true, errors = FormErrors()) }
            try {
                if (isEdit && channelId != null) {
                    val existing = editingChannel ?: apis.channelApi.getById(channelId)
                    val req = existing.toUpdateRequest(
                        name = trimmedName,
                        type = cur.type,
                        key = trimmedKey.takeIf { it.isNotBlank() },
                        baseUrl = trimmedBaseUrl,
                        models = modelsCsv,
                        group = groupCsv,
                        priority = cur.priority.toLong(),
                        weight = cur.weight,
                        autoBan = autoBanInt,
                        modelMapping = encodedMapping,
                        tag = cur.tag.trim(),
                        testModel = cur.testModel.trim(),
                        remark = cur.remark.trim(),
                    )
                    apis.channelApi.update(req)
                    session.notifyChannelsChanged()
                    _state.update {
                        it.copy(
                            isSaving = false,
                            initialSnapshot = submittedSnapshot,
                            savedMessage = "已保存渠道 #$channelId",
                        )
                    }
                } else {
                    val keyLines = trimmedKey.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
                    val mode = if (cur.batchCreate && keyLines.size > 1) "batch" else "single"
                    val keyValue = if (mode == "batch") keyLines.joinToString("\n") else trimmedKey
                    val res = apis.channelApi.create(
                        ChannelCreateRequest(
                            mode = mode,
                            channel = ChannelCreatePayload(
                                name = trimmedName,
                                type = cur.type,
                                key = keyValue,
                                baseUrl = trimmedBaseUrl,
                                models = modelsCsv,
                                group = groupCsv,
                                priority = cur.priority.toLong(),
                                weight = cur.weight,
                                autoBan = autoBanInt,
                                modelMapping = encodedMapping,
                                tag = cur.tag.trim(),
                                testModel = cur.testModel.trim(),
                                remark = cur.remark.trim(),
                                other = "",
                            ),
                        ),
                    )
                    session.notifyChannelsChanged()
                    val createdCount = res.ids.size.takeIf { it > 0 } ?: 1
                    val singleId = res.id ?: res.ids.firstOrNull()
                    val msg = if (createdCount > 1) {
                        "已批量创建 $createdCount 个渠道"
                    } else if (singleId != null && singleId > 0L) {
                        "已创建渠道 #$singleId"
                    } else {
                        "已创建渠道「$trimmedName」"
                    }
                    _state.update {
                        it.copy(
                            isSaving = false,
                            initialSnapshot = submittedSnapshot,
                            savedMessage = msg,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isSaving = false,
                        message = UiMessage(shortenServerMessage(e.message ?: "保存渠道失败")),
                    )
                }
            }
        }
    }

    fun clearMessage(id: Long) {
        _state.update { if (it.message?.id == id) it.copy(message = null) else it }
    }

    private fun mergeGroups(fromApi: List<GroupInfo>, extraNames: List<String>): List<GroupInfo> {
        val known = fromApi.map { it.name }.toSet()
        val extras = extraNames.filter { it.isNotBlank() && it !in known }
            .distinct()
            .map { GroupInfo(name = it) }
        val combined = (fromApi + extras).ifEmpty { listOf(GroupInfo(name = "default", ratio = 1.0)) }
        return combined.sortedWith(compareBy<GroupInfo> { it.name != "default" }.thenBy { it.name })
    }

    companion object {
        fun factory(container: AppContainer, session: SiteSession, channelId: Long?): ViewModelProvider.Factory = viewModelFactory {
            initializer { ChannelFormViewModel(container, session, channelId) }
        }
    }
}
