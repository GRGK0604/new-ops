package com.newapi.ops.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.rememberIsReducedMotion
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/** Near-top band: compact padding latches inside it and the FAB stays extended. */
private val TopZone = 48.dp
private val DividerScrollOffset = 2.dp

/**
 * Full-bleed screen shell with floating top bar, Haze blur source, pull-to-refresh spacing,
 * FAB slot, and selection bottom bar slot.
 *
 * The bar's expand / compact mode is the user's choice, made with vertical drags on the content area only
 * ([TopBarGestureState]). Everything else here (padding, FAB, divider, selection) only reads it.
 * Pass [collapsible] = false for a screen whose bar always stays expanded (Home): drags are not observed at all,
 * the content still scrolls if it overflows and pull-to-refresh is unaffected.
 */
@Composable
fun FloatingBarScreen(
    title: String,
    listState: LazyListState,
    navigationIcon: @Composable GlassButtonScope.() -> Unit,
    modifier: Modifier = Modifier,
    isSubPage: Boolean = false,
    collapsible: Boolean = true,
    isSelecting: Boolean = false,
    selectionBar: (@Composable () -> Unit)? = null,
    search: TopBarSearchConfig? = null,
    actions: @Composable GlassButtonScope.() -> Unit = {},
    filters: (@Composable () -> Unit)? = null,
    fab: (@Composable BoxScope.(fabExpanded: Boolean) -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    snackbarHost: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable (topContentPadding: Dp) -> Unit,
) {
    val density = LocalDensity.current
    val hazeState = rememberHazeState()
    val gestureState = rememberTopBarGestureState()
    val displayMode = if (isSelecting || !collapsible) TopBarMode.Expanded else gestureState.mode
    val displayCompact = displayMode == TopBarMode.Compact

    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val topZonePx = with(density) { TopZone.toPx() }
    val dividerPx = with(density) { DividerScrollOffset.toPx() }
    val atTopZone by remember(listState, topZonePx) {
        derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < topZonePx }
    }
    val showDivider by remember(listState, dividerPx) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > dividerPx }
    }
    val bar = rememberBarPadding(displayCompact, atTopZone, filters != null)
    // 内容铺满到状态栏下方（边缘到边缘）：展开 / 多选时由实色状态栏与顶栏无缝衔接；
    // 收起为悬浮胶囊时实色淡出，改由叠在顶栏后方的渐进模糊层柔和虚化滚过状态栏的内容。
    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds(),
    ) {
        FloatingBarContent(hazeState, collapsible, gestureState, statusBarHeight + bar.padding, content)
        if (statusBarHeight > 0.dp) StatusBarBackdrop(isSelecting, displayCompact, hazeState)
        FloatingTopBar(
            title = title,
            mode = displayMode,
            showDivider = showDivider,
            hazeState = hazeState,
            navigationIcon = navigationIcon,
            isSubPage = isSubPage,
            isSelecting = isSelecting,
            selectionBar = selectionBar,
            search = search,
            actions = actions,
            filters = filters,
            modifier = Modifier
                .align(Alignment.TopCenter)
                // statusBarsPadding 放在 onSizeChanged 之前，确保 measuredTopBarPx 只统计顶栏自身高度。
                .statusBarsPadding()
                .onSizeChanged { bar.onHeightChanged(it.height) },
        )
        ScreenActions(fab, !displayCompact || atTopZone, bottomBar, snackbarHost)
    }
}

private data class BarPadding(val padding: Dp, val onHeightChanged: (Int) -> Unit)

