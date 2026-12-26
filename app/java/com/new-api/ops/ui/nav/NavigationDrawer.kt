package com.newapi.ops.ui.nav

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.DrawerBadges
import com.newapi.ops.data.model.Site
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.tabular
import com.newapi.ops.util.formatQuota
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import com.newapi.ops.ui.components.SiteAvatar
import com.newapi.ops.ui.components.SiteRowLabels
import com.newapi.ops.ui.components.onBlankTap
import com.newapi.ops.ui.components.siteSubtitle

@Stable
class AppDrawerState {
    internal val progress = Animatable(0f)
    internal val scrimProgress = Animatable(0f)

    var targetOpen by mutableStateOf(false)
        private set

    val isVisible: Boolean by derivedStateOf {
        progress.value > 0.002f || targetOpen
    }

    val isOpen: Boolean
        get() = targetOpen

    suspend fun open() {
        targetOpen = true
        coroutineScope {
            launch { progress.animateTo(1f, Motion.moveTween(Motion.Slow)) }
            launch { scrimProgress.animateTo(1f, Motion.standardTween(Motion.Slow)) }
        }
    }

    suspend fun close() {
        targetOpen = false
        coroutineScope {
            launch { progress.animateTo(0f, Motion.moveTween(Motion.Slow)) }
            launch { scrimProgress.animateTo(0f, Motion.standardTween(Motion.Slow)) }
        }
    }

    internal suspend fun snapTo(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        progress.snapTo(clamped)
        scrimProgress.snapTo(clamped)
    }

    internal suspend fun settle(velocityPxPerSec: Float, velocityThresholdPxPerSec: Float) {
        val shouldOpen = when {
            velocityPxPerSec > velocityThresholdPxPerSec -> true
            velocityPxPerSec < -velocityThresholdPxPerSec -> false
            else -> progress.value > 0.5f
        }
        if (shouldOpen) open() else close()
    }
}

private class DrawerDragQueue {
    private val signal = Channel<Unit>(Channel.CONFLATED)
    @Volatile
    private var pendingSnap: Float? = null
    @Volatile
    private var pendingSettleVelocity: Float? = null

    fun snap(fraction: Float) {
        pendingSettleVelocity = null
        pendingSnap = fraction
        signal.trySend(Unit)
    }

    fun settle(velocityPxPerSec: Float) {
        pendingSnap = null
        pendingSettleVelocity = velocityPxPerSec
        signal.trySend(Unit)
    }

    suspend fun consume(drawerState: AppDrawerState, velocityThresholdPxPerSec: Float) = coroutineScope {
        var settleJob: Job? = null
        for (ignored in signal) {
            val settleVelocity = pendingSettleVelocity
            if (settleVelocity != null) {
                pendingSettleVelocity = null
                settleJob?.cancel()
                settleJob = launch { drawerState.settle(settleVelocity, velocityThresholdPxPerSec) }
                continue
            }
            val snapFraction = pendingSnap
            if (snapFraction != null) {
                pendingSnap = null
                settleJob?.cancel()
                settleJob = null
                drawerState.snapTo(snapFraction)
            }
        }
    }
}

@Composable
fun rememberAppDrawerState(): AppDrawerState = remember { AppDrawerState() }

/**
 * Left navigation drawer with content-area swipe gestures.
 * - Width `min(300dp, 82% of screen)`, right corners `20dp`.
 * - Slide `translateX(-102% <-> 0)` in `300ms EaseEmphasized`, scrim `300ms EaseStandard`.
 * - Right-swipe inside content area (`x >= 28dp`, preserving Android's left-edge system back gesture)
 *   pulls drawer open; left-swipe closes it. Horizontal-scroll children consume drags first.
 *
 * Opening the drawer is the one place input is dismissed: the user's swipe (once it is recognised as a drawer drag)
 * and [content]'s `openDrawer` (the menu button) both drop focus and the keyboard right then. Nothing in the drawer
 * takes focus and the scrim covers the page while it is open, so picking a tab or a site needs no second dismissal.
 *
 * Touch follows what is on screen: once the drawer starts closing, the uncovered page takes touches right away (the
 * scrim stops taking them); only the strip of drawer still on screen is held, by the drawer sheet.
 */
