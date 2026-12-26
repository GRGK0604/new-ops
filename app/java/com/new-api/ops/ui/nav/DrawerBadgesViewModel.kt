package com.newapi.ops.ui.nav

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.SessionBadges
import com.newapi.ops.SiteSession
import com.newapi.ops.countBadgeItems
import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.Token
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

/** 放在 Shell 的 ViewModelStore 中，跨页面存活，切站或退出时取消统计任务。 */
internal class DrawerBadgesViewModel(
    isAdmin: Flow<Boolean>,
    channelRevision: StateFlow<Long>,
    tokenRevision: StateFlow<Long>,
    refreshRevision: StateFlow<Long>,
    loadDisabledChannels: suspend () -> Int,
    loadAttentionTokens: suspend () -> Int,
) : ViewModel() {
    private val badges = SessionBadges(
        viewModelScope, isAdmin, channelRevision, tokenRevision, refreshRevision,
        loadDisabledChannels, loadAttentionTokens,
    )
    val state = badges.state

    companion object {
        fun factory(container: AppContainer, session: SiteSession): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DrawerBadgesViewModel(
                    isAdmin = container.siteStore.sites.map { sites ->
                        sites.any { it.id == session.siteId && it.isLoggedIn && it.isAdmin }
                    },
                    channelRevision = session.channelRevision,
                    tokenRevision = session.tokenRevision,
                    refreshRevision = session.badgeRefreshRevision,
                    loadDisabledChannels = {
                        countBadgeItems(
                            loadPage = { page ->
                                session.apis.channelApi.list(page = page, pageSize = 100, status = "disabled")
                                    .let { it.items to it.total }
                            },
                            keyOf = Channel::id,
                            matches = Channel::isAutoDisabled,
                        )
                    },
                    loadAttentionTokens = {
                        val nowSec = System.currentTimeMillis() / 1000L
                        countBadgeItems(
                            loadPage = { page ->
                                session.apis.tokenApi.list(page = page, pageSize = 100).let { it.items to it.total }
                            },
                            keyOf = Token::id,
                            matches = { it.needsAttention(nowSec) },
                        )
                    },
                )
            }
        }
    }
}
