package com.newapi.ops.ui.admin.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.GroupApi
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.data.PartialSaveException
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.state.ReadGeneration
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

data class GroupsState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isSaving: Boolean = false,
    /** 新建、编辑分组弹层的提交状态（同一时间只开一个）。 */
    val sheet: SheetSubmitState = SheetSubmitState(),
    val groupDraft: GroupDraft? = null,
    val error: String? = null,
    val groups: List<GroupInfo> = emptyList(),
    val hasFullConfig: Boolean = false,
    val channelCounts: Map<String, Int>? = null,
    val userCounts: Map<String, Int>? = null,
    val channelsTruncated: Boolean = false,
    val usersTruncated: Boolean = false,
    val message: UiMessage? = null,
) {
    fun channelCountLabel(name: String): String = formatCount(channelCounts, channelsTruncated, name)
    fun userCountLabel(name: String): String = formatCount(userCounts, usersTruncated, name)

    private fun formatCount(counts: Map<String, Int>?, truncated: Boolean, name: String): String =
        if (counts == null) "—" else (counts[name] ?: 0).let { if (truncated) "≥$it" else "$it" }
}

class GroupsViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis

    private val _state = MutableStateFlow(GroupsState())
    val state: StateFlow<GroupsState> = _state.asStateFlow()
    private val reads = ReadGeneration()

    val currentSite = container.siteStore.siteFlow(siteId, viewModelScope)

    init {
        load(showSkeleton = true)
    }

    fun refresh() {
        if (!_state.value.isSaving) load(showSkeleton = false)
    }

    private fun load(showSkeleton: Boolean) {
        val token = reads.startRead()
        val isRoot = container.siteStore.getSite(siteId)?.user?.isRoot == true
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isLoading = showSkeleton && it.groups.isEmpty(),
                    isRefreshing = !showSkeleton,
                    error = if (showSkeleton) null else it.error,
                )
            }
            try {
                coroutineScope {
                    val groupsDef = async {
                        if (isRoot) apis.groupApi.getGroupsForEditing()
                        else apis.groupApi.getGroups(isRoot = false)
                    }
                    val channelsDef = async {
                        runSuspendCatching { apis.channelApi.list(page = 1, pageSize = 100) }.getOrNull()
                    }
                    val usersDef = async {
                        runSuspendCatching { apis.userApi.listUsers(page = 1, pageSize = 100) }.getOrNull()
                    }
                    val groups = groupsDef.await()
                    val chPage = channelsDef.await()
                    val uPage = usersDef.await()
                    if (!reads.isCurrent(token)) return@coroutineScope
                    val chCounts = chPage?.let { p ->
                        buildMap {
                            p.items.forEach { ch -> ch.groupList.forEach { g -> put(g, (get(g) ?: 0) + 1) } }
                        }
                    }
                    val uCounts = uPage?.let { p ->
                        buildMap {
                            p.safeItems.filterNot { it.isDeleted }.forEach { u ->
                                val g = u.group.ifBlank { "default" }
                                put(g, (get(g) ?: 0) + 1)
                            }
                        }
                    }
                    _state.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = null,
                            groups = groups,
                            hasFullConfig = isRoot,
                            channelCounts = chCounts,
                            userCounts = uCounts,
                            channelsTruncated = chPage != null && chPage.total > chPage.items.size,
                            usersTruncated = uPage != null && uPage.total > uPage.safeItems.size,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!reads.isCurrent(token)) return@launch
                val msg = shortenServerMessage(e.message ?: "加载分组失败")
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        hasFullConfig = false,
                        groups = if (isRoot) emptyList() else it.groups,
                        error = if (isRoot || it.groups.isEmpty()) msg else null,
                        message = if (!isRoot && it.groups.isNotEmpty()) UiMessage(msg) else null,
                    )
                }
            }
        }
    }

    private fun canWrite(name: String? = null, deleting: Boolean = false): Boolean {
        val current = _state.value
        if (current.isSaving || !current.hasFullConfig || container.siteStore.getSite(siteId)?.user?.isRoot != true) {
            return false
        }
        return name == null || current.groups.any { it.name == name && (deleting || it.ratio != null) }
    }

    fun createGroup(name: String, ratio: Double, desc: String, usable: Boolean) {
        if (!canWrite()) return
        reads.invalidate()
        _state.update { it.copy(isSaving = true, isRefreshing = false, sheet = it.sheet.started()) }
        viewModelScope.launch {
            try {
                apis.groupApi.createGroup(name = name, ratio = ratio, desc = desc, usable = usable)
                session.notifyChannelsChanged()
                _state.update { it.copy(sheet = it.sheet.succeeded()) }
                emitSnackbar("已创建分组「$name」")
                load(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PartialSaveException) {
                onPartialSave()
                _state.update { it.copy(sheet = it.sheet.failed(e.describe(GroupApi::optionLabel))) }
            } catch (e: Exception) {
                _state.update { it.copy(sheet = it.sheet.failed(shortenServerMessage(e.message ?: "创建分组失败"))) }
            } finally {
                _state.update { it.copy(isSaving = false, sheet = it.sheet.idle()) }
            }
        }
    }

    fun updateGroup(name: String, ratio: Double, desc: String, usable: Boolean) {
        if (!canWrite(name)) return
        reads.invalidate()
        _state.update { it.copy(isSaving = true, isRefreshing = false, sheet = it.sheet.started()) }
        viewModelScope.launch {
            try {
                apis.groupApi.updateGroup(name = name, ratio = ratio, desc = desc, usable = usable)
                session.notifyChannelsChanged()
                _state.update { it.copy(sheet = it.sheet.succeeded()) }
                emitSnackbar("已保存分组「$name」")
                load(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PartialSaveException) {
                onPartialSave()
                _state.update { it.copy(sheet = it.sheet.failed(e.describe(GroupApi::optionLabel))) }
            } catch (e: Exception) {
                _state.update { it.copy(sheet = it.sheet.failed(shortenServerMessage(e.message ?: "保存分组失败"))) }
            } finally {
                _state.update { it.copy(isSaving = false, sheet = it.sheet.idle()) }
            }
        }
    }

    fun deleteGroup(name: String) {
        if (!canWrite(name, deleting = true)) return
        if (name == "default") {
            emitSnackbar("default 是兜底分组，不能删除")
            return
        }
        reads.invalidate()
        _state.update { it.copy(isSaving = true, isRefreshing = false) }
        viewModelScope.launch {
            try {
                apis.groupApi.deleteGroup(name)
                session.notifyChannelsChanged()
                emitSnackbar("已删除分组「$name」")
                load(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PartialSaveException) {
                onPartialSave()
                emitSnackbar(e.describe(GroupApi::optionLabel))
            } catch (e: Exception) {
                emitSnackbar(shortenServerMessage(e.message ?: "删除分组失败"))
            } finally {
                _state.update { it.copy(isSaving = false) }
            }
        }
    }

    fun setGroupDraft(draft: GroupDraft?) {
        _state.update {
            if (it.sheet.isSubmitting) it else it.copy(groupDraft = draft, sheet = it.sheet.clearedError())
        }
    }

    /** 服务端已写入一部分：通知依赖方并重新读取权威值。 */
    private fun onPartialSave() {
        session.notifyChannelsChanged()
        load(showSkeleton = false)
    }

    fun clearMessage(id: Long) {
        _state.update { cur -> if (cur.message?.id == id) cur.copy(message = null) else cur }
    }

    private fun emitSnackbar(text: String) {
        _state.update { it.copy(message = UiMessage(text)) }
    }

    companion object {
        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { GroupsViewModel(container, session) }
        }
    }
}
