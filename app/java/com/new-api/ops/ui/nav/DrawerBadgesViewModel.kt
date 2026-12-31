package com.newapi.ops.ui.nav

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.SiteStore
import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.Token
import com.newapi.ops.ui.state.paging.hasMorePages
import com.newapi.ops.util.runSuspendCatching
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class DrawerBadges(
    val autoDisabledChannels: Int = 0,
    val attentionTokens: Int = 0,
)

/** 放在 Shell 的 ViewModelStore 中，跨页面存活，切站或退出时取消统计任务。 */
internal class DrawerBadgesViewModel(
    container: AppContainer,
    private val session: SiteSession,
) : ViewModel() {
    private val _state = MutableStateFlow(DrawerBadges())
    val state: StateFlow<DrawerBadges> = _state.asStateFlow()

    init {
        val isAdmin = container.siteStore.sites.map { sites ->
            sites.any { it.id == session.siteId && SiteStore.isSameSession(it, session.sessionVersion) && it.isAdmin }
        }.distinctUntilChanged()
        viewModelScope.launch {
            combine(isAdmin, session.channelRevision, session.badgeRefreshRevision) { admin, _, _ -> admin }
                .collectLatest { admin ->
                    if (!admin) {
                        _state.update { it.copy(autoDisabledChannels = 0) }
                        return@collectLatest
                    }
                    delay(REFRESH_DELAY_MS)
                    val count = runSuspendCatching { loadDisabledChannels() }.getOrNull() ?: return@collectLatest
                    _state.update { it.copy(autoDisabledChannels = count) }
                }
        }
        viewModelScope.launch {
            combine(session.tokenRevision, session.badgeRefreshRevision) { _, _ -> Unit }
                .collectLatest {
                    delay(REFRESH_DELAY_MS)
                    val count = runSuspendCatching { loadAttentionTokens() }.getOrNull() ?: return@collectLatest
                    _state.update { it.copy(attentionTokens = count) }
                }
        }
    }

    private suspend fun loadDisabledChannels() = countBadgeItems(
        loadPage = { page ->
            val data = session.apis.channelApi.list(page = page, pageSize = 100, status = "disabled")
            data.items to data.total
        },
        keyOf = Channel::id,
        matches = Channel::isAutoDisabled,
    )

    private suspend fun loadAttentionTokens(): Int {
        val nowSec = System.currentTimeMillis() / 1000L
        return countBadgeItems(
            loadPage = { page ->
                val data = session.apis.tokenApi.list(page = page, pageSize = 100)
                data.items to data.total
            },
            keyOf = Token::id,
            matches = { it.needsAttention(nowSec) },
        )
    }

    companion object {
        private const val REFRESH_DELAY_MS = 200L

        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer { DrawerBadgesViewModel(container, session) }
        }
    }
}

/** 按服务端原始条数推进分页，按 ID 去重计数，不能用第一页的命中数代表全部资源。 */
private suspend fun <T> countBadgeItems(
    loadPage: suspend (Int) -> Pair<List<T>, Long>,
    keyOf: (T) -> Long,
    matches: (T) -> Boolean,
): Int {
    val seen = HashSet<Long>()
    var page = 1
    var loadedRaw = 0L
    var count = 0
    while (true) {
        val (items, total) = loadPage(page)
        currentCoroutineContext().ensureActive()
        items.forEach { if (seen.add(keyOf(it)) && matches(it)) count++ }
        loadedRaw += items.size
        if (!hasMorePages(items.size, loadedRaw, total)) return count
        page++
    }
}
