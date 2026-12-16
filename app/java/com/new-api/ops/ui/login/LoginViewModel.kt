package com.newapi.ops.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteApis
import com.newapi.ops.data.ApiException
import com.newapi.ops.data.AuthResponse
import com.newapi.ops.data.model.Site
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.util.CLEARTEXT_REJECTED_MESSAGE
import com.newapi.ops.util.isAllowedSiteUrl
import com.newapi.ops.util.normalizeBaseUrl
import com.newapi.ops.util.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class LoginStep {
    SiteUrl,
    Credentials,
    TwoFactor,
}

data class LoginUiState(
    val step: LoginStep = LoginStep.SiteUrl,
    val urlInput: String = "",
    val normalizedUrl: String = "",
    val siteStatus: SiteStatus? = null,
    val username: String = "",
    val password: String = "",
    val flowToken: String = "",
    val twoFaCode: String = "",
    val twoFaUnavailableReason: String? = null,
    val isLoading: Boolean = false,
    val error: String? = null,
    val loginCompleted: Boolean = false,
) {
    val isTurnstileBlocked: Boolean
        get() = siteStatus?.turnstileCheck == true

    val isPasswordLoginDisabled: Boolean
        get() = siteStatus?.passwordLoginEnabled == false
}

class LoginViewModel(
    private val container: AppContainer,
    initialUrl: String?,
    private val reloginSiteId: String?,
) : ViewModel() {

    private val _state = MutableStateFlow(
        LoginUiState(urlInput = initialUrl.orEmpty()),
    )
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    /**
     * 登录尝试代次：每次提交拿一个新的 ID 并取消上一次；返回或换站时作废当前尝试。
     * 只接受当前这次尝试的响应，慢网下旧响应不会把用户带回刚退出的流程。
     */
    private var attemptId = 0L
    private var attemptJob: Job? = null

    private fun startAttempt(block: suspend (attempt: Long) -> Unit) {
        attemptJob?.cancel()
        val attempt = ++attemptId
        attemptJob = viewModelScope.launch { block(attempt) }
    }

    private fun cancelAttempt() {
        attemptId++
        attemptJob?.cancel()
        attemptJob = null
    }

    private fun isCurrent(attempt: Long): Boolean = attempt == attemptId

    /** 提交时捕获的登录上下文，持久化用它而不是届时的界面状态。 */
    private data class LoginContext(
        val normalizedUrl: String,
        val siteStatus: SiteStatus?,
    )

    fun onUrlChange(value: String) {
        if (_state.value.step != LoginStep.SiteUrl || _state.value.isLoading) return
        _state.value = LoginUiState(urlInput = value)
    }

    fun onUsernameChange(value: String) {
        _state.update { if (it.step == LoginStep.Credentials) it.copy(username = value, error = null) else it }
    }

    fun onPasswordChange(value: String) {
        _state.update { if (it.step == LoginStep.Credentials) it.copy(password = value, error = null) else it }
    }

    fun onTwoFaCodeChange(value: String) {
        _state.update { if (it.step == LoginStep.TwoFactor) it.copy(twoFaCode = value, error = null) else it }
    }

    fun editSiteUrl() {
        cancelAttempt()
        _state.update { LoginUiState(urlInput = it.urlInput) }
    }

    fun backToCredentials() {
        cancelAttempt()
        _state.update {
            it.copy(
                step = LoginStep.Credentials,
                isLoading = false,
                error = null,
                twoFaCode = "",
                flowToken = "",
                twoFaUnavailableReason = null,
            )
        }
    }

    fun connectSite() {
        if (_state.value.step != LoginStep.SiteUrl || _state.value.isLoading) return
        val normalized = normalizeBaseUrl(_state.value.urlInput)
        if (normalized.isBlank()) {
            _state.update { it.copy(error = "请输入站点地址") }
            return
        }
        if (!isAllowedSiteUrl(normalized)) {
            _state.update { it.copy(error = CLEARTEXT_REJECTED_MESSAGE) }
            return
        }
        startAttempt { attempt ->
            _state.update { it.copy(isLoading = true, error = null) }
            try {
                val status = container.authApi.getStatus(normalized)
                if (!isCurrent(attempt)) return@startAttempt
                _state.update {
                    LoginUiState(
                        urlInput = it.urlInput,
                        step = LoginStep.Credentials,
                        normalizedUrl = normalized,
                        siteStatus = status,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isCurrent(attempt)) return@startAttempt
                _state.update { it.copy(isLoading = false, error = e.message ?: "连接站点失败") }
            }
        }
    }

    fun submitLogin() {
        val current = _state.value
        if (current.step != LoginStep.Credentials || current.isLoading || current.loginCompleted) return
        val username = current.username.trim()
        val password = current.password
        if (current.isTurnstileBlocked) {
            _state.update { it.copy(error = "暂不支持开启了 Turnstile 人机验证的站点登录") }
            return
        }
        if (current.isPasswordLoginDisabled) {
            _state.update { it.copy(error = "该站点已关闭密码登录") }
            return
        }
        if (username.isBlank()) {
            _state.update { it.copy(error = "请输入用户名或邮箱") }
            return
        }
        if (password.isBlank()) {
            _state.update { it.copy(error = "请输入密码") }
            return
        }

        val context = LoginContext(current.normalizedUrl, current.siteStatus)
        startAttempt { attempt ->
            _state.update { it.copy(isLoading = true, error = null) }
            try {
                val encKey = try {
                    container.authApi.getEncryptionKey(current.normalizedUrl)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (current.siteStatus?.passwordLoginEncryptionEnabled == true) {
                        throw ApiException("获取登录加密公钥失败：${e.message ?: "请稍后重试"}")
                    }
                    null
                }
                val response = container.authApi.login(
                    baseUrl = current.normalizedUrl,
                    username = username,
                    password = password,
                    encryptionKey = encKey,
                )
                handleAuthResponse(response, attempt, context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isCurrent(attempt)) return@startAttempt
                _state.update { it.copy(isLoading = false, error = e.message ?: "登录失败") }
            }
        }
    }

    fun submitTwoFactor() {
        val current = _state.value
        if (current.step != LoginStep.TwoFactor || current.isLoading || current.loginCompleted) return
        val code = current.twoFaCode.trim()
        if (code.isBlank()) {
            _state.update { it.copy(error = "请输入两步验证码或备份码") }
            return
        }
        if (current.flowToken.isBlank()) {
            _state.update { it.copy(error = "验证流程已失效，请重新登录") }
            return
        }

        val context = LoginContext(current.normalizedUrl, current.siteStatus)
        startAttempt { attempt ->
            _state.update { it.copy(isLoading = true, error = null) }
            try {
                val response = container.authApi.verify2Fa(
                    baseUrl = current.normalizedUrl,
                    flowToken = current.flowToken,
                    code = code,
                )
                handleAuthResponse(response, attempt, context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isCurrent(attempt)) return@startAttempt
                _state.update { it.copy(isLoading = false, error = e.message ?: "验证失败") }
            }
        }
    }

    private suspend fun handleAuthResponse(response: AuthResponse, attempt: Long, context: LoginContext) {
        if (!isCurrent(attempt)) return
        val result = response.result
        if (result.requireVerification) {
            val twoFaMethod = result.methods.firstOrNull { it.method == "2fa" }
            val unavailableReason = when {
                twoFaMethod == null && result.methods.isNotEmpty() ->
                    "该账户仅配置了其他验证方式，客户端暂仅支持两步验证码（2FA）"
                twoFaMethod != null && !twoFaMethod.available ->
                    twoFaMethod.reason?.ifBlank { "两步验证当前不可用" } ?: "两步验证当前不可用"
                else -> null
            }
            _state.update {
                it.copy(
                    step = LoginStep.TwoFactor,
                    password = "",
                    flowToken = result.flowToken.orEmpty(),
                    twoFaCode = "",
                    twoFaUnavailableReason = unavailableReason,
                    isLoading = false,
                    error = null,
                )
            }
            return
        }

        if (result.accessToken.isBlank()) {
            _state.update { it.copy(isLoading = false, error = "登录响应缺少访问令牌") }
            return
        }

        val status = context.siteStatus
        val fallbackName = context.normalizedUrl
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
        val existingSite = reloginSiteId?.let { container.siteStore.getSite(it) }
        val targetId = if (existingSite != null && existingSite.baseUrl.equals(context.normalizedUrl, ignoreCase = true)) {
            existingSite.id
        } else {
            UUID.randomUUID().toString()
        }
        val site = Site(
            id = targetId,
            name = status?.systemName?.ifBlank { fallbackName } ?: fallbackName,
            baseUrl = context.normalizedUrl,
            version = status?.version.orEmpty(),
            accessToken = result.accessToken,
            accessExpiresAt = result.accessExpiresAt,
            refreshCookie = response.refreshCookie.orEmpty(),
            sessionSid = result.session?.sid.orEmpty(),
            sessionExpiresAt = result.session?.expiresAt ?: 0L,
            user = result.user,
        )
        // 持久化前再确认一次：用户可能已在这期间返回。
        if (!isCurrent(attempt)) return
        val saved = container.siteStore.upsertSite(site)
        _state.update { LoginUiState(urlInput = it.urlInput, loginCompleted = true) }
        if (status != null) {
            container.cacheStatus(saved.id, status)
        }
        if (saved.user == null) {
            runSuspendCatching { SiteApis(saved.id, saved.sessionVersion, container).authApi.getSelf() }.onSuccess { user ->
                container.siteStore.updateUser(saved.id, saved.sessionVersion, user)
            }
        }
    }

    companion object {
        fun factory(
            container: AppContainer,
            initialUrl: String?,
            reloginSiteId: String? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { LoginViewModel(container, initialUrl, reloginSiteId) }
        }
    }
}
