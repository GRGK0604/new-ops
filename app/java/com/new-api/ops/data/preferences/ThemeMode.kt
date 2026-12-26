package com.newapi.ops.data.preferences

/** 外观偏好。持久化用枚举名（`SYSTEM` / `LIGHT` / `DARK`），改名会让已保存的偏好失效。 */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    ;

    companion object {
        fun fromStoredName(raw: String?): ThemeMode =
            entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}
