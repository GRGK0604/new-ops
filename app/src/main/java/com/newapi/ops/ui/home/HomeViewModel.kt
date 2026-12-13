package com.newapi.ops.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.LogStat
import com.newapi.ops.data.model.QuotaData
import com.newapi.ops.data.model.Site
import com.newapi.ops.ui.common.TimeRange
import com.newapi.ops.ui.common.UiMessage
import com.newapi.ops.ui.common.collapsedLabel
import com.newapi.ops.util.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

enum class TrendMetric(val label: String) {
    Spend("消耗"),
    Tokens("Tokens"),
    Requests("请求"),
}

data class HomeState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val loadedSiteId: String? = null,
    val isAdmin: Boolean = false,
    // 时间范围：选择条立即反映用户的选择，数据随后按它加载。
    val range: TimeRange = TimeRange.OneDay,
    val customFromSec: Long? = null,
    val customToSec: Long? = null,
    // 当前数据所属的时间窗；带占位的加载中则是正在请求的那个。
    val window: UsageWindow? = null,
    val windowText: String = "",
    // 每次带占位的重新加载（首屏、切换范围）加一，界面据此重播「占位 → 内容」的入场过渡。
    val placeholderEpoch: Int = 0,
    val usage: UsageSummary? = null,
    val selectedMetric: TrendMetric = TrendMetric.Spend,
    val selectedBucketIndex: Int = 0,
    val noticeBlocks: List<NoticeBlock> = emptyList(),
    val isNoticeLoading: Boolean = false,
    val noticeLoaded: Boolean = false,
    val message: UiMessage? = null,
) {
    val rangeChipLabel: String
        get() = range.collapsedLabel(customFromSec, customToSec)

    val isNonDefaultRange: Boolean
        get() = range != TimeRange.OneDay
}

/** 一个时间窗用到的原始数据；可选项拿不到时为 null，由 [UsageAggregator.summarize] 决定怎么显示。 */
private class UsageFetch(
    val rows: List<QuotaData>,
    val stat: LogStat?,
    val consumeCount: Long?,
    val errorCount: Long?,
)

