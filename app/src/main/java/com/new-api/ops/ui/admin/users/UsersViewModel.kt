package com.newapi.ops.ui.admin.users

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.data.model.AdminUser
import com.newapi.ops.ui.common.PagingState
import com.newapi.ops.ui.common.SecurityVerifier
import com.newapi.ops.ui.common.SecurityVerifyPrompt
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.common.UiMessage
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.newapi.ops.ui.state.paging.PageBatch
import com.newapi.ops.ui.state.paging.PageSession
import com.newapi.ops.ui.state.paging.QueryDebouncer
import com.newapi.ops.util.runSuspendCatching
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class UserStatusFilter(val label: String, val param: Int?) {
    All("全部", null),
    Enabled("启用", 1),
    Disabled("禁用", 2),
}

enum class UserRoleFilter(val label: String, val param: Int?) {
    All("全部角色", null),
    Common("普通用户", 1),
    Admin("管理员", 10),
    Root("超级管理员", 100),
}

enum class UserSort(val label: String, val sortBy: String?, val sortOrder: String?) {
    IdDesc("ID（新→旧）", "id", "desc"),
    QuotaDesc("余额（高→低）", "quota", "desc"),
    QuotaAsc("余额（低→高）", "quota", "asc"),
    UsernameAsc("用户名（A→Z）", "username", "asc"),
    GroupAsc("分组", "group", "asc"),
    CreatedDesc("注册时间（新→旧）", "created_at", "desc"),
    LastLoginDesc("最近登录", "last_login_at", "desc"),
}

/** 已提交给服务端的查询条件。分页会话按它比对首屏与追加。 */
private data class UserQuery(
    val keyword: String,
    val status: UserStatusFilter,
    val role: UserRoleFilter,
    val group: String?,
    val sort: UserSort,
)

/** 新建用户的输入。创建管理员时先做安全验证，验证通过后用它提交。 */
data class NewUserDraft(
    val username: String,
    val password: String,
    val displayName: String,
    val role: Int,
)

data class UsersState(
    val paging: PagingState = PagingState(),
    /** 新建用户弹层的提交状态。 */
    val createSheet: SheetSubmitState = SheetSubmitState(),
    val users: List<AdminUser> = emptyList(),
    val groups: List<GroupInfo> = emptyList(),
    val query: String = "",
    val isSearching: Boolean = false,
    val statusFilter: UserStatusFilter = UserStatusFilter.All,
    val roleFilter: UserRoleFilter = UserRoleFilter.All,
    val groupFilter: String? = null,
    val sort: UserSort = UserSort.IdDesc,
    val message: UiMessage? = null,
) {
    val hasActiveFilters: Boolean
        get() = query.isNotBlank() ||
            statusFilter != UserStatusFilter.All ||
            roleFilter != UserRoleFilter.All ||
            !groupFilter.isNullOrBlank()
}

class UsersViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis
    private val verifier = SecurityVerifier<NewUserDraft>(viewModelScope, apis.selfApi)

    /** 创建管理员前的安全验证弹层状态；null 表示没有在进行的验证。 */
    val securityVerify = verifier.state

    private val _state = MutableStateFlow(UsersState())
    val state: StateFlow<UsersState> = _state.asStateFlow()

    val currentSite = container.siteStore.siteFlow(siteId, viewModelScope)
    val statuses = container.statuses
    val userRevision = session.userRevision

    private val pager = PageSession<UserQuery, AdminUser>(viewModelScope)
    private val debouncer = QueryDebouncer(viewModelScope)
    private var lastObservedRevision = -1L

    init {
        loadGroups()
        reload(showSkeleton = true)
    }


    fun onRevisionChanged(revision: Long) {
        val revChanged = lastObservedRevision >= 0L && lastObservedRevision != revision
        lastObservedRevision = revision
        if (revChanged) {
            reload(showSkeleton = false)
        }
    }

    fun refresh() {
        loadGroups()
        reload(showSkeleton = false, showRefreshIndicator = true)
    }

    fun setSearching(open: Boolean) {
        if (!open && _state.value.query.isNotEmpty()) {
            _state.update { it.copy(isSearching = false, query = "") }
            debouncer.commitNow { reload(showSkeleton = false) }
        } else {
            _state.update { it.copy(isSearching = open) }
        }
    }

    fun updateQuery(newQuery: String) {
        _state.update { it.copy(query = newQuery) }
        debouncer.schedule { reload(showSkeleton = false) }
    }

    fun submitSearch() {
        debouncer.commitNow { reload(showSkeleton = false) }
    }

    fun setStatusFilter(filter: UserStatusFilter) {
        if (_state.value.statusFilter == filter) return
        _state.update { it.copy(statusFilter = filter) }
        reload(showSkeleton = false)
    }

    fun setRoleFilter(filter: UserRoleFilter) {
        if (_state.value.roleFilter == filter) return
        _state.update { it.copy(roleFilter = filter) }
        reload(showSkeleton = false)
    }

    fun setGroupFilter(group: String?) {
        if (_state.value.groupFilter == group) return
        _state.update { it.copy(groupFilter = group) }
        reload(showSkeleton = false)
    }

    fun setSort(sort: UserSort) {
        if (_state.value.sort == sort) return
        _state.update { it.copy(sort = sort) }
        reload(showSkeleton = false)
    }

    fun resetFilters() {
        debouncer.cancel()
        _state.update {
            it.copy(
                isSearching = false,
                query = "",
                statusFilter = UserStatusFilter.All,
                roleFilter = UserRoleFilter.All,
                groupFilter = null,
            )
        }
        reload(showSkeleton = false)
    }

    private fun loadGroups() {
        val isRoot = container.siteStore.getSite(siteId)?.user?.isRoot == true
        viewModelScope.launch {
            runSuspendCatching { apis.groupApi.getGroups(isRoot) }.onSuccess { groups ->
                _state.update { it.copy(groups = groups) }
            }
        }
    }

    fun reload(showSkeleton: Boolean = false, showRefreshIndicator: Boolean = false) {
        val snapshot = _state.value
        pager.reload(
            query = UserQuery(
                keyword = snapshot.query,
                status = snapshot.statusFilter,
                role = snapshot.roleFilter,
                group = snapshot.groupFilter,
                sort = snapshot.sort,
            ),
            showSkeleton = showSkeleton,
            showRefreshIndicator = showRefreshIndicator,
            hasExistingItems = snapshot.users.isNotEmpty(),
            updatePaging = { transform -> _state.update { it.copy(paging = transform(it.paging)) } },
            fetchPage = { query, page ->
                val data = fetchPage(page, query)
                PageBatch(data.safeItems, data.total)
            },
            onLoaded = { loaded ->
                _state.update { it.copy(paging = loaded.paging, users = loaded.items.distinctBy { u -> u.id }) }
            },
            onError = { msg, _ ->
                _state.update {
                    it.copy(
                        paging = it.paging.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = if (it.users.isEmpty()) msg else null,
                        ),
                        message = if (it.users.isNotEmpty()) UiMessage(msg) else null,
                    )
                }
            },
            fallbackError = "加载用户列表失败",
        )
    }

    fun loadNextPage(retry: Boolean = false) {
        pager.loadMore(
            paging = _state.value.paging,
            retry = retry,
            updatePaging = { transform -> _state.update { it.copy(paging = transform(it.paging)) } },
            fetchPage = { query, page ->
                val data = fetchPage(page, query)
                PageBatch(data.safeItems, data.total)
            },
            onAppended = { loaded ->
                _state.update { st ->
                    // 去重只影响展示；是否还有下一页由会话按服务端原始条数决定。
                    st.copy(
                        paging = loaded.paging,
                        users = (st.users + loaded.items).distinctBy { it.id },
                    )
                }
            },
            fallbackError = "加载更多用户失败",
        )
    }

    /** 普通用户：直接提交，结果写进弹层的提交状态。 */
    fun createUser(draft: NewUserDraft) = submitCreate(draft, securityProof = null)

    /** 管理员：先做安全验证（新建弹层此时已收起），通过后在 [onSecurityVerified] 里提交。 */
    fun requestAdminCreate(draft: NewUserDraft) {
        verifier.start(
            prompt = SecurityVerifyPrompt(
                scope = "admin.user.create",
                context = buildJsonObject { put("role", draft.role) },
                title = "创建管理员验证",
                subtitle = "创建管理员账号「${draft.username}」前需要验证身份",
            ),
            request = draft,
        )
    }

    fun submitSecurityVerify(method: String, password: String, code: String) = verifier.submit(method, password, code)

    fun clearSecurityVerifyError() = verifier.clearError()

    fun dismissSecurityVerify() = verifier.dismiss()

    fun onSecurityVerified() {
        val (draft, proof) = verifier.takeVerified() ?: return
        submitCreate(draft, securityProof = proof)
    }

    fun clearCreateError() {
        _state.update { it.copy(createSheet = it.createSheet.clearedError()) }
    }

    private fun submitCreate(draft: NewUserDraft, securityProof: String?) {
        if (_state.value.createSheet.isSubmitting) return
        viewModelScope.launch {
            _state.update { it.copy(createSheet = it.createSheet.started()) }
            try {
                apis.userApi.createUser(
                    username = draft.username,
                    password = draft.password,
                    displayName = draft.displayName,
                    role = draft.role,
                    securityProof = securityProof,
                )
                session.notifyUsersChanged()
                lastObservedRevision = session.userRevision.value
                _state.update { it.copy(createSheet = it.createSheet.succeeded()) }
                val roleText = if (draft.role >= 10) "管理员" else "用户"
                emitMessage("已创建$roleText「${draft.username.trim()}」")
                reload(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = shortenServerMessage(e.message ?: "创建用户失败")
                if (securityProof == null) {
                    _state.update { it.copy(createSheet = it.createSheet.failed(msg)) }
                } else {
                    // 管理员创建时新建弹层已收起，错误用提示条报告。
                    _state.update { it.copy(createSheet = it.createSheet.idle()) }
                    emitMessage(msg)
                }
            } finally {
                _state.update { if (it.createSheet.isSubmitting) it.copy(createSheet = it.createSheet.idle()) else it }
            }
        }
    }

    fun showMessage(text: String) = emitMessage(text)

    private suspend fun fetchPage(page: Int, s: UserQuery) = run {
        val useSearch = s.keyword.isNotBlank() ||
            s.status.param != null ||
            s.role.param != null ||
            !s.group.isNullOrBlank()
        if (useSearch) {
            apis.userApi.searchUsers(
                keyword = s.keyword,
                group = s.group,
                role = s.role.param,
                status = s.status.param,
                page = page,
                pageSize = PAGE_SIZE,
                sortBy = s.sort.sortBy,
                sortOrder = s.sort.sortOrder,
            )
        } else {
            apis.userApi.listUsers(
                page = page,
                pageSize = PAGE_SIZE,
                sortBy = s.sort.sortBy,
                sortOrder = s.sort.sortOrder,
            )
        }
    }

    fun clearMessage(id: Long) {
        _state.update { cur -> if (cur.message?.id == id) cur.copy(message = null) else cur }
    }

    private fun emitMessage(text: String) {
        _state.update { it.copy(message = UiMessage(text)) }
    }

    companion object {
        private const val PAGE_SIZE = 20

        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { UsersViewModel(container, session) }
        }
    }
}
