package com.newapi.ops

import android.app.Application
import android.content.Context
import com.newapi.ops.data.ApiClient
import com.newapi.ops.data.AppJson
import com.newapi.ops.data.AuthApi
import com.newapi.ops.data.SiteStore
import com.newapi.ops.data.model.Site
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.data.preferences.UiPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class App : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
    }
}

/**
 * 应用级依赖：HTTP 客户端、持久化（站点与界面偏好）、站点公开状态缓存，以及退出后的服务端注销任务。
 * 站点会话内的状态（API、资源版本、跨页请求、抽屉角标）放在 [SiteSession]，由外壳持有。
 */
class AppContainer(context: Context) {
    val json = AppJson
    val siteStore = SiteStore(context, json)
    val uiPreferences = UiPreferences(context)
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val apiClient = ApiClient(httpClient, siteStore, json)
    val authApi = AuthApi(apiClient)

    /** Clears local credentials first (invalidating in-flight refreshes), then best-effort revokes on the server. */
    fun logout(site: Site) {
        val cleared = siteStore.clearSession(
            siteId = site.id,
            sessionVersion = site.sessionVersion,
            expectedRefreshCookie = site.refreshCookie,
            expectedAccessToken = site.accessToken,
        )
        if (cleared) {
            appScope.launch {
                authApi.logout(site)
            }
        }
    }

    private val _statuses = MutableStateFlow<Map<String, SiteStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, SiteStatus>> = _statuses.asStateFlow()

    fun removeSite(siteId: String) {
        siteStore.removeSite(siteId)
        _statuses.update { it - siteId }
    }

    fun clearStatusCache() {
        _statuses.value = emptyMap()
    }

    fun cacheStatus(siteId: String, status: SiteStatus) {
        _statuses.update { it + (siteId to status) }
    }

    fun statusFor(siteId: String?): SiteStatus? = siteId?.let { _statuses.value[it] }

    suspend fun refreshStatus(site: Site): SiteStatus {
        val status = authApi.getStatus(site.baseUrl)
        val current = siteStore.getSite(site.id) ?: return status
        if (!SiteStore.isSameSession(current, site.sessionVersion)) return status
        cacheStatus(site.id, status)
        if (status.systemName.isNotBlank() || status.version.isNotBlank()) {
            siteStore.updateSite(site.id, site.sessionVersion) {
                it.copy(
                    name = status.systemName.ifBlank { it.name },
                    version = status.version.ifBlank { it.version },
                )
            }
        }
        return status
    }
}
