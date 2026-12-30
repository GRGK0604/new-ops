package com.newapi.ops.ui.channels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.ApiException
import com.newapi.ops.data.GroupApi
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.data.PartialSaveException
import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.ChannelTypes
import com.newapi.ops.ui.admin.groups.GroupDraft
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

class ChannelFormViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
    private val channelId: Long?,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis

    private val isEdit = channelId != null
    private val isRoot = container.siteStore.getSite(siteId)?.user?.isRoot == true
    private var initialLoadJob: Job? = null
    private var editingChannel: Channel? = null
    private var settingSource: RawJsonSource = RawJsonSource.Empty
    private var settingsSource: RawJsonSource = RawJsonSource.Empty

    private val _state = MutableStateFlow(
        ChannelFormState(
            isEdit = isEdit,
            channelId = channelId,
            isRoot = isRoot,
            isLoading = true,
        ),
    )
    val state: StateFlow<ChannelFormState> = _state.asStateFlow()

    internal val models = ChannelModelEditor(_state)

    /**
     * 上游模型缓存绑定到 [ChannelFormState.upstreamConnectionSignature]：
     * 经由 [updateFormState] 更新状态时，只要连接签名变化就自动递增版本、作废缓存并取消在途拉取；
     * 在途请求返回时版本不符直接丢弃；失败结果不进缓存。
     */
    private var connectionVersion = 0L
    private var upstreamCacheVersion = -1L
    private var upstreamJob: Job? = null

    private inline fun updateFormState(transform: (ChannelFormState) -> ChannelFormState) {
        var signatureChanged = false
        _state.update { prev ->
            val next = transform(prev)
            val changed = prev.upstreamConnectionSignature() != next.upstreamConnectionSignature()
            signatureChanged = changed
            if (changed) {
                next.copy(modelCandidates = null, isFetchingUpstream = false)
            } else {
                next
            }
        }
        if (signatureChanged) {
            connectionVersion++
            upstreamCacheVersion = -1L
            upstreamJob?.cancel()
            upstreamJob = null
        }
    }

    /** 全部用户编辑入口共用此统一更新点：保存进行中冻结修改，连接签名变化时作废上游候选缓存。 */
    private inline fun editFormState(transform: (ChannelFormState) -> ChannelFormState) {
        updateFormState { prev -> applyFormEdit(prev, transform) }
    }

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

                    val decoded = channel?.let(::decodeChannelExtended)
                    settingSource = decoded?.settingSource ?: RawJsonSource.Empty
                    settingsSource = decoded?.settingsSource ?: RawJsonSource.Empty

                    updateFormState { prev ->
                        val populated = if (channel != null && decoded != null) {
                            prev.withChannel(channel, decoded, models.initialRows(channel))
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
                        updateFormState { it.copy(defaultBaseUrls = urls) }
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

    fun setType(newType: Int) {
        editFormState { cur ->
            if (cur.type == newType) return@editFormState cur
            val prevDefaults = ChannelTypes.commonModelsFor(cur.type)
            val shouldReplaceModels = !isEdit && (cur.models.isEmpty() || cur.models == prevDefaults)
            val nextModels = if (shouldReplaceModels) ChannelTypes.commonModelsFor(newType) else cur.models
            val nextPreservation = cur.rawJsonPreservation.forChannelType(newType)
            val nextExtended = normalizeExtendedConfig(
                type = newType,
                isEdit = isEdit,
                previous = cur.extended,
                candidate = cur.extended,
                preservation = nextPreservation,
                isMultiKeyChannel = cur.isMultiKeyChannel,
                initialVertexKeyType = cur.initialVertexKeyType,
            )
            cur.copy(
                type = newType,
                models = nextModels,
                extended = nextExtended,
                rawJsonPreservation = nextPreservation,
                errors = cur.errors.without(
                    ChannelFormField.BaseUrl,
                    ChannelFormField.Other,
                    ChannelFormField.AdvancedCustom,
                    ChannelFormField.Key,
                ),
                message = if (shouldReplaceModels && nextModels.isNotEmpty()) {
                    UiMessage(text = "已切换为 ${ChannelTypes.nameOf(newType)} 常用模型")
                } else {
                    cur.message
                },
            )
        }
    }

    fun setName(v: String) = editFormState { it.copy(name = v, errors = it.errors.without(ChannelFormField.Name)) }

    fun setBaseUrl(v: String) = editFormState {
        it.copy(baseUrl = v, errors = it.errors.without(ChannelFormField.BaseUrl))
    }

    fun setKey(v: String) = editFormState {
        it.copy(key = v, errors = it.errors.without(ChannelFormField.Key))
    }

    /**
     * 扩展配置统一更新入口：保存进行中冻结修改；自动执行联动归一化（如 http1 固定分片 1、关闭检测同步关闭自动同步、
     * Codex / Vertex API Key 限制单密钥、多密钥 Vertex 切格式强制覆盖、非法 JSON 桶只读）、清除已改动字段的校验错误，
     * 并在连接签名变化时自动作废上游候选缓存。
     */
    fun updateExtended(transform: (ChannelExtendedConfig) -> ChannelExtendedConfig) {
        editFormState { st ->
            val candidate = transform(st.extended)
            val next = normalizeExtendedConfig(
                type = st.type,
                isEdit = st.isEdit,
                previous = st.extended,
                candidate = candidate,
                preservation = st.rawJsonPreservation,
                isMultiKeyChannel = st.isMultiKeyChannel,
                initialVertexKeyType = st.initialVertexKeyType,
            )
            if (next == st.extended) return@editFormState st
            st.copy(
                extended = next,
                errors = clearChangedExtendedErrors(st.errors, st.extended, next),
            )
        }
    }

    private fun clearChangedExtendedErrors(
        errors: FormErrors,
        prev: ChannelExtendedConfig,
        next: ChannelExtendedConfig,
    ): FormErrors {
        if (!errors.hasAny) return errors
        val cleared = buildList {
            if (next.other != prev.other) add(ChannelFormField.Other)
            if (next.settings.advancedCustomJson != prev.settings.advancedCustomJson) add(ChannelFormField.AdvancedCustom)
            if (next.addMode != prev.addMode ||
                next.keyUpdateMode != prev.keyUpdateMode ||
                next.settings.vertexKeyType != prev.settings.vertexKeyType
            ) {
                add(ChannelFormField.Key)
            }
            if (next.statusCodeMapping != prev.statusCodeMapping) add(ChannelFormField.StatusCodeMapping)
            if (next.paramOverride != prev.paramOverride) add(ChannelFormField.ParamOverride)
            if (next.headerOverride != prev.headerOverride) add(ChannelFormField.HeaderOverride)
            if (next.setting.proxy != prev.setting.proxy) add(ChannelFormField.Proxy)
        }
        return if (cleared.isEmpty()) errors else errors.without(*cleared.toTypedArray())
    }

    private fun ChannelFormState.fallbackModels(builtin: List<String>) =
        builtinModelCandidates(models, ChannelTypes.commonModelsFor(type), builtin)

    fun setPriority(v: Long) = editFormState { it.copy(priority = v) }
    fun setWeight(v: Int) = editFormState { it.copy(weight = v.coerceIn(0, 100)) }
    fun setTestModel(v: String) = editFormState { it.copy(testModel = v, errors = it.errors.without(ChannelFormField.TestModel)) }
    fun setAutoBan(v: Boolean) = editFormState { it.copy(autoBan = v) }
    fun setTag(v: String) = editFormState { it.copy(tag = v, errors = it.errors.without(ChannelFormField.Tag)) }
    fun setRemark(v: String) = editFormState { it.copy(remark = v) }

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
        val target = buildUpstreamFetchTarget(
            state = _state.value,
            editingChannelType = editingChannel?.type,
            settingSource = settingSource,
        ) ?: throw ApiException("请先填写密钥再获取上游模型")
        return when (target) {
            is UpstreamFetchTarget.SavedChannel -> apis.channelApi.fetchModels(target.channelId)
            is UpstreamFetchTarget.Preview -> apis.channelApi.fetchModels(target.request)
        }
    }

    // ---- Groups ----

    fun toggleGroup(groupName: String) {
        editFormState { st ->
            val next = if (groupName in st.selectedGroups) {
                st.selectedGroups - groupName
            } else {
                st.selectedGroups + groupName
            }
            st.copy(selectedGroups = next, errors = st.errors.without(ChannelFormField.Groups))
        }
    }

    fun createNewGroup(name: String, ratio: Double, desc: String, usable: Boolean) {
        if (_state.value.isSaving || _state.value.newGroupSheet.isSubmitting) return
        _state.update { it.copy(newGroupSheet = it.newGroupSheet.started()) }
        viewModelScope.launch {
            try {
                val created = apis.groupApi.createGroup(
                    name = name,
                    ratio = ratio,
                    desc = desc,
                    usable = usable,
                )
                session.notifyChannelsChanged()
                _state.update { st ->
                    val nextGroups = (st.availableGroups.filterNot { it.name == created.name } + created)
                        .sortedWith(compareBy<GroupInfo> { it.name != "default" }.thenBy { it.name })
                    val nextSelected = if (st.isSaving || created.name in st.selectedGroups) {
                        st.selectedGroups
                    } else {
                        st.selectedGroups + created.name
                    }
                    st.copy(
                        newGroupSheet = st.newGroupSheet.succeeded(),
                        availableGroups = nextGroups,
                        selectedGroups = nextSelected,
                        errors = st.errors.without(ChannelFormField.Groups),
                        message = UiMessage(text = "已创建分组「${created.name}」"),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: PartialSaveException) {
                session.notifyChannelsChanged()
                val groups = runSuspendCatching { apis.groupApi.getGroupsForEditing() }.getOrNull()
                _state.update { it.afterPartialGroupCreation(groups, e.describe(GroupApi::optionLabel)) }
            } catch (e: Exception) {
                // 错误显示在弹层里：提示条会被模态弹层挡住。
                val shortErr = shortenServerMessage(e.message ?: "未知错误")
                _state.update { it.copy(newGroupSheet = it.newGroupSheet.failed("创建分组失败：$shortErr")) }
            } finally {
                _state.update { it.copy(newGroupSheet = it.newGroupSheet.idle()) }
            }
        }
    }

    fun setGroupDraft(draft: GroupDraft?) {
        _state.update {
            if (it.newGroupSheet.isSubmitting) it else it.copy(groupDraft = draft, newGroupSheet = it.newGroupSheet.clearedError())
        }
    }

    // ---- Save ----

    fun save() {
        val cur = _state.value
        if (cur.isSaving) return

        val validated = when (val result = validateChannelForm(cur, container.json)) {
            is ChannelFormValidationResult.Invalid -> {
                _state.update {
                    it.copy(
                        errors = result.errors,
                        validationTick = it.validationTick + 1,
                        message = UiMessage(text = result.errors.firstErrorMessage.orEmpty()),
                    )
                }
                return
            }
            is ChannelFormValidationResult.Valid -> result.data
        }

        // 同步进入 isSaving，确保在协程调度前发生的输入也会立即被 editFormState 冻结。
        _state.update { it.copy(isSaving = true, errors = FormErrors()) }
        viewModelScope.launch {
            runFormSave(
                state = _state,
                submitted = cur,
                onSaved = { session.notifyChannelsChanged() },
            ) { submitted ->
                if (isEdit && channelId != null) {
                    val existing = editingChannel ?: apis.channelApi.getById(channelId)
                    val (effectiveSettingSource, effectiveSettingsSource) = if (editingChannel != null) {
                        settingSource to settingsSource
                    } else {
                        val decoded = decodeChannelExtended(existing)
                        decoded.settingSource to decoded.settingsSource
                    }
                    val req = buildChannelUpdateRequest(
                        existing = existing,
                        state = submitted,
                        validated = validated,
                        settingSource = effectiveSettingSource,
                        settingsSource = effectiveSettingsSource,
                    )
                    apis.channelApi.update(req)
                    "已保存渠道 #$channelId"
                } else {
                    val req = buildChannelCreateRequest(state = submitted, validated = validated)
                    val res = apis.channelApi.create(req)
                    val createdCount = res.ids.size.takeIf { it > 0 } ?: 1
                    val singleId = res.id ?: res.ids.firstOrNull()
                    if (createdCount > 1) {
                        "已批量创建 $createdCount 个渠道"
                    } else if (singleId != null && singleId > 0L) {
                        "已创建渠道 #$singleId"
                    } else {
                        "已创建渠道「${validated.name}」"
                    }
                }
            }
        }
    }

    fun clearMessage(id: Long) {
        _state.update { if (it.message?.id == id) it.copy(message = null) else it }
    }

    companion object {
        fun factory(container: AppContainer, session: SiteSession, channelId: Long?): ViewModelProvider.Factory = viewModelFactory {
            initializer { ChannelFormViewModel(container, session, channelId) }
        }
    }
}
