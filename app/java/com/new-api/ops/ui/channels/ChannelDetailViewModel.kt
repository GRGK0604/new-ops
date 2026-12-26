package com.newapi.ops.ui.channels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.ChannelTestOutcome
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.Channel
import com.newapi.ops.ui.common.UiAction
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.state.ReadGeneration
import com.newapi.ops.util.formatLatency
import com.newapi.ops.util.formatUsd
import com.newapi.ops.util.runSuspendCatching
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ChannelTestEndpoint(
    val label: String,
    val endpointType: String?,
) {
    Auto("自动", null),
    OpenAiChat("OpenAI Chat", "openai"),
    OpenAiResponse("OpenAI Response", "openai-response"),
    AnthropicMessages("Anthropic Messages", "anthropic"),
    Gemini("Gemini", "gemini"),
    Jina("Jina", "jina-rerank"),
}

data class ChannelDetailState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isTesting: Boolean = false,
    /** 本次进入详情后最近一次测速是否失败；null 表示还没测过。 */
    val lastTestFailed: Boolean? = null,
    val testEndpoint: ChannelTestEndpoint = ChannelTestEndpoint.Auto,
    /** null 表示使用渠道默认测试模型（不传 model 参数）。 */
    val testModel: String? = null,
    val isToggling: Boolean = false,
    val isRefreshingBalance: Boolean = false,
    val isCopying: Boolean = false,
    val isDeleting: Boolean = false,
    val deleted: Boolean = false,
    val copiedChannelId: Long? = null,
    val error: String? = null,
    val channel: Channel? = null,
    val message: UiMessage? = null,
)

private val ChannelDetailState.isWriting: Boolean
    get() = isTesting || isToggling || isRefreshingBalance || isDeleting

/** 提示按钮对应的动作 */
private sealed interface ChannelDetailAction : UiAction {
    data object Enable : ChannelDetailAction
    data class UndoStatus(val previousStatus: Int) : ChannelDetailAction
}

class ChannelDetailViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
    private val channelId: Long,
) : ViewModel() {

    private val apis = session.apis

    private val _state = MutableStateFlow(ChannelDetailState())
    val state: StateFlow<ChannelDetailState> = _state.asStateFlow()

    val statuses = container.statuses
    val channelRevision = session.channelRevision

    private var lastObservedRevision = session.channelRevision.value
    private var revisionJob: Job? = null
    private val reads = ReadGeneration()

    init {
        load(initial = true)
    }

    /** 写操作接管加载状态，已失效的读取不能再结束下一次刷新。 */
    private fun invalidateReads() {
        reads.invalidate()
        _state.update { it.copy(isLoading = false, isRefreshing = false) }
    }

    private fun notifySelfChannelChange() {
        session.notifyChannelsChanged()
        lastObservedRevision = session.channelRevision.value
    }

    fun onRevisionChanged(revision: Long) {
        if (revision == lastObservedRevision) return
        lastObservedRevision = revision
        // 写入期间收到的跨页变更合并到写完后读取，避免漏掉其他字段的修改。
        if (revisionJob?.isActive == true) return
        revisionJob = viewModelScope.launch {
            state.first { !it.isWriting }
            load(initial = false, showRefreshIndicator = false)
        }
    }

    fun load(initial: Boolean = false, showRefreshIndicator: Boolean = !initial) {
        val current = _state.value
        if (current.isWriting || current.deleted) return
        val readToken = reads.startRead()
        viewModelScope.launch {
            if (!reads.isCurrent(readToken)) return@launch
            _state.update {
                it.copy(
                    isLoading = initial && it.channel == null,
                    isRefreshing = showRefreshIndicator && !initial,
                    error = if (initial) null else it.error,
                )
            }
            try {
                val ch = apis.channelApi.getById(channelId)
                if (!reads.isCurrent(readToken)) return@launch
                lastObservedRevision = session.channelRevision.value
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = null,
                        channel = ch,
                        testModel = reconcileTestModel(it.testModel, ch),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!reads.isCurrent(readToken)) return@launch
                val msg = shortenServerMessage(e.message ?: "加载渠道详情失败")
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = if (it.channel == null) msg else null,
                        message = if (it.channel != null) UiMessage(msg) else null,
                    )
                }
            }
        }
    }

    fun setTestEndpoint(endpoint: ChannelTestEndpoint) {
        if (_state.value.testEndpoint == endpoint) return
        _state.update { it.copy(testEndpoint = endpoint) }
    }

    fun setTestModel(model: String?) {
        val normalized = model?.trim()?.takeIf { it.isNotEmpty() }
        if (_state.value.testModel == normalized) return
        _state.update { it.copy(testModel = normalized) }
    }

    fun testChannel() {
        val snapshot = _state.value
        val ch = snapshot.channel ?: return
        if (snapshot.isTesting) return
        val endpoint = snapshot.testEndpoint
        val model = snapshot.testModel
        viewModelScope.launch {
            invalidateReads()
            _state.update { it.copy(isTesting = true) }
            try {
                val res = apis.channelApi.test(
                    id = ch.id,
                    model = model,
                    endpointType = endpoint.endpointType,
                )
                val nowSec = System.currentTimeMillis() / 1000L
                val latencyMs = res.latencyMs
                invalidateReads()
                session.recordChannelTestOutcome(
                    ChannelTestOutcome.Passed(
                        channelId = ch.id,
                        latencyMs = latencyMs,
                    ),
                )
                notifySelfChannelChange()
                val text = formatTestPassedMessage(
                    channelId = ch.id,
                    channelName = ch.name,
                    isAutoDisabled = ch.isAutoDisabled,
                    latencyMs = latencyMs,
                    endpoint = endpoint,
                    model = model,
                )
                _state.update { st ->
                    val updated = st.channel?.copy(responseTime = latencyMs, testTime = nowSec)
                    st.copy(
                        isTesting = false,
                        lastTestFailed = false,
                        channel = updated,
                        message = if (updated?.isAutoDisabled == true) {
                            UiMessage(
                                text = text,
                                actionLabel = "启用",
                                action = ChannelDetailAction.Enable,
                            )
                        } else {
                            UiMessage(text)
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                invalidateReads()
                val shortErr = shortenServerMessage(e.message ?: "请检查上游连接")
                session.recordChannelTestOutcome(
                    ChannelTestOutcome.Failed(
                        channelId = ch.id,
                        error = shortErr,
                    ),
                )
                val text = formatTestFailedMessage(
                    channelId = ch.id,
                    error = shortErr,
                    endpoint = endpoint,
                    model = model,
                )
                _state.update {
                    it.copy(
                        isTesting = false,
                        lastTestFailed = true,
                        message = UiMessage(text),
                    )
                }
            }
        }
    }

    fun toggleStatus() {
        val ch = _state.value.channel ?: return
        val target = if (ch.isEnabled) Channel.STATUS_MANUAL_DISABLED else Channel.STATUS_ENABLED
        setStatus(target)
    }

    fun onMessageAction(action: UiAction) {
        when (action) {
            ChannelDetailAction.Enable -> setStatus(Channel.STATUS_ENABLED)
            is ChannelDetailAction.UndoStatus -> setStatus(action.previousStatus, showUndo = false)
        }
    }

    private fun setStatus(targetStatus: Int, showUndo: Boolean = true) {
        val ch = _state.value.channel ?: return
        if (_state.value.isToggling) return
        val prevStatus = ch.status

        viewModelScope.launch {
            invalidateReads()
            _state.update { it.copy(isToggling = true, channel = it.channel?.copy(status = targetStatus)) }
            try {
                val changed = apis.channelApi.setStatus(ch.id, targetStatus)
                notifySelfChannelChange()
                // 只补充与状态相关的禁用原因和时间，整条 GET 可能早于并行的测速或余额刷新。
                val otherInfo = runSuspendCatching { apis.channelApi.getById(ch.id) }.getOrNull()
                    ?.takeIf { it.status == targetStatus }?.otherInfo
                invalidateReads()
                val verb = if (targetStatus == Channel.STATUS_ENABLED) "已启用" else "已禁用"
                val canUndo = changed && showUndo && (ch.isEnabled || ch.isManualDisabled)
                _state.update { st ->
                    st.copy(
                        isToggling = false,
                        channel = st.channel?.let { current ->
                            current.copy(status = targetStatus, otherInfo = otherInfo ?: current.otherInfo)
                        },
                        message = UiMessage(
                            text = "${verb}渠道 #${ch.id} ${ch.name}",
                            actionLabel = if (canUndo) "撤销" else null,
                            action = if (canUndo) ChannelDetailAction.UndoStatus(prevStatus) else null,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                invalidateReads()
                _state.update {
                    it.copy(
                        isToggling = false,
                        channel = it.channel?.copy(status = prevStatus),
                        message = UiMessage(shortenServerMessage(e.message ?: "切换状态失败")),
                    )
                }
            }
        }
    }

    fun refreshBalance() {
        val ch = _state.value.channel ?: return
        if (_state.value.isRefreshingBalance) return
        viewModelScope.launch {
            invalidateReads()
            _state.update { it.copy(isRefreshingBalance = true) }
            try {
                val res = apis.channelApi.updateBalance(ch.id)
                val nowSec = System.currentTimeMillis() / 1000L
                invalidateReads()
                notifySelfChannelChange()
                _state.update { st ->
                    st.copy(
                        isRefreshingBalance = false,
                        channel = st.channel?.copy(balance = res.balance, balanceUpdatedTime = nowSec),
                        message = UiMessage("渠道余额已更新：${formatUsd(res.balance)}"),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                invalidateReads()
                val shortErr = shortenServerMessage(e.message ?: "该类型可能不支持查询")
                _state.update {
                    it.copy(
                        isRefreshingBalance = false,
                        message = UiMessage("刷新余额失败：$shortErr"),
                    )
                }
            }
        }
    }

    fun copyChannel() {
        val ch = _state.value.channel ?: return
        if (_state.value.isCopying) return
        viewModelScope.launch {
            _state.update { it.copy(isCopying = true) }
            try {
                val res = apis.channelApi.copy(ch.id)
                notifySelfChannelChange()
                _state.update {
                    it.copy(
                        isCopying = false,
                        copiedChannelId = res.id.takeIf { id -> id > 0L },
                        message = UiMessage(
                            if (res.id > 0L) "已复制为渠道 #${res.id}" else "已复制渠道「${ch.name}」",
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val shortErr = shortenServerMessage(e.message ?: "未知错误")
                _state.update {
                    it.copy(
                        isCopying = false,
                        message = UiMessage("复制渠道失败：$shortErr"),
                    )
                }
            }
        }
    }

    fun deleteChannel() {
        val ch = _state.value.channel ?: return
        if (_state.value.isDeleting) return
        viewModelScope.launch {
            invalidateReads()
            _state.update { it.copy(isDeleting = true) }
            try {
                apis.channelApi.delete(ch.id)
                invalidateReads()
                notifySelfChannelChange()
                _state.update {
                    it.copy(
                        isDeleting = false,
                        deleted = true,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                invalidateReads()
                val shortErr = shortenServerMessage(e.message ?: "未知错误")
                _state.update {
                    it.copy(
                        isDeleting = false,
                        message = UiMessage("删除渠道失败：$shortErr"),
                    )
                }
            }
        }
    }

    fun consumeCopiedId() {
        _state.update { it.copy(copiedChannelId = null) }
    }

    fun clearMessage(id: Long) {
        _state.update { if (it.message?.id == id) it.copy(message = null) else it }
    }

    companion object {
        internal fun reconcileTestModel(selected: String?, channel: Channel): String? =
            selected?.takeIf { it in channel.modelList }

        internal fun formatTestPassedMessage(
            channelId: Long,
            channelName: String,
            isAutoDisabled: Boolean,
            latencyMs: Int,
            endpoint: ChannelTestEndpoint,
            model: String?,
        ): String {
            val latency = formatLatency(latencyMs)
            val detail = testOptionSummary(endpoint, model)
            return when {
                isAutoDisabled && detail != null -> "#$channelId 测速通过（$latency · $detail），可重新启用"
                isAutoDisabled -> "#$channelId 测速通过（$latency），可重新启用"
                detail != null -> "#$channelId 测速通过（$latency · $detail）"
                else -> "#$channelId $channelName：$latency"
            }
        }

        internal fun formatTestFailedMessage(
            channelId: Long,
            error: String,
            endpoint: ChannelTestEndpoint,
            model: String?,
        ): String {
            val detail = testOptionSummary(endpoint, model)
            return if (detail != null) {
                "#$channelId 测速失败（$detail）：$error"
            } else {
                "#$channelId 测速失败：$error"
            }
        }

        private fun testOptionSummary(endpoint: ChannelTestEndpoint, model: String?): String? {
            val parts = buildList {
                if (endpoint != ChannelTestEndpoint.Auto) add(endpoint.label)
                model?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
            }
            return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
        }

        fun factory(container: AppContainer, session: SiteSession, channelId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer { ChannelDetailViewModel(container, session, channelId) }
        }
    }
}
