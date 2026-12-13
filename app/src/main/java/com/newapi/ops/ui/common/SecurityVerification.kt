package com.newapi.ops.ui.common

import com.newapi.ops.data.SelfApi
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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
 * 安全验证弹层的状态，由宿主 ViewModel 通过 [SecurityVerifier] 持有，跨配置变更保留。
 * 输入框里的密码、验证码属于弹层的瞬态，不放在这里，也不持久化。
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
    /** 已拿到验证凭证：弹层据此收起，收完再由宿主执行原操作。 */
    val isVerified: Boolean = false,
)

/**
 * 一次安全验证的完整流程：拉取验证方式 → 提交 → 拿到凭证。请求跑在宿主的 [scope]（viewModelScope）里，
 * 弹层重建不会取消它。[T] 是宿主自己的「验证通过后要做什么」，纯数据。
 */
class SecurityVerifier<T>(
    private val scope: CoroutineScope,
    private val selfApi: SelfApi,
) {
    private val _state = MutableStateFlow<SecurityVerifyState?>(null)
    val state: StateFlow<SecurityVerifyState?> = _state.asStateFlow()

    private var request: T? = null
    private var proof: String? = null
    private var job: Job? = null

    fun start(prompt: SecurityVerifyPrompt, request: T) {
        job?.cancel()
        this.request = request
        proof = null
        _state.value = SecurityVerifyState(prompt = prompt)
        job = scope.launch {
            try {
                val info = selfApi.getVerifyMethods(prompt.scope)
                val available = info.methods.filter { it.available }.map { it.method }
                val supported = buildList {
                    if (SecurityVerifyMethod.PASSWORD in available) add(SecurityVerifyMethod.PASSWORD)
                    if (SecurityVerifyMethod.TWO_FA in available) add(SecurityVerifyMethod.TWO_FA)
                }
                _state.update {
                    it?.copy(
                        isLoadingMethods = false,
                        methods = supported,
                        encryptPassword = info.passwordEncryptionEnabled,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it?.copy(isLoadingMethods = false, loadError = shortenServerMessage(e.message ?: "无法加载验证方式"))
                }
            }
        }
    }

    fun submit(method: String, password: String, code: String) {
        val st = _state.value ?: return
        if (st.isSubmitting || st.isVerified || method !in st.methods) return
        if (method == SecurityVerifyMethod.PASSWORD && password.isEmpty()) {
            _state.update { it?.copy(error = "请输入当前账号密码") }
            return
        }
        if (method == SecurityVerifyMethod.TWO_FA && code.trim().isEmpty()) {
            _state.update { it?.copy(error = "请输入两步验证码或备用码") }
            return
        }
        _state.update { it?.copy(isSubmitting = true, error = null) }
        job = scope.launch {
            try {
                val result = selfApi.verifySecurity(
                    scope = st.prompt.scope,
                    method = method,
                    context = st.prompt.context,
                    password = if (method == SecurityVerifyMethod.PASSWORD) password else null,
                    code = if (method == SecurityVerifyMethod.TWO_FA) code.trim() else null,
                    encryptPassword = st.encryptPassword,
                )
                if (result.proofToken.isBlank()) {
                    _state.update { it?.copy(isSubmitting = false, error = "未获取到安全验证凭证") }
                } else {
                    proof = result.proofToken
                    _state.update { it?.copy(isSubmitting = false, isVerified = true) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it?.copy(isSubmitting = false, error = shortenServerMessage(e.message ?: "安全验证失败")) }
            }
        }
    }

    fun clearError() {
        _state.update { if (it?.error != null) it.copy(error = null) else it }
    }

    /** 用户关闭弹层。提交中或已验证通过时忽略：前者要等结果，后者由 [takeVerified] 收尾。 */
    fun dismiss() {
        val st = _state.value ?: return
        if (st.isSubmitting || st.isVerified) return
        reset()
    }

    /** 弹层收起后取出「请求 + 凭证」交给宿主执行，同时结束本次验证。凭证只交付一次，不保留。 */
    fun takeVerified(): Pair<T, String>? {
        val req = request
        val token = proof
        reset()
        return if (req != null && token != null) req to token else null
    }

    private fun reset() {
        job?.cancel()
        job = null
        request = null
        proof = null
        _state.value = null
    }
}
