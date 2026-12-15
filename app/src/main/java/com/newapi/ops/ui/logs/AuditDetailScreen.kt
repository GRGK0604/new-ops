package com.newapi.ops.ui.logs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newapi.ops.AppContainer
import com.newapi.ops.data.model.AuditLogEntry
import com.newapi.ops.data.model.Site
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.components.DetailCaption
import com.newapi.ops.ui.components.DetailKeyValueList
import com.newapi.ops.ui.components.DetailMenu
import com.newapi.ops.ui.components.EmptyState
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.NoteBox
import com.newapi.ops.ui.components.StatusDot
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.components.rememberIsScrolled
import com.newapi.ops.ui.components.showCopiedMessage
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.DetailKeyStyle
import com.newapi.ops.ui.theme.DetailStatusStyle
import com.newapi.ops.ui.theme.DetailTitleStyle
import com.newapi.ops.ui.theme.MonoTextStyle
import com.newapi.ops.util.copyToClipboard
import com.newapi.ops.util.formatDateTimeSeconds
import kotlinx.coroutines.launch

/**
 * 审计日志详情：标题区是「做了什么」+ 结果 · 时间；下面依次是补充说明、操作信息（操作者、角色、对象、认证方式、
 * 其余参数）、请求信息（方法与路由、HTTP 状态、IP；Request ID / 令牌标识 / 客户端可点按复制）和附加信息。
 */
@Composable
fun AuditDetailScreen(
    container: AppContainer,
    site: Site,
    entry: AuditLogEntry?,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onOpenChannel: (Long) -> Unit,
    modifier: Modifier = Modifier,
    showSnackbarHost: Boolean = true,
) {
    val statuses by container.statuses.collectAsStateWithLifecycle()
    val colors = AppTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val scrolled = listState.rememberIsScrolled()
    val siteStatus = statuses[site.id]

    fun copyValue(label: String, value: String) {
        copyToClipboard(context, label, value)
        scope.launch { snackbarHostState.showCopiedMessage("已复制 $label") }
    }

    SubPageScaffold(
        title = "审计详情",
        modifier = modifier,
        onBack = onBack,
        scrolled = scrolled,
        snackbarHostState = snackbarHostState,
        showSnackbarHost = showSnackbarHost,
    ) { innerPadding ->
        val log = entry
        if (log == null) {
            EmptyState(
                title = "记录已失效",
                description = "这条审计记录已不在当前列表的缓存中，请返回列表重新打开",
                actionLabel = "返回列表",
                onAction = onBack,
                modifier = Modifier.padding(innerPadding),
            )
            return@SubPageScaffold
        }

        val presentation = remember(log, siteStatus) { AuditFormat.present(log, siteStatus) }
        val statusText = if (log.success) "成功" else "失败"
        val subtitle = remember(log.createdAt, statusText) { "$statusText · ${formatDateTimeSeconds(log.createdAt)}" }
        val copyables = remember(log) {
            buildList {
                if (log.requestId.isNotBlank()) add(CopyableValue("Request ID", log.requestId, mono = true))
                if (log.tokenRef.isNotBlank()) add(CopyableValue("令牌标识", log.tokenRef, mono = true))
                if (log.userAgent.isNotBlank()) add(CopyableValue("客户端", log.userAgent, mono = false))
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            item(key = "header", contentType = "header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 24.dp)
                        .clearAndSetSemantics {
                            contentDescription = listOf(presentation.summary, presentation.categoryLabel, subtitle).joinToString("，")
                        },
                ) {
                    Text(text = presentation.summary, color = colors.ink, style = DetailTitleStyle)
                    Row(
                        modifier = Modifier.padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusDot(level = if (log.success) StatusLevel.Good else StatusLevel.Crit)
                        Text(
                            text = "$subtitle · ${presentation.categoryLabel}",
                            color = if (log.success) colors.ink2 else colors.crit,
                            style = DetailStatusStyle,
                        )
                    }
                }
            }

            presentation.description?.let { description ->
                item(key = "description", contentType = "note") {
                    SelectionContainer {
                        NoteBox(
                            text = description,
                            icon = if (log.success) Icons.Outlined.Info else Icons.Outlined.ErrorOutline,
                            critical = !log.success,
                            modifier = Modifier.padding(bottom = 16.dp),
                        )
                    }
                }
            }

            if (presentation.operationRows.isNotEmpty()) {
                item(key = "operation", contentType = "details") {
                    DetailCaption("操作")
                    DetailKeyValueList(rows = presentation.operationRows, modifier = Modifier.padding(bottom = 28.dp))
                }
            }

            if (presentation.requestRows.isNotEmpty() || copyables.isNotEmpty()) {
                item(key = "request", contentType = "details") {
                    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 28.dp)) {
                        DetailCaption("请求")
                        DetailKeyValueList(rows = presentation.requestRows)
                        copyables.forEach { value ->
                            CopyableRow(value = value, onCopy = { copyValue(value.label, value.value) })
                        }
                    }
                }
            }

            if (presentation.extraRows.isNotEmpty()) {
                item(key = "extra", contentType = "details") {
                    DetailCaption("附加信息")
                    DetailKeyValueList(rows = presentation.extraRows, modifier = Modifier.padding(bottom = 28.dp))
                }
            }

            val channelId = presentation.channelId
            if (site.isAdmin && channelId != null && channelId > 0L && log.category == "operation") {
                item(key = "channel_link", contentType = "channel") {
                    DetailMenu {
                        MenuRow(
                            title = "查看渠道 #$channelId",
                            subtitle = "这次操作的渠道",
                            icon = Icons.Outlined.Dns,
                            showChevron = true,
                            onClick = { onOpenChannel(channelId) },
                        )
                    }
                }
            }

            item(key = "bottom_pad", contentType = "spacer") {
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}

private data class CopyableValue(val label: String, val value: String, val mono: Boolean)

private val CopyValueMonoStyle = MonoTextStyle.copy(fontSize = 12.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
private val CopyValueStyle = DetailKeyStyle.copy(fontSize = 13.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)

/** 标签在上、值整行显示（可换行），整行点按复制；用于 Request ID、令牌标识和较长的 User-Agent。 */
@Composable
private fun CopyableRow(value: CopyableValue, onCopy: () -> Unit) {
    val colors = AppTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 40.dp)
            .clickable(onClick = onCopy)
            .clearAndSetSemantics {
                contentDescription = "${value.label}：${value.value}，点按复制"
                role = Role.Button
                onClick { onCopy(); true }
            }
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text = value.label, color = colors.ink3, style = DetailKeyStyle, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = value.value,
                color = colors.ink,
                style = if (value.mono) CopyValueMonoStyle else CopyValueStyle,
                textAlign = TextAlign.Start,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = null,
                tint = colors.ink3,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
