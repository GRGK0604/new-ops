package com.newapi.ops.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.newapi.ops.data.preferences.ThemeColor

@Immutable
data class AppColors(
    val bg: Color,
    val bg2: Color,
    val bg3: Color,
    val raised: Color,
    val line: Color,
    val lineStrong: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val primary: Color,
    val onPrimary: Color,
    val primarySoft: Color,
    val onPrimarySoft: Color,
    val inverse: Color,
    val onInverse: Color,
    val inversePrimary: Color,
    val scrim: Color,
    val good: Color,
    val warn: Color,
    val slow: Color,
    val crit: Color,
    val critSoft: Color,
    val off: Color,
    val s1: Color,
    val s2: Color,
    val s3: Color,
    val s4: Color,
    val s5: Color,
    val s6: Color,
    val sOther: Color,
    val sk: Color,
    val skHi: Color,
    val glass: Color,
    val glassLine: Color,
    val isDark: Boolean,
)

val LightAppColors = AppColors(
    bg = Color(0xFFF7FAF9),
    bg2 = Color(0xFFEEF3F1),
    bg3 = Color(0xFFE4EBE8),
    raised = Color(0xFFFFFFFF),
    line = Color(0xFFDCE3E0),
    lineStrong = Color(0xFFBEC9C5),
    ink = Color(0xFF161D1B),
    ink2 = Color(0xFF56615E),
    ink3 = Color(0xFF87918E),
    primary = Color(0xFF006A60),
    onPrimary = Color(0xFFFFFFFF),
    primarySoft = Color(0xFFCFEFE8),
    onPrimarySoft = Color(0xFF00201C),
    inverse = Color(0xFF2B3230),
    onInverse = Color(0xFFECF2EF),
    inversePrimary = Color(0xFF84D5C7),
    scrim = Color(0x52000000),
    good = Color(0xFF1E8E4A),
    warn = Color(0xFFC08400),
    slow = Color(0xFFD2611C),
    crit = Color(0xFFC62828),
    critSoft = Color(0xFFFDECEA),
    off = Color(0xFF9AA4A1),
    s1 = Color(0xFF2A78D6),
    s2 = Color(0xFFEB6834),
    s3 = Color(0xFF1BAF7A),
    s4 = Color(0xFFEDA100),
    s5 = Color(0xFFE87BA4),
    s6 = Color(0xFF8A6FDB),
    sOther = Color(0xFF9AA4A1),
    sk = Color(0xFFE6ECE9),
    skHi = Color(0xFFF3F7F5),
    glass = Color(0x9EF7FAF9),
    glassLine = Color(0x14161D1B),
    isDark = false,
)

val DarkAppColors = AppColors(
    bg = Color(0xFF0F1413),
    bg2 = Color(0xFF181E1D),
    bg3 = Color(0xFF222927),
    raised = Color(0xFF2A3230),
    line = Color(0xFF262E2C),
    lineStrong = Color(0xFF3F4946),
    ink = Color(0xFFE1E6E4),
    ink2 = Color(0xFFA5B0AD),
    ink3 = Color(0xFF6F7976),
    primary = Color(0xFF84D5C7),
    onPrimary = Color(0xFF003731),
    primarySoft = Color(0xFF1D3B37),
    onPrimarySoft = Color(0xFFB9F0E6),
    inverse = Color(0xFFE1E6E4),
    onInverse = Color(0xFF2B3230),
    inversePrimary = Color(0xFF006A60),
    scrim = Color(0x8C000000),
    good = Color(0xFF5CCB86),
    warn = Color(0xFFE8B53E),
    slow = Color(0xFFF08A50),
    crit = Color(0xFFFF8A80),
    critSoft = Color(0xFF3A1E1C),
    off = Color(0xFF5E6866),
    s1 = Color(0xFF3987E5),
    s2 = Color(0xFFD95926),
    s3 = Color(0xFF199E70),
    s4 = Color(0xFFC98500),
    s5 = Color(0xFFD55181),
    s6 = Color(0xFF9479E6),
    sOther = Color(0xFF5E6866),
    sk = Color(0xFF1C2321),
    skHi = Color(0xFF27302E),
    glass = Color(0x941E2523),
    glassLine = Color(0x1AE1E6E4),
    isDark = true,
)

val LocalAppColors = staticCompositionLocalOf { LightAppColors }

private data class AccentSpec(
    val tintSeed: Color,
    val primary: Color,
    val onPrimary: Color,
    val primarySoft: Color,
    val onPrimarySoft: Color,
    val inversePrimary: Color,
)

