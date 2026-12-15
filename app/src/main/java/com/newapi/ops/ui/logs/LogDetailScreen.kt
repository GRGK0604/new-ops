package com.newapi.ops.ui.logs

import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import com.newapi.ops.ui.components.DetailCaption
import com.newapi.ops.ui.components.DetailMenu
import com.newapi.ops.ui.components.NoteBox
import com.newapi.ops.ui.theme.DetailKeyStyle
import com.newapi.ops.ui.theme.DetailStatusStyle
import com.newapi.ops.ui.theme.DetailTitleStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newapi.ops.AppContainer
import com.newapi.ops.data.model.LogEntry
import com.newapi.ops.data.model.Site
import com.newapi.ops.data.model.LogType
import com.newapi.ops.ui.components.DetailKeyValueList
import com.newapi.ops.ui.components.EmptyState
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.StatusDot
import com.newapi.ops.ui.components.SubPageScaffold
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.components.rememberIsScrolled
import com.newapi.ops.ui.components.showCopiedMessage
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.MonoTextStyle
import com.newapi.ops.ui.theme.tabular
import com.newapi.ops.util.copyToClipboard
import com.newapi.ops.util.formatDateTimeSeconds
import com.newapi.ops.util.formatLogQuota
import com.newapi.ops.util.formatNumber
import kotlinx.coroutines.launch

