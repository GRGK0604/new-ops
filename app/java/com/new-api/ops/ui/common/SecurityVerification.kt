package com.newapi.ops.ui.common

import com.newapi.ops.SiteSession
import com.newapi.ops.data.ApiException
import com.newapi.ops.data.SelfApi
import com.newapi.ops.data.isMissingRouteError
import com.newapi.ops.data.model.SecurityProof
import com.newapi.ops.data.model.SecurityVerifyMethods
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

data class SecurityVerifyPrompt(
    val scope: String,
    val context: JsonObject? = null,
    val title: String = "安全验证",
    val subtitle: String? = null,
)

/** 验证方式的标识，与服务端 `/api/verify/methods` 返回的 method 一致。 */
object SecurityVerifyMethod {
    const val PASSWORD = "password"
    const val TWO_FA = "2fa"
}

/**
 * 安全验证弹层的展示状态，由宿主 ViewModel 通过 [SecurityVerifier] 持有，跨配置变更保留。
 * 输入框里的密码、验证码属于弹层的瞬态，不放在这里，也不持久化。
 * 只要非空，界面就直接渲染弹层；预检快速返回免验证或验证通过后由 [SecurityVerifier] 直接清空并回调宿主。
 */
data class SecurityVerifyState(
    val prompt: SecurityVerifyPrompt,
    val isLoadingMethods: Boolean = true,
    val loadError: String? = null,
    /** 弹层支持的验证方式，按「密码、两步验证码」排序。 */
    val methods: List<String> = emptyList(),
    val encryptPassword: Boolean = false,
    val isSubmitting: Boolean = false,
    val error: String? = null,
)

/**
 * 一次安全验证的完整流程：预检验证方式 → 需要验证则展示弹层并提交 / 无需验证则直接回调宿主续行。
 * 请求跑在宿主的 [scope]（viewModelScope）里，弹层重建或页面离场都不会中断续行。
 * [T] 是宿主自己的「验证通过后要做什么」，纯数据。
 */
