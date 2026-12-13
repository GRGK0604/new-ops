package com.newapi.ops.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.rememberIsReducedMotion
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private val TopBarTitleMainStyle = TextStyle(
    fontWeight = FontWeight.SemiBold,
    fontSize = 20.sp,
    lineHeight = 24.sp,
    letterSpacing = 0.sp,
)

internal val TopBarTitleSubStyle = TextStyle(
    fontWeight = FontWeight.SemiBold,
    fontSize = 18.sp,
    lineHeight = 24.sp,
    letterSpacing = 0.sp,
)

private const val ID_NAV = "nav"
private const val ID_TITLE = "title"
private const val ID_ACTIONS = "actions"
private const val ID_SEARCH = "search"

/** Near-top band: compact padding latches inside it and the FAB stays extended. */
private val TopZone = 48.dp
private val DividerScrollOffset = 2.dp

/**
 * Synchronous bridge allowing top-level navigation (e.g. drawer tab switch) to close an active
 * top-bar search on whichever screen is currently mounted, without coupling each screen.
 */
@Stable
class SearchDismissController {
    private var activeClose: (() -> Unit)? = null

    internal fun register(onClose: () -> Unit): () -> Unit {
        activeClose = onClose
        return { if (activeClose === onClose) activeClose = null }
    }

    fun dismissActiveSearch() {
        activeClose?.invoke()
    }
}

val LocalSearchDismissController = staticCompositionLocalOf<SearchDismissController?> { null }

data class TopBarSearchConfig(
    val isSearching: Boolean,
    val query: String,
    val placeholder: String,
    val onOpen: () -> Unit,
    val onClose: () -> Unit,
    val onQueryChange: (String) -> Unit,
    val onSearch: () -> Unit,
)

/**
 * Prototype single-row floating top bar (`.top` + `.bar` + `.filters`).
 * Stays overlaid above the full-bleed scrollable content; in [TopBarMode.Compact], background turns
 * transparent, title and filters fade/lift out (and stop intercepting touches), and action buttons
 * morph into frosted-glass circles over the scrolled content. Pure display: [mode] is the mode to show.
 */
@Composable
fun FloatingTopBar(
    title: String,
    mode: TopBarMode,
    showDivider: Boolean,
    hazeState: HazeState,
    navigationIcon: @Composable GlassButtonScope.() -> Unit,
    modifier: Modifier = Modifier,
    isSubPage: Boolean = false,
    isSelecting: Boolean = false,
    selectionBar: (@Composable () -> Unit)? = null,
    search: TopBarSearchConfig? = null,
    actions: @Composable GlassButtonScope.() -> Unit = {},
    filters: (@Composable () -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val density = LocalDensity.current
    val compact = mode == TopBarMode.Compact

    val glassProgress by animateFloatAsState(
        targetValue = if (compact) 1f else 0f,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "glass_progress",
    )

    val containerColor by animateColorAsState(
        targetValue = when {
            isSelecting -> colors.primarySoft
            compact -> colors.bg.copy(alpha = 0f)
            else -> colors.bg
        },
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "topbar_bg",
    )

    val dividerColor by animateColorAsState(
        targetValue = if (showDivider && !compact && !isSelecting) colors.line else colors.line.copy(alpha = 0f),
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "topbar_divider",
    )

    val titleVisible = !compact && search?.isSearching != true
    val titleAlpha by animateFloatAsState(
        targetValue = if (titleVisible) 1f else 0f,
        animationSpec = if (titleVisible) Motion.fadeInAfterExit(Motion.Medium) else Motion.fadeOutFast(),
        label = "title_alpha",
    )
    val titleOffsetY by animateFloatAsState(
        targetValue = if (compact) with(density) { (-6).dp.toPx() } else 0f,
        animationSpec = Motion.moveTween(Motion.Slow),
        label = "title_offset_y",
    )

    val buttonScope = remember(hazeState) { GlassButtonScope(hazeState) { glassProgress } }
    val filterSlot = remember { FloatingFilterSlot() }
    val swapOffsetPx = with(density) { 4.dp.roundToPx() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                if (containerColor.alpha > 0f) {
                    drawRect(color = containerColor)
                }
                if (dividerColor.alpha > 0f) {
                    val stroke = 1.dp.toPx()
                    drawLine(
                        color = dividerColor,
                        start = Offset(0f, size.height - stroke / 2f),
                        end = Offset(size.width, size.height - stroke / 2f),
                        strokeWidth = stroke,
                    )
                }
            },
    ) {
        if (selectionBar != null) {
            AnimatedContent(
                targetState = isSelecting,
                transitionSpec = { Motion.swapInContent(swapOffsetPx) },
                label = "topbar_mode_swap",
            ) { selecting ->
                if (selecting) {
                    selectionBar()
                } else {
                    FloatingTopBarRow(
                        title = title,
                        isSubPage = isSubPage,
                        titleAlpha = { titleAlpha },
                        titleOffsetY = { titleOffsetY },
                        navigationIcon = { buttonScope.navigationIcon() },
                        actions = { buttonScope.actions() },
                        search = search,
                        hazeState = hazeState,
                        glassProgress = { glassProgress },
                        filterSlot = filterSlot,
                    )
                }
            }
        } else {
            FloatingTopBarRow(
                title = title,
                isSubPage = isSubPage,
                titleAlpha = { titleAlpha },
                titleOffsetY = { titleOffsetY },
                navigationIcon = { buttonScope.navigationIcon() },
                actions = { buttonScope.actions() },
                search = search,
                hazeState = hazeState,
                glassProgress = { glassProgress },
                filterSlot = filterSlot,
            )
        }

        if (filters != null) {
            FloatingFilters(
                filters = filters,
                compact = compact,
                isSelecting = isSelecting,
                isSearching = search?.isSearching == true,
                hazeState = hazeState,
                slot = filterSlot,
            )
        }
    }
}

