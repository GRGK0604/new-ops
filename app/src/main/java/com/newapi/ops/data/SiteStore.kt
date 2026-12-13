package com.newapi.ops.data

import android.content.Context
import com.newapi.ops.data.model.SelfUser
import com.newapi.ops.data.model.Site
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SiteStore(
    context: Context,
    private val json: Json,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val _sites = MutableStateFlow(loadSites())
    val sites: StateFlow<List<Site>> = _sites.asStateFlow()

    private val _currentSite = MutableStateFlow(resolveCurrent(_sites.value, loadCurrentSiteId()))
    val currentSite: StateFlow<Site?> = _currentSite.asStateFlow()

    fun getSite(siteId: String): Site? = synchronized(lock) {
        _sites.value.firstOrNull { it.id == siteId }
    }

    /**
     * 某一个站点的最新资料。外壳里的页面用它，而不是全局的 [currentSite]：切换站点时，
     * 旧外壳在淡出期间仍然显示自己站点的内容，不会被新站点的数据原地改写。
     */
    fun siteFlow(siteId: String, scope: CoroutineScope): StateFlow<Site?> =
        sites.map { list -> list.firstOrNull { it.id == siteId } }
            .stateIn(scope, SharingStarted.Eagerly, getSite(siteId))

    fun upsertSite(site: Site, select: Boolean = true): Site = synchronized(lock) {
        val current = _sites.value.toMutableList()
        val existingIndex = current.indexOfFirst { it.id == site.id }
        val saved = if (existingIndex >= 0) {
            val existing = current[existingIndex]
            site.copy(id = existing.id, sessionVersion = existing.sessionVersion + 1L)
                .also { current[existingIndex] = it }
        } else {
            site.copy(sessionVersion = 1L).also { current.add(it) }
        }
        val targetId = if (select) saved.id else (_currentSite.value?.id ?: saved.id)
        persist(current, targetId)
        saved
    }

    fun updateSite(siteId: String, transform: (Site) -> Site): Site? = synchronized(lock) {
        val current = _sites.value.toMutableList()
        val index = current.indexOfFirst { it.id == siteId }
        if (index < 0) return null
        val updated = transform(current[index])
        current[index] = updated
        persist(current, _currentSite.value?.id)
        updated
    }

    fun updateSession(
        siteId: String,
        accessToken: String,
        accessExpiresAt: Long,
        refreshCookie: String? = null,
        sessionSid: String? = null,
        sessionExpiresAt: Long? = null,
        user: SelfUser? = null,
        expectedRefreshCookie: String? = null,
        expectedAccessToken: String? = null,
    ): Site? = synchronized(lock) {
        val current = _sites.value.toMutableList()
        val index = current.indexOfFirst { it.id == siteId }
        if (index < 0) return null
        val site = current[index]
        if (expectedRefreshCookie != null && site.refreshCookie != expectedRefreshCookie) return null
        if (expectedAccessToken != null && site.accessToken != expectedAccessToken) return null
        val updated = site.copy(
            accessToken = accessToken,
            accessExpiresAt = accessExpiresAt,
            refreshCookie = refreshCookie?.takeIf { it.isNotBlank() } ?: site.refreshCookie,
            sessionSid = sessionSid?.takeIf { it.isNotBlank() } ?: site.sessionSid,
            sessionExpiresAt = sessionExpiresAt?.takeIf { it > 0L } ?: site.sessionExpiresAt,
            user = user ?: site.user,
        )
        current[index] = updated
        persist(current, _currentSite.value?.id)
        updated
    }

    fun updateUser(siteId: String, user: SelfUser): Site? = updateSite(siteId) {
        it.copy(user = user)
    }

    /** 只改当前用户资料里的显示名，其余字段保持锁内的最新值。 */
    fun updateDisplayName(siteId: String, displayName: String): Site? = updateSite(siteId) { site ->
        val user = site.user ?: return@updateSite site
        site.copy(user = user.copy(displayName = displayName))
    }

    fun clearSession(
        siteId: String,
        expectedRefreshCookie: String? = null,
        expectedAccessToken: String? = null,
    ): Boolean = synchronized(lock) {
        val current = _sites.value.toMutableList()
        val index = current.indexOfFirst { it.id == siteId }
        if (index < 0) return false
        val site = current[index]
        if (!site.isLoggedIn) return false
        if (expectedRefreshCookie != null && site.refreshCookie != expectedRefreshCookie) return false
        if (expectedAccessToken != null && site.accessToken != expectedAccessToken) return false
        current[index] = site.copy(
            accessToken = "",
            accessExpiresAt = 0L,
            refreshCookie = "",
            sessionSid = "",
            sessionExpiresAt = 0L,
            user = null,
            sessionVersion = site.sessionVersion + 1L,
        )
        persist(current, _currentSite.value?.id)
        true
    }

    /**
     * 只在站点仍是 [sessionVersion] 这一代登录时清除会话。正常续期不改代次，所以请求途中发生的
     * 令牌轮换不影响清除；重新登录或已被别处清除时代次已变，返回 false，不会误伤新会话。
     */
    fun clearSessionIfVersion(siteId: String, sessionVersion: Long): Boolean = synchronized(lock) {
        val site = _sites.value.firstOrNull { it.id == siteId } ?: return false
        if (!isSameSession(site, sessionVersion)) return false
        clearSession(siteId)
    }

    fun selectSite(siteId: String) = synchronized(lock) {
        if (_sites.value.none { it.id == siteId }) return
        persist(_sites.value, siteId)
    }

    fun removeSite(siteId: String) = synchronized(lock) {
        val updated = _sites.value.filterNot { it.id == siteId }
        val currentId = _currentSite.value?.id
        val nextId = if (currentId == siteId) {
            updated.firstOrNull { it.isLoggedIn }?.id ?: updated.firstOrNull()?.id
        } else {
            currentId
        }
        persist(updated, nextId)
    }

    private fun persist(list: List<Site>, currentId: String?) {
        val resolved = resolveCurrent(list, currentId)
        val encoded = json.encodeToString(list)
        prefs.edit()
            .putString(KEY_SITES, encoded)
            .putString(KEY_CURRENT_SITE_ID, resolved?.id)
            .remove("site_secrets_enc")
            .apply()
        _sites.value = list
        _currentSite.value = resolved
    }

    private fun loadSites(): List<Site> {
        val raw = prefs.getString(KEY_SITES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<Site>>(raw) }.getOrDefault(emptyList())
    }

    private fun loadCurrentSiteId(): String? = prefs.getString(KEY_CURRENT_SITE_ID, null)

    private fun resolveCurrent(list: List<Site>, currentId: String?): Site? =
        list.firstOrNull { it.id == currentId } ?: list.firstOrNull()

    companion object {
        /** 站点当前仍处于 [sessionVersion] 这一代登录。 */
        fun isSameSession(site: Site, sessionVersion: Long): Boolean =
            site.isLoggedIn && site.sessionVersion == sessionVersion

        private const val PREFS_NAME = "newapi_ops_prefs"
        private const val KEY_SITES = "sites_json"
        private const val KEY_CURRENT_SITE_ID = "current_site_id"
    }
}
