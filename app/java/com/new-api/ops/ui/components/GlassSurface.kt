package com.newapi.ops.ui.components

import android.os.Build
import androidx.compose.animation.core.EaseInOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.theme.AppTheme
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/**
 * 共用的毛玻璃表面：阴影 + Haze 实时模糊（API 31+，低版本半透明回退）+ `0.5dp` 描边。
 * [progress] 与 [cornerRadius] 只在图层和绘制阶段读取，不触发组合阶段重组。
 */
@OptIn(ExperimentalHazeApi::class)
fun Modifier.frostedGlass(
    hazeState: HazeState,
    progress: () -> Float,
    cornerRadius: Density.(Size) -> Float,
    backgroundOverlay: (DrawScope.() -> Unit)? = null,
): Modifier = composed {
    val colors = AppTheme.colors
    val shadowAlpha = if (colors.isDark) 0.42f else 0.14f
    val fallbackFill = if (colors.isDark) colors.bg2.copy(alpha = 0.88f) else colors.bg.copy(alpha = 0.88f)
    val glassTints = remember(colors.glass) { listOf(HazeTint(colors.glass)) }
    val fallbackHazeTint = remember(fallbackFill) { HazeTint(fallbackFill) }
    val supportsRenderEffect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    this
        .graphicsLayer {
            val p = progress()
            shadowElevation = if (p > 0.01f) 5.dp.toPx() * p else 0f
            shape = RoundedCornerShape(cornerRadius(size))
            clip = true
            val effectiveShadowAlpha = shadowAlpha * p
            ambientShadowColor = Color.Black.copy(alpha = effectiveShadowAlpha)
            spotShadowColor = Color.Black.copy(alpha = effectiveShadowAlpha)
        }
        .hazeEffect(state = hazeState) {
            val p = progress()
            alpha = p
            blurEnabled = supportsRenderEffect && p > 0.01f
            blurRadius = 16.dp
            inputScale = HazeInputScale.Fixed(0.5f)
            noiseFactor = 0f
            backgroundColor = colors.bg
            tints = glassTints
            fallbackTint = fallbackHazeTint
        }
        .drawWithContent {
            backgroundOverlay?.invoke(this)
            drawContent()
            val p = progress()
            if (p > 0.01f) {
                val stroke = 0.5.dp.toPx()
                val r = (cornerRadius(size) - stroke / 2f).coerceAtLeast(0f)
                drawRoundRect(
                    color = colors.glassLine.copy(alpha = colors.glassLine.alpha * p),
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = stroke),
                )
            }
        }
}

/**
 * 顶部状态栏的渐进模糊遮罩（API 33+ 走 AGSL 纵向渐进模糊，Android 12/12L 走单次遮罩以保帧率，
 * API 31 以下退化为纵向渐隐底色）：仅覆盖状态栏自身高度，从顶边满强度按 [EaseInOut] 柔和衰落至底边 0，
 * 既保证状态栏图标可读，又把悬浮胶囊上方的留白与列表内容完整保留为清晰显示区。
 */
@OptIn(ExperimentalHazeApi::class)
fun Modifier.progressiveStatusBarBlur(
    hazeState: HazeState,
    progress: () -> Float,
): Modifier = composed {
    val colors = AppTheme.colors
    val tintColor = colors.bg.copy(alpha = if (colors.isDark) 0.66f else 0.70f)
    val fallbackColor = colors.bg.copy(alpha = if (colors.isDark) 0.88f else 0.90f)
    val blurTints = remember(tintColor) { listOf(HazeTint(tintColor)) }
    val fallbackHazeTint = remember(fallbackColor) { HazeTint(fallbackColor) }
    val supportsRenderEffect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val preferPerf = Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2
    val gradient = remember(preferPerf) {
        HazeProgressive.verticalGradient(
            easing = EaseInOut,
            startIntensity = 1f,
            endIntensity = 0f,
            preferPerformance = preferPerf,
        )
    }

    this.hazeEffect(state = hazeState) {
        val p = progress()
        alpha = p
        blurEnabled = supportsRenderEffect && p > 0.01f
        blurRadius = 12.dp
        inputScale = HazeInputScale.Fixed(0.5f)
        noiseFactor = 0f
        backgroundColor = colors.bg
        tints = blurTints
        fallbackTint = fallbackHazeTint
        progressive = gradient
    }
}

@Stable
class GlassButtonScope(
    val hazeState: HazeState,
    val glassProgress: () -> Float,
)

@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    hazeState: HazeState,
    glassProgress: () -> Float,
    modifier: Modifier = Modifier,
    badgeColor: Color? = null,
    enabled: Boolean = true,
    tintOverride: Color? = null,
) {
    val colors = AppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val iconPainter = rememberVectorPainter(icon)

    Box(
        modifier = modifier
            .size(40.dp)
            .frostedGlass(
                hazeState = hazeState,
                progress = glassProgress,
                cornerRadius = { size -> size.minDimension / 2f },
                backgroundOverlay = {
                    if (pressed && enabled) {
                        drawCircle(color = colors.bg3)
                    }
                },
            )
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .clearAndSetSemantics {
                this.contentDescription = contentDescription
                role = Role.Button
                if (enabled) onClick { onClick(); true } else disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .drawBehind {
                    val p = glassProgress()
                    val baseTint = tintOverride ?: lerp(colors.ink2, colors.ink, p)
                    val tint = if (enabled) baseTint else baseTint.copy(alpha = 0.35f)
                    with(iconPainter) {
                        draw(size = size, colorFilter = ColorFilter.tint(tint))
                    }
                },
        )
        if (badgeColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 7.dp, end = 7.dp)
                    .size(8.dp)
                    .drawBehind {
                        val ringAlpha = (1f - glassProgress()).coerceIn(0f, 1f)
                        if (ringAlpha > 0.01f) {
                            drawCircle(
                                color = colors.bg.copy(alpha = ringAlpha),
                                radius = size.minDimension / 2f + 2.dp.toPx(),
                            )
                        }
                        drawCircle(color = badgeColor)
                    },
            )
        }
    }
}

@Composable
fun GlassButtonScope.TopBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeColor: Color? = null,
    enabled: Boolean = true,
    tintOverride: Color? = null,
) {
    GlassIconButton(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        hazeState = hazeState,
        glassProgress = glassProgress,
        modifier = modifier,
        badgeColor = badgeColor,
        enabled = enabled,
        tintOverride = tintOverride,
    )
}

@Composable
fun GlassButtonScope.DrawerMenuButton(onClick: () -> Unit) {
    TopBarIconButton(
        icon = Icons.Default.Menu,
        contentDescription = "打开导航",
        onClick = onClick,
    )
}

@Composable
fun GlassButtonScope.BackIconButton(onClick: () -> Unit) {
    TopBarIconButton(
        icon = Icons.AutoMirrored.Filled.ArrowBack,
        contentDescription = "返回",
        onClick = onClick,
    )
}