@Composable
fun LogDetailScreen(
    container: AppContainer,
    site: Site,
    entry: LogEntry?,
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
    // 用所在外壳的站点，而不是全局 currentSite：切换站点时旧外壳淡出期间内容保持不变。
    val siteStatus = statuses[site.id]
    val isAdmin = site.isAdmin

    fun copyValue(label: String, value: String) {
        copyToClipboard(context, label, value)
        scope.launch { snackbarHostState.showCopiedMessage("已复制 $label") }
    }

    SubPageScaffold(
        title = "日志详情",
        modifier = modifier,
        onBack = onBack,
        scrolled = scrolled,
        snackbarHostState = snackbarHostState,
        showSnackbarHost = showSnackbarHost,
    ) { innerPadding ->
        val log = entry
        if (log == null) {
            // 详情只靠日志列表在本进程里的临时索引反查；进程被回收后恢复、或列表已刷新时索引不在了。
            EmptyState(
                title = "记录已失效",
                description = "这条日志已不在当前列表的缓存中，请返回列表重新打开",
                actionLabel = "返回列表",
                onAction = onBack,
                modifier = Modifier.padding(innerPadding),
            )
            return@SubPageScaffold
        }

        val other = remember(log.other) { log.parsedOther }
        // 管理 / 登录记录：标题写做了什么，没有消耗可看，操作者与对象放进来源信息（见 [ManageLogFormat]）。
        val manage = remember(log, isAdmin, siteStatus) { ManageLogFormat.present(log, isAdmin, siteStatus) }
        val headerTitle = manage?.title ?: log.modelName.ifBlank { log.typeLabel }
        val noteText = if (manage != null) manage.note else log.content.takeIf { it.isNotBlank() }
        val statusLevel = when (log.type) {
            LogType.Error.code -> StatusLevel.Crit
            LogType.Consume.code -> StatusLevel.Good
            LogType.Topup.code, LogType.Refund.code -> StatusLevel.Warn
            else -> StatusLevel.Off
        }

        val stateLabel = when {
            log.isError -> "请求失败"
            log.isConsume -> "消费成功"
            else -> log.typeLabel
        }
        val subtitle = remember(log.createdAt, stateLabel) { "$stateLabel · ${formatDateTimeSeconds(log.createdAt)}" }
        val usageRows = remember(log, other, siteStatus, manage) {
            if (manage != null) return@remember emptyList<Pair<String, String>>()
            buildList {
                add("消耗" to if (log.isError) "未扣费" else formatLogQuota(log.quota, siteStatus, highPrecision = true))
                if (log.isConsume || log.promptTokens > 0L || log.completionTokens > 0L) {
                    add("输入 / 输出" to "${formatNumber(log.promptTokens)} / ${formatNumber(log.completionTokens)}")
                }
                val cacheRead = other.cacheTokens ?: 0L
                if (cacheRead > 0L) add("缓存读取" to formatNumber(cacheRead))
                val cacheCreate = other.cacheCreationTokens ?: 0L
                if (cacheCreate > 0L) add("缓存写入" to formatNumber(cacheCreate))
                if (log.isConsume || log.useTime > 0) add("总耗时" to LogDetailFormat.formatUseTime(log.useTime))
                LogDetailFormat.formatFirstResponse(other.frt)?.let { add("首字时间" to it) }
            }
        }
        val pricingRows = remember(other) { LogDetailFormat.pricingRows(other) }
        val streamLabel = LogDetailFormat.streamLabel(log)
        val idRows = remember(log.requestId, log.upstreamRequestId) {
            buildList {
                if (log.requestId.isNotBlank()) add(CopyableId("请求 ID", "Request ID", log.requestId))
                if (log.upstreamRequestId.isNotBlank()) add(CopyableId("上游请求 ID", "上游 Request ID", log.upstreamRequestId))
            }
        }
        val metaRows = remember(log, isAdmin, manage) {
            buildList {
                manage?.let { addAll(it.detailRows) }
                if (log.tokenName.isNotBlank()) add("令牌" to log.tokenName)
                if (log.group.isNotBlank()) add("分组" to log.group)
                if (manage == null && isAdmin && log.username.isNotBlank()) add("用户" to log.username)
                if (log.ip.isNotBlank()) add("来源 IP" to log.ip)
            }
        }

        // 原型日志详情：`.d-head` + 两组无卡片的 `.dl`，底部是裸排的渠道菜单行。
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
                            contentDescription = listOfNotNull(headerTitle, streamLabel, subtitle)
                                .joinToString("，")
                        },
                ) {
                    // 流式标记放在模型名这一行的右端，与首行基线对齐；模型名过长换行时标记仍贴着第一行。
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = headerTitle,
                            color = colors.ink,
                            style = if (log.modelName.isNotBlank()) LogTitleMonoStyle else DetailTitleStyle,
                            modifier = Modifier.weight(1f).alignByBaseline(),
                        )
                        if (streamLabel != null) {
                            StreamTag(text = streamLabel, modifier = Modifier.alignByBaseline())
                        }
                    }
                    Row(
                        modifier = Modifier.padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusDot(level = statusLevel)
                        Text(text = subtitle, color = colors.ink2, style = DetailStatusStyle)
                    }
                }
            }

            if (noteText != null) {
                item(key = "content_box", contentType = "note") {
                    SelectionContainer {
                        NoteBox(
                            text = noteText,
                            icon = if (log.isError) Icons.Outlined.ErrorOutline else Icons.Outlined.Info,
                            critical = log.isError,
                            modifier = Modifier.padding(bottom = 16.dp),
                        )
                    }
                }
            }

            if (usageRows.isNotEmpty()) {
                item(key = "usage_metrics", contentType = "details") {
                    DetailKeyValueList(rows = usageRows, modifier = Modifier.padding(bottom = 28.dp))
                }
            }

            if (pricingRows.isNotEmpty()) {
                item(key = "other_pricing", contentType = "pricing") {
                    DetailCaption("价格与路由")
                    DetailKeyValueList(rows = pricingRows, modifier = Modifier.padding(bottom = 28.dp))
                }
            }

            item(key = "source_info", contentType = "source") {
                Column(modifier = Modifier.fillMaxWidth().padding(bottom = 28.dp)) {
                    DetailKeyValueList(rows = metaRows)
                    if (idRows.isNotEmpty()) {
                        CopyableIdRows(ids = idRows, onCopy = { copyValue(it.copyLabel, it.value) })
                    }
                }
            }

            if (isAdmin && log.channel > 0L) {
                item(key = "channel_link", contentType = "channel") {
                    DetailMenu {
                        MenuRow(
                            title = log.channelName.ifBlank { "渠道 #${log.channel}" },
                            subtitle = "处理这次请求的渠道 · #${log.channel}",
                            icon = Icons.Outlined.Dns,
                            showChevron = true,
                            onClick = { onOpenChannel(log.channel) },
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

private val LogTitleMonoStyle = MonoTextStyle.copy(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold)
private val RequestIdStyle = MonoTextStyle.copy(fontSize = 12.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)

private val StreamTagStyle = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)

/** 模型名右侧的「流式 / 非流」小标记：与 `.tag` 同一套 bg-2 底、6dp 圆角，字更小、颜色更淡，不和模型名抢视线。 */
@Composable
private fun StreamTag(text: String, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(colors.bg2)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, color = colors.ink3, style = StreamTagStyle, maxLines = 1)
    }
}

private data class CopyableId(val label: String, val copyLabel: String, val value: String)

private const val IdMinFontScale = 0.88f
private val IdRowHorizontalPadding = 4.dp
private val IdGap = 16.dp
private val IdIconGap = 8.dp
private val IdIconSize = 16.dp

/**
 * 请求 ID / 上游请求 ID。按可用宽度在三种版式里挑一种，几行 ID 共用同一个决定，保证上下对齐一致：
 * 1. 与 `.dl` 同版式（标签左、值右），值放得下就原样一行；放不下但缩到 [IdMinFontScale] 以内能放下就等比缩小；
 * 2. 否则改成标签在上、值独占一整行，同样允许小幅缩小；
 * 3. 仍放不下时按字符数均匀断成几行，不出现末行只剩几个字符的情况。
 * 整行点按复制。
 */
@Composable
private fun CopyableIdRows(
    ids: List<CopyableId>,
    onCopy: (CopyableId) -> Unit,
) {
    val colors = AppTheme.colors
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val totalPx = constraints.maxWidth.toFloat()
        val layout = remember(ids, totalPx, density) {
            with(density) {
                val pad = (IdRowHorizontalPadding * 2).toPx()
                val iconRoom = (IdIconGap + IdIconSize).toPx()
                val valueWidths = ids.map { measurer.measure(it.value, RequestIdStyle, softWrap = false, maxLines = 1).size.width.toFloat() }
                val labelWidths = ids.map { measurer.measure(it.label, DetailKeyStyle, softWrap = false, maxLines = 1).size.width.toFloat() }
                val inlineScales = ids.indices.map { i ->
                    val avail = totalPx - pad - labelWidths[i] - IdGap.toPx() - iconRoom
                    fitScale(valueWidths[i], avail)
                }
                if (inlineScales.all { it >= IdMinFontScale }) {
                    IdLayout(stacked = false, scales = inlineScales, lines = ids.map { 1 })
                } else {
                    val avail = totalPx - pad - iconRoom
                    val scales = valueWidths.map { w -> fitScale(w, avail).coerceAtLeast(IdMinFontScale) }
                    // 按字符均分后各段宽度会因取整多出一个字符，留 3% 余量。
                    val lines = valueWidths.mapIndexed { i, w -> LogDetailFormat.linesNeeded(w * scales[i] * 1.03f, avail) }
                    IdLayout(stacked = true, scales = scales, lines = lines)
                }
            }
        }
        Column(modifier = Modifier.fillMaxWidth()) {
            ids.forEachIndexed { i, id ->
                val style = if (layout.scales[i] >= 1f) {
                    RequestIdStyle
                } else {
                    RequestIdStyle.copy(fontSize = RequestIdStyle.fontSize * layout.scales[i])
                }
                val text = if (layout.lines[i] > 1) {
                    LogDetailFormat.balancedChunks(id.value, layout.lines[i]).joinToString("\n")
                } else {
                    id.value
                }
                val rowModifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 40.dp)
                    .clickable(onClick = { onCopy(id) })
                    .clearAndSetSemantics {
                        contentDescription = "${id.label}：${id.value}，点按复制"
                        role = Role.Button
                        onClick { onCopy(id); true }
                    }
                    .padding(horizontal = IdRowHorizontalPadding, vertical = 10.dp)
                if (layout.stacked) {
                    Column(modifier = rowModifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(text = id.label, color = colors.ink3, style = DetailKeyStyle, maxLines = 1)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = text,
                                color = colors.ink,
                                style = style,
                                softWrap = false,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(IdIconGap))
                            CopyIcon()
                        }
                    }
                } else {
                    Row(
                        modifier = rowModifier,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = id.label, color = colors.ink3, style = DetailKeyStyle, maxLines = 1)
                        Spacer(Modifier.width(IdGap))
                        Text(
                            text = text,
                            color = colors.ink,
                            style = style,
                            textAlign = TextAlign.End,
                            softWrap = false,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(IdIconGap))
                        CopyIcon()
                    }
                }
            }
        }
    }
}

/** 放得下返回 1；放不下按比例缩小，并留 2% 余量防止像素取整后被裁掉末尾字符。 */
private fun fitScale(width: Float, avail: Float): Float =
    if (width <= avail) 1f else (avail * 0.98f / width).coerceAtLeast(0f)

private data class IdLayout(val stacked: Boolean, val scales: List<Float>, val lines: List<Int>)

@Composable
private fun CopyIcon() {
    Icon(
        imageVector = Icons.Outlined.ContentCopy,
        contentDescription = null,
        tint = AppTheme.colors.ink3,
        modifier = Modifier.size(IdIconSize),
    )
}
