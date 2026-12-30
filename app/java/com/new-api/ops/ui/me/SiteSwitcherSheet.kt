package com.newapi.ops.ui.me

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.model.Site
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.SiteRow
import com.newapi.ops.ui.theme.AppTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiteSwitcherSheet(
    sites: List<Site>,
    currentSiteId: String?,
    onSelectSite: (Site) -> Unit,
    onRemoveSite: (Site) -> Unit,
    onAddSite: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { close(onAddSite) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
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