@Composable
fun AppDrawerContainer(
    drawerState: AppDrawerState,
    gesturesEnabled: Boolean,
    drawerContent: @Composable (onClose: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (openDrawer: () -> Unit) -> Unit,
) {
    val colors = AppTheme.colors
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val dismissInput by rememberUpdatedState {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }
    val openDrawer: () -> Unit = remember(drawerState, scope) {
        {
            dismissInput()
            scope.launch { drawerState.open() }
        }
    }
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val edgeExclusionPx = with(density) { 28.dp.toPx() }
    val velocityThresholdPxPerSec = with(density) { 400.dp.toPx() }
    val dragQueue = remember(drawerState) { DrawerDragQueue() }
    val drawerShape = remember { RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp) }
    val shadowAlpha = if (colors.isDark) 0.50f else 0.18f

    LaunchedEffect(drawerState, velocityThresholdPxPerSec) {
        dragQueue.consume(drawerState, velocityThresholdPxPerSec)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val drawerWidthDp = (maxWidth * 0.82f).coerceAtMost(300.dp)
        val drawerWidthPx = with(density) { drawerWidthDp.toPx() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(drawerState, gesturesEnabled, drawerWidthPx) {
                    if (drawerWidthPx <= 0f) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                        val wasOpen = drawerState.isOpen || drawerState.progress.value > 0.5f
                        if (!wasOpen) {
                            if (!gesturesEnabled) return@awaitEachGesture
                            if (down.position.x < edgeExclusionPx) return@awaitEachGesture
                        }

                        var totalDx = 0f
                        var totalDy = 0f
                        var dragging = false
                        val startProgress = drawerState.progress.value
                        val velocityTracker = VelocityTracker()
                        velocityTracker.addPosition(down.uptimeMillis, down.position)

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                                ?: break

                            if (!change.pressed) {
                                if (dragging) {
                                    val vx = velocityTracker.calculateVelocity().x
                                    dragQueue.settle(vx)
                                }
                                break
                            }

                            val delta = change.positionChange()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)

                            if (!dragging) {
                                if (change.isConsumed) {
                                    // A child (e.g. horizontal filter strip or chart) claimed the gesture.
                                    return@awaitEachGesture
                                }
                                totalDx += delta.x
                                totalDy += delta.y
                                val absX = abs(totalDx)
                                val absY = abs(totalDy)
                                if (absX < touchSlop && absY < touchSlop) continue

                                val validDir = if (wasOpen) totalDx < 0f else totalDx > 0f
                                if (absX > absY * 1.3f && validDir) {
                                    dragging = true
                                    if (!wasOpen) {
                                        dismissInput()
                                    }
                                    change.consume()
                                    val next = (startProgress + totalDx / drawerWidthPx).coerceIn(0f, 1f)
                                    dragQueue.snap(next)
                                } else {
                                    return@awaitEachGesture
                                }
                            } else {
                                change.consume()
                                totalDx += delta.x
                                val next = (startProgress + totalDx / drawerWidthPx).coerceIn(0f, 1f)
                                dragQueue.snap(next)
                            }
                        }
                    }
                },
        ) {
            content(openDrawer)

            if (drawerState.isVisible) {
                BackHandler(enabled = drawerState.isOpen) {
                    scope.launch { drawerState.close() }
                }

                // Scrim overlay. It only takes touches while the drawer is meant to be open: then it covers the page
                // and a tap on it (not a swipe) closes the drawer. While the drawer is closing (or only being dragged
                // open) it is just a fading picture, so the page it uncovers can be scrolled and tapped at once, and
                // the part of the drawer still on screen is held by the drawer sheet itself.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = drawerState.scrimProgress.value }
                        .background(colors.scrim)
                        .then(
                            if (drawerState.targetOpen) {
                                Modifier.onBlankTap { scope.launch { drawerState.close() } }
                            } else {
                                Modifier
                            },
                        ),
                )

                // Drawer sheet
                Box(
                    modifier = Modifier
                        .width(drawerWidthDp)
                        .fillMaxHeight()
                        .graphicsLayer {
                            val p = drawerState.progress.value
                            translationX = -(1f - p) * drawerWidthPx * 1.02f
                            shadowElevation = if (p > 0.01f) 16.dp.toPx() * p else 0f
                            shape = drawerShape
                            clip = false
                            val effectiveShadowAlpha = shadowAlpha * p
                            ambientShadowColor = Color.Black.copy(alpha = effectiveShadowAlpha)
                            spotShadowColor = Color.Black.copy(alpha = effectiveShadowAlpha)
                        }
                        .clip(drawerShape)
                        .background(colors.bg)
                        .pointerInput(Unit) {
                            detectTapGestures { }
                        },
                ) {
                    drawerContent {
                        scope.launch { drawerState.close() }
                    }
                }
            }
        }
    }
}

