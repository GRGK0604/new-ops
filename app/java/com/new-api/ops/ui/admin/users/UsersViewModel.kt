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
import com.newapi.ops.ui.common.UiMessage
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.newapi.ops.ui.state.paging.PageBatch
import com.newapi.ops.ui.state.paging.PageSession
import com.newapi.ops.ui.state.paging.ListSearch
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

/**
 * 新建用户弹层的完整状态（草稿、提交中、错误与可见性），由 ViewModel 持有：
 * 配置变更、安全验证取消或提交报错后都保留原草稿，弹层显示与错误直接由状态驱动。
 */
data class CreateUserSheetState(
    val username: String = "",
    val password: String = "",
    val displayName: String = "",
    val role: Int = 1,
    val isSubmitting: Boolean = false,
    val error: String? = null,
    /** 安全验证弹层露面后暂时隐藏，避免验证完成瞬间闪回表单；取消验证或接口报错时恢复展示。 */
    val hidden: Boolean = false,
) {
    fun validate(canCreateAdmin: Boolean): Pair<NewUserDraft?, String?> {
        val trimmedUsername = username.trim()
        return when {
            trimmedUsername.isEmpty() -> null to "请输入用户名"
            password.length < 8 -> null to "密码至少需要 8 位"
            else -> NewUserDraft(
                username = trimmedUsername,
                password = password,
                displayName = displayName.trim(),
                role = if (canCreateAdmin && role >= 10) 10 else 1,
            ) to null
        }
    }

    fun hiddenForVerify(): CreateUserSheetState = copy(hidden = true)

    fun restoredAfterVerifyCancel(): CreateUserSheetState = copy(isSubmitting = false, hidden = false)

    fun failed(message: String): CreateUserSheetState = copy(isSubmitting = false, hidden = false, error = message)
}

data class UsersState(
    val paging: PagingState = PagingState(),
    /** 新建用户弹层状态；null 表示未打开。 */
    val createSheet: CreateUserSheetState? = null,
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
    private val verifier = SecurityVerifier<NewUserDraft>(
        scope = viewModelScope,
        session = session,
        onVerified = { draft, proof -> submitCreate(draft, securityProof = proof) },
        onSheetShown = ::hideCreateSheetForVerify,
        onDismissed = { restoreCreateSheetAfterVerify() },
    )

    /** 创建管理员前的安全验证弹层状态；null 表示没有在进行的验证。 */
    val securityVerify = verifier.state

    private val _state = MutableStateFlow(UsersState())
    val state: StateFlow<UsersState> = _state.asStateFlow()

    val currentSite = container.siteStore.siteFlow(siteId, viewModelScope)
    val statuses = container.statuses
    val userRevision = session.userRevision

    private val pager = PageSession<UserQuery, AdminUser>(viewModelScope)
    val search = ListSearch(
        scope = viewModelScope,
        query = { _state.value.query },
        update = { open, text -> _state.update { it.copy(isSearching = open, query = text) } },
        reload = { reload(showSkeleton = false) },
    )
    private var lastObservedRevision = -1L
    private var createInFlight = false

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
        search.cancelPending()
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

    fun openCreateSheet() {
        if (_state.value.createSheet != null || verifier.isActive || createInFlight) return
        _state.update { it.copy(createSheet = CreateUserSheetState()) }
    }

    fun dismissCreateSheet() {
        val sheet = _state.value.createSheet ?: return
        if (sheet.isSubmitting || verifier.isActive || createInFlight) return
        _state.update { it.copy(createSheet = null) }
    }

    fun updateCreateUsername(value: String) = updateCreateDraft { it.copy(username = value, error = null) }

    fun updateCreatePassword(value: String) = updateCreateDraft { it.copy(password = value, error = null) }

    fun updateCreateDisplayName(value: String) = updateCreateDraft { it.copy(displayName = value, error = null) }

    fun updateCreateRole(role: Int) = updateCreateDraft { it.copy(role = role, error = null) }

    private fun updateCreateDraft(transform: (CreateUserSheetState) -> CreateUserSheetState) {
        _state.update { st ->
            val sheet = st.createSheet ?: return@update st
            if (sheet.isSubmitting) st else st.copy(createSheet = transform(sheet))
        }
    }

    fun submitCreateSheet() {
        val sheet = _state.value.createSheet ?: return
        if (sheet.isSubmitting || verifier.isActive || createInFlight) return
        val isRoot = container.siteStore.getSite(siteId)?.user?.isRoot == true
        val (draft, error) = sheet.validate(canCreateAdmin = isRoot)
        if (error != null || draft == null) {
            _state.update { it.copy(createSheet = sheet.copy(error = error)) }
            return
        }
        if (draft.role >= 10) {
            _state.update { it.copy(createSheet = sheet.copy(isSubmitting = true, error = null)) }
            verifier.start(
                prompt = SecurityVerifyPrompt(
                    scope = "admin.user.create",
                    context = buildJsonObject { put("role", draft.role) },
                    title = "创建管理员验证",
                    subtitle = "创建管理员账号「${draft.username}」前需要验证身份",
                ),
                request = draft,
            )
        } else {
            submitCreate(draft, securityProof = null)
        }
    }

    fun submitSecurityVerify(method: String, password: String, code: String) = verifier.submit(method, password, code)

    fun clearSecurityVerifyError() = verifier.clearError()

    fun dismissSecurityVerify() = verifier.dismiss()

    private fun hideCreateSheetForVerify() {
        _state.update { st ->
            val sheet = st.createSheet ?: return@update st
            st.copy(createSheet = sheet.hiddenForVerify())
        }
    }

    private fun restoreCreateSheetAfterVerify() {
        _state.update { st ->
            val sheet = st.createSheet ?: return@update st
            st.copy(createSheet = sheet.restoredAfterVerifyCancel())
        }
    }

    private fun submitCreate(draft: NewUserDraft, securityProof: String?) {
        if (createInFlight) return
        createInFlight = true
        viewModelScope.launch {
            _state.update { st ->
                st.copy(createSheet = st.createSheet?.copy(isSubmitting = true, error = null))
            }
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
                _state.update { it.copy(createSheet = null) }
                val roleText = if (draft.role >= 10) "管理员" else "用户"
                emitMessage("已创建$roleText「${draft.username.trim()}」")
                reload(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = shortenServerMessage(e.message ?: "创建用户失败")
                _state.update { st ->
                    val sheet = st.createSheet
                    if (sheet != null) {
                        st.copy(createSheet = sheet.failed(msg))
                    } else {
                        st.copy(message = UiMessage(msg))
                    }
                }
            } finally {
                createInFlight = false
                _state.update { st ->
                    val sheet = st.createSheet
                    if (sheet != null && sheet.isSubmitting) {
                        st.copy(createSheet = sheet.restoredAfterVerifyCancel())
                    } else {
                        st
                    }
                }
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
