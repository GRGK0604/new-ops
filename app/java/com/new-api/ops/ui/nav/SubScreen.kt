package com.newapi.ops.ui.nav

import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import kotlin.math.roundToInt

/**
 * Full-width parallax push/pop (`100% -> 0` entering, `0 -> -24%` underlying, `300ms EaseEmphasized`,
 * no fade).
 */
internal fun NavGraphBuilder.subScreen(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable (NavBackStackEntry) -> Unit,
) {
    composable(
        route = route,
        arguments = arguments,
        enterTransition = {
            slideInHorizontally(Motion.moveTween(Motion.Slow)) { it }
        },
        exitTransition = {
            slideOutHorizontally(Motion.moveTween(Motion.Slow)) { -(it * 0.24f).roundToInt() }
        },
        popEnterTransition = {
            slideInHorizontally(Motion.moveTween(Motion.Slow)) { -(it * 0.24f).roundToInt() }
        },
        popExitTransition = {
            slideOutHorizontally(Motion.moveTween(Motion.Slow)) { it }
        },
        content = { entry ->
            val colors = AppTheme.colors
            val shadowAlpha = if (colors.isDark) 0.50f else 0.16f
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        shadowElevation = 14.dp.toPx()
                        shape = RectangleShape
                        clip = false
                        ambientShadowColor = Color.Black.copy(alpha = shadowAlpha)
                        spotShadowColor = Color.Black.copy(alpha = shadowAlpha)
                    }
                    .background(colors.bg),
            ) {
                content(entry)
            }
        },
    )
}
