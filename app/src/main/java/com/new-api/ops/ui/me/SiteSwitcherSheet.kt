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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.data.model.Site
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.SiteAvatar
import com.newapi.ops.ui.components.SiteRowLabels
import com.newapi.ops.ui.components.siteSubtitle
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
                val isCurrent = site.id == currentSiteId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isCurrent) colors.bg2 else Color.Transparent)
                        .clickable { close { onSelectSite(site) } }
                        .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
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
                            modifier = Modifier.padding(end = 4.dp).size(20.dp),
                        )
                    }
                    IconButton(onClick = { siteToDelete = site }) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = "移除站点",
                            tint = colors.ink3,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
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
