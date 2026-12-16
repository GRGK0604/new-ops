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

    private val _themeMode = MutableStateFlow(loadThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    /** 「长按可多选」只提示到用户第一次长按为止。 */
    private val _longPressHintSeen = MutableStateFlow(prefs.getBoolean(KEY_LONG_PRESS_HINT_SEEN, false))
    val longPressHintSeen: StateFlow<Boolean> = _longPressHintSeen.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit { putString(KEY_THEME_MODE, mode.name) }
        _themeMode.value = mode
    }

    fun markLongPressHintSeen() {
        if (_longPressHintSeen.value) return
        prefs.edit { putBoolean(KEY_LONG_PRESS_HINT_SEEN, true) }
        _longPressHintSeen.value = true
    }

    private fun loadThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, null) ?: return ThemeMode.SYSTEM
        return ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
    }

    private companion object {
        // 与 SiteStore 共用同一个 prefs 文件（历史原因），key 不变。
        const val PREFS_NAME = "newapi_ops_prefs"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_LONG_PRESS_HINT_SEEN = "long_press_hint_seen"
    }
}
