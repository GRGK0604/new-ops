package com.newapi.ops.ui.tokens

import com.newapi.ops.ui.components.LocalListEnter
import com.newapi.ops.ui.components.RefreshableContent
import com.newapi.ops.ui.components.SkeletonDetail
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.staggerIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.newapi.ops.AppContainer
import com.newapi.ops.SiteSession
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.data.model.Token
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.components.ClipboardEffect
import com.newapi.ops.ui.components.ConfirmDialog
import com.newapi.ops.ui.components.DetailButtonRow
import com.newapi.ops.ui.components.DetailHeader
import com.newapi.ops.ui.components.DetailKeyValueList
import com.newapi.ops.ui.components.DetailMenu
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.MessageEffect
import com.newapi.ops.ui.components.NoteBox
import com.newapi.ops.ui.components.PillButton
import com.newapi.ops.ui.components.SubBarIconButton
import com.newapi.ops.ui.components.rememberIsScrolled
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.MonoTextStyle
import com.newapi.ops.util.formatDateTime
import com.newapi.ops.util.formatExpiryUntil
import com.newapi.ops.util.formatQuota
import com.newapi.ops.util.formatRelativeTime
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TokenDetailScreen(
    container: AppContainer,
    session: SiteSession,
    tokenId: Long,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    onViewLogs: (String) -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
    onShowMessage: (String) -> Unit = {},
) {
    val viewModel: TokenDetailViewModel = viewModel(
        key = "token_detail_$tokenId",
        factory = TokenDetailViewModel.factory(container, session, tokenId),
    )
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val currentSite by viewModel.currentSite.collectAsStateWithLifecycle()
    val statuses by viewModel.statuses.collectAsStateWithLifecycle()
    val tokenRevision by viewModel.tokenRevision.collectAsStateWithLifecycle()

    val colors = AppTheme.colors
    val listState = rememberLazyListState()
    val scrolled = listState.rememberIsScrolled()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val siteStatus = currentSite?.id?.let { statuses[it] }

    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(tokenRevision) {
        viewModel.onRevisionChanged(tokenRevision)
    }

    LaunchedEffect(uiState.editRequested) {
        if (uiState.editRequested) {
            viewModel.consumeEditRequest()
            onEdit(tokenId)
        }
    }

    LaunchedEffect(uiState.deleted) {
        if (uiState.deleted) {
            val name = uiState.token?.name?.ifBlank { "令牌 #$tokenId" } ?: "令牌 #$tokenId"
            onShowMessage("已删除「$name」")
            onBack()
        }
    }

    ClipboardEffect(uiState.clipboardCopy, snackbarHostState, viewModel::clearClipboardCopy)
    MessageEffect(uiState.message, snackbarHostState, viewModel::clearMessage, viewModel::onMessageAction)

    SubPageScaffold(
        title = "令牌详情",
        modifier = modifier,
        onBack = onBack,
        scrolled = scrolled,
        snackbarHostState = snackbarHostState,
        showSnackbarHost = showSnackbarHost,
        actions = {
            if (uiState.token != null) {
                SubBarIconButton(
                    icon = Icons.Outlined.Edit,
                    contentDescription = "编辑令牌",
                    onClick = { onEdit(tokenId) },
                )
            }
        },
    ) { innerPadding ->
        RefreshableContent(
            isLoading = uiState.isLoading,
            isRefreshing = uiState.isRefreshing,
            error = uiState.error,
            isEmpty = uiState.token == null,
            onRefresh = { viewModel.load(initial = false) },
            onRetry = { viewModel.load(initial = true) },
            modifier = Modifier.padding(innerPadding),
            skeleton = { exit -> SkeletonDetail(modifier = Modifier.padding(horizontal = 16.dp), exit = exit) },
        ) {
            val enter = LocalListEnter.current
            val tk = uiState.token ?: return@RefreshableContent
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            var nowSec by remember(tk) { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
            LaunchedEffect(lifecycle, tk) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    // 相对时间按分钟刷新，最后一分钟精确等到过期时刻。
                    while (true) {
                        val nowMs = System.currentTimeMillis()
                        nowSec = nowMs / 1000L
                        val remaining = tk.expiredTime - nowSec
                        delay(if (remaining in 1L..60L) remaining * 1000L - nowMs % 1000L else 60_000L)
                    }
                }
            }
            val info = remember(tk, siteStatus, nowSec) { TokenDetailInfo.from(tk, siteStatus, nowSec) }
            val enabled = tk.isEffectivelyEnabled(nowSec)

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp + navBarBottom),
            ) {
                item(key = "header", contentType = "header") {
                    DetailHeader(
                        title = info.title,
                        status = info.status,
                        level = info.level,
                        modifier = Modifier.staggerIn(enter, 0),
                    )
                }

                if (info.alert != null) {
                    item(key = "alert_note", contentType = "note") {
                        NoteBox(
                            title = info.alert.first,
                            text = info.alert.second,
                            icon = Icons.Outlined.ErrorOutline,
                            modifier = Modifier.staggerIn(enter, 1).padding(bottom = 16.dp),
                        )
                    }
                }

                item(key = "keybox", contentType = "keybox") {
                    val fullKey = uiState.fullKey
                    val shownKey = if (uiState.isKeyRevealed && !fullKey.isNullOrBlank()) {
                        fullKey
                    } else {
                        tk.displayMaskedKey
                    }
                    SelectionContainer(modifier = Modifier.staggerIn(enter, 1)) {
                        Text(
                            text = shownKey.ifBlank { "sk-***" },
                            color = colors.ink,
                            style = KeyBoxStyle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.bg2)
                                .padding(14.dp),
                        )
                    }
                    DetailButtonRow(modifier = Modifier.staggerIn(enter, 1)) {
                        PillButton(
                            text = if (uiState.isCopyingKey) "获取中" else "复制 Key",
                            icon = Icons.Outlined.ContentCopy,
                            primary = true,
                            loading = uiState.isCopyingKey,
                            onClick = viewModel::copyKey,
                            modifier = Modifier.weight(1f),
                        )
                        PillButton(
                            text = if (uiState.isKeyRevealed) "隐藏" else "显示",
                            icon = if (uiState.isKeyRevealed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            loading = uiState.isRevealingKey,
                            onClick = viewModel::toggleRevealKey,
                            contentDescription = if (uiState.isKeyRevealed) "隐藏 Key" else "显示完整 Key",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                item(key = "details", contentType = "details") {
                    DetailKeyValueList(rows = info.rows, modifier = Modifier.staggerIn(enter, 2).padding(bottom = 28.dp))
                }

                item(key = "menu_actions", contentType = "menu") {
                    DetailMenu(modifier = Modifier.staggerIn(enter, 3)) {
                        MenuRow(
                            title = "使用日志",
                            icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                            showChevron = true,
                            onClick = { onViewLogs(tk.name) },
                        )
                        MenuRow(
                            title = if (enabled) "禁用令牌" else "启用令牌",
                            icon = Icons.Outlined.PowerSettingsNew,
                            onClick = viewModel::toggleStatus,
                            trailing = if (uiState.isToggling) {
                                {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = colors.primary,
                                    )
                                }
                            } else {
                                null
                            },
                        )
                        MenuRow(
                            title = "删除令牌",
                            icon = Icons.Outlined.Delete,
                            danger = true,
                            onClick = { showDeleteConfirm = true },
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        val name = uiState.token?.name?.ifBlank { "该令牌" } ?: "该令牌"
        ConfirmDialog(
            title = "删除令牌？",
            message = "使用「$name」的应用会立即无法调用，且不能撤销。",
            confirmText = "删除",
            danger = true,
            onConfirm = {
                showDeleteConfirm = false
                viewModel.deleteToken()
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }
}

private val KeyBoxStyle = MonoTextStyle.copy(fontSize = 13.5.sp, lineHeight = 21.sp)

/** 令牌详情页一次性算好的展示文案。 */
private class TokenDetailInfo(
    val title: String,
    val status: String,
    val level: StatusLevel,
    val alert: Pair<String, String>?,
    val rows: List<Pair<String, String>>,
) {
    companion object {
        fun from(tk: Token, siteStatus: SiteStatus?, nowSec: Long): TokenDetailInfo {
            val expired = tk.isEffectivelyExpired(nowSec)
            val exhausted = tk.isEffectivelyExhausted(nowSec)
            val level = tokenStatusLevel(tk, nowSec)
            val statusDesc = when (level) {
                StatusLevel.Good -> "可用"
                StatusLevel.Warn -> "可用 · 需要注意"
                StatusLevel.Off -> "已禁用"
                StatusLevel.Crit -> if (expired) "已过期" else "额度已耗尽"
                else -> tk.statusLabel
            }
            val alert = when {
                expired -> "令牌已过期" to "编辑令牌延长有效期或改为永不过期后，才能重新启用。"
                exhausted -> "令牌额度已耗尽" to "编辑令牌增加剩余额度或设为无限额度后，才能重新启用。"
                else -> null
            }
            val pctText = tk.usedFraction?.let { " · ${(it * 100).toInt()}%" }.orEmpty()
            val groupText = buildString {
                append(tk.group.ifBlank { "default" })
                val autos = tk.autoGroups.orEmpty()
                if (tk.group == "auto" && autos.isNotEmpty()) append("（${autos.joinToString("、")}）")
            }
            val rows = listOf(
                "剩余额度" to if (tk.unlimitedQuota) "无限" else formatQuota(tk.remainQuota.coerceAtLeast(0L), siteStatus),
                "已用" to "${formatQuota(tk.usedQuota, siteStatus)}$pctText",
                "有效期" to formatExpiryUntil(tk.expiredTime, nowSec),
                "最近使用" to if (tk.accessedTime <= 0L) "从未使用" else formatRelativeTime(tk.accessedTime, nowSec),
                "创建时间" to formatDateTime(tk.createdTime, includeYear = true),
                "分组" to groupText,
                "模型限制" to tk.modelList.joinToString("、").ifBlank { "不限" },
                "IP 白名单" to tk.allowIpList.joinToString("、").ifBlank { "不限" },
                "额度查询" to if (tk.allowUserQuotaQuery) "允许" else "禁止",
            )
            return TokenDetailInfo(
                title = tk.name.ifBlank { "未命名令牌" },
                status = "$statusDesc · 创建于 ${formatRelativeTime(tk.createdTime, nowSec)}",
                level = level,
                alert = alert,
                rows = rows,
            )
        }
    }
}
