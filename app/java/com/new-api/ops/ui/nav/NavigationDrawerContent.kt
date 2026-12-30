package com.newapi.ops.ui.nav

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.DrawerBadges
import com.newapi.ops.data.model.Site
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.SiteAvatar
import com.newapi.ops.ui.components.SiteRowLabels
import com.newapi.ops.ui.components.siteSubtitle
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.tabular
import com.newapi.ops.util.formatQuota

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Header (`.dr-head`)
        DrawerProfile(currentSite, siteStatus)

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
        DrawerSites(currentSite, sites, isDrawerOpen, onSwitchSite, onAddSite)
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
        DrawerBadge(badgeCount, badgeIsCrit)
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

@Composable
private fun DrawerProfile(currentSite: Site, siteStatus: SiteStatus?) {
    val user = currentSite.user
    val displayName = user?.effectiveName ?: currentSite.name
    val avatarInitial = user?.initial ?: currentSite.initial
    val balanceText = if (user != null) "余额 ${formatQuota(user.quota, siteStatus)}" else currentSite.hostLabel
    val colors = AppTheme.colors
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
}

@Composable
private fun DrawerSites(
    currentSite: Site,
    sites: List<Site>,
    isDrawerOpen: Boolean,
    onSwitchSite: (String) -> Unit,
    onAddSite: () -> Unit,
) {
    var sitesExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(isDrawerOpen) {
        if (!isDrawerOpen) sitesExpanded = false
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (sitesExpanded) 180f else 0f,
        animationSpec = Motion.moveTween(Motion.Slow),
        label = "drawer_sites_chevron",
    )
    val colors = AppTheme.colors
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

@Composable
private fun DrawerBadge(badgeCount: Int, badgeIsCrit: Boolean) {
    val colors = AppTheme.colors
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