@Composable
fun AppDrawerContent(
    currentSite: Site,
    sites: List<Site>,
    siteStatus: SiteStatus?,
    visibleTabs: List<TopLevelTab>,
    currentRoute: String?,
    badges: DrawerBadges,
    isDrawerOpen: Boolean,
    onSelectTab: (TopLevelTab) -> Unit,
    onSwitchSite: (String) -> Unit,
    onAddSite: () -> Unit,
) {
    val colors = AppTheme.colors
    val user = currentSite.user
    val displayName = user?.effectiveName ?: currentSite.name
    val avatarInitial = user?.initial ?: currentSite.initial
    val balanceText = if (user != null) "余额 ${formatQuota(user.quota, siteStatus)}" else currentSite.hostLabel

    var sitesExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(isDrawerOpen) {
        if (!isDrawerOpen) sitesExpanded = false
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (sitesExpanded) 180f else 0f,
        animationSpec = Motion.moveTween(Motion.Slow),
        label = "drawer_sites_chevron",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Header (`.dr-head`)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.primarySoft),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = avatarInitial,
                    color = colors.onPrimarySoft,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
                Text(
                    text = balanceText,
                    color = colors.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium.tabular().copy(
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                )
            }
        }

        // Navigation items (`.dr-nav`)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            visibleTabs.forEach { tab ->
                if (tab == TopLevelTab.Settings) {
                    HorizontalDivider(
                        color = colors.line,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                val selected = currentRoute == tab.route || (currentRoute == null && tab == TopLevelTab.Home)
                val badgeCount = when (tab) {
                    TopLevelTab.Channels -> badges.autoDisabledChannels
                    TopLevelTab.Tokens -> badges.attentionTokens
                    else -> 0
                }
                DrawerNavItem(
                    tab = tab,
                    selected = selected,
                    badgeCount = badgeCount,
                    badgeIsCrit = tab == TopLevelTab.Channels,
                    onClick = { onSelectTab(tab) },
                )
            }
        }

        // Bottom site switcher (`.dr-site`)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp),
        ) {
            val otherSites = remember(sites, currentSite.id) {
                sites.filter { it.id != currentSite.id }
            }
            AnimatedVisibility(
                visible = sitesExpanded,
                enter = expandVertically(Motion.moveTween(Motion.Slow), expandFrom = Alignment.Bottom),
                exit = shrinkVertically(Motion.moveTween(Motion.Slow), shrinkTowards = Alignment.Bottom),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 4.dp),
                ) {
                    otherSites.forEach { other ->
                        DrawerSiteRow(
                            initial = other.initial,
                            title = other.name,
                            subtitle = siteSubtitle(other),
                            isCurrent = false,
                            onClick = {
                                sitesExpanded = false
                                onSwitchSite(other.id)
                            },
                        )
                    }
                    DrawerAddSiteRow(
                        onClick = {
                            sitesExpanded = false
                            onAddSite()
                        },
                    )
                }
            }

            DrawerSiteRow(
                initial = currentSite.initial,
                title = currentSite.name,
                subtitle = siteSubtitle(currentSite),
                isCurrent = true,
                trailing = {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = if (sitesExpanded) "收起站点列表" else "展开站点列表",
                        tint = colors.ink3,
                        modifier = Modifier
                            .size(18.dp)
                            .graphicsLayer { rotationZ = chevronRotation },
                    )
                },
                onClick = { sitesExpanded = !sitesExpanded },
            )
        }
    }
}

@Composable
private fun DrawerNavItem(
    tab: TopLevelTab,
    selected: Boolean,
    badgeCount: Int,
    badgeIsCrit: Boolean,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val shape = remember { RoundedCornerShape(25.dp) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(shape)
            .drawBehind {
                when {
                    selected -> drawRect(colors.primarySoft)
                    pressed -> drawRect(colors.bg2)
                }
            }
            .clickable(
                role = Role.Tab,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(start = 16.dp, end = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = null,
            tint = if (selected) colors.onPrimarySoft else colors.ink2,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = tab.label,
            color = if (selected) colors.onPrimarySoft else colors.ink2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            modifier = Modifier.weight(1f),
        )
        if (badgeCount > 0) {
            if (badgeIsCrit) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 22.dp)
                        .height(20.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.crit)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = badgeCount.toString(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall.tabular().copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 22.dp)
                        .height(20.dp)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = badgeCount.toString(),
                        color = colors.ink3,
                        style = MaterialTheme.typography.labelSmall.tabular().copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerSiteRow(
    initial: String,
    title: String,
    subtitle: String,
    isCurrent: Boolean,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val shape = remember { RoundedCornerShape(14.dp) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(shape)
            .drawBehind {
                when {
                    isCurrent -> drawRect(if (pressed) colors.bg3 else colors.bg2)
                    pressed -> drawRect(colors.bg2)
                }
            }
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteAvatar(initial = initial, highlighted = isCurrent, size = 32.dp)
        SiteRowLabels(
            title = title,
            subtitle = subtitle,
            titleStyle = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.5.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
            ),
            subtitleStyle = MaterialTheme.typography.labelSmall.copy(
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Normal,
            ),
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            trailing()
        }
    }
}

@Composable
private fun DrawerAddSiteRow(onClick: () -> Unit) {
    val colors = AppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val shape = remember { RoundedCornerShape(14.dp) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(shape)
            .drawBehind {
                if (pressed) drawRect(colors.bg2)
            }
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.bg2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                tint = colors.ink2,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = "添加站点",
            color = colors.ink,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.5.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
    }
}
