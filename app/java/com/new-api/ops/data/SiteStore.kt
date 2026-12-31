package com.newapi.ops.data

import android.content.Context
import androidx.core.content.edit
import com.newapi.ops.data.model.SelfUser
import com.newapi.ops.data.model.Site
import com.newapi.ops.util.isAllowedSiteUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.Json

class SiteStore(
    context: Context,
    private val json: Json,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val cipher = SiteSessionCipher(json)
    private val _storageWarning = MutableStateFlow<String?>(null)
    val storageWarning = _storageWarning.asStateFlow()

    fun clearStorageWarning() {
        _storageWarning.value = null
    }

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

    fun upsertSite(site: Site): Site = synchronized(lock) {
        val current = _sites.value.toMutableList()
        val existingIndex = current.indexOfFirst { it.id == site.id }
        val saved = if (existingIndex >= 0) {
            val existing = current[existingIndex]
            site.copy(id = existing.id, sessionVersion = existing.sessionVersion + 1L)
                .also { current[existingIndex] = it }
        } else {
            site.copy(sessionVersion = 1L).also { current.add(it) }
        }
        persist(current, saved.id)
        saved
    }

    fun updateSite(siteId: String, sessionVersion: Long, transform: (Site) -> Site?): Site? = synchronized(lock) {
        val current = _sites.value.toMutableList()
        val index = current.indexOfFirst { it.id == siteId }
        if (index < 0 || !isSameSession(current[index], sessionVersion)) return null
        val updated = transform(current[index]) ?: return null
        if (updated == current[index]) return updated
        current[index] = updated
        persist(current, _currentSite.value?.id)
        updated
    }

    fun updateSession(
        expected: Site,
        accessToken: String,
        accessExpiresAt: Long,
        refreshCookie: String? = null,
        sessionSid: String? = null,
        sessionExpiresAt: Long? = null,
        user: SelfUser? = null,
    ): Site? = updateSite(expected.id, expected.sessionVersion) { site ->
        if (site.refreshCookie != expected.refreshCookie || site.accessToken != expected.accessToken) {
            return@updateSite null
        }
        site.copy(
            accessToken = accessToken,
            accessExpiresAt = accessExpiresAt,
            refreshCookie = refreshCookie?.takeIf { it.isNotBlank() } ?: site.refreshCookie,
            sessionSid = sessionSid?.takeIf { it.isNotBlank() } ?: site.sessionSid,
            sessionExpiresAt = sessionExpiresAt?.takeIf { it > 0L } ?: site.sessionExpiresAt,
            // 续期时如果资料已更新，只轮换凭证，保留期间写入的资料。
            user = if (site.user == expected.user) user ?: site.user else site.user,
        )
    }

    fun updateUser(siteId: String, sessionVersion: Long, user: SelfUser): Site? = updateSite(siteId, sessionVersion) {
        it.copy(user = user)
    }

    /** 只改当前用户资料里的显示名，其余字段保持锁内的最新值。 */
    fun updateDisplayName(siteId: String, sessionVersion: Long, displayName: String): Site? = updateSite(siteId, sessionVersion) { site ->
        val user = site.user ?: return@updateSite site
        site.copy(user = user.copy(displayName = displayName))
    }

    fun clearSession(
        siteId: String,
        sessionVersion: Long,
        expectedRefreshCookie: String? = null,
        expectedAccessToken: String? = null,
    ): Boolean = synchronized(lock) {
        val current = _sites.value.toMutableList()
        val index = current.indexOfFirst { it.id == siteId }
        if (index < 0) return false
        val site = current[index]
        if (!isSameSession(site, sessionVersion)) return false
        if (expectedRefreshCookie != null && site.refreshCookie != expectedRefreshCookie) return false
        if (expectedAccessToken != null && site.accessToken != expectedAccessToken) return false
        current[index] = site.metadata().copy(sessionVersion = site.sessionVersion + 1L)
        persist(current, _currentSite.value?.id)
        true
    }

    fun selectSite(siteId: String): Unit = synchronized(lock) {
        if (_sites.value.none { it.id == siteId }) return
        persist(_sites.value, siteId)
    }

    fun removeSite(siteId: String) = synchronized(lock) {
        val current = _sites.value
        val updated = current.filterNot { it.id == siteId }
        val currentId = _currentSite.value?.id
        val nextId = if (currentId == siteId) {
            nextSiteAfterRemoval(siteId, current)?.id
        } else {
            currentId
        }
        persist(updated, nextId)
    }

    private fun persist(list: List<Site>, currentId: String?) {
        val resolved = resolveCurrent(list, currentId)
        writeSites(list, resolved?.id, _sites.value)
        _sites.value = list
        _currentSite.value = resolved
    }

    private fun Site.metadata() = Site(id = id, name = name, baseUrl = baseUrl, version = version, sessionVersion = sessionVersion)

    /** 元数据和密文同时提交。切站和刷新公开信息不重新加密其他站点。 */
    private fun writeSites(list: List<Site>, currentId: String?, previous: List<Site>) {
        val old = previous.associateBy { it.id }
        prefs.edit {
            putString(KEY_SITES, json.encodeToString(list.map { it.metadata() }))
            putString(KEY_CURRENT_SITE_ID, currentId)
            remove("site_secrets_enc")
            for (id in old.keys - list.map { it.id }.toSet()) remove(SESSION_PREFIX + id)
            for (site in list) {
                if (site == old[site.id]) continue
                val key = SESSION_PREFIX + site.id
                if (!site.isLoggedIn) {
                    remove(key)
                    continue
                }
                try {
                    putString(key, cipher.encrypt(site))
                } catch (_: Exception) {
                    // 不回退到明文，也不让旧凭证在重启后复活。
                    remove(key)
                    _storageWarning.value = "设备无法加密保存登录信息，重启后需重新登录"
                }
            }
        }
    }

    private fun loadSites(): List<Site> {
        val raw = prefs.getString(KEY_SITES, null) ?: return emptyList()
        val stored = runCatching { json.decodeFromString<List<Site>>(raw) }.getOrNull() ?: return emptyList()
        // 旧版直接保存整个 Site。首次加载时在同一次编辑中迁移凭证并清除明文字段。
        val legacy = stored.any { it != it.metadata() }
        if (legacy) writeSites(stored, loadCurrentSiteId(), emptyList())
        return stored.map { site ->
            // 保留旧地址供用户修改，HTTP 会话不解密、不恢复，也不转移到新地址。
            if (!isAllowedSiteUrl(site.baseUrl)) return@map site.metadata()
            if (legacy) return@map site
            val encrypted = prefs.getString(SESSION_PREFIX + site.id, null) ?: return@map site
            try {
                cipher.decrypt(site, encrypted)
            } catch (_: Exception) {
                _storageWarning.value = "部分站点登录信息无法解密，请重新登录"
                site
            }
        }
    }

    private fun loadCurrentSiteId(): String? = prefs.getString(KEY_CURRENT_SITE_ID, null)

    private fun resolveCurrent(list: List<Site>, currentId: String?): Site? =
        list.firstOrNull { it.id == currentId } ?: list.firstOrNull()

    companion object {
        /** 站点当前仍处于 [sessionVersion] 这一代登录。 */
        fun isSameSession(site: Site, sessionVersion: Long): Boolean =
            site.isLoggedIn && site.sessionVersion == sessionVersion

        /** 删除当前站点后自动切换到的下一个站点：优先已登录的第一个，否则保留列表第一个。 */
        fun nextSiteAfterRemoval(removedSiteId: String, sites: List<Site>): Site? {
            val remaining = sites.filterNot { it.id == removedSiteId }
            return remaining.firstOrNull { it.isLoggedIn } ?: remaining.firstOrNull()
        }

        private const val PREFS_NAME = "newapi_ops_prefs"
        private const val KEY_SITES = "sites_json"
        private const val KEY_CURRENT_SITE_ID = "current_site_id"
        private const val SESSION_PREFIX = "site_session_v1_"
    }
}
