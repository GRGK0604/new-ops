package com.newapi.ops

import com.newapi.ops.data.AuthApi
import com.newapi.ops.data.ChannelApi
import com.newapi.ops.data.DashboardApi
import com.newapi.ops.data.GroupApi
import com.newapi.ops.data.LogApi
import com.newapi.ops.data.OptionApi
import com.newapi.ops.data.RedemptionApi
import com.newapi.ops.data.SelfApi
import com.newapi.ops.data.TokenApi
import com.newapi.ops.data.UserApi
import com.newapi.ops.data.model.SelfUser
import com.newapi.ops.ui.state.ReadGeneration
import com.newapi.ops.util.runSuspendCatching
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 跨页筛选请求：从详情页跳到日志页时带上的条件。按 [id] 消费，只生效一次。 */
data class LogFilterRequest(
    val id: Long = System.nanoTime(),
    val tokenName: String? = null,
    val channelId: Long? = null,
)

/** 跨页筛选请求：从分组页跳到渠道页时按分组筛选。按 [id] 消费，只生效一次。 */
data class ChannelGroupFilterRequest(
    val id: Long = System.nanoTime(),
    val group: String,
)

/** 新建令牌后在列表里高亮它。按 [id] 消费：点按该行或手动刷新后清除。 */
data class TokenHighlightRequest(
    val id: Long = System.nanoTime(),
    val tokenId: Long,
)

/** 本次会话内某渠道最近一次测速的结果，仅存内存，不持久化。 */
sealed interface ChannelTestOutcome {
    val channelId: Long

    data class Passed(
        override val channelId: Long,
        val latencyMs: Int,
    ) : ChannelTestOutcome

    data class Failed(
        override val channelId: Long,
        val error: String,
    ) : ChannelTestOutcome
}

/** 一个站点的各领域 API，共用该站点的 [com.newapi.ops.data.ApiClient]（包括续期锁）。 */
class SiteApis(
    siteId: String,
    sessionVersion: Long,
    container: AppContainer,
) {
    private val apiClient = container.apiClient.forSite(siteId, sessionVersion)
    val authApi = AuthApi(apiClient)
    val dashboardApi = DashboardApi(apiClient)
    val channelApi = ChannelApi(apiClient)
    val optionApi = OptionApi(apiClient)
    val groupApi = GroupApi(apiClient, optionApi, container.json)
    val tokenApi = TokenApi(apiClient)
    val logApi = LogApi(apiClient, dashboardApi)
    val selfApi = SelfApi(apiClient, authApi, container.siteStore, siteId)
    val userApi = UserApi(apiClient)
    val redemptionApi = RedemptionApi(apiClient)
}

/**
 * 一次站点登录（`siteId:sessionVersion`）的会话级状态，由外壳（`ShellStoreHolder`）持有，
 * 随外壳一起创建和销毁：切换站点、退出或重新登录后，旧会话的请求、角标和资源版本不会串到新会话。
 *
 * 各页面 ViewModel 通过 factory 显式拿到它，不再读全局的当前站点。
 *
 * 写入约定（一个状态只有一个写入方）：
 * - 抽屉角标由外壳中的 DrawerBadgesViewModel 独立统计；
 * - 资源版本由发起修改的页面递增，其他页面只观察；
 * - 一次性请求由发起页写入，由目标页按请求 ID 消费；
 * - 本次会话的渠道测速结果只经 [recordChannelTestOutcome] 写入，列表行投影只读 [channelTestResults]。
 */
