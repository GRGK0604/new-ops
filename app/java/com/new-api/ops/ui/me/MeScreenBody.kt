package com.newapi.ops.ui.me

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.data.model.SelfUser
import com.newapi.ops.data.model.Site
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.components.RollingNumber
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.PillButtonStyle
import com.newapi.ops.util.formatCompact
import com.newapi.ops.util.formatQuota

@Composable
internal fun ProfileHeader(site: Site?, onEdit: () -> Unit) {
    val colors = AppTheme.colors
    val user = site?.user
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = user != null, onClick = onEdit)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(colors.primarySoft),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = user?.initial ?: site?.initial ?: "?",
                color = colors.onPrimarySoft,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = user?.effectiveName ?: site?.name ?: "未登录",
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp),
            )
            val sub = if (user != null) {
                "@${user.username} · ${user.roleLabel} · ${user.group.ifBlank { "default" }} 分组"
            } else {
                site?.hostLabel.orEmpty()
            }
            Text(
                text = sub,
                color = colors.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Normal,
                ),
            )
        }
        if (user != null) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = "编辑资料",
                tint = colors.ink3,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

private val WalletLabelStyle = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp)
private val WalletBigStyle = TextStyle(
    fontWeight = FontWeight.SemiBold,
    fontSize = 30.sp,
    lineHeight = 38.sp,
    letterSpacing = (-0.3).sp,
    fontFeatureSettings = "tnum",
)
private val WalletSubStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum")
private val WalletActionStyle = TextStyle(fontWeight = FontWeight.Medium, fontSize = 13.5.sp, lineHeight = 20.sp)

@Composable
private fun WalletActionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    loading: Boolean = false,
) {
    val colors = AppTheme.colors
    // 原型 `.wallet .acts button`：36dp 内容宽度胶囊、bg-2；签到完成后变 primary-soft。
    val bg = if (highlighted) colors.primarySoft else colors.bg2
    val fg = if (highlighted) colors.onPrimarySoft else colors.ink
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                if (enabled) onClick { onClick(); true }
            }
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = fg)
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlighted) fg else colors.ink2,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(text = label, color = fg, maxLines = 1, style = WalletActionStyle)
    }
}

@Composable
private fun CheckinAction(uiState: MeUiState, viewModel: MeViewModel) {
    val colors = AppTheme.colors
    val queryStatus = uiState.checkedInToday == null || uiState.checkinRefreshFailed
    val querying = queryStatus && uiState.isRefreshing
    WalletActionPill(
        label = when {
            uiState.isCheckingIn -> "签到中…"
            querying -> "查询签到状态中…"
            uiState.checkinRefreshFailed -> "重试查询签到状态"
            queryStatus -> "查询签到状态"
            uiState.checkedInToday == true -> "今日已签到"
            else -> "每日签到"
        },
        icon = Icons.Outlined.CheckCircle,
        enabled = !uiState.isCheckingIn && !querying && (queryStatus || uiState.checkedInToday != true),
        highlighted = !queryStatus && uiState.checkedInToday == true,
        loading = uiState.isCheckingIn || querying,
        onClick = { if (queryStatus) viewModel.refresh() else viewModel.doCheckin() },
        modifier = Modifier.padding(top = 16.dp),
    )
    if (uiState.checkinRefreshFailed) {
        Text(
            text = when (uiState.checkedInToday) {
                true -> "刷新失败，上次查询时已签到"
                false -> "刷新失败，上次查询时未签到"
                null -> "查询失败，今日签到状态未知"
            },
            color = colors.warn,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
internal fun MeWallet(
    user: SelfUser?,
    status: SiteStatus?,
    uiState: MeUiState,
    viewModel: MeViewModel,
    onRedeem: () -> Unit,
) {
    val colors = AppTheme.colors
    val checkinEnabled = status?.checkinEnabled == true
    val walletTexts = remember(user, status) {
        val balance = user?.let { formatQuota(it.quota, status) } ?: "--"
        val used = user?.let { formatQuota(it.usedQuota, status) } ?: "--"
        val req = user?.let { formatCompact(it.requestCount) } ?: "--"
        balance to "累计消耗 $used · $req 次请求"
    }
    // 原型 `.wallet`：无卡片，余额大字右侧「充值」主色按钮，下一行说明，下面是胶囊按钮。
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clearAndSetSemantics {
                        contentDescription = "余额 ${walletTexts.first}"
                    },
            ) {
                Text(text = "余额", color = colors.ink2, style = WalletLabelStyle)
                RollingNumber(text = walletTexts.first, color = colors.ink, style = WalletBigStyle)
            }
            Box(
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.primary)
                    .clickable { onRedeem() }
                    .clearAndSetSemantics {
                        contentDescription = "充值"
                        role = Role.Button
                        onClick { onRedeem(); true }
                    }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "充值",
                    color = colors.onPrimary,
                    maxLines = 1,
                    style = PillButtonStyle,
                )
            }
        }
        RollingNumber(
            text = walletTexts.second,
            color = colors.ink3,
            style = WalletSubStyle,
            modifier = Modifier.padding(top = 2.dp),
        )
        if (checkinEnabled) {
            CheckinAction(uiState, viewModel)
        }
    }
}
