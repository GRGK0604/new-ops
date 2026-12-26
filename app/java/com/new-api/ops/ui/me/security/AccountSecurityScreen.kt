package com.newapi.ops.ui.me.security

import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.staggerIn
import com.newapi.ops.ui.components.skeletonOut
import com.newapi.ops.ui.components.SkeletonList
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.Session
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.EmptyState
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SectionHeader
import com.newapi.ops.ui.components.StatusBadge
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.components.rememberIsScrolled
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.util.formatDateTime
import com.newapi.ops.util.formatRelativeTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSecurityScreen(
    container: AppContainer,
    session: SiteSession,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val viewModel: AccountSecurityViewModel = viewModel(factory = AccountSecurityViewModel.factory(container, session))
    val uiState by viewModel.state.collectAsStateWithLifecycle()

    val colors = AppTheme.colors
    val listState = rememberLazyListState()
    val scrolled = listState.rememberIsScrolled()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var sessionToRevoke by remember(uiState.sessions) { mutableStateOf<Session?>(null) }
    var showRevokeOthersConfirm by remember(uiState.sessions) { mutableStateOf(false) }

    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage)

    SubPageScaffold(
        title = "账号安全",
        modifier = modifier,
        onBack = onBack,
        scrolled = scrolled,
        snackbarHostState = snackbarHostState,
        showSnackbarHost = showSnackbarHost,
    ) { innerPadding ->
        RefreshableContent(
            isLoading = uiState.isLoading,
            isRefreshing = uiState.isRefreshing,
            error = uiState.error,
            isEmpty = uiState.sessions.isEmpty(),
            onRefresh = viewModel::refresh,
            modifier = Modifier.padding(innerPadding),
            skeleton = { exit -> SkeletonList(count = 5, showHeader = true, modifier = Modifier.skeletonOut(exit, 0)) },
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().staggerIn(LocalListEnter.current, 0),
                contentPadding = PaddingValues(bottom = 32.dp + navBarBottom),
            ) {
                        item(key = "2fa_header", contentType = "header") {
                            SectionHeader(title = "两步验证（2FA）")
                        }

                        item(key = "2fa_card", contentType = "twofa") {
                            val twoFa = uiState.twoFaStatus
                            val (statusLabel, level) = when {
                                twoFa == null -> "未知" to StatusLevel.None
                                twoFa.locked -> "已锁定" to StatusLevel.Crit
                                twoFa.enabled -> "已开启" to StatusLevel.Good
                                else -> "未开启" to StatusLevel.Off
                            }
                            // 无卡片：与下方设备列表同一层级，只靠留白分组。
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Shield,
                                            contentDescription = null,
                                            tint = colors.ink2,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Text(
                                            text = "动态口令验证器",
                                            color = colors.ink,
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                    }
                                    StatusBadge(text = statusLabel, level = level)
                                }
                                if (uiState.twoFaRefreshFailed) {
                                    Text(
                                        text = if (twoFa == null) "获取两步验证状态失败，下拉重试"
                                        else "刷新失败，显示上次的验证信息，下拉重试",
                                        color = colors.warn,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                if (twoFa?.enabled == true && twoFa.backupCodesRemaining != null) {
                                    Text(
                                        text = "剩余 ${twoFa.backupCodesRemaining} 个备用码",
                                        color = colors.ink2,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Info,
                                        contentDescription = null,
                                        tint = colors.ink3,
                                        modifier = Modifier
                                            .padding(top = 1.dp)
                                            .size(15.dp),
                                    )
                                    Text(
                                        text = "开启、关闭两步验证或重置备用码，请前往网页端「个人设置 → 账号安全」操作。",
                                        color = colors.ink3,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                        }

                        item(key = "sessions_header", contentType = "header") {
                            Spacer(Modifier.height(24.dp))
                            SectionHeader(
                                title = "登录设备",
                                count = uiState.sessions.size,
                                trailing = if (uiState.otherSessionCount > 0) {
                                    {
                                        TextButton(
                                            onClick = { showRevokeOthersConfirm = true },
                                            enabled = !uiState.isRevoking,
                                        ) {
                                            Text(
                                                text = if (uiState.isRevokingOthers) "处理中…" else "下线其他设备",
                                                color = if (uiState.isRevoking) colors.ink3 else colors.crit,
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                    }
                                } else {
                                    null
                                },
                            )
                        }

                        if (uiState.sessions.isEmpty()) {
                            item(key = "sessions_empty", contentType = "empty") {
                                EmptyState(
                                    title = "没有活跃会话",
                                    description = "当前未查询到登录设备记录",
                                )
                            }
                        } else {
                            items(
                                items = uiState.sessions,
                                key = { it.sid },
                                contentType = { "session" },
                            ) { session ->
                                SessionRow(
                                    session = session,
                                    isRevoking = session.sid == uiState.revokingSid,
                                    canRevoke = !uiState.isRevoking,
                                    onRevoke = { sessionToRevoke = session },
                                )
                            }
                        }
                    }
        }
    }

    sessionToRevoke?.let { target ->
        ConfirmDialog(
            title = "下线该设备？",
            message = "下线「${describeUserAgent(target.userAgent)}」（${target.ip.ifBlank { "未知 IP" }}）后，该设备需要重新登录。",
            confirmText = "下线",
            danger = true,
            onConfirm = {
                sessionToRevoke = null
                viewModel.revokeSession(target)
            },
            onDismiss = { sessionToRevoke = null },
        )
    }

    if (showRevokeOthersConfirm) {
        ConfirmDialog(
            title = "下线其他所有设备？",
            message = "将撤销除本机以外的 ${uiState.otherSessionCount} 个活跃会话，这些设备都需要重新登录。",
            confirmText = "全部下线",
            danger = true,
            onConfirm = {
                showRevokeOthersConfirm = false
                viewModel.revokeOthers()
            },
            onDismiss = { showRevokeOthersConfirm = false },
        )
    }
}

@Composable
private fun SessionRow(
    session: Session,
    isRevoking: Boolean,
    canRevoke: Boolean,
    onRevoke: () -> Unit,
) {
    val colors = AppTheme.colors
    val deviceLabel = remember(session.userAgent) { describeUserAgent(session.userAgent) }
    val methodLabel = when (session.loginMethod.lowercase()) {
        "password" -> "密码登录"
        "passkey" -> "Passkey"
        "2fa" -> "两步验证"
        "" -> ""
        else -> session.loginMethod
    }
    val sub = buildString {
        if (session.ip.isNotBlank()) append(session.ip)
        if (methodLabel.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append(methodLabel)
        }
        val activeTime = if (session.lastActiveAt > 0L) formatRelativeTime(session.lastActiveAt) else formatDateTime(session.createdAt)
        if (activeTime.isNotBlank() && activeTime != "-") {
            if (isNotEmpty()) append(" · ")
            append("活跃于 ")
            append(activeTime)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Devices,
            contentDescription = null,
            tint = colors.ink2,
            modifier = Modifier.size(22.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = deviceLabel,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = sub,
                color = colors.ink2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        when {
            session.current -> {
                Text(
                    text = "当前设备",
                    color = colors.ink3,
                    maxLines = 1,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            isRevoking -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = colors.primary,
                )
            }
            else -> {
                Box(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.bg2)
                        .clickable(enabled = canRevoke, onClick = onRevoke)
                        .clearAndSetSemantics {
                            contentDescription = "下线 $deviceLabel"
                            role = Role.Button
                            if (canRevoke) onClick { onRevoke(); true } else disabled()
                        }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "下线",
                        color = if (canRevoke) colors.ink else colors.ink3,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                }
            }
        }
    }
}

private fun describeUserAgent(ua: String): String {
    val raw = ua.trim()
    if (raw.isEmpty()) return "未知设备"
    val lower = raw.lowercase()
    return when {
        "okhttp" in lower -> "Android 客户端"
        "android" in lower -> "Android 设备"
        "iphone" in lower -> "iPhone"
        "ipad" in lower -> "iPad"
        "macintosh" in lower || "mac os" in lower -> {
            when {
                "edg" in lower -> "macOS · Edge"
                "chrome" in lower -> "macOS · Chrome"
                "firefox" in lower -> "macOS · Firefox"
                "safari" in lower -> "macOS · Safari"
                else -> "macOS 设备"
            }
        }
        "windows" in lower -> {
            when {
                "edg" in lower -> "Windows · Edge"
                "chrome" in lower -> "Windows · Chrome"
                "firefox" in lower -> "Windows · Firefox"
                else -> "Windows 设备"
            }
        }
        "curl" in lower -> "CLI (${raw.substringBefore(' ')})"
        else -> raw.take(36)
    }
}