class SiteSession(
    val siteId: String,
    val sessionVersion: Long,
    container: AppContainer,
) {
    val apis = SiteApis(siteId, sessionVersion, container)

    // 概览与「我的」共用读代次。写操作连同余额回读串行执行，普通刷新只在取代次时等写入结束。
    private val siteStore = container.siteStore
    private val selfReads = ReadGeneration()
    private val selfWrites = Mutex()

    suspend fun refreshSelf(): SelfUser? {
        val read = selfWrites.withLock { selfReads.startRead() }
        val result = runSuspendCatching { apis.authApi.getSelf() }
        if (!selfReads.isCurrent(read)) return null
        return siteStore.updateUser(siteId, sessionVersion, result.getOrThrow())?.user
    }

    suspend fun withSelfWrite(action: suspend () -> Unit) = selfWrites.withLock {
        selfReads.invalidate()
        try {
            action()
        } finally {
            selfReads.invalidate()
        }
    }

    // —— 资源版本：本会话内某类资源被修改后递增，相关页面据此刷新 ——

    private val _channelRevision = MutableStateFlow(0L)
    val channelRevision: StateFlow<Long> = _channelRevision.asStateFlow()

    private val _tokenRevision = MutableStateFlow(0L)
    val tokenRevision: StateFlow<Long> = _tokenRevision.asStateFlow()

    private val _userRevision = MutableStateFlow(0L)
    val userRevision: StateFlow<Long> = _userRevision.asStateFlow()

    fun notifyChannelsChanged() {
        _channelRevision.update { it + 1L }
    }

    fun notifyTokensChanged(highlightTokenId: Long? = null) {
        if (highlightTokenId != null) {
            _tokenHighlight.value = TokenHighlightRequest(tokenId = highlightTokenId)
        }
        _tokenRevision.update { it + 1L }
    }

    fun notifyUsersChanged() {
        _userRevision.update { it + 1L }
    }

    // —— 跨页一次性请求 ——

    private val _pendingLogFilter = MutableStateFlow<LogFilterRequest?>(null)
    val pendingLogFilter: StateFlow<LogFilterRequest?> = _pendingLogFilter.asStateFlow()

    private val _pendingChannelGroup = MutableStateFlow<ChannelGroupFilterRequest?>(null)
    val pendingChannelGroup: StateFlow<ChannelGroupFilterRequest?> = _pendingChannelGroup.asStateFlow()

    private val _tokenHighlight = MutableStateFlow<TokenHighlightRequest?>(null)
    val tokenHighlight: StateFlow<TokenHighlightRequest?> = _tokenHighlight.asStateFlow()

    fun requestLogFilter(
        tokenName: String? = null,
        channelId: Long? = null,
    ) {
        _pendingLogFilter.value = LogFilterRequest(
            tokenName = tokenName?.takeIf { it.isNotBlank() },
            channelId = channelId?.takeIf { it > 0L },
        )
    }

    fun consumeLogFilter(requestId: Long) {
        _pendingLogFilter.update { cur -> if (cur?.id == requestId) null else cur }
    }

    fun requestChannelGroupFilter(group: String) {
        if (group.isBlank()) return
        _pendingChannelGroup.value = ChannelGroupFilterRequest(group = group)
    }

    fun consumeChannelGroupFilter(requestId: Long) {
        _pendingChannelGroup.update { cur -> if (cur?.id == requestId) null else cur }
    }

    fun consumeTokenHighlight(requestId: Long) {
        _tokenHighlight.update { cur -> if (cur?.id == requestId) null else cur }
    }

    // —— 服务端能力 ——

    /**
     * 服务端没有审计日志列表接口（`/api/audit` 返回 404，包括反向代理的非 JSON 404 页）。本会话内记住，日志页「管理」直接走
     * `/api/log/?type=3`，不再先试审计接口。只在主线程读写。
     */
    var auditApiMissing: Boolean = false
        private set

    fun markAuditApiMissing() {
        auditApiMissing = true
    }

    /**
     * 服务端没有安全验证预检接口（`/api/verify/methods` 返回 NoRoute 的 404）。本会话内记住，
     * 后续敏感操作直接免验证续行，不再重复发必 404 的预检。只在主线程读写。
     */
    var verifyApiMissing: Boolean = false
        private set

    fun markVerifyApiMissing() {
        verifyApiMissing = true
    }

    // —— 角标刷新请求：由外壳的统计器消费，页面不直接写入角标 ——

    private val _badgeRefreshRevision = MutableStateFlow(0L)
    val badgeRefreshRevision: StateFlow<Long> = _badgeRefreshRevision.asStateFlow()

    fun requestBadgesRefresh() {
        _badgeRefreshRevision.update { it + 1L }
    }

    // —— 本次会话的渠道测速结果（纯内存，不持久化） ——

    private val _channelTestResults = MutableStateFlow<Map<Long, ChannelTestOutcome>>(emptyMap())
    val channelTestResults: StateFlow<Map<Long, ChannelTestOutcome>> = _channelTestResults.asStateFlow()

    fun recordChannelTestOutcome(outcome: ChannelTestOutcome) {
        _channelTestResults.update { it + (outcome.channelId to outcome) }
    }
}