/**
 * 返回指定预设主题色的 [AppColors]。默认 [ThemeColor.TEAL] 直接返回 [LightAppColors] / [DarkAppColors] 原值，
 * 其余预设保留相同的语义状态色（good/warn/slow/crit/off）与图表系列色（s1~s6），只替换主色与中性面微染色。
 */
fun appColorsFor(themeColor: ThemeColor, darkTheme: Boolean): AppColors {
    val spec = when (themeColor) {
        ThemeColor.TEAL -> return if (darkTheme) DarkAppColors else LightAppColors
        ThemeColor.BLUE -> if (darkTheme) {
            AccentSpec(
                tintSeed = Color(0xFF1B5FA7),
                primary = Color(0xFFA5C8FF),
                onPrimary = Color(0xFF00315F),
                primarySoft = Color(0xFF1F3859),
                onPrimarySoft = Color(0xFFD4E3FF),
                inversePrimary = Color(0xFF1B5FA7),
            )
        } else {
            AccentSpec(
                tintSeed = Color(0xFF1B5FA7),
                primary = Color(0xFF1B5FA7),
                onPrimary = Color(0xFFFFFFFF),
                primarySoft = Color(0xFFD4E3FF),
                onPrimarySoft = Color(0xFF001C3A),
                inversePrimary = Color(0xFFA5C8FF),
            )
        }
        ThemeColor.INDIGO -> if (darkTheme) {
            AccentSpec(
                tintSeed = Color(0xFF4355B9),
                primary = Color(0xFFBAC3FF),
                onPrimary = Color(0xFF122382),
                primarySoft = Color(0xFF28315E),
                onPrimarySoft = Color(0xFFDEE0FF),
                inversePrimary = Color(0xFF4355B9),
            )
        } else {
            AccentSpec(
                tintSeed = Color(0xFF4355B9),
                primary = Color(0xFF4355B9),
                onPrimary = Color(0xFFFFFFFF),
                primarySoft = Color(0xFFDEE0FF),
                onPrimarySoft = Color(0xFF00105C),
                inversePrimary = Color(0xFFBAC3FF),
            )
        }
        ThemeColor.PURPLE -> if (darkTheme) {
            AccentSpec(
                tintSeed = Color(0xFF6750A4),
                primary = Color(0xFFD0BCFF),
                onPrimary = Color(0xFF381E72),
                primarySoft = Color(0xFF382B54),
                onPrimarySoft = Color(0xFFEADDFF),
                inversePrimary = Color(0xFF6750A4),
            )
        } else {
            AccentSpec(
                tintSeed = Color(0xFF6750A4),
                primary = Color(0xFF6750A4),
                onPrimary = Color(0xFFFFFFFF),
                primarySoft = Color(0xFFEADDFF),
                onPrimarySoft = Color(0xFF21005D),
                inversePrimary = Color(0xFFD0BCFF),
            )
        }
        ThemeColor.ROSE -> if (darkTheme) {
            AccentSpec(
                tintSeed = Color(0xFF984061),
                primary = Color(0xFFFFB1C8),
                onPrimary = Color(0xFF5E1133),
                primarySoft = Color(0xFF4D2434),
                onPrimarySoft = Color(0xFFFFD9E2),
                inversePrimary = Color(0xFF984061),
            )
        } else {
            AccentSpec(
                tintSeed = Color(0xFF984061),
                primary = Color(0xFF984061),
                onPrimary = Color(0xFFFFFFFF),
                primarySoft = Color(0xFFFFD9E2),
                onPrimarySoft = Color(0xFF3E001D),
                inversePrimary = Color(0xFFFFB1C8),
            )
        }
        ThemeColor.ORANGE -> if (darkTheme) {
            AccentSpec(
                tintSeed = Color(0xFF8B5000),
                primary = Color(0xFFFFB870),
                onPrimary = Color(0xFF4A2800),
                primarySoft = Color(0xFF4A3119),
                onPrimarySoft = Color(0xFFFFDCBE),
                inversePrimary = Color(0xFF8B5000),
            )
        } else {
            AccentSpec(
                tintSeed = Color(0xFF8B5000),
                primary = Color(0xFF8B5000),
                onPrimary = Color(0xFFFFFFFF),
                primarySoft = Color(0xFFFFDCBE),
                onPrimarySoft = Color(0xFF2C1600),
                inversePrimary = Color(0xFFFFB870),
            )
        }
        ThemeColor.GREEN -> if (darkTheme) {
            AccentSpec(
                tintSeed = Color(0xFF2E6A44),
                primary = Color(0xFF96D5A6),
                onPrimary = Color(0xFF00391C),
                primarySoft = Color(0xFF1F3D2A),
                onPrimarySoft = Color(0xFFB1F1C1),
                inversePrimary = Color(0xFF2E6A44),
            )
        } else {
            AccentSpec(
                tintSeed = Color(0xFF2E6A44),
                primary = Color(0xFF2E6A44),
                onPrimary = Color(0xFFFFFFFF),
                primarySoft = Color(0xFFB1F1C1),
                onPrimarySoft = Color(0xFF00210E),
                inversePrimary = Color(0xFF96D5A6),
            )
        }
        ThemeColor.SLATE -> if (darkTheme) {
            AccentSpec(
                tintSeed = Color(0xFF3F5B6B),
                primary = Color(0xFFAECBD9),
                onPrimary = Color(0xFF17313F),
                primarySoft = Color(0xFF253742),
                onPrimarySoft = Color(0xFFD2E5F2),
                inversePrimary = Color(0xFF3F5B6B),
            )
        } else {
            AccentSpec(
                tintSeed = Color(0xFF3F5B6B),
                primary = Color(0xFF3F5B6B),
                onPrimary = Color(0xFFFFFFFF),
                primarySoft = Color(0xFFD2E5F2),
                onPrimarySoft = Color(0xFF0B1F2A),
                inversePrimary = Color(0xFFAECBD9),
            )
        }
    }
    val base = if (darkTheme) DarkAppColors else LightAppColors
    val seed = spec.tintSeed
    val bg: Color
    val bg2: Color
    val bg3: Color
    val raised: Color
    val line: Color
    val lineStrong: Color
    val ink: Color
    val ink2: Color
    val ink3: Color
    val inverse: Color
    val onInverse: Color
    val sk: Color
    val skHi: Color
    val glass: Color
    val glassLine: Color
    if (darkTheme) {
        bg = lerp(Color(0xFF111111), seed, 0.03f)
        bg2 = lerp(Color(0xFF1B1B1B), seed, 0.045f)
        bg3 = lerp(Color(0xFF252525), seed, 0.055f)
        raised = lerp(Color(0xFF2E2E2E), seed, 0.06f)
        line = lerp(Color(0xFF2A2A2A), seed, 0.055f)
        lineStrong = lerp(Color(0xFF444444), seed, 0.065f)
        ink = lerp(Color(0xFFE4E4E4), seed, 0.04f)
        ink2 = lerp(Color(0xFFA9A9A9), seed, 0.055f)
        ink3 = lerp(Color(0xFF737373), seed, 0.05f)
        inverse = ink
        onInverse = lerp(Color(0xFF2E2E2E), seed, 0.06f)
        sk = lerp(bg, bg2, 0.85f)
        skHi = lerp(bg2, bg3, 0.85f)
        glass = lerp(bg2, bg3, 0.5f).copy(alpha = 0.58f)
        glassLine = ink.copy(alpha = 0.10f)
    } else {
        bg = lerp(Color(0xFFFBFBFB), seed, 0.02f)
        bg2 = lerp(Color(0xFFF1F1F1), seed, 0.032f)
        bg3 = lerp(Color(0xFFE7E7E7), seed, 0.042f)
        raised = Color(0xFFFFFFFF)
        line = lerp(Color(0xFFE0E0E0), seed, 0.042f)
        lineStrong = lerp(Color(0xFFC3C3C3), seed, 0.055f)
        ink = lerp(Color(0xFF1A1A1A), seed, 0.06f)
        ink2 = lerp(Color(0xFF5A5A5A), seed, 0.07f)
        ink3 = lerp(Color(0xFF8B8B8B), seed, 0.06f)
        inverse = lerp(Color(0xFF2E2E2E), seed, 0.06f)
        onInverse = lerp(Color(0xFFEFEFEF), seed, 0.032f)
        sk = lerp(bg2, bg3, 0.6f)
        skHi = lerp(bg, bg2, 0.5f)
        glass = bg.copy(alpha = 0.62f)
        glassLine = ink.copy(alpha = 0.08f)
    }
    return base.copy(
        bg = bg,
        bg2 = bg2,
        bg3 = bg3,
        raised = raised,
        line = line,
        lineStrong = lineStrong,
        ink = ink,
        ink2 = ink2,
        ink3 = ink3,
        primary = spec.primary,
        onPrimary = spec.onPrimary,
        primarySoft = spec.primarySoft,
        onPrimarySoft = spec.onPrimarySoft,
        inverse = inverse,
        onInverse = onInverse,
        inversePrimary = spec.inversePrimary,
        sk = sk,
        skHi = skHi,
        glass = glass,
        glassLine = glassLine,
        isDark = darkTheme,
    )
}