class SecurityVerifier<T> internal constructor(
    private val scope: CoroutineScope,
    private val fetchMethods: suspend (scope: String) -> SecurityVerifyMethods,
    private val verify: suspend (
        scope: String,
        method: String,
        context: JsonObject?,
        password: String?,
        code: String?,
        encryptPassword: Boolean,
    ) -> SecurityProof,
    private val isVerifyApiMissing: () -> Boolean = { false },
    private val markVerifyApiMissing: () -> Unit = {},
    private val onVerified: (request: T, proof: String?) -> Unit,
    private val onSheetShown: () -> Unit = {},
    private val onDismissed: (request: T) -> Unit = {},
) {
    constructor(
        scope: CoroutineScope,
        session: SiteSession,
        onVerified: (request: T, proof: String?) -> Unit,
        onSheetShown: () -> Unit,
        onDismissed: (request: T) -> Unit,
    ) : this(
        scope = scope,
        fetchMethods = session.apis.selfApi::getVerifyMethods,
        verify = session.apis.selfApi::verifySecurity,
        isVerifyApiMissing = { session.verifyApiMissing },
        markVerifyApiMissing = session::markVerifyApiMissing,
        onVerified = onVerified,
        onSheetShown = onSheetShown,
        onDismissed = onDismissed,
    )

    private val _state = MutableStateFlow<SecurityVerifyState?>(null)
    val state: StateFlow<SecurityVerifyState?> = _state.asStateFlow()

    private var request: T? = null
    private var job: Job? = null
    private var generation: Long = 0L

    /** 是否有安全验证流程正在进行（含尚未露面的预检阶段）。 */
    val isActive: Boolean
        get() = request != null

    fun start(prompt: SecurityVerifyPrompt, request: T) {
        val prevJob = job
        val gen = ++generation
        job = null
        _state.value = null
        prevJob?.cancel()

        if (isVerifyApiMissing()) {
            this.request = null
            onVerified(request, null)
            return
        }

        this.request = request
        val started = scope.launch {
            val reveal = launch {
                delay(SHEET_REVEAL_DELAY_MS)
                if (generation == gen && _state.value == null) {
                    showSheet(SecurityVerifyState(prompt = prompt, isLoadingMethods = true))
                }
            }
            try {
                val info = fetchMethods(prompt.scope)
                reveal.cancel()
                if (generation != gen) return@launch
                val available = info.methods.filter { it.available }.map { it.method }
                val supported = buildList {
                    if (SecurityVerifyMethod.PASSWORD in available) add(SecurityVerifyMethod.PASSWORD)
                    if (SecurityVerifyMethod.TWO_FA in available) add(SecurityVerifyMethod.TWO_FA)
                }
                showSheet(
                    SecurityVerifyState(
                        prompt = prompt,
                        isLoadingMethods = false,
                        methods = supported,
                        encryptPassword = info.passwordEncryptionEnabled,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reveal.cancel()
                if (generation != gen) return@launch
                val missingRoute = isMissingRouteError(e, SelfApi.VERIFY_METHODS_PATH)
                if (missingRoute) markVerifyApiMissing()
                if (missingRoute || (e is ApiException && e.code == CODE_SCOPE_MISMATCH)) {
                    // 旧版服务端没有 /api/verify/methods 路由或不认识该 scope，说明此操作在服务端无需二次验证。
                    val pending = this@SecurityVerifier.request
                    clearState()
                    if (pending != null) onVerified(pending, null)
                } else {
                    showSheet(
                        SecurityVerifyState(
                            prompt = prompt,
                            isLoadingMethods = false,
                            loadError = shortenServerMessage(e.message ?: "无法加载验证方式"),
                        ),
                    )
                }
            }
        }
        if (generation == gen && started.isActive) {
            job = started
        }
    }

    fun submit(method: String, password: String, code: String) {
        val st = _state.value ?: return
        if (st.isSubmitting || method !in st.methods) return
        if (method == SecurityVerifyMethod.PASSWORD && password.isEmpty()) {
            _state.update { it?.copy(error = "请输入当前账号密码") }
            return
        }
        if (method == SecurityVerifyMethod.TWO_FA && code.trim().isEmpty()) {
            _state.update { it?.copy(error = "请输入两步验证码或备用码") }
            return
        }
        val gen = generation
        _state.update { it?.copy(isSubmitting = true, error = null) }
        val started = scope.launch {
            try {
                val result = verify(
                    st.prompt.scope,
                    method,
                    st.prompt.context,
                    if (method == SecurityVerifyMethod.PASSWORD) password else null,
                    if (method == SecurityVerifyMethod.TWO_FA) code.trim() else null,
                    st.encryptPassword,
                )
                if (generation != gen) return@launch
                if (result.proofToken.isBlank()) {
                    _state.update { it?.copy(isSubmitting = false, error = "未获取到安全验证凭证") }
                } else {
                    val pending = this@SecurityVerifier.request
                    clearState()
                    if (pending != null) onVerified(pending, result.proofToken)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != gen) return@launch
                _state.update { it?.copy(isSubmitting = false, error = shortenServerMessage(e.message ?: "安全验证失败")) }
            }
        }
        if (generation == gen && started.isActive) {
            job = started
        }
    }

    fun clearError() {
        _state.update { if (it?.error != null) it.copy(error = null) else it }
    }

    /** 用户关闭弹层。提交中时忽略（要等结果）；其他状态下取消本次验证并通知宿主。 */
    fun dismiss() {
        val st = _state.value ?: return
        if (st.isSubmitting) return
        val pending = request
        val activeJob = job
        clearState()
        activeJob?.cancel()
        if (pending != null) onDismissed(pending)
    }

    private fun showSheet(next: SecurityVerifyState) {
        val firstShow = _state.value == null
        _state.value = next
        if (firstShow) onSheetShown()
    }

    private fun clearState() {
        generation++
        job = null
        request = null
        _state.value = null
    }

    companion object {
        const val CODE_SCOPE_MISMATCH = "SECURITY_PROOF_SCOPE_MISMATCH"

        /** 预检慢于此时长才露出加载态弹层；快于它的免验证答复不会让弹层闪一下。 */
        const val SHEET_REVEAL_DELAY_MS = 240L
    }
}
