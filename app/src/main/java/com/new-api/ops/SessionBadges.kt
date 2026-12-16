package com.newapi.ops

import com.newapi.ops.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DrawerBadges(
    val autoDisabledChannels: Int = 0,
    val attentionTokens: Int = 0,
)

/** 外壳内角标的唯一写入方。资源修改、手动刷新与回到前台均会触发重新统计。 */
internal class SessionBadges(
    scope: CoroutineScope,
    isAdmin: Flow<Boolean>,
    channelRevision: StateFlow<Long>,
    tokenRevision: StateFlow<Long>,
    refreshRevision: StateFlow<Long>,
    loadDisabledChannels: suspend () -> Int,
    loadAttentionTokens: suspend () -> Int,
) {
    private val _state = MutableStateFlow(DrawerBadges())
    val state: StateFlow<DrawerBadges> = _state.asStateFlow()

    init {
        scope.launch {
            combine(isAdmin.distinctUntilChanged(), channelRevision, refreshRevision) { admin, revision, refresh ->
                Triple(admin, revision, refresh)
            }.collectLatest { (admin) ->
                if (!admin) {
                    _state.update { it.copy(autoDisabledChannels = 0) }
                } else {
                    delay(REFRESH_DELAY_MS)
                    val count = runSuspendCatching { loadDisabledChannels() }.getOrNull() ?: return@collectLatest
                    currentCoroutineContext().ensureActive()
                    _state.update { it.copy(autoDisabledChannels = count.coerceAtLeast(0)) }
                }
            }
        }
        scope.launch {
            combine(tokenRevision, refreshRevision) { revision, refresh -> revision to refresh }
                .collectLatest {
                    delay(REFRESH_DELAY_MS)
                    val count = runSuspendCatching { loadAttentionTokens() }.getOrNull() ?: return@collectLatest
                    currentCoroutineContext().ensureActive()
                    _state.update { it.copy(attentionTokens = count.coerceAtLeast(0)) }
                }
        }
    }

    private companion object {
        // 批量操作的连续通知合并为一次统计；首屏和前台刷新也共用这条通道。
        const val REFRESH_DELAY_MS = 200L
    }
}

/** 按服务端原始条数推进分页，按 ID 去重计数，不能用第一页的命中数代表全部资源。 */
internal suspend fun <T, K> countBadgeItems(
    loadPage: suspend (Int) -> Pair<List<T>, Long>,
    keyOf: (T) -> K,
    matches: (T) -> Boolean,
): Int {
    val seen = HashSet<K>()
    var page = 1
    var loadedRaw = 0L
    var count = 0
    while (true) {
        val (items, total) = loadPage(page)
        currentCoroutineContext().ensureActive()
        items.forEach { if (seen.add(keyOf(it)) && matches(it)) count++ }
        loadedRaw += items.size
        if (items.isEmpty() || loadedRaw >= total) return count
        page++
    }
}
