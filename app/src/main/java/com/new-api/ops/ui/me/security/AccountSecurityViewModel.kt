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

data class AccountSecurityState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val twoFaStatus: TwoFaStatus? = null,
    val sessions: List<Session> = emptyList(),
    val revokingSids: Set<String> = emptySet(),
    val isRevokingOthers: Boolean = false,
    val message: UiMessage? = null,
) {
    val otherSessionCount: Int
        get() = sessions.count { !it.current }
}

class AccountSecurityViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis

    private val _state = MutableStateFlow(AccountSecurityState())
    val state: StateFlow<AccountSecurityState> = _state.asStateFlow()

    init {
        load(showSkeleton = true)
    }


    fun refresh() = load(showSkeleton = false)

    private fun load(showSkeleton: Boolean) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isLoading = showSkeleton,
                    isRefreshing = !showSkeleton,
                    error = if (showSkeleton) null else it.error,
                )
            }
            try {
                coroutineScope {
                    val twoFaDef = async { runSuspendCatching { apis.selfApi.getTwoFaStatus() }.getOrNull() }
                    val sessionsDef = async { apis.selfApi.getSessions() }
                    val twoFa = twoFaDef.await()
                    val sessions = sessionsDef.await()
                        .sortedWith(compareByDescending<Session> { it.current }.thenByDescending { it.lastActiveAt })
                    _state.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = null,
                            twoFaStatus = twoFa ?: it.twoFaStatus,
                            sessions = sessions,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = shortenServerMessage(e.message ?: "加载安全信息失败")
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = if (it.sessions.isEmpty()) msg else null,
                        message = if (it.sessions.isNotEmpty()) UiMessage(msg) else null,
                    )
                }
            }
        }
    }

    fun revokeSession(session: Session) {
        if (session.sid in _state.value.revokingSids) return
        // 按登录代次而不是凭证比对：请求途中的正常续期会轮换凭证，但不改代次。
        val sessionVersion = container.siteStore.getSite(siteId)?.sessionVersion
        viewModelScope.launch {
            _state.update { it.copy(revokingSids = it.revokingSids + session.sid) }
            try {
                val res = apis.selfApi.revokeSession(session.sid)
                if (res.current || session.current) {
                    val cleared = sessionVersion != null &&
                        container.siteStore.clearSessionIfVersion(siteId, sessionVersion)
                    val stillLoggedIn = container.siteStore.getSite(siteId)?.isLoggedIn == true
                    if (cleared || !stillLoggedIn) {
                        emitMessage("已退出当前设备会话")
                    } else {
                        // 撤销结果到达前已经重新登录：保留新会话，只把旧会话从列表移除。
                        _state.update { cur ->
                            cur.copy(sessions = cur.sessions.filterNot { it.sid == session.sid })
                        }
                        emitMessage("已下线原会话，当前登录不受影响")
                    }
                } else {
                    _state.update { cur ->
                        cur.copy(sessions = cur.sessions.filterNot { it.sid == session.sid })
                    }
                    emitMessage("已下线该登录设备")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(shortenServerMessage(e.message ?: "下线设备失败"))
            } finally {
                _state.update { it.copy(revokingSids = it.revokingSids - session.sid) }
            }
        }
    }

    fun revokeOthers() {
        if (_state.value.isRevokingOthers) return
        viewModelScope.launch {
            _state.update { it.copy(isRevokingOthers = true) }
            try {
                val res = apis.selfApi.revokeOtherSessions()
                _state.update { cur ->
                    cur.copy(sessions = cur.sessions.filter { it.current })
                }
                emitMessage(
                    if (res.revokedCount > 0) "已下线 ${res.revokedCount} 个其他设备"
                    else "没有其他活跃会话",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(shortenServerMessage(e.message ?: "批量下线失败"))
            } finally {
                _state.update { it.copy(isRevokingOthers = false) }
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
