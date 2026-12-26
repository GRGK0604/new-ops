package com.newapi.ops.ui.me.security

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.Session
import com.newapi.ops.data.model.TwoFaStatus
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.state.ReadGeneration
import com.newapi.ops.util.runSuspendCatching
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AccountSecurityState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val twoFaStatus: TwoFaStatus? = null,
    val twoFaRefreshFailed: Boolean = false,
    val sessions: List<Session> = emptyList(),
    val revokingSid: String? = null,
    val isRevokingOthers: Boolean = false,
    val message: UiMessage? = null,
) {
    val isRevoking: Boolean
        get() = revokingSid != null || isRevokingOthers

    val otherSessionCount: Int
        get() = sessions.count { !it.current }
}

class AccountSecurityViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis
    private val reads = ReadGeneration()

    private val _state = MutableStateFlow(AccountSecurityState())
    val state: StateFlow<AccountSecurityState> = _state.asStateFlow()

    init {
        load(showSkeleton = true)
    }

    fun refresh() = load(showSkeleton = false)

    private fun load(showSkeleton: Boolean) {
        if (_state.value.isRevoking) return
        val read = reads.startRead()
        _state.update {
            it.copy(isLoading = showSkeleton, isRefreshing = !showSkeleton)
        }
        viewModelScope.launch {
            try {
                val twoFaDef = async { runSuspendCatching { apis.selfApi.getTwoFaStatus() } }
                val sessions = runSuspendCatching {
                    apis.selfApi.getSessions()
                        .sortedWith(compareByDescending<Session> { it.current }.thenByDescending { it.lastActiveAt })
                }
                val twoFa = twoFaDef.await()
                if (!reads.isCurrent(read)) return@launch
                val error = sessions.exceptionOrNull()?.let { shortenServerMessage(it.message ?: "加载登录设备失败") }
                _state.update {
                    it.copy(
                        error = if (it.sessions.isEmpty()) error else null,
                        message = if (error != null && it.sessions.isNotEmpty()) UiMessage(error) else it.message,
                        twoFaStatus = twoFa.getOrNull() ?: it.twoFaStatus,
                        twoFaRefreshFailed = twoFa.isFailure,
                        sessions = sessions.getOrNull() ?: it.sessions,
                    )
                }
            } finally {
                if (reads.isCurrent(read)) {
                    _state.update { it.copy(isLoading = false, isRefreshing = false) }
                }
            }
        }
    }

    fun revokeSession(target: Session) {
        if (target.current || _state.value.sessions.none { it.sid == target.sid && !it.current }) return
        revoke(target.sid) {
            val res = apis.selfApi.revokeSession(target.sid)
            _state.update { cur -> cur.copy(sessions = cur.sessions.filterNot { it.sid == target.sid }) }
            if (res.current) {
                // 服务端认定为本机时只清理原登录代次，保留请求期间重新登录的会话。
                val cleared = container.siteStore.clearSession(siteId, session.sessionVersion)
                val stillLoggedIn = container.siteStore.getSite(siteId)?.isLoggedIn == true
                emitMessage(if (cleared || !stillLoggedIn) "已退出当前设备会话" else "已下线原会话，当前登录不受影响")
            } else {
                emitMessage("已下线该登录设备")
            }
        }
    }

    fun revokeOthers() {
        if (_state.value.otherSessionCount == 0) return
        revoke(null) {
            val res = apis.selfApi.revokeOtherSessions()
            _state.update { cur -> cur.copy(sessions = cur.sessions.filter { it.current }) }
            emitMessage(
                if (res.revokedCount > 0) "已下线 ${res.revokedCount} 个其他设备"
                else "没有其他活跃会话",
            )
        }
    }

    private fun revoke(sid: String?, action: suspend () -> Unit) {
        if (_state.value.isRevoking) return
        // 旧读的 finally 也会过期，由写操作同步收起加载指示并锁住所有下线入口。
        reads.invalidate()
        _state.update {
            it.copy(isLoading = false, isRefreshing = false, revokingSid = sid, isRevokingOthers = sid == null)
        }
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(shortenServerMessage(e.message ?: if (sid == null) "批量下线失败" else "下线设备失败"))
            } finally {
                reads.invalidate()
                _state.update { it.copy(revokingSid = null, isRevokingOthers = false) }
            }
        }
    }

    fun clearMessage(id: Long) {
        _state.update { cur -> if (cur.message?.id == id) cur.copy(message = null) else cur }
    }

    private fun emitMessage(text: String) {
        _state.update { it.copy(message = UiMessage(text)) }
    }

    companion object {
        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { AccountSecurityViewModel(container, session) }
        }
    }
}
