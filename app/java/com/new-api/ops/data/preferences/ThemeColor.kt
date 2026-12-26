package com.newapi.ops.data.preferences

/** 预设主题色。持久化用枚举名，改名会让已保存的偏好失效。 */
enum class ThemeColor {
    TEAL,
    BLUE,
    INDIGO,
    PURPLE,
    ROSE,
    ORANGE,
    GREEN,
    SLATE,
    ;

    companion object {
        fun fromStoredName(raw: String?): ThemeColor =
            entries.firstOrNull { it.name == raw } ?: TEAL
    }
}
