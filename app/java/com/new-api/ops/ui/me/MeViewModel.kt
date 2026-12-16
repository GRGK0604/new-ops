package com.newapi.ops.ui.me

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.ApiException
import com.newapi.ops.data.model.Site
import com.newapi.ops.data.model.TwoFaStatus
import com.newapi.ops.data.preferences.ThemeMode
import com.newapi.ops.ui.common.ClipboardCopy
import com.newapi.ops.ui.common.SheetSubmitState
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.state.ReadGeneration
import com.newapi.ops.util.formatQuota
import com.newapi.ops.util.runSuspendCatching
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MeUiState(
    val loadedSiteId: String? = null,
    val isRefreshing: Boolean = false,
    val isCheckingIn: Boolean = false,
    val redeemSheet: SheetSubmitState = SheetSubmitState(),
    val profileSheet: SheetSubmitState = SheetSubmitState(),
    val isLoadingAff: Boolean = false,
    val isLoggingOut: Boolean = false,
    val checkedInToday: Boolean? = null,
    val checkinRefreshFailed: Boolean = false,
    val twoFaStatus: TwoFaStatus? = null,
    val twoFaRefreshFailed: Boolean = false,
    val affCode: String = "",
    val message: UiMessage? = null,
    val clipboardCopy: ClipboardCopy? = null,
) {
    val isRedeeming: Boolean
        get() = redeemSheet.isSubmitting

    val isSavingProfile: Boolean
        get() = profileSheet.isSubmitting
}

class MeViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis
    private val checkinReads = ReadGeneration()

    private val _state = MutableStateFlow(MeUiState())
    val state: StateFlow<MeUiState> = _state.asStateFlow()

    val currentSite = container.siteStore.siteFlow(siteId, viewModelScope)
    val sites = container.siteStore.sites
    val themeMode = container.uiPreferences.themeMode
    val statuses = container.statuses

    fun refresh(silentIfCached: Boolean = false) {
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn) return
        val siteChanged = _state.value.loadedSiteId != site.id
        if (!siteChanged && silentIfCached && site.user != null && container.statusFor(site.id) != null) return
        if (_state.value.isRefreshing) return

        val checkinRead = if (_state.value.isCheckingIn) null else checkinReads.startRead()
        _state.update {
            it.copy(
                loadedSiteId = site.id,
                isRefreshing = true,
                affCode = it.affCode.ifBlank { site.user?.affCode.orEmpty() },
            )
        }
        viewModelScope.launch {
            try {
                val userDeferred = async {
                    runSuspendCatching { session.refreshSelf() }.onFailure {
                        emitMessage(shortenServerMessage(it.message ?: "刷新个人资料失败"))
                    }.getOrNull()
                }
                val statusDeferred = async { runSuspendCatching { container.refreshStatus(site) }.getOrNull() }
                val twoFaDeferred = async { runSuspendCatching { apis.selfApi.getTwoFaStatus() } }

                val status = statusDeferred.await() ?: container.statusFor(site.id)
                if (status != null && checkinRead != null && checkinReads.isCurrent(checkinRead)) {
                    val checked = if (status.checkinEnabled) {
                        runSuspendCatching { apis.selfApi.getCheckin().stats?.checkedInToday }.getOrNull()
                    } else null
                    if (checkinReads.isCurrent(checkinRead)) {
                        _state.update {
                            it.copy(
                                checkedInToday = if (status.checkinEnabled) checked ?: it.checkedInToday else null,
                                checkinRefreshFailed = status.checkinEnabled && checked == null,
                            )
                        }
                    }
                }

                val twoFa = twoFaDeferred.await()
                _state.update {
                    it.copy(twoFaStatus = twoFa.getOrNull() ?: it.twoFaStatus, twoFaRefreshFailed = twoFa.isFailure)
                }
                val user = userDeferred.await() ?: return@launch
                val aff = user.affCode.ifBlank {
                    runSuspendCatching { apis.selfApi.getAffCode() }.getOrDefault("")
                }
                if (aff.isNotBlank()) _state.update { it.copy(affCode = aff) }
            } finally {
                _state.update { it.copy(isRefreshing = false) }
            }
        }
    }

    fun doCheckin() {
        val site = container.siteStore.getSite(siteId) ?: return
        val status = container.statusFor(site.id)
        if (_state.value.isCheckingIn) return
        if (_state.value.checkedInToday == true) {
            emitMessage("今日已签到")
            return
        }
        if (status?.turnstileCheck == true) {
            emitMessage("当前站点开启了 Turnstile 人机验证，请前往网页端完成签到")
            return
        }
        checkinReads.invalidate()
        _state.update { it.copy(isCheckingIn = true) }
        viewModelScope.launch {
            try {
                session.withSelfWrite {
                    val res = apis.selfApi.doCheckin()
                    // 签到响应已经确认今日状态，无需依赖旧统计或再查一次签到记录。
                    _state.update { it.copy(checkedInToday = true, checkinRefreshFailed = false) }
                    val awarded = formatQuota(res.quotaAwarded, status)
                    refreshBalance("签到成功，获得 $awarded")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                val lower = e.message.lowercase()
                val msg = if ("turnstile" in lower) {
                    "当前站点开启了 Turnstile 人机验证，请前往网页端完成签到"
                } else {
                    shortenServerMessage(e.message)
                }
                emitMessage(msg)
            } catch (e: Exception) {
                emitMessage(shortenServerMessage(e.message ?: "签到失败"))
            } finally {
                checkinReads.invalidate()
                _state.update { it.copy(isCheckingIn = false) }
            }
        }
    }

    fun redeemCode(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) {
            _state.update { it.copy(redeemSheet = it.redeemSheet.failed("请输入兑换码")) }
            return
        }
        val site = container.siteStore.getSite(siteId) ?: return
        val status = container.statusFor(site.id)
        if (_state.value.isRedeeming) return
        viewModelScope.launch {
            _state.update { it.copy(redeemSheet = it.redeemSheet.started()) }
            try {
                session.withSelfWrite {
                    val quota = apis.selfApi.topup(trimmed)
                    refreshBalance("兑换成功，余额 +${formatQuota(quota, status)}")
                }
                _state.update { it.copy(redeemSheet = it.redeemSheet.succeeded()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                val lower = e.message.lowercase()
                val msg = if ("redemption failed" in lower) {
                    "兑换失败，请检查兑换码是否有效、已被使用或已过期"
                } else {
                    shortenServerMessage(e.message)
                }
                _state.update { it.copy(redeemSheet = it.redeemSheet.failed(msg)) }
            } catch (e: Exception) {
                _state.update { it.copy(redeemSheet = it.redeemSheet.failed(shortenServerMessage(e.message ?: "兑换失败"))) }
            } finally {
                _state.update { it.copy(redeemSheet = it.redeemSheet.idle()) }
            }
        }
    }

    /** 在会话写锁内回读余额。回读失败仍按提交成功处理，避免用户重复签到或兑换。 */
    private suspend fun refreshBalance(success: String) {
        val updated = runSuspendCatching {
            container.siteStore.updateUser(siteId, session.sessionVersion, apis.authApi.getSelf())
        }.getOrNull()
        emitMessage(if (updated != null) success else "$success，余额未刷新，请下拉重试")
    }

    fun clearRedeemError() {
        _state.update { it.copy(redeemSheet = it.redeemSheet.clearedError()) }
    }

    fun copyAffCode() {
        val existing = _state.value.affCode.ifBlank { container.siteStore.getSite(siteId)?.user?.affCode.orEmpty() }
        if (existing.isNotBlank()) {
            _state.update {
                it.copy(
                    clipboardCopy = ClipboardCopy(
                        label = "邀请码",
                        text = existing,
                        message = "已复制邀请码 $existing",
                    ),
                )
            }
            return
        }
        if (_state.value.isLoadingAff) return
        viewModelScope.launch {
            _state.update { it.copy(isLoadingAff = true) }
            try {
                val code = apis.selfApi.getAffCode()
                if (code.isBlank()) {
                    emitMessage("暂未获取到邀请码")
                } else {
                    _state.update {
                        it.copy(
                            affCode = code,
                            clipboardCopy = ClipboardCopy(
                                label = "邀请码",
                                text = code,
                                message = "已复制邀请码 $code",
                            ),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitMessage(shortenServerMessage(e.message ?: "获取邀请码失败"))
            } finally {
                _state.update { it.copy(isLoadingAff = false) }
            }
        }
    }

    fun updateDisplayName(newDisplayName: String) {
        val site = container.siteStore.getSite(siteId) ?: return
        val user = site.user ?: return
        val trimmed = newDisplayName.trim()
        if (trimmed.isEmpty()) {
            _state.update { it.copy(profileSheet = it.profileSheet.failed("显示名称不能为空")) }
            return
        }
        if (_state.value.isSavingProfile) return
        viewModelScope.launch {
            _state.update { it.copy(profileSheet = it.profileSheet.started()) }
            try {
                session.withSelfWrite {
                    apis.selfApi.updateDisplayName(user.username, trimmed)
                    container.siteStore.updateDisplayName(site.id, session.sessionVersion, trimmed)
                }
                _state.update { it.copy(profileSheet = it.profileSheet.succeeded()) }
                emitMessage("已更新显示名称为「$trimmed」")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(profileSheet = it.profileSheet.failed(shortenServerMessage(e.message ?: "更新资料失败"))) }
            } finally {
                _state.update { it.copy(profileSheet = it.profileSheet.idle()) }
            }
        }
    }

    fun clearProfileError() {
        _state.update { it.copy(profileSheet = it.profileSheet.clearedError()) }
    }

    fun setThemeMode(mode: ThemeMode) {
        container.uiPreferences.setThemeMode(mode)
    }

    /** 「已切换到…」由 AppShell 统一提示：本 ViewModel 会随旧外壳一起被清掉。 */
    fun selectSite(site: Site) {
        if (site.id == siteId) return
        container.siteStore.selectSite(site.id)
    }

    fun removeSite(site: Site) {
        container.siteStore.removeSite(site.id)
        emitMessage("已移除站点「${site.name}」")
    }

    fun logout() {
        val site = container.siteStore.getSite(siteId) ?: return
        if (site.sessionVersion != session.sessionVersion) return
        if (_state.value.isLoggingOut) return
        _state.update { it.copy(isLoggingOut = true) }
        // Clear local credentials immediately, then best-effort server revoke in app scope
        // using the captured old credentials so in-flight refreshes cannot revive this session.
        container.logout(site)
        _state.update { it.copy(isLoggingOut = false) }
    }

    fun clearMessage(id: Long) {
        _state.update { cur -> if (cur.message?.id == id) cur.copy(message = null) else cur }
    }

    fun clearClipboardCopy(id: Long) {
        _state.update { cur -> if (cur.clipboardCopy?.id == id) cur.copy(clipboardCopy = null) else cur }
    }

    private fun emitMessage(text: String) {
        _state.update { it.copy(message = UiMessage(text)) }
    }

    companion object {
        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { MeViewModel(container, session) }
        }
    }
}