/**
 * 将 Android 12+ 莫奈取色生成的 Material 3 [ColorScheme] 映射为 [AppColors]。
 * 语义状态色与图表系列色沿用基准表，避免壁纸色影响「正常 / 告警 / 错误」识别；
 * 分割线与 `raised` 层级对齐默认青碧表的明度落差（深色下 `raised` 须高于 `bg2`，供分段滑块抬起）。
 */
internal fun appColorsFromDynamicScheme(
    scheme: ColorScheme,
    darkTheme: Boolean,
): AppColors {
    val base = if (darkTheme) DarkAppColors else LightAppColors
    val bg = scheme.surface
    val bg2 = if (darkTheme) scheme.surfaceContainerLow else scheme.surfaceContainer
    val bg3 = if (darkTheme) scheme.surfaceContainerHigh else scheme.surfaceContainerHighest
    val raised = if (darkTheme) scheme.surfaceContainerHighest else scheme.surfaceContainerLowest
    val ink = scheme.onSurface
    val ink2 = scheme.onSurfaceVariant
    val ink3 = lerp(ink2, bg, 0.34f)
    return base.copy(
        bg = bg,
        bg2 = bg2,
        bg3 = bg3,
        raised = raised,
        line = lerp(bg, scheme.outlineVariant, if (darkTheme) 0.55f else 0.58f),
        lineStrong = scheme.outlineVariant,
        ink = ink,
        ink2 = ink2,
        ink3 = ink3,
        primary = scheme.primary,
        onPrimary = scheme.onPrimary,
        primarySoft = scheme.primaryContainer,
        onPrimarySoft = scheme.onPrimaryContainer,
        inverse = scheme.inverseSurface,
        onInverse = scheme.inverseOnSurface,
        inversePrimary = scheme.inversePrimary,
        sk = lerp(bg2, bg3, 0.6f),
        skHi = if (darkTheme) lerp(bg3, raised, 0.6f) else lerp(bg, bg2, 0.5f),
        glass = if (darkTheme) lerp(bg2, bg3, 0.5f).copy(alpha = 0.58f) else bg.copy(alpha = 0.62f),
        glassLine = ink.copy(alpha = if (darkTheme) 0.10f else 0.08f),
        isDark = darkTheme,
    )
}

