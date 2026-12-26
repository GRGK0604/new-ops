package com.newapi.ops.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.newapi.ops.data.preferences.ThemeColor
import com.newapi.ops.data.preferences.ThemeMode

val ThemeMode.label: String
    get() = when (this) {
        ThemeMode.SYSTEM -> "跟随系统"
        ThemeMode.LIGHT -> "浅色"
        ThemeMode.DARK -> "深色"
    }

val ThemeColor.label: String
    get() = when (this) {
        ThemeColor.TEAL -> "青碧"
        ThemeColor.BLUE -> "晴蓝"
        ThemeColor.INDIGO -> "靛青"
        ThemeColor.PURPLE -> "暮紫"
        ThemeColor.ROSE -> "绯樱"
        ThemeColor.ORANGE -> "琥珀"
        ThemeColor.GREEN -> "松绿"
        ThemeColor.SLATE -> "石墨"
    }

fun supportsDynamicColor(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

object AppTheme {
    val colors: AppColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAppColors.current
}

@Composable
fun NewOpsTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    themeColor: ThemeColor = ThemeColor.TEAL,
    dynamicColor: Boolean = false,
    amoledDark: Boolean = false,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val appColors = remember(darkTheme, themeColor, dynamicColor, amoledDark, configuration) {
        val base = if (dynamicColor && supportsDynamicColor()) {
            val scheme = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            appColorsFromDynamicScheme(scheme, darkTheme)
        } else {
            appColorsFor(themeColor, darkTheme)
        }
        if (darkTheme && amoledDark) base.withAmoledBackground() else base
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalAppColors provides appColors) {
        MaterialTheme(
            colorScheme = appColors.toMaterialColorScheme(),
            typography = AppTypography,
            content = content,
        )
    }
}
