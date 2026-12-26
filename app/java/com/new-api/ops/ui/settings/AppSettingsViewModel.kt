package com.newapi.ops.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.newapi.ops.AppContainer
import com.newapi.ops.data.SiteStore
import com.newapi.ops.data.model.Site
import com.newapi.ops.data.preferences.ThemeColor
import com.newapi.ops.data.preferences.ThemeMode
import com.newapi.ops.ui.channels.ChannelSort
import com.newapi.ops.ui.common.TimeRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class AppSettingsState(
    val cacheSizeBytes: Long? = null,
    val isClearingCache: Boolean = false,
)

class AppSettingsViewModel(
    private val container: AppContainer,
) : ViewModel() {

    private val _state = MutableStateFlow(AppSettingsState())
    val state: StateFlow<AppSettingsState> = _state.asStateFlow()

    val sites = container.siteStore.sites
    val currentSite = container.siteStore.currentSite
    val themeMode = container.uiPreferences.themeMode
    val themeColor = container.uiPreferences.themeColor
    val dynamicColor = container.uiPreferences.dynamicColor
    val amoledDark = container.uiPreferences.amoledDark
    val defaultHomeRange = container.uiPreferences.defaultHomeRange
    val defaultLogRange = container.uiPreferences.defaultLogRange
    val channelSort = container.uiPreferences.channelSort

    fun setThemeMode(mode: ThemeMode) {
        container.uiPreferences.setThemeMode(mode)
    }

    fun setThemeColor(color: ThemeColor) {
        container.uiPreferences.setThemeColor(color)
    }

    fun setDynamicColor(enabled: Boolean) {
        container.uiPreferences.setDynamicColor(enabled)
    }

    fun setAmoledDark(enabled: Boolean) {
        container.uiPreferences.setAmoledDark(enabled)
    }

    fun setDefaultHomeRange(range: TimeRange) {
        if (range in TimeRange.HomeDefaultPresets) {
            container.uiPreferences.setDefaultHomeRange(range.name)
        }
    }

    fun setDefaultLogRange(range: TimeRange) {
        if (range in TimeRange.LogDefaultPresets) {
            container.uiPreferences.setDefaultLogRange(range.name)
        }
    }

    fun setChannelSort(sort: ChannelSort) {
        container.uiPreferences.setChannelSort(sort.name)
    }

    fun resetPreferences() {
        container.uiPreferences.reset()
    }

    fun refreshCacheSize(cacheDirs: List<File>) {
        if (_state.value.isClearingCache) return
        viewModelScope.launch {
            val size = withContext(Dispatchers.IO) { directorySizeBytes(cacheDirs) }
            _state.update { it.copy(cacheSizeBytes = size) }
        }
    }

    fun clearCache(cacheDirs: List<File>, onFinished: (freedBytes: Long) -> Unit) {
        if (_state.value.isClearingCache) return
        _state.update { it.copy(isClearingCache = true) }
        viewModelScope.launch {
            val (before, after) = withContext(Dispatchers.IO) {
                val b = directorySizeBytes(cacheDirs)
                clearDirectoryContents(cacheDirs)
                val a = directorySizeBytes(cacheDirs)
                b to a
            }
            container.clearStatusCache()
            _state.update { it.copy(cacheSizeBytes = after, isClearingCache = false) }
            onFinished((before - after).coerceAtLeast(0L))
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { AppSettingsViewModel(container) }
        }
    }
}

internal fun formatCacheSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    if (safe < 1024L) return "$safe B"
    val kb = safe / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

internal fun directorySizeBytes(roots: List<File>): Long {
    var total = 0L
    val stack = ArrayDeque<File>()
    roots.forEach { if (it.exists()) stack.add(it) }
    while (stack.isNotEmpty()) {
        val file = stack.removeLast()
        if (file.isDirectory) {
            file.listFiles()?.forEach { stack.add(it) }
        } else if (file.isFile) {
            total += file.length()
        }
    }
    return total
}

internal fun clearDirectoryContents(roots: List<File>) {
    roots.forEach { root ->
        if (root.isDirectory) {
            root.listFiles()?.forEach { child -> child.deleteRecursively() }
        }
    }
}

internal fun buildDeleteSiteMessage(
    target: Site,
    isActiveSession: Boolean,
    allSites: List<Site>,
): String {
    if (!isActiveSession) {
        return "确定要删除「${target.name}」吗？该站点的本地登录凭证也会被清除。"
    }
    val next = SiteStore.nextSiteAfterRemoval(target.id, allSites)
    return if (next != null && next.isLoggedIn) {
        "确定要删除「${target.name}」吗？本地登录凭证将被清除，并自动切换到「${next.name}」。"
    } else {
        "确定要删除「${target.name}」吗？本地登录凭证将被清除，并返回登录页。"
    }
}
