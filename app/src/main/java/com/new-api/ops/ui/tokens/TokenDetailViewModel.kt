package com.newapi.ops.ui.tokens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.Token
import com.newapi.ops.ui.common.ClipboardCopy
import com.newapi.ops.ui.common.UiAction
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.state.ReadGeneration
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TokenDetailState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val token: Token? = null,
    val fullKey: String? = null,
    val isKeyRevealed: Boolean = false,
    val isRevealingKey: Boolean = false,
    val isCopyingKey: Boolean = false,
    val isToggling: Boolean = false,
    val isDeleting: Boolean = false,
    val deleted: Boolean = false,
    val message: UiMessage? = null,
    val clipboardCopy: ClipboardCopy? = null,
    val editRequested: Boolean = false,
)

/** 提示按钮对应的动作（纯数据）。 */
private sealed interface TokenDetailAction : UiAction {
    data object Edit : TokenDetailAction
    data class UndoStatus(val token: Token, val previousStatus: Int) : TokenDetailAction
}

class TokenDetailViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
    private val tokenId: Long,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis

    private val _state = MutableStateFlow(TokenDetailState())
    val state: StateFlow<TokenDetailState> = _state.asStateFlow()

    val currentSite = container.siteStore.siteFlow(siteId, viewModelScope)
    val statuses = container.statuses
    val tokenRevision = session.tokenRevision

    private var lastObservedRevision = session.tokenRevision.value

    private val reads = ReadGeneration()

    init {
        load(initial = true)
    }


    private fun notifySelfChange() {
        session.notifyTokensChanged()
        lastObservedRevision = session.tokenRevision.value
    }

    fun onRevisionChanged(revision: Long) {
        if (revision == lastObservedRevision) return
        lastObservedRevision = revision
        if (!_state.value.deleted) {
            load(initial = false)
        }
    }

    fun load(initial: Boolean = false) {
        val readToken = reads.startRead()
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isLoading = initial && it.token == null,
                    isRefreshing = !initial,
                    error = if (initial) null else it.error,
                )
            }
            try {
                val tk = apis.tokenApi.getById(tokenId)
                if (!reads.isCurrent(readToken)) {
                    // 期间开始过修改或有更新的读：这份结果可能早于服务端的修改，丢弃。
                    _state.update { it.copy(isLoading = false, isRefreshing = false) }
                    return@launch
                }
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = null,
                        token = tk,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!reads.isCurrent(readToken)) {
                    _state.update { it.copy(isLoading = false, isRefreshing = false) }
                    return@launch
                }
                handleLoadError(e.message ?: "加载令牌详情失败", initial)
            }
        }
    }

    fun toggleRevealKey() {
        val cur = _state.value
        if (cur.isKeyRevealed) {
            _state.update { it.copy(isKeyRevealed = false) }
            return
        }
        if (!cur.fullKey.isNullOrBlank()) {
            _state.update { it.copy(isKeyRevealed = true) }
            return
        }
        if (cur.isRevealingKey) return

        viewModelScope.launch {
            _state.update { it.copy(isRevealingKey = true) }
            try {
                val key = apis.tokenApi.revealKey(tokenId)
                _state.update {
                    it.copy(
                        isRevealingKey = false,
                        fullKey = key,
                        isKeyRevealed = key.isNotBlank(),
                        message = if (key.isBlank()) UiMessage("未获取到密钥") else null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isRevealingKey = false,
                        message = UiMessage(shortenServerMessage(e.message ?: "查看 Key 失败")),
                    )
                }
            }
        }
    }

    fun copyKey() {
        val cur = _state.value
        val tk = cur.token ?: return
        val displayName = tk.name.ifBlank { "令牌 #${tk.id}" }

        if (!cur.fullKey.isNullOrBlank()) {
            _state.update {
                it.copy(
                    clipboardCopy = ClipboardCopy(
                        label = displayName,
                        text = cur.fullKey,
                        message = "已复制 $displayName 的 Key",
                        sensitive = true,
                    ),
                )
            }
            return
        }
        if (cur.isCopyingKey) return

        viewModelScope.launch {
            _state.update { it.copy(isCopyingKey = true) }
            try {
                val key = apis.tokenApi.revealKey(tokenId)
                if (key.isBlank()) {
                    _state.update {
                        it.copy(
                            isCopyingKey = false,
                            message = UiMessage("未获取到密钥"),
                        )
                    }
                    return@launch
                }
                _state.update {
                    it.copy(
                        isCopyingKey = false,
                        fullKey = key,
                        clipboardCopy = ClipboardCopy(
                            label = displayName,
                            text = key,
                            message = "已复制 $displayName 的 Key",
                            sensitive = true,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isCopyingKey = false,
                        message = UiMessage(shortenServerMessage(e.message ?: "获取 Key 失败")),
                    )
                }
            }
        }
    }

    fun toggleStatus() {
        val tk = _state.value.token ?: return
        if (_state.value.isToggling) return
        val target = if (tk.isEffectivelyEnabled()) Token.STATUS_DISABLED else Token.STATUS_ENABLED
        val displayName = tk.name.ifBlank { "#${tk.id}" }

        if (target == Token.STATUS_ENABLED) {
            if (tk.isExpiredAt()) {
                _state.update {
                    it.copy(
                        message = UiMessage(
                            text = "「$displayName」已过期，需修改有效期后才能启用",
                            actionLabel = "去编辑",
                            action = TokenDetailAction.Edit,
                        ),
                    )
                }
                return
            }
            if (tk.isExhaustedNow()) {
                _state.update {
                    it.copy(
                        message = UiMessage(
                            text = "「$displayName」额度已耗尽，需补充额度或设为无限后再启用",
                            actionLabel = "去编辑",
                            action = TokenDetailAction.Edit,
                        ),
                    )
                }
                return
            }
        }

        setStatus(tk, target, showUndo = true)
    }

    fun onMessageAction(action: UiAction) {
        when (action) {
            TokenDetailAction.Edit -> _state.update { it.copy(editRequested = true) }
            is TokenDetailAction.UndoStatus -> setStatus(action.token, action.previousStatus, showUndo = false)
        }
    }

    private fun setStatus(tk: Token, targetStatus: Int, showUndo: Boolean) {
        val prevStatus = tk.status
        val displayName = tk.name.ifBlank { "#${tk.id}" }

        viewModelScope.launch {
            reads.invalidate()
            _state.update { it.copy(isToggling = true, token = tk.copy(status = targetStatus)) }
            try {
                val updated = apis.tokenApi.setStatus(tk.id, targetStatus)
                // 操作结果优先：操作期间发起的读一律作废。
                reads.invalidate()
                notifySelfChange()
                val verb = if (updated.isEnabled) "已启用" else "已禁用"
                val canUndo = showUndo && (prevStatus == Token.STATUS_ENABLED || prevStatus == Token.STATUS_DISABLED)
                _state.update {
                    it.copy(
                        isToggling = false,
                        token = updated,
                        message = UiMessage(
                            text = "${verb}令牌「$displayName」",
                            actionLabel = if (canUndo) "撤销" else null,
                            action = if (canUndo) TokenDetailAction.UndoStatus(updated, prevStatus) else null,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reads.invalidate()
                val (msg, needsEdit) = TokensViewModel.translateTokenToggleError(e.message.orEmpty(), displayName)
                _state.update {
                    it.copy(
                        isToggling = false,
                        token = tk.copy(status = prevStatus),
                        message = UiMessage(
                            text = msg,
                            actionLabel = if (needsEdit) "去编辑" else null,
                            action = if (needsEdit) TokenDetailAction.Edit else null,
                        ),
                    )
                }
            }
        }
    }

    fun deleteToken() {
        if (_state.value.isDeleting) return
        viewModelScope.launch {
            _state.update { it.copy(isDeleting = true) }
            try {
                apis.tokenApi.delete(tokenId)
                notifySelfChange()
                _state.update { it.copy(isDeleting = false, deleted = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isDeleting = false,
                        message = UiMessage(shortenServerMessage(e.message ?: "删除令牌失败")),
                    )
                }
            }
        }
    }

    fun clearMessage(id: Long) {
        _state.update { if (it.message?.id == id) it.copy(message = null) else it }
    }

    fun clearClipboardCopy(id: Long) {
        _state.update { if (it.clipboardCopy?.id == id) it.copy(clipboardCopy = null) else it }
    }

    fun consumeEditRequest() {
        _state.update { it.copy(editRequested = false) }
    }

    private fun handleLoadError(message: String, initial: Boolean) {
        _state.update {
            it.copy(
                isLoading = false,
                isRefreshing = false,
                error = if (initial || it.token == null) message else it.error,
                message = if (!initial && it.token != null) UiMessage(message) else null,
            )
        }
    }

    companion object {
        fun factory(container: AppContainer, session: SiteSession, tokenId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer { TokenDetailViewModel(container, session, tokenId) }
        }
    }
}
