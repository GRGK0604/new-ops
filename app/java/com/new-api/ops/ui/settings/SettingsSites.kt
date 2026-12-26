package com.newapi.ops.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.data.model.Site
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.SectionLabel
import com.newapi.ops.ui.components.SiteAvatar
import com.newapi.ops.ui.components.SiteRowLabels
import com.newapi.ops.ui.components.animateListItem
import com.newapi.ops.ui.components.bleedHorizontally
import com.newapi.ops.ui.components.siteSubtitle
import com.newapi.ops.ui.theme.AppTheme

internal fun LazyListScope.siteSettings(
    sites: List<Site>,
    activeSessionSiteId: String?,
    currentSiteId: String?,
    onSelectSite: (Site) -> Unit,
    onAddSite: () -> Unit,
    onDelete: (String) -> Unit,
) {
    item(key = "sec_sites", contentType = "header") {
        SectionLabel("站点管理", horizontalPadding = 0.dp)
    }

    if (sites.isEmpty()) {
        item(key = "sites_empty", contentType = "empty") {
            Text(
                text = "暂未保存任何站点",
                color = AppTheme.colors.ink3,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 10.dp),
            )
        }
    } else {
        items(
            items = sites,
            key = { "site_${it.id}" },
            contentType = { "site_row" },
        ) { site ->
            val isHighlighted = if (activeSessionSiteId != null) {
                site.id == activeSessionSiteId
            } else {
                site.id == currentSiteId && site.isLoggedIn
            }
            SettingsSiteRow(
                site = site,
                isCurrent = isHighlighted,
                onSelect = { onSelectSite(site) },
                onDelete = { onDelete(site.id) },
                modifier = Modifier.animateListItem(this).padding(vertical = 2.dp),
            )
        }
    }

    item(key = "site_add", contentType = "site_add") {
        SettingsAddSiteRow(
            onClick = onAddSite,
            modifier = Modifier.padding(top = if (sites.isEmpty()) 2.dp else 4.dp),
        )
    }
}

@Composable
internal fun ConfirmSiteRemoval(
    sites: List<Site>,
    siteToDeleteId: String?,
    activeSessionSiteId: String?,
    onRemoveSite: (Site) -> Unit,
    onDismiss: () -> Unit,
) {
    val pendingDelete = siteToDeleteId?.let { id -> sites.firstOrNull { it.id == id } }
    if (pendingDelete != null) {
        ConfirmDialog(
            title = "删除站点",
            message = buildDeleteSiteMessage(
                target = pendingDelete,
                isActiveSession = pendingDelete.id == activeSessionSiteId,
                allSites = sites,
            ),
            confirmText = "删除",
            danger = true,
            onConfirm = {
                onDismiss()
                onRemoveSite(pendingDelete)
            },
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun SettingsSiteRow(
    site: Site,
    isCurrent: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier
            .bleedHorizontally(12.dp)
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (isCurrent) colors.bg2 else Color.Transparent)
            .clickable(onClick = onSelect)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteAvatar(initial = site.initial, highlighted = isCurrent, size = 34.dp)
        SiteRowLabels(
            title = site.name,
            subtitle = siteSubtitle(site),
            titleStyle = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
            subtitleStyle = MaterialTheme.typography.labelSmall,
            modifier = Modifier.weight(1f),
        )
        if (isCurrent) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "当前站点",
                tint = colors.primary,
                modifier = Modifier
                    .padding(end = 2.dp)
                    .size(19.dp),
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Outlined.Delete,
                contentDescription = "删除站点 ${site.name}",
                tint = colors.ink3,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@Composable
private fun SettingsAddSiteRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier
            .bleedHorizontally(12.dp)
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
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
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
        )
    }
}