class HomeViewModel(
    private val container: AppContainer,
    private val session: SiteSession,
) : ViewModel() {

    private val siteId: String = session.siteId
    private val apis = session.apis

    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    val currentSite = container.siteStore.siteFlow(siteId, viewModelScope)
    val statuses = container.statuses
    val channelRevision = session.channelRevision

    private var lastObservedChannelRevision = session.channelRevision.value

    /** 概览数据只有一个在途请求：新请求（切换范围、下拉刷新、重试）先取消旧的，结果再按代次核对一次。 */
    private var requestGeneration = 0L
    private var loadJob: Job? = null

    /** 首页加载与公告弹层共用一条公告写入通道和代次，避免早发出的首页刷新覆盖后来打开的公告弹层。 */
    private var noticeGeneration = 0L
    private var noticeJob: Job? = null

    /** 抽屉的「自动禁用渠道」角标只由首页写入：渠道有改动时重新数一次。 */
    fun onChannelRevisionChanged(revision: Long) {
        if (revision == lastObservedChannelRevision) return
        lastObservedChannelRevision = revision
        val st = _state.value
        if (!st.isAdmin || st.loadedSiteId == null) return
        viewModelScope.launch {
            val page = runSuspendCatching { apis.channelApi.list(page = 1, pageSize = 100) }.getOrNull() ?: return@launch
            session.updateAutoDisabledChannels(page.items.count { it.isAutoDisabled })
        }
    }

    fun load(forceRefresh: Boolean = false) {
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn) return
        val st = _state.value
        if (!forceRefresh && st.loadedSiteId == site.id && st.usage != null && st.error == null) return
        // 已有加载在途（首屏、下拉刷新或切换范围）时不重复发起；切换范围会主动取消旧的。
        if (loadJob?.isActive == true) return
        val placeholders = st.loadedSiteId != site.id || st.usage == null
        startLoad(site, full = true, placeholders = placeholders)
    }

    fun selectRange(range: TimeRange) {
        if (range == TimeRange.Custom || _state.value.range == range) return
        _state.update { it.copy(range = range) }
        reloadForRange()
    }

    fun applyCustomRange(fromSec: Long, toSec: Long) {
        val (from, to) = UsageWindowResolver.snapCustom(fromSec, toSec)
        val st = _state.value
        if (st.range == TimeRange.Custom && st.customFromSec == from && st.customToSec == to) return
        _state.update { it.copy(range = TimeRange.Custom, customFromSec = from, customToSec = to) }
        reloadForRange()
    }

    private fun reloadForRange() {
        val site = container.siteStore.getSite(siteId) ?: return
        if (!site.isLoggedIn) return
        // 首屏还没完整加载过（账号、公告、角标）时连同它们一起重来，否则只取新时间窗的数据。
        val full = _state.value.loadedSiteId != site.id
        startLoad(site, full = full, placeholders = true)
    }

    /**
     * [placeholders]：首屏或切换范围时，数值位先换成占位，避免旧时间窗的数字挂在新标签下；
     * 下拉刷新则保留当前数字，只显示刷新指示。
     */
    private fun startLoad(site: Site, full: Boolean, placeholders: Boolean) {
        loadJob?.cancel()
        val gen = ++requestGeneration
        val noticeGen = if (full) ++noticeGeneration else null
        val zone = ZoneId.systemDefault()
        val nowSec = Instant.now().epochSecond
        val st = _state.value
        val window = UsageWindowResolver.resolve(st.range, st.customFromSec, st.customToSec, nowSec, zone)
        _state.update {
            if (placeholders) {
                it.copy(
                    isLoading = true,
                    isRefreshing = false,
                    error = null,
                    window = window,
                    windowText = UsageWindowResolver.formatWindowText(window, nowSec, zone),
                    placeholderEpoch = it.placeholderEpoch + 1,
                )
            } else {
                it.copy(isLoading = false, isRefreshing = true)
            }
        }

        loadJob = viewModelScope.launch {
            try {
                if (noticeGen != null) {
                    loadFull(site, window, nowSec, zone, gen, noticeGen)
                } else {
                    loadWindow(window, nowSec, zone, gen)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != requestGeneration) return@launch
                handleError(e.message ?: "加载概览数据失败", fullPage = placeholders)
            }
        }
    }

    private suspend fun loadFull(
        site: Site,
        window: UsageWindow,
        nowSec: Long,
        zone: ZoneId,
        gen: Long,
        noticeGen: Long,
    ) = coroutineScope {
        val userDeferred = async { runSuspendCatching { apis.authApi.getSelf() }.getOrNull() }
        val statusDeferred = async { runSuspendCatching { container.refreshStatus(site) }.getOrNull() }
        val tokenBadgeDeferred = async {
            runSuspendCatching { apis.tokenApi.list(page = 1, pageSize = 50) }.getOrNull()
        }
        val noticeDeferred = async {
            runSuspendCatching { apis.dashboardApi.getNotice() }.getOrNull()
        }

        val freshUser = userDeferred.await()
        val effectiveUser = freshUser ?: site.user
        val isAdmin = effectiveUser?.isAdmin ?: site.isAdmin

        // 只为抽屉角标数自动禁用的渠道（渠道健康区块已移除）。
        val channelDeferred = async {
            if (isAdmin) runSuspendCatching { apis.channelApi.list(page = 1, pageSize = 100) }.getOrNull() else null
        }
        val usageDeferred = async { fetchUsage(isAdmin, window) }

        val status = statusDeferred.await() ?: container.statuses.value[site.id]
        val fetched = usageDeferred.await()
        val channelPage = channelDeferred.await()
        val tokenBadgePage = tokenBadgeDeferred.await()
        val noticeRaw = noticeDeferred.await()
        val parsedNotice = noticeRaw?.let { raw ->
            withContext(Dispatchers.Default) { NoticeParser.parse(raw) }
        }
        val summary = withContext(Dispatchers.Default) { summarize(fetched, window, status?.enableDataExport, nowSec, zone) }

        if (gen != requestGeneration) return@coroutineScope
        // 先确认这次请求仍是最新一代，再写共享缓存，避免旧请求的资料覆盖新的。
        if (freshUser != null) {
            container.siteStore.updateUser(site.id, freshUser)
        }
        tokenBadgePage?.let { page ->
            session.updateAttentionTokens(page.items.count { it.needsAttention(nowSec) })
        }
        channelPage?.let { page ->
            session.updateAutoDisabledChannels(page.items.count { it.isAutoDisabled })
        }

        val canWriteNotice = noticeGen == noticeGeneration && parsedNotice != null
        _state.update { prev ->
            prev.withUsage(window, summary, nowSec, zone).copy(
                loadedSiteId = site.id,
                isAdmin = isAdmin,
                noticeBlocks = if (canWriteNotice) parsedNotice!! else prev.noticeBlocks,
                noticeLoaded = canWriteNotice || prev.noticeLoaded,
            )
        }
    }

    /** 切换范围：账号、公告、角标都不变，只取新时间窗的数据。 */
    private suspend fun loadWindow(window: UsageWindow, nowSec: Long, zone: ZoneId, gen: Long) {
        val isAdmin = _state.value.isAdmin
        val fetched = fetchUsage(isAdmin, window)
        val status = container.statuses.value[siteId]
        val summary = withContext(Dispatchers.Default) { summarize(fetched, window, status?.enableDataExport, nowSec, zone) }
        if (gen != requestGeneration) return
        _state.update { it.withUsage(window, summary, nowSec, zone) }
    }

    private suspend fun fetchUsage(isAdmin: Boolean, window: UsageWindow): UsageFetch = coroutineScope {
        val dashboard = apis.dashboardApi
        val start = window.startSec
        val end = window.endSec
        val rowsDeferred = async {
            if (window.unit != null) dashboard.getQuotaData(isAdmin, start, end) else emptyList()
        }
        val statDeferred = async {
            if (window.unit == null) {
                // 「1 小时」只有这一个消耗来源，失败就整体报错，不显示空数字。
                dashboard.getLogStat(isAdmin, start, end)
            } else {
                runSuspendCatching { dashboard.getLogStat(isAdmin, start, end) }.getOrNull()
            }
        }
        val consumeDeferred = async {
            runSuspendCatching { dashboard.getLogCount(isAdmin, 2, start, end) }.getOrNull()
        }
        val errorDeferred = async {
            runSuspendCatching { dashboard.getLogCount(isAdmin, 5, start, end) }.getOrNull()
        }
        UsageFetch(
            rows = rowsDeferred.await(),
            stat = statDeferred.await(),
            consumeCount = consumeDeferred.await(),
            errorCount = errorDeferred.await(),
        )
    }

    private fun summarize(
        fetched: UsageFetch,
        window: UsageWindow,
        dataExportEnabled: Boolean?,
        nowSec: Long,
        zone: ZoneId,
    ): UsageSummary = UsageAggregator.summarize(
        window = window,
        rows = fetched.rows,
        stat = fetched.stat,
        consumeCount = fetched.consumeCount,
        errorCount = fetched.errorCount,
        dataExportEnabled = dataExportEnabled,
        nowSec = nowSec,
        zone = zone,
    )

    private fun HomeState.withUsage(window: UsageWindow, summary: UsageSummary, nowSec: Long, zone: ZoneId): HomeState {
        val oldBuckets = usage?.buckets.orEmpty()
        val newBuckets = summary.buckets
        // 同一组柱子（刷新后起点和根数都没变）保留选中位置，否则选中最新一根。
        val sameBars = oldBuckets.size == newBuckets.size && oldBuckets.firstOrNull()?.startSec == newBuckets.firstOrNull()?.startSec
        return copy(
            isLoading = false,
            isRefreshing = false,
            error = null,
            window = window,
            windowText = UsageWindowResolver.formatWindowText(window, nowSec, zone),
            usage = summary,
            selectedBucketIndex = if (sameBars) selectedBucketIndex.coerceIn(0, (newBuckets.size - 1).coerceAtLeast(0)) else (newBuckets.size - 1).coerceAtLeast(0),
        )
    }

    private fun handleError(message: String, fullPage: Boolean) {
        _state.update {
            it.copy(
                isLoading = false,
                isRefreshing = false,
                // 带占位的加载失败时，手上没有这个时间窗的数据：整页显示错误和重试，而不是留着别的时间窗的数字。
                error = if (fullPage) message else it.error,
                usage = if (fullPage) null else it.usage,
                message = if (!fullPage) UiMessage(message) else null,
            )
        }
    }

    /** Always refetches so a notice published after the first open still shows; cached blocks stay visible meanwhile. */
    fun loadNotice() {
        if (_state.value.isNoticeLoading) return
        val noticeGen = ++noticeGeneration
        noticeJob?.cancel()
        noticeJob = viewModelScope.launch {
            _state.update { it.copy(isNoticeLoading = true) }
            try {
                val raw = runSuspendCatching { apis.dashboardApi.getNotice() }.getOrNull()
                val parsed = raw?.let { withContext(Dispatchers.Default) { NoticeParser.parse(it) } }
                if (noticeGen != noticeGeneration) return@launch
                _state.update {
                    it.copy(
                        isNoticeLoading = false,
                        noticeLoaded = true,
                        noticeBlocks = parsed ?: it.noticeBlocks,
                    )
                }
            } finally {
                if (noticeGen == noticeGeneration) {
                    _state.update { if (it.isNoticeLoading) it.copy(isNoticeLoading = false) else it }
                }
            }
        }
    }

    fun selectMetric(metric: TrendMetric) {
        _state.update { it.copy(selectedMetric = metric) }
    }

    fun selectBucket(index: Int) {
        _state.update { state ->
            if (index in state.usage?.buckets.orEmpty().indices && index != state.selectedBucketIndex) {
                state.copy(selectedBucketIndex = index)
            } else {
                state
            }
        }
    }

    fun clearMessage(id: Long) {
        _state.update { if (it.message?.id == id) it.copy(message = null) else it }
    }

    companion object {
        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { HomeViewModel(container, session) }
        }
    }
}