@Composable
private fun rememberBarPadding(displayCompact: Boolean, atTopZone: Boolean, hasFilters: Boolean): BarPadding {
    val density = LocalDensity.current
    var compactPadding by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(displayCompact, atTopZone) {
        if (!displayCompact) {
            compactPadding = false
        } else if (atTopZone) {
            compactPadding = true
        }
    }
    val compactTopBarHeight = FilterBarTokens.TopBarRowHeight
    val estimatedTopBarHeight = compactTopBarHeight + if (hasFilters) FilterBarTokens.BandHeight else 0.dp
    var measuredTopBarPx by rememberSaveable { mutableIntStateOf(0) }
    var latestTopBarPx by remember { mutableIntStateOf(0) }
    val snapNextPadding = remember { BooleanArray(1) }
    fun acceptTopBarHeight(px: Int) {
        if (px > 0 && (!displayCompact || measuredTopBarPx == 0) && kotlin.math.abs(px - measuredTopBarPx) > 1) {
            if (measuredTopBarPx == 0) snapNextPadding[0] = true
            measuredTopBarPx = px
        }
    }
    LaunchedEffect(displayCompact) { acceptTopBarHeight(latestTopBarPx) }
    val expandedTopBarHeight = if (measuredTopBarPx > 0) {
        with(density) { measuredTopBarPx.toDp() }
    } else {
        estimatedTopBarHeight
    }
    val targetTopPadding = if (compactPadding && displayCompact) compactTopBarHeight else expandedTopBarHeight
    val reducedMotion = rememberIsReducedMotion()
    val topPadding = remember { Animatable(targetTopPadding, Dp.VectorConverter) }
    LaunchedEffect(targetTopPadding) {
        if (reducedMotion || snapNextPadding[0]) {
            snapNextPadding[0] = false
            topPadding.snapTo(targetTopPadding)
        } else {
            topPadding.animateTo(targetTopPadding, Motion.moveTween(Motion.Slow))
        }
    }
    return BarPadding(topPadding.value) { height ->
        if (height > 0) latestTopBarPx = height
        acceptTopBarHeight(height)
    }
}

@Composable
private fun BoxScope.StatusBarBackdrop(isSelecting: Boolean, displayCompact: Boolean, hazeState: HazeState) {
    val colors = AppTheme.colors
    val statusBarColor = animateColorAsState(
        targetValue = when {
            isSelecting -> colors.primarySoft
            displayCompact -> colors.bg.copy(alpha = 0f)
            else -> colors.bg
        },
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "status_bar_bg",
    )
    val statusBarBlurProgress = animateFloatAsState(
        targetValue = if (displayCompact) 1f else 0f,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "status_bar_blur",
    )
    Box(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .windowInsetsTopHeight(WindowInsets.statusBars)
            .progressiveStatusBarBlur(
                hazeState = hazeState,
                progress = { statusBarBlurProgress.value },
            ),
    )
    Box(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .windowInsetsTopHeight(WindowInsets.statusBars)
            .drawBehind {
                val c = statusBarColor.value
                if (c.alpha > 0f) drawRect(c)
            },
    )
}

@Composable
private fun BoxScope.ScreenActions(
    fab: (@Composable BoxScope.(fabExpanded: Boolean) -> Unit)?,
    fabExpanded: Boolean,
    bottomBar: (@Composable () -> Unit)?,
    snackbarHost: (@Composable BoxScope.() -> Unit)?,
) {
    if (fab != null) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 20.dp),
        ) {
            fab(fabExpanded)
        }
    }

    if (bottomBar != null) {
        Box(modifier = Modifier.align(Alignment.BottomCenter)) {
            bottomBar()
        }
    }

    if (snackbarHost != null) {
        Box(modifier = Modifier.align(Alignment.BottomCenter)) {
            snackbarHost()
        }
    }
}

@Composable
private fun FloatingBarContent(
    hazeState: HazeState,
    collapsible: Boolean,
    gestureState: TopBarGestureState,
    topPadding: Dp,
    content: @Composable (Dp) -> Unit,
) {
    val colors = AppTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .hazeSource(state = hazeState)
            .then(if (collapsible) Modifier.observeTopBarDrags(gestureState) else Modifier),
    ) {
        content(topPadding)
    }
}
