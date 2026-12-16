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
import com.newapi.ops.ui.common.SecurityVerifier
import com.newapi.ops.ui.common.SecurityVerifyPrompt
import com.newapi.ops.ui.common.SheetSubmitState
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

/** 需要安全验证的操作。验证通过后由 ViewModel 带着凭证执行。 */
sealed interface UserVerifyRequest {
    data class Manage(val action: String, val title: String, val subtitle: String) : UserVerifyRequest
    data class Delete(val username: String) : UserVerifyRequest
    data class UpdatePassword(
        val displayName: String,
        val remark: String,
        val password: String,
    ) : UserVerifyRequest
}

data class UserDetailState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isBusy: Boolean = false,
    val error: String? = null,
    val user: AdminUser? = null,
    val groups: List<GroupInfo> = emptyList(),
    /** 调额度、改分组、编辑资料三个弹层共用（同一时间只开一个）。 */
    val sheet: SheetSubmitState = SheetSubmitState(),
    /** 用户已删除：界面提示这条文案并返回上一页。 */
    val deletedMessage: String? = null,
    val message: UiMessage? = null,
)

class UserDetailViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
    private val userId: Long,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis
    private val verifier = SecurityVerifier<UserVerifyRequest>(viewModelScope, apis.selfApi)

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

    fun adjustQuota(mode: String, quotaValue: Long) {
        val target = _state.value.user ?: return
        val status = container.statusFor(siteId)
        if (_state.value.isBusy) return
        viewModelScope.launch {
            invalidateReads()
            _state.update { it.copy(isBusy = true, sheet = it.sheet.started()) }
            try {
                apis.userApi.adjustQuota(target.id, mode, quotaValue)
                invalidateReads()
                session.notifyUsersChanged()
                val amountText = formatQuota(quotaValue, status)
                val msg = when (mode) {
                    "add" -> "已为 ${target.username} 增加 $amountText"
                    "subtract" -> "已为 ${target.username} 扣减 $amountText"
                    else -> "已将 ${target.username} 的余额设为 $amountText"
                }
                _state.update { it.copy(sheet = it.sheet.succeeded()) }
                emitMessage(msg)
                load(showSkeleton = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(sheet = it.sheet.failed(shortenServerMessage(e.message ?: "调整额度失败"))) }
            } finally {
                _state.update { it.copy(isBusy = false, sheet = it.sheet.idle()) }
            }
        }
    }

    fun changeGroup(newGroup: String) {
        val target = _state.value.user ?: return
        if (_state.value.isBusy) return
        viewModelScope.launch {
            invalidateReads()
            _state.update { it.copy(isBusy = true) }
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
                _state.update { it.copy(user = it.user?.copy(group = newGroup), sheet = it.sheet.succeeded()) }
                emitMessage("已将 ${target.username} 移至 $newGroup 分组")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(shortenServerMessage(e.message ?: "修改分组失败"))
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    /** 只改资料（不重置密码）：结果写进弹层的提交状态。重置密码走安全验证，见 [requestVerify]。 */
    fun updateProfile(displayName: String, remark: String) =
        submitProfile(displayName, remark, newPassword = null, securityProof = null)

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
            _state.update { it.copy(isBusy = true, sheet = it.sheet.started()) }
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
                        sheet = it.sheet.succeeded(),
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
                if (securityProof == null) {
                    _state.update { it.copy(sheet = it.sheet.failed(msg)) }
                } else {
                    // 重置密码时编辑弹层已收起，错误用提示条报告。
                    emitMessage(msg)
                }
            } finally {
                _state.update { it.copy(isBusy = false, sheet = it.sheet.idle()) }
            }
        }
    }

    private fun manageAction(action: String, securityProof: String) {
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

    private fun deleteUser(securityProof: String) {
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

    fun clearSheetError() {
        _state.update { it.copy(sheet = it.sheet.clearedError()) }
    }

    fun consumeDeleted() {
        _state.update { it.copy(deletedMessage = null) }
    }

    // —— 安全验证 ——

    fun requestVerify(request: UserVerifyRequest) {
        val user = _state.value.user ?: return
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

    /** 验证弹层收起后执行原操作。 */
    fun onSecurityVerified() {
        val (request, proof) = verifier.takeVerified() ?: return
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
