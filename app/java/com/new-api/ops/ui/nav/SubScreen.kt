package com.newapi.ops.ui.nav

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigationevent.NavigationEvent
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import kotlin.math.roundToInt

internal fun pageParallaxOffset(width: Int): Int = -(width * 0.24f).roundToInt()

internal fun predictiveBackOffset(distance: Int, swipeEdge: Int): Int =
    if (swipeEdge == NavigationEvent.EDGE_RIGHT) -distance else distance

// NavHost 用系统手势进度直接定位动画，额外的时间缓动会让页面提前滑到终点。
private val predictiveSlide = tween<IntOffset>(Motion.Slow, easing = LinearEasing)

internal fun predictivePageEnter(edge: Int) =
    slideInHorizontally(predictiveSlide) { predictiveBackOffset(pageParallaxOffset(it), edge) }

internal fun predictivePageExit(edge: Int) =
    slideOutHorizontally(predictiveSlide) { predictiveBackOffset(it, edge) }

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
            slideOutHorizontally(Motion.moveTween(Motion.Slow), ::pageParallaxOffset)
        },
        popEnterTransition = {
            slideInHorizontally(Motion.moveTween(Motion.Slow), ::pageParallaxOffset)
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
