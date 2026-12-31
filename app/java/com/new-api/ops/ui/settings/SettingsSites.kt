package com.newapi.ops.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.model.Site
import com.newapi.ops.ui.components.AddSiteRow
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.SectionLabel
import com.newapi.ops.ui.components.SiteRow
import com.newapi.ops.ui.components.animateListItem
import com.newapi.ops.ui.components.bleedHorizontally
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
            SiteRow(
                site = site,
                isCurrent = isHighlighted,
                onSelect = { onSelectSite(site) },
                onDelete = { onDelete(site.id) },
                modifier = Modifier.animateListItem(this).padding(vertical = 2.dp).bleedHorizontally(12.dp),
            )
        }
    }

    item(key = "site_add", contentType = "site_add") {
        AddSiteRow(
            onClick = onAddSite,
            modifier = Modifier.padding(top = if (sites.isEmpty()) 2.dp else 4.dp).bleedHorizontally(12.dp),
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
