package com.newapi.ops.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
