package com.newapi.ops.data.preferences

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 与站点无关的界面偏好。沿用原来 `SiteStore` 的 prefs 文件和 key，所以拆出后不需要迁移。
 */
class UiPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(ThemeMode.fromStoredName(prefs.getString(KEY_THEME_MODE, null)))
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _themeColor = MutableStateFlow(ThemeColor.fromStoredName(prefs.getString(KEY_THEME_COLOR, null)))
    val themeColor: StateFlow<ThemeColor> = _themeColor.asStateFlow()

    /** Android 12+ 莫奈取色（跟随系统壁纸生成配色）。低版本会保留存储值但渲染时自动回退到 [themeColor]。 */
    private val _dynamicColor = MutableStateFlow(prefs.getBoolean(KEY_DYNAMIC_COLOR, false))
    val dynamicColor: StateFlow<Boolean> = _dynamicColor.asStateFlow()

    /** 深色模式下使用纯黑背景（适配 OLED 屏幕）。 */
    private val _amoledDark = MutableStateFlow(prefs.getBoolean(KEY_AMOLED_DARK, false))
    val amoledDark: StateFlow<Boolean> = _amoledDark.asStateFlow()

    /** 「长按可多选」只提示到用户第一次长按为止。 */
    private val _longPressHintSeen = MutableStateFlow(prefs.getBoolean(KEY_LONG_PRESS_HINT_SEEN, false))
    val longPressHintSeen: StateFlow<Boolean> = _longPressHintSeen.asStateFlow()

    /** 渠道列表排序方式，存枚举名字符串，读不到或失效时由调用方回退默认。 */
    private val _channelSort = MutableStateFlow(prefs.getString(KEY_CHANNEL_SORT, null))
    val channelSort: StateFlow<String?> = _channelSort.asStateFlow()

    /** 概览页默认时间范围（存 `TimeRange` 枚举名字符串，读不到或失效时由调用方回退默认）。 */
    private val _defaultHomeRange = MutableStateFlow(prefs.getString(KEY_DEFAULT_HOME_RANGE, null))
    val defaultHomeRange: StateFlow<String?> = _defaultHomeRange.asStateFlow()

    /** 日志页默认时间范围（存 `TimeRange` 枚举名字符串，读不到或失效时由调用方回退默认）。 */
    private val _defaultLogRange = MutableStateFlow(prefs.getString(KEY_DEFAULT_LOG_RANGE, null))
    val defaultLogRange: StateFlow<String?> = _defaultLogRange.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        if (_themeMode.value == mode) return
        prefs.edit { putString(KEY_THEME_MODE, mode.name) }
        _themeMode.value = mode
    }

    fun setThemeColor(color: ThemeColor) {
        if (_themeColor.value == color) return
        prefs.edit { putString(KEY_THEME_COLOR, color.name) }
        _themeColor.value = color
    }

    fun setDynamicColor(enabled: Boolean) {
        if (_dynamicColor.value == enabled) return
        prefs.edit { putBoolean(KEY_DYNAMIC_COLOR, enabled) }
        _dynamicColor.value = enabled
    }

    fun setAmoledDark(enabled: Boolean) {
        if (_amoledDark.value == enabled) return
        prefs.edit { putBoolean(KEY_AMOLED_DARK, enabled) }
        _amoledDark.value = enabled
    }

    fun markLongPressHintSeen() {
        if (_longPressHintSeen.value) return
        prefs.edit { putBoolean(KEY_LONG_PRESS_HINT_SEEN, true) }
        _longPressHintSeen.value = true
    }

    fun setChannelSort(sortName: String) {
        if (_channelSort.value == sortName) return
        prefs.edit { putString(KEY_CHANNEL_SORT, sortName) }
        _channelSort.value = sortName
    }

    fun setDefaultHomeRange(rangeName: String) {
        if (_defaultHomeRange.value == rangeName) return
        prefs.edit { putString(KEY_DEFAULT_HOME_RANGE, rangeName) }
        _defaultHomeRange.value = rangeName
    }

    fun setDefaultLogRange(rangeName: String) {
        if (_defaultLogRange.value == rangeName) return
        prefs.edit { putString(KEY_DEFAULT_LOG_RANGE, rangeName) }
        _defaultLogRange.value = rangeName
    }

    /** 只清除本类管理的界面偏好 key，不动 `SiteStore` 保存在同一文件里的站点与登录凭证。 */
    fun reset() {
        prefs.edit {
            remove(KEY_THEME_MODE)
            remove(KEY_THEME_COLOR)
            remove(KEY_DYNAMIC_COLOR)
            remove(KEY_AMOLED_DARK)
            remove(KEY_LONG_PRESS_HINT_SEEN)
            remove(KEY_CHANNEL_SORT)
            remove(KEY_DEFAULT_HOME_RANGE)
            remove(KEY_DEFAULT_LOG_RANGE)
        }
        _themeMode.value = ThemeMode.SYSTEM
        _themeColor.value = ThemeColor.TEAL
        _dynamicColor.value = false
        _amoledDark.value = false
        _longPressHintSeen.value = false
        _channelSort.value = null
        _defaultHomeRange.value = null
        _defaultLogRange.value = null
    }

    private companion object {
        // 与 SiteStore 共用同一个 prefs 文件（历史原因），key 不变。
        const val PREFS_NAME = "newapi_ops_prefs"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_THEME_COLOR = "theme_color"
        const val KEY_DYNAMIC_COLOR = "dynamic_color"
        const val KEY_AMOLED_DARK = "amoled_dark"
        const val KEY_LONG_PRESS_HINT_SEEN = "long_press_hint_seen"
        const val KEY_CHANNEL_SORT = "channel_sort"
        const val KEY_DEFAULT_HOME_RANGE = "default_home_range"
        const val KEY_DEFAULT_LOG_RANGE = "default_log_range"
    }
}