@Composable
private fun FloatingTopBarRow(
    title: String,
    isSubPage: Boolean,
    titleAlpha: () -> Float,
    titleOffsetY: () -> Float,
    navigationIcon: @Composable () -> Unit,
    actions: @Composable () -> Unit,
    search: TopBarSearchConfig?,
    hazeState: HazeState,
    glassProgress: () -> Float,
    filterSlot: FloatingFilterSlot,
) {
    val colors = AppTheme.colors
    Layout(
        modifier = Modifier
            .fillMaxWidth()
            .height(FilterBarTokens.TopBarRowHeight),
        content = {
            Box(Modifier.layoutId(ID_NAV), contentAlignment = Alignment.Center) {
                navigationIcon()
            }
            Box(
                modifier = Modifier
                    .layoutId(ID_TITLE)
                    .padding(start = 4.dp)
                    .graphicsLayer {
                        alpha = titleAlpha()
                        translationY = titleOffsetY()
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = title,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = if (isSubPage) TopBarTitleSubStyle else TopBarTitleMainStyle,
                )
            }
            Row(
                modifier = Modifier.layoutId(ID_ACTIONS),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                actions()
            }
            if (search != null) {
                MorphingSearchBox(
                    isSearching = search.isSearching,
                    query = search.query,
                    onQueryChange = search.onQueryChange,
                    placeholder = search.placeholder,
                    onOpen = search.onOpen,
                    onClose = search.onClose,
                    onSearch = search.onSearch,
                    hazeState = hazeState,
                    glassProgress = glassProgress,
                    modifier = Modifier.layoutId(ID_SEARCH),
                )
            }
        },
    ) { measurables, constraints ->
        val barWidth = constraints.maxWidth
        val barHeight = FilterBarTokens.TopBarRowHeight.roundToPx()
        val padStart = 4.dp.roundToPx()
        val padEnd = 6.dp.roundToPx()
        val gap = 2.dp.roundToPx()
        val slotSize = 40.dp.roundToPx()
        val searchLeft = 50.dp.roundToPx()

        val loose = Constraints(minWidth = 0, maxWidth = barWidth, minHeight = 0, maxHeight = barHeight)
        val navPlaceable = measurables.first { it.layoutId == ID_NAV }.measure(loose)
        val actionsPlaceable = measurables.first { it.layoutId == ID_ACTIONS }.measure(loose)
        val searchMeasurable = measurables.firstOrNull { it.layoutId == ID_SEARCH }

        val actionsWidth = actionsPlaceable.width
        val searchSlotSpace = if (searchMeasurable != null) slotSize + (if (actionsWidth > 0) gap else 0) else 0
        val titleStart = padStart + navPlaceable.width + gap
        val titleEnd = (barWidth - padEnd - actionsWidth - searchSlotSpace - gap).coerceAtLeast(titleStart)
        val capsuleGap = gap
        filterSlot.update(
            left = padStart + navPlaceable.width + capsuleGap,
            right = barWidth - padEnd - actionsWidth - searchSlotSpace - capsuleGap,
        )
        val titlePlaceable = measurables.first { it.layoutId == ID_TITLE }.measure(
            Constraints(
                minWidth = 0,
                maxWidth = (titleEnd - titleStart).coerceAtLeast(0),
                minHeight = 0,
                maxHeight = barHeight,
            ),
        )

        val searchRight = barWidth - padEnd - actionsWidth - (if (actionsWidth > 0) gap else 0)
        val searchWidth = (searchRight - searchLeft).coerceAtLeast(slotSize)
        val searchPlaceable = searchMeasurable?.measure(
            Constraints.fixed(width = searchWidth, height = slotSize),
        )

        layout(barWidth, barHeight) {
            navPlaceable.placeRelative(padStart, (barHeight - navPlaceable.height) / 2)
            if (titleAlpha() > 0.01f) {
                titlePlaceable.placeRelative(titleStart, (barHeight - titlePlaceable.height) / 2)
            }
            actionsPlaceable.placeRelative(
                barWidth - padEnd - actionsWidth,
                (barHeight - actionsPlaceable.height) / 2,
            )
            searchPlaceable?.placeRelative(searchLeft, (barHeight - slotSize) / 2)
        }
    }
}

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
    val colors = AppTheme.colors
    val density = LocalDensity.current
    val hazeState = rememberHazeState()
    val gestureState = rememberTopBarGestureState()
    val displayMode = if (isSelecting || !collapsible) TopBarMode.Expanded else gestureState.mode
    val displayCompact = displayMode == TopBarMode.Compact

    val searchDismissController = LocalSearchDismissController.current
    val latestOnCloseSearch by rememberUpdatedState(search?.onClose)
    val isSearchingNow = search?.isSearching == true
    DisposableEffect(searchDismissController, isSearchingNow) {
        if (searchDismissController != null && isSearchingNow) {
            val unregister = searchDismissController.register { latestOnCloseSearch?.invoke() }
            onDispose(unregister)
        } else {
            onDispose {}
        }
    }

    val statusBarColor by animateColorAsState(
        targetValue = if (isSelecting) colors.primarySoft else colors.bg,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "status_bar_bg",
    )

    val topZonePx = with(density) { TopZone.toPx() }
    val dividerPx = with(density) { DividerScrollOffset.toPx() }
    val atTopZone by remember(listState, topZonePx) {
        derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < topZonePx }
    }
    val showDivider by remember(listState, dividerPx) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > dividerPx }
    }
    var compactPadding by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(displayCompact, atTopZone) {
        if (!displayCompact) {
            compactPadding = false
        } else if (atTopZone) {
            compactPadding = true
        }
    }
    val compactTopBarHeight = FilterBarTokens.TopBarRowHeight
    val estimatedTopBarHeight = compactTopBarHeight + if (filters != null) FilterBarTokens.BandHeight else 0.dp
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
    val topContentPadding = topPadding.value
    val fabExpanded = !displayCompact || atTopZone

    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .drawBehind { drawRect(statusBarColor) },
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.bg)
                    .hazeSource(state = hazeState)
                    .then(if (collapsible) Modifier.observeTopBarDrags(gestureState) else Modifier),
            ) {
                content(topContentPadding)
            }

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
                    .onSizeChanged { size ->
                        if (size.height > 0) latestTopBarPx = size.height
                        acceptTopBarHeight(size.height)
                    },
            )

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
    }
}
