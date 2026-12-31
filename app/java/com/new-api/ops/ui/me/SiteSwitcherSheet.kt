package com.newapi.ops.ui.me

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.model.Site
import com.newapi.ops.ui.components.AddSiteRow
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.SiteRow

@Composable
fun SiteSwitcherSheet(
    sites: List<Site>,
    currentSiteId: String?,
    onSelectSite: (Site) -> Unit,
    onRemoveSite: (Site) -> Unit,
    onAddSite: () -> Unit,
    onDismiss: () -> Unit,
) {
    var siteToDelete by remember { mutableStateOf<Site?>(null) }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "切换站点",
        subtitle = "已保存 ${sites.size} 个站点",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            sites.forEach { site ->
                SiteRow(
                    site = site,
                    isCurrent = site.id == currentSiteId,
                    onSelect = { close { onSelectSite(site) } },
                    onDelete = { siteToDelete = site },
                    startPadding = 10.dp,
                )
            }

            Spacer(Modifier.height(6.dp))
            AddSiteRow(onClick = { close(onAddSite) }, horizontalPadding = 10.dp)
        }
    }

    val pendingDelete = siteToDelete
    if (pendingDelete != null) {
        ConfirmDialog(
            title = "移除站点",
            message = "确定要从列表中移除「${pendingDelete.name}」吗？该站点的本地登录凭证也会被清除。",
            confirmText = "移除",
            danger = true,
            onConfirm = {
                siteToDelete = null
                onRemoveSite(pendingDelete)
            },
            onDismiss = { siteToDelete = null },
        )
    }
}
