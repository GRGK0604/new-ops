package com.newapi.ops.ui.admin.users

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.ui.common.SecurityVerifier
import com.newapi.ops.ui.common.SecurityVerifyPrompt
import com.newapi.ops.ui.common.UiMessage
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.newapi.ops.ui.state.ReadGeneration
import com.newapi.ops.util.formatQuota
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

class UserDetailViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
    private val userId: Long,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis
    private val verifier = SecurityVerifier<UserVerifyRequest>(
        scope = viewModelScope,
        session = session,
        onVerified = ::executeVerifiedRequest,
        onSheetShown = ::hideEditSheetForVerify,
        onDismissed = ::onVerifyDismissed,
    )

    /** 安全验证弹层状态；null 表示没有在进行的验证。 */
    val securityVerify = verifier.state

    private val _state = MutableStateFlow(UserDetailState())
    val state: StateFlow<UserDetailState> = _state.asStateFlow()

    val currentSite = container.siteStore.siteFlow(siteId, viewModelScope)
    val statuses = container.statuses

    /** 读代次：开始或完成修改时作废在途的旧读，避免慢 GET 把刚改好的字段画回旧值。 */
    private val reads = ReadGeneration()

    init {
        load(showSkeleton = true)
    }

    /** 写操作接管加载状态，已失效的读取不能再结束下一次刷新。 */
    private fun invalidateReads() {
        reads.invalidate()
        _state.update { it.copy(isLoading = false, isRefreshing = false) }
    }

    fun refresh() {
        if (_state.value.isBusy || _state.value.deletedMessage != null) return
        load(showSkeleton = false)
    }

    private fun load(showSkeleton: Boolean) {
        val isRoot = container.siteStore.getSite(siteId)?.user?.isRoot == true
        val readToken = reads.startRead()
        viewModelScope.launch {
            if (!reads.isCurrent(readToken)) return@launch
            _state.update {
                it.copy(
                    isLoading = showSkeleton && it.user == null,
                    isRefreshing = !showSkeleton,
                    error = if (showSkeleton) null else it.error,
                )
            }
            try {
                coroutineScope {
                    val userDef = async { apis.userApi.getUser(userId) }
                    val groupsDef = async { runSuspendCatching { apis.groupApi.getGroups(isRoot) }.getOrNull() }
                    val user = userDef.await()
                    val groups = groupsDef.await()
                    if (!reads.isCurrent(readToken)) return@coroutineScope
                    _state.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = null,
                            user = user,
                            groups = groups ?: it.groups,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!reads.isCurrent(readToken)) return@launch
                val msg = shortenServerMessage(e.message ?: "加载用户详情失败")
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = if (it.user == null) msg else null,
                        message = if (it.user != null) UiMessage(msg) else null,
                    )
                }
            }
        }
    }

    // —— 弹层开关与草稿 ——

    fun openAdjustQuotaSheet() {
        val st = _state.value
        if (st.user == null || st.isBusy || st.activeSheet != null || verifier.isActive) return
        _state.update { it.copy(activeSheet = UserDetailSheet.AdjustQuota()) }
    }

    fun openChangeGroupSheet() {
        val st = _state.value
        if (st.user == null || st.isBusy || st.activeSheet != null || verifier.isActive) return
        _state.update { it.copy(activeSheet = UserDetailSheet.ChangeGroup()) }
    }

    fun openEditProfileSheet() {
        val st = _state.value
        val user = st.user ?: return
        if (st.isBusy || st.activeSheet != null || verifier.isActive) return
        _state.update {
            it.copy(
                activeSheet = UserDetailSheet.EditProfile(
                    displayName = user.displayName,
                    remark = user.remark.orEmpty(),
                ),
            )
        }
    }

    fun dismissSheet() {
        val sheet = _state.value.activeSheet ?: return
        if (sheet.isSubmitting || verifier.isActive) return
        _state.update { it.copy(activeSheet = null) }
    }

    fun updateQuotaMode(mode: QuotaAdjustMode) = updateAdjustQuotaSheet {
        it.copy(mode = mode, error = null)
    }

    fun updateQuotaAmount(amountText: String) = updateAdjustQuotaSheet {
        it.copy(amountText = amountText, error = null)
    }

    fun updateEditDisplayName(value: String) = updateEditProfileSheet {
        it.copy(displayName = value, error = null)
    }

    fun updateEditRemark(value: String) = updateEditProfileSheet {
        it.copy(remark = value, error = null)
    }

    fun updateEditPassword(value: String) = updateEditProfileSheet {
        it.copy(newPassword = value, error = null)
    }

    private fun updateAdjustQuotaSheet(transform: (UserDetailSheet.AdjustQuota) -> UserDetailSheet.AdjustQuota) {
        _state.update { st ->
            val sheet = st.activeSheet as? UserDetailSheet.AdjustQuota ?: return@update st
            if (sheet.isSubmitting) st else st.copy(activeSheet = transform(sheet))
        }
    }

    private fun updateEditProfileSheet(transform: (UserDetailSheet.EditProfile) -> UserDetailSheet.EditProfile) {
        _state.update { st ->
            val sheet = st.activeSheet as? UserDetailSheet.EditProfile ?: return@update st
            if (sheet.isSubmitting) st else st.copy(activeSheet = transform(sheet))
        }
    }

    fun submitAdjustQuota() {
        val target = _state.value.user ?: return
        val sheet = _state.value.activeSheet as? UserDetailSheet.AdjustQuota ?: return
        if (sheet.isSubmitting || _state.value.isBusy) return
        val status = container.statusFor(siteId)
        val (quotaValue, error) = sheet.resolveQuota(status)
        if (error != null || quotaValue == null) {
            _state.update { it.copy(activeSheet = sheet.copy(error = error)) }
            return
        }
        val mode = sheet.mode
        viewModelScope.launch {
            invalidateReads()
            _state.update { it.copy(isBusy = true, activeSheet = sheet.copy(isSubmitting = true, error = null)) }
            try {
                apis.userApi.adjustQuota(target.id, mode.apiKey, quotaValue)
                invalidateReads()
                session.notifyUsersChanged()
                val amountText = formatQuota(quotaValue, status)
                val msg = when (mode) {
                    QuotaAdjustMode.Add -> "已为 ${target.username} 增加 $amountText"
                    QuotaAdjustMode.Subtract -> "已为 ${target.username} 扣减 $amountText"
                    QuotaAdjustMode.Override -> "已将 ${target.username} 的余额设为 $amountText"
                }
                _state.update { it.copy(activeSheet = null) }
                emitMessage(msg)
                load(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = shortenServerMessage(e.message ?: "调整额度失败")
                _state.update { st ->
                    val cur = st.activeSheet as? UserDetailSheet.AdjustQuota
                    st.copy(activeSheet = cur?.copy(isSubmitting = false, error = msg) ?: st.activeSheet)
                }
            } finally {
                _state.update { st ->
                    val cur = st.activeSheet as? UserDetailSheet.AdjustQuota
                    st.copy(
                        isBusy = false,
                        activeSheet = if (cur != null && cur.isSubmitting) cur.copy(isSubmitting = false) else st.activeSheet,
                    )
                }
            }
        }
    }

    fun changeGroup(newGroup: String) {
        val target = _state.value.user ?: return
        if (_state.value.isBusy) return
        viewModelScope.launch {
            invalidateReads()
            _state.update { st ->
                val cur = st.activeSheet as? UserDetailSheet.ChangeGroup
                st.copy(isBusy = true, activeSheet = cur?.copy(isSubmitting = true) ?: st.activeSheet)
            }
            try {
                apis.userApi.updateUser(
                    id = target.id,
                    username = target.username,
                    displayName = target.displayName,
                    group = newGroup,
                    remark = target.remark.orEmpty(),
                )
                invalidateReads()
                session.notifyUsersChanged()
                // 只改这次修改的字段，其余字段保留最新值。
                _state.update { it.copy(user = it.user?.copy(group = newGroup), activeSheet = null) }
                emitMessage("已将 ${target.username} 移至 $newGroup 分组")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(shortenServerMessage(e.message ?: "修改分组失败"))
            } finally {
                _state.update { st ->
                    val cur = st.activeSheet as? UserDetailSheet.ChangeGroup
                    st.copy(
                        isBusy = false,
                        activeSheet = if (cur != null && cur.isSubmitting) cur.copy(isSubmitting = false) else st.activeSheet,
                    )
                }
            }
        }
    }

    fun submitEditProfile() {
        if (_state.value.user == null) return
        val sheet = _state.value.activeSheet as? UserDetailSheet.EditProfile ?: return
        if (sheet.isSubmitting || _state.value.isBusy || verifier.isActive) return
        val error = sheet.validateError()
        if (error != null) {
            _state.update { it.copy(activeSheet = sheet.copy(error = error)) }
            return
        }
        val displayName = sheet.displayName.trim()
        val remark = sheet.remark.trim()
        val newPassword = sheet.newPassword.takeIf { it.isNotEmpty() }
        if (newPassword != null) {
            _state.update { it.copy(activeSheet = sheet.copy(isSubmitting = true, error = null)) }
            requestVerify(UserVerifyRequest.UpdatePassword(displayName, remark, newPassword))
        } else {
            submitProfile(displayName, remark, newPassword = null, securityProof = null)
        }
    }

    private fun submitProfile(
        displayName: String,
        remark: String,
        newPassword: String?,
        securityProof: String?,
    ) {
        val target = _state.value.user ?: return
        if (_state.value.isBusy) return
        viewModelScope.launch {
            invalidateReads()
            _state.update { st ->
                val cur = st.activeSheet as? UserDetailSheet.EditProfile
                st.copy(
                    isBusy = true,
                    activeSheet = cur?.copy(isSubmitting = true, error = null) ?: st.activeSheet,
                )
            }
            try {
                apis.userApi.updateUser(
                    id = target.id,
                    username = target.username,
                    displayName = displayName,
                    group = target.group.ifBlank { "default" },
                    remark = remark,
                    password = newPassword?.takeIf { it.isNotEmpty() },
                    securityProof = securityProof,
                )
                invalidateReads()
                session.notifyUsersChanged()
                _state.update {
                    it.copy(
                        user = it.user?.copy(
                            displayName = displayName.trim(),
                            remark = remark.trim(),
                        ),
                        activeSheet = null,
                    )
                }
                val msg = if (!newPassword.isNullOrEmpty()) {
                    "已更新 ${target.username} 的资料并重置密码"
                } else {
                    "已更新 ${target.username} 的资料"
                }
                emitMessage(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = shortenServerMessage(e.message ?: "更新用户资料失败")
                _state.update { st ->
                    val edit = st.activeSheet as? UserDetailSheet.EditProfile
                    if (edit != null) {
                        st.copy(activeSheet = edit.failed(msg))
                    } else {
                        st.copy(message = UiMessage(msg))
                    }
                }
            } finally {
                _state.update { st ->
                    val edit = st.activeSheet as? UserDetailSheet.EditProfile
                    st.copy(
                        isBusy = false,
                        activeSheet = if (edit != null && edit.isSubmitting) edit.restoredAfterVerifyCancel() else st.activeSheet,
                    )
                }
            }
        }
    }

    private fun manageAction(action: String, securityProof: String?) {
        val target = _state.value.user ?: return
        if (_state.value.isBusy) return
        viewModelScope.launch {
            invalidateReads()
            _state.update { it.copy(isBusy = true) }
            try {
                apis.userApi.manageUser(target.id, action, securityProof)
                invalidateReads()
                session.notifyUsersChanged()
                val msg = when (action) {
                    "disable" -> "已禁用用户 ${target.username}"
                    "enable" -> "已启用用户 ${target.username}"
                    "promote" -> "已将 ${target.username} 设为管理员"
                    "demote" -> "已取消 ${target.username} 的管理员身份"
                    else -> "操作已完成"
                }
                emitMessage(msg)
                load(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(shortenServerMessage(e.message ?: "操作失败"))
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    private fun deleteUser(securityProof: String?) {
        val target = _state.value.user ?: return
        if (_state.value.isBusy) return
        viewModelScope.launch {
            invalidateReads()
            _state.update { it.copy(isBusy = true) }
            try {
                apis.userApi.deleteUser(target.id, securityProof)
                invalidateReads()
                session.notifyUsersChanged()
                _state.update { it.copy(deletedMessage = "已删除用户 ${target.username}") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(shortenServerMessage(e.message ?: "删除用户失败"))
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    fun consumeDeleted() {
        _state.update { it.copy(deletedMessage = null) }
    }

    // —— 安全验证 ——

    fun requestVerify(request: UserVerifyRequest) {
        val user = _state.value.user ?: return
        if (_state.value.isBusy || verifier.isActive) return
        val prompt = when (request) {
            is UserVerifyRequest.Manage -> SecurityVerifyPrompt(
                scope = "admin.user.manage",
                context = buildJsonObject {
                    put("user_id", user.id)
                    put("action", request.action)
                },
                title = request.title,
                subtitle = request.subtitle,
            )
            is UserVerifyRequest.Delete -> SecurityVerifyPrompt(
                scope = "admin.user.delete",
                context = buildJsonObject { put("user_id", user.id) },
                title = "删除用户验证",
                subtitle = "删除用户「${request.username}」前需要验证身份",
            )
            is UserVerifyRequest.UpdatePassword -> SecurityVerifyPrompt(
                scope = "admin.user.update",
                context = buildJsonObject { put("user_id", user.id) },
                title = "重置密码验证",
                subtitle = "为「${user.username}」重置密码前需要验证身份",
            )
        }
        verifier.start(prompt, request)
    }

    fun submitSecurityVerify(method: String, password: String, code: String) = verifier.submit(method, password, code)

    fun clearSecurityVerifyError() = verifier.clearError()

    fun dismissSecurityVerify() = verifier.dismiss()

    private fun hideEditSheetForVerify() {
        _state.update { st ->
            val edit = st.activeSheet as? UserDetailSheet.EditProfile ?: return@update st
            st.copy(activeSheet = edit.hiddenForVerify())
        }
    }

    private fun onVerifyDismissed(request: UserVerifyRequest) {
        if (request is UserVerifyRequest.UpdatePassword) {
            _state.update { st ->
                val edit = st.activeSheet as? UserDetailSheet.EditProfile ?: return@update st
                st.copy(activeSheet = edit.restoredAfterVerifyCancel())
            }
        }
    }

    private fun executeVerifiedRequest(request: UserVerifyRequest, proof: String?) {
        when (request) {
            is UserVerifyRequest.Manage -> manageAction(request.action, proof)
            is UserVerifyRequest.Delete -> deleteUser(proof)
            is UserVerifyRequest.UpdatePassword -> submitProfile(
                displayName = request.displayName,
                remark = request.remark,
                newPassword = request.password,
                securityProof = proof,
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
        fun factory(container: AppContainer, session: SiteSession, userId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer { UserDetailViewModel(container, session, userId) }
        }
    }
}
