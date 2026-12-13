package com.newapi.ops.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion

/**
 * 吸底操作栏统一的底部系统避让：导航栏与软键盘取并集，避免键盘弹出时把导航栏高度叠加两遍。
 */
@Composable
fun Modifier.bottomBarWindowInsets(): Modifier =
    windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))

/**
 * 二级页面通用骨架：统一收口 `CompactTopBar`、背景色、边到边 `WindowInsets(0)` 与 `AppSnackbarHost`
 *（有 `bottomBar` 时 snackbar 不再重复消费导航栏高度）。
 */
@Composable
fun SubPageScaffold(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    scrolled: Boolean = false,
    snackbarHostState: SnackbarHostState? = null,
    showSnackbarHost: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = AppTheme.colors.bg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            if (showSnackbarHost && snackbarHostState != null) {
                AppSnackbarHost(
                    hostState = snackbarHostState,
                    consumeNavigationBars = bottomBar == null,
                )
            }
        },
        topBar = {
            CompactTopBar(
                title = title,
                scrolled = scrolled,
                onBack = onBack,
                actions = actions,
            )
        },
        bottomBar = { bottomBar?.invoke() },
        content = content,
    )
}

/**
 * Sub-page single-row top bar (`56dp`, `18sp` title, animated bottom `1dp` divider when scrolled).
 */
@Composable
fun CompactTopBar(
    title: String,
    modifier: Modifier = Modifier,
    scrolled: Boolean = false,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = AppTheme.colors
    val dividerColor by animateColorAsState(
        targetValue = if (scrolled) colors.line else colors.line.copy(alpha = 0f),
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "compact_topbar_divider",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.bg)
            .drawBehind {
                if (dividerColor.alpha > 0f) {
                    val stroke = 1.dp.toPx()
                    drawLine(
                        color = dividerColor,
                        start = Offset(0f, size.height - stroke / 2f),
                        end = Offset(size.width, size.height - stroke / 2f),
                        strokeWidth = stroke,
                    )
                }
            }
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(FilterBarTokens.TopBarRowHeight)
                .padding(start = 4.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (onBack != null) {
                SubBarIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    onClick = onBack,
                )
            } else {
                Spacer(Modifier.width(12.dp))
            }
            Text(
                text = title,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TopBarTitleSubStyle,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp),
            )
            actions()
        }
    }
}

@Composable
fun SubBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeColor: Color? = null,
    enabled: Boolean = true,
) {
    val colors = AppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .drawBehind {
                if (pressed && enabled) drawCircle(colors.bg3)
            }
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
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) colors.ink2 else colors.ink2.copy(alpha = 0.35f),
            modifier = Modifier.size(22.dp),
        )
        if (badgeColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 7.dp, end = 7.dp)
                    .size(8.dp)
                    .drawBehind {
                        drawCircle(
                            color = colors.bg,
                            radius = size.minDimension / 2f + 2.dp.toPx(),
                        )
                        drawCircle(color = badgeColor)
                    },
            )
        }
    }
}

@Composable
fun LazyListState.rememberIsScrolled(): Boolean {
    val scrolled by remember(this) {
        derivedStateOf { firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 4 }
    }
    return scrolled
}
