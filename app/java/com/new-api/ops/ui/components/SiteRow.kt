package com.newapi.ops.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.data.model.Site
import com.newapi.ops.ui.theme.AppTheme

/** 站点行副标题：`域名 · 角色`；未登录的站点显示「未登录」。抽屉、登录页、站点切换弹层共用。 */
fun siteSubtitle(site: Site): String {
    val role = if (site.isLoggedIn) site.user?.roleLabel ?: "已登录" else "未登录"
    return "${site.hostLabel} · $role"
}

/** 站点首字母徽标：当前站点用 primary 实底，其余用 primary-soft。 */
@Composable
fun SiteAvatar(
    initial: String,
    highlighted: Boolean,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlighted) colors.primary else colors.primarySoft),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            color = if (highlighted) colors.onPrimary else colors.onPrimarySoft,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
        )
    }
}

/** 站点名 + 副标题两行，均单行省略。字号由调用处决定（抽屉略小）。 */
@Composable
fun SiteRowLabels(
    title: String,
    subtitle: String,
    titleStyle: TextStyle,
    subtitleStyle: TextStyle,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    Column(modifier = modifier) {
        Text(
            text = title,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = titleStyle,
        )
        Text(
            text = subtitle,
            color = colors.ink2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = subtitleStyle,
        )
    }
}

@Composable
fun SiteRow(
    site: Site,
    isCurrent: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    startPadding: Dp = 12.dp,
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (isCurrent) colors.bg2 else Color.Transparent)
            .clickable(onClick = onSelect)
            .padding(start = startPadding, end = 4.dp, top = 8.dp, bottom = 8.dp),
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
                contentDescription = "移除站点 ${site.name}",
                tint = colors.ink3,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@Composable
internal fun AddSiteRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 12.dp,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AddSiteRowContent(34.dp, MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium))
    }
}

@Composable
internal fun AddSiteRowContent(avatarSize: Dp, titleStyle: TextStyle) {
    val colors = AppTheme.colors
    Box(
        modifier = Modifier
            .size(avatarSize)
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
        style = titleStyle,
    )
}