/** 深色模式下套用纯黑（OLED）底色，同时保留 `bg < bg2 < bg3 < raised` 的层次递进。 */
internal fun AppColors.withAmoledBackground(): AppColors = copy(
    bg = Color.Black,
    bg2 = lerp(Color.Black, bg2, 0.65f),
    bg3 = lerp(Color.Black, bg3, 0.72f),
    raised = lerp(Color.Black, raised, 0.80f),
    sk = lerp(Color.Black, sk, 0.70f),
    skHi = lerp(Color.Black, skHi, 0.75f),
    glass = Color(0xFF0A0A0A).copy(alpha = 0.64f),
)

fun AppColors.toMaterialColorScheme() = if (isDark) {
    darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primarySoft,
        onPrimaryContainer = onPrimarySoft,
        secondary = ink2,
        onSecondary = bg,
        secondaryContainer = bg2,
        onSecondaryContainer = ink,
        tertiary = s1,
        onTertiary = Color.White,
        background = bg,
        onBackground = ink,
        surface = bg,
        onSurface = ink,
        surfaceVariant = bg2,
        onSurfaceVariant = ink2,
        surfaceContainerLowest = raised,
        surfaceContainerLow = bg,
        surfaceContainer = bg2,
        surfaceContainerHigh = bg3,
        surfaceContainerHighest = bg3,
        outline = lineStrong,
        outlineVariant = line,
        error = crit,
        onError = Color(0xFF3B0908),
        errorContainer = critSoft,
        onErrorContainer = crit,
        inverseSurface = inverse,
        inverseOnSurface = onInverse,
        inversePrimary = inversePrimary,
        scrim = scrim,
    )
} else {
    lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primarySoft,
        onPrimaryContainer = onPrimarySoft,
        secondary = ink2,
        onSecondary = bg,
        secondaryContainer = bg2,
        onSecondaryContainer = ink,
        tertiary = s1,
        onTertiary = Color.White,
        background = bg,
        onBackground = ink,
        surface = bg,
        onSurface = ink,
        surfaceVariant = bg2,
        onSurfaceVariant = ink2,
        surfaceContainerLowest = raised,
        surfaceContainerLow = bg,
        surfaceContainer = bg2,
        surfaceContainerHigh = bg3,
        surfaceContainerHighest = bg3,
        outline = lineStrong,
        outlineVariant = line,
        error = crit,
        onError = Color.White,
        errorContainer = critSoft,
        onErrorContainer = crit,
        inverseSurface = inverse,
        inverseOnSurface = onInverse,
        inversePrimary = inversePrimary,
        scrim = scrim,
    )
}
