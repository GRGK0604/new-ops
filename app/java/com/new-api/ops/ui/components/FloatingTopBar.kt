package com.newapi.ops.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import dev.chrisbanes.haze.HazeState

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
    val density = LocalDensity.current
    val compact = mode == TopBarMode.Compact

    val glassProgress by animateFloatAsState(
        targetValue = if (compact) 1f else 0f,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "glass_progress",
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

    val row: @Composable () -> Unit = {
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
    Column(modifier = modifier.fillMaxWidth().topBarBackground(isSelecting, compact, showDivider)) {
        TopBarModeContent(isSelecting, selectionBar, row)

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
private fun Modifier.topBarBackground(isSelecting: Boolean, compact: Boolean, showDivider: Boolean): Modifier {
    val colors = AppTheme.colors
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
    return drawBehind {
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
        measureTopBar(measurables, constraints, filterSlot, titleAlpha)
    }
}

private fun MeasureScope.measureTopBar(
    measurables: List<Measurable>,
    constraints: Constraints,
    filterSlot: FloatingFilterSlot,
    titleAlpha: () -> Float,
): MeasureResult {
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

    return layout(barWidth, barHeight) {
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

@Composable
private fun TopBarModeContent(
    isSelecting: Boolean,
    selectionBar: (@Composable () -> Unit)?,
    row: @Composable () -> Unit,
) {
    val swapOffsetPx = with(LocalDensity.current) { 4.dp.roundToPx() }
    if (selectionBar != null) {
        AnimatedContent(
            targetState = isSelecting,
            transitionSpec = { Motion.swapInContent(swapOffsetPx) },
            label = "topbar_mode_swap",
        ) { selecting ->
            if (selecting) {
                selectionBar()
            } else {
                row()
            }
        }
    } else {
        row()
    }
}
