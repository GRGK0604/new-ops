package com.newapi.ops.ui.logs

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.model.AuditResult
import com.newapi.ops.data.model.LogStat
import com.newapi.ops.data.model.LogType
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.ui.common.TimeRange
import com.newapi.ops.ui.components.FilterPillGroup
import com.newapi.ops.ui.components.RollingNumber
import com.newapi.ops.ui.components.TimeRangeStrip
import com.newapi.ops.ui.components.TimeRangeStripState
import com.newapi.ops.ui.components.rememberLastNonNull
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.SummaryLineStyle
import com.newapi.ops.util.formatCompact
import com.newapi.ops.util.formatNumber
import com.newapi.ops.util.formatQuota

@Composable
internal fun LogFilterStrip(
    state: LogsState,
    rangeStrip: TimeRangeStripState,
    onSelectRange: (TimeRange) -> Unit,
    onPickPrimaryType: (LogType) -> Unit,
    onPickAudit: () -> Unit,
) {
    // 「全部 / 消费 / 错误」对应普通日志的 type；最后一项「管理」改看审计日志。
    val primaryTypeLabels = remember { LogType.PrimaryOptions.map { it.label } + AUDIT_OPTION_LABEL }
    val selectedPrimaryIdx = if (state.auditMode) LogType.PrimaryOptions.size else LogType.PrimaryOptions.indexOf(state.logType)

    // 与下方统计行同时出现：列表内容（含「暂无匹配」+ 统计）显示出来时才有条数，骨架屏 / 整页错误时不显示。
    val paging = state.paging
    val hasSummary = when {
        state.showingAudit -> state.auditFailureCount != null
        state.showingLegacyManage -> true
        else -> state.stat != null || state.errorCount == null
    }
    val countVisible = !paging.isLoading &&
        !(paging.error != null && state.isListEmpty) &&
        (!state.isListEmpty || hasSummary)

    TimeRangeStrip(
        state = rangeStrip,
        selected = state.timeRange,
        collapsedLabel = state.rangeChipLabel,
        isActive = state.isNonDefaultRange,
        onSelect = onSelectRange,
        restContent = {
            FilterPillGroup(
                options = primaryTypeLabels,
                selectedIndex = selectedPrimaryIdx,
                onSelect = { idx ->
                    if (idx >= LogType.PrimaryOptions.size) onPickAudit() else onPickPrimaryType(LogType.PrimaryOptions[idx])
                },
            )
        },
        trailingContent = {
            LogTotalCount(
                totalCount = paging.totalCount,
                visible = countVisible,
                unitLabel = when {
                    state.showingAudit -> "条审计记录"
                    state.showingLegacyManage -> "条管理记录"
                    else -> "条日志"
                },
            )
        },
    )
}

/** 筛选条最右端的结果条数，变化时逐位滚动；出现 / 消失时淡入淡出并平滑让出宽度。 */
@Composable
private fun LogTotalCount(totalCount: Long, visible: Boolean, unitLabel: String) {
    val colors = AppTheme.colors
    val countText = remember(totalCount) { formatNumber(totalCount) }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(Motion.fadeInAfterExit()) + expandHorizontally(Motion.moveTween(), expandFrom = Alignment.End),
        exit = fadeOut(Motion.fadeOutFast()) + shrinkHorizontally(Motion.moveTween(), shrinkTowards = Alignment.End),
    ) {
        Row(
            modifier = Modifier.clearAndSetSemantics { contentDescription = "共 $countText $unitLabel" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RollingNumber(text = countText, style = SummaryStrongStyle, color = colors.ink)
            Text(text = " 条", color = colors.ink2, maxLines = 1, style = SummaryLineStyle)
        }
    }
}

private const val AUDIT_OPTION_LABEL = "管理"

private val SummaryStrongStyle = SummaryLineStyle.copy(fontWeight = FontWeight.SemiBold)
private val SummaryLiveValueStyle = SummaryLineStyle.copy(fontWeight = FontWeight.Medium)

/**
 * 统计行（条数在筛选条最右端，见 [LogTotalCount]）：左侧是所选时间范围（及筛选）下的消耗 / 错误合计；
 * 右侧靠右是最近 60 秒的实时 RPM / TPM，只在拿到服务端真实统计时出现（Request ID 搜索的本地兜底没有这两个值）。
 * 两段左右分开、实时段用更浅的 ink3，避免把实时速率读成区间合计；读屏文本仍说明它是近 60 秒的值。
 */
@Composable
internal fun LogStatSummaryBar(
    stat: LogStat?,
    errorCount: Long?,
    liveRate: LiveRate?,
    siteStatus: SiteStatus?,
    matchHint: String?,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    // 匹配方式段淡出期间仍显示最后一个值。
    val quotaText = remember(stat?.quota, siteStatus) { stat?.let { formatQuota(it.quota, siteStatus) } ?: "—" }
    val errText = remember(errorCount) {
        when (errorCount) {
            null -> "未知"
            0L -> null
            else -> formatNumber(errorCount)
        }
    }
    val errColor = if (errorCount == null) colors.ink2 else colors.crit
    // 错误段淡出期间仍显示最后一个值。
    // 实时段收起期间仍显示最后一组值。
    val shownRate = rememberLastNonNull(liveRate)
    val rpmText = remember(shownRate?.rpm) { formatNumber(shownRate?.rpm ?: 0L) }
    val tpmText = remember(shownRate?.tpm) { formatCompact(shownRate?.tpm ?: 0L) }
    val accessibilityText = rememberStatDescription(quotaText, errorCount, errText, matchHint, liveRate, rpmText, tpmText)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 28.dp)
            .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 6.dp)
            .clearAndSetSemantics {
                contentDescription = accessibilityText
            },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 合计段先让实时段量好宽度，再用剩下的空间：放得下时消耗、错误数逐位滚动，错误 / 匹配方式段出现消失时淡入淡出
        // 并平滑展开宽度；放不下（按最终文字判断）改用静态单行文字，末尾省略号，不滚动。
        RollingOrEllipsized(
            modifier = Modifier.weight(1f, fill = false),
            rolling = {
                RollingLogSummary(quotaText, errText, errColor, matchHint)
            },
            static = {
                StaticLogSummary(quotaText, errText, errColor, matchHint)
            },
        )

        // 实时段：靠右，数值逐位滚动；整段用更浅的 ink3，层级低于左侧合计。出现 / 消失时淡入淡出并从右侧展开 / 收起宽度，
        // 左侧合计随之平滑让出 / 收回空间。左侧 12dp 的间距跟着它一起收起。
        AnimatedVisibility(
            visible = liveRate != null,
            enter = fadeIn(Motion.fadeInAfterExit()) + expandHorizontally(Motion.moveTween(), expandFrom = Alignment.End),
            exit = fadeOut(Motion.fadeOutFast()) + shrinkHorizontally(Motion.moveTween(), shrinkTowards = Alignment.End),
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "RPM ", color = colors.ink3, maxLines = 1, style = SummaryLineStyle)
                RollingNumber(text = rpmText, style = SummaryLiveValueStyle, color = colors.ink2)
                Text(text = " · TPM ", color = colors.ink3, maxLines = 1, style = SummaryLineStyle)
                RollingNumber(text = tpmText, style = SummaryLiveValueStyle, color = colors.ink2)
            }
        }
    }
}

/**
 * 「管理」下的统计行：不显示消耗与 RPM / TPM（它们只对消费日志有意义），改为当前查询下成功 / 失败条数，
 * 失败数大于 0 时用 crit。管理员没有全站审计权限而退回本人记录时，追加「仅显示我的记录」。
 */
@Composable
internal fun AuditSummaryBar(
    total: Long,
    failureCount: Long?,
    result: AuditResult,
    selfOnly: Boolean,
    matchHint: String?,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val failures = failureCount?.coerceIn(0L, total)
    val successText = remember(total, failures) { failures?.let { formatNumber(total - it) } ?: "—" }
    val failureText = remember(failures) { failures?.let { formatNumber(it) } ?: "—" }
    val showSuccess = result != AuditResult.Failure
    val showFailure = result != AuditResult.Success
    val failureColor = if ((failures ?: 0L) > 0L) colors.crit else colors.ink
    val notes = remember(selfOnly, matchHint) {
        listOfNotNull(if (selfOnly) "仅显示我的记录" else null, matchHint)
    }
    val accessibilityText = remember(showSuccess, showFailure, successText, failureText, notes) {
        buildList {
            if (showSuccess) add("成功 $successText 条")
            if (showFailure) add("失败 $failureText 条")
            addAll(notes)
        }.joinToString("，")
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 28.dp)
            .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 6.dp)
            .clearAndSetSemantics { contentDescription = accessibilityText },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RollingOrEllipsized(
            rolling = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showSuccess) {
                        Text(text = "成功 ", color = colors.ink2, maxLines = 1, style = SummaryLineStyle)
                        RollingNumber(text = successText, style = SummaryStrongStyle, color = colors.ink)
                    }
                    if (showSuccess && showFailure) {
                        Text(text = " · ", color = colors.ink2, maxLines = 1, style = SummaryLineStyle)
                    }
                    if (showFailure) {
                        Text(text = "失败 ", color = colors.ink2, maxLines = 1, style = SummaryLineStyle)
                        RollingNumber(text = failureText, style = SummaryStrongStyle, color = failureColor)
                    }
                    notes.forEach { note ->
                        Text(text = " · $note", color = colors.ink3, maxLines = 1, style = SummaryLineStyle)
                    }
                }
            },
            static = {
                val summary = remember(showSuccess, showFailure, successText, failureText, failureColor, notes, colors) {
                    buildAnnotatedString {
                        if (showSuccess) {
                            append("成功 ")
                            withStyle(SpanStyle(color = colors.ink, fontWeight = FontWeight.SemiBold)) { append(successText) }
                        }
                        if (showSuccess && showFailure) append(" · ")
                        if (showFailure) {
                            append("失败 ")
                            withStyle(SpanStyle(color = failureColor, fontWeight = FontWeight.SemiBold)) { append(failureText) }
                        }
                        notes.forEach { note -> withStyle(SpanStyle(color = colors.ink3)) { append(" · $note") } }
                    }
                }
                Text(text = summary, color = colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, style = SummaryLineStyle)
            },
        )
    }
}

/**
 * 旧版服务端「管理」（普通日志 `type = 3`，登录 `type = 7`）的统计行：这类记录没有消耗，RPM / TPM 与它无关，
 * 这些数字一概不显示；只说明这是旧版服务端日志里的哪类记录（所以没有结果筛选），有搜索时追加匹配方式。
 * 条数在筛选条最右端。
 */
@Composable
internal fun LegacyManageSummaryBar(
    login: Boolean,
    matchHint: String?,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val text = remember(login, matchHint) {
        listOfNotNull(if (login) LEGACY_LOGIN_NOTE else LEGACY_MANAGE_NOTE, matchHint).joinToString(" · ")
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 28.dp)
            .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 6.dp)
            .clearAndSetSemantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = text, color = colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis, style = SummaryLineStyle)
    }
}

private const val LEGACY_MANAGE_NOTE = "旧版服务端 · 管理与安全操作记录"
private const val LEGACY_LOGIN_NOTE = "旧版服务端 · 登录记录"

/** 按 [static] 的完整宽度判断：放得下就显示可滚动数字的 [rolling]，放不下改用末尾省略的 [static]。 */
@Composable
private fun RollingOrEllipsized(
    rolling: @Composable () -> Unit,
    static: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        content = {
            rolling()
            static()
        },
        modifier = modifier.clipToBounds(),
    ) { measurables, constraints ->
        val (rollingMeasurable, staticMeasurable) = measurables
        val loose = constraints.copy(minWidth = 0)
        if (staticMeasurable.maxIntrinsicWidth(Constraints.Infinity) <= constraints.maxWidth) {
            val row = rollingMeasurable.measure(loose.copy(maxWidth = Constraints.Infinity))
            layout(minOf(row.width, constraints.maxWidth), row.height) { row.place(0, 0) }
        } else {
            val text = staticMeasurable.measure(loose)
            layout(text.width, text.height) { text.place(0, 0) }
        }
    }
}

@Composable
private fun rememberStatDescription(
    quotaText: String,
    errorCount: Long?,
    errText: String?,
    matchHint: String?,
    liveRate: LiveRate?,
    rpmText: String,
    tpmText: String,
): String {
    return remember(quotaText, errorCount, errText, matchHint, liveRate, rpmText, tpmText) {
        buildString {
            append("消耗 ")
            append(quotaText)
            if (errorCount == null) {
                append("，错误统计暂不可用")
            } else if (errText != null) {
                append("，错误 ")
                append(errText)
                append(" 条")
            }
            if (matchHint != null) {
                append("，")
                append(matchHint)
            }
            if (liveRate != null) {
                append("。实时速率，近 60 秒：RPM ")
                append(rpmText)
                append("，TPM ")
                append(tpmText)
            }
        }
    }
}

@Composable
private fun RollingLogSummary(quotaText: String, errText: String?, errColor: Color, matchHint: String?) {
    val colors = AppTheme.colors
    val lastMatchHint = rememberLastNonNull(matchHint).orEmpty()
    val lastErrText = rememberLastNonNull(errText).orEmpty()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = "消耗 ", color = colors.ink2, maxLines = 1, style = SummaryLineStyle)
        RollingNumber(text = quotaText, style = SummaryStrongStyle, color = colors.ink)
        AnimatedVisibility(
            visible = errText != null,
            enter = fadeIn(Motion.fadeInAfterExit()) + expandHorizontally(Motion.moveTween(), expandFrom = Alignment.Start),
            exit = fadeOut(Motion.fadeOutFast()) + shrinkHorizontally(Motion.moveTween(), shrinkTowards = Alignment.Start),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = " · 错误 ", color = colors.ink2, maxLines = 1, style = SummaryLineStyle)
                RollingNumber(text = lastErrText, style = SummaryStrongStyle, color = errColor)
            }
        }
        AnimatedVisibility(
            visible = matchHint != null,
            enter = fadeIn(Motion.fadeInAfterExit()) + expandHorizontally(Motion.moveTween(), expandFrom = Alignment.Start),
            exit = fadeOut(Motion.fadeOutFast()) + shrinkHorizontally(Motion.moveTween(), shrinkTowards = Alignment.Start),
        ) {
            AnimatedContent(
                targetState = lastMatchHint,
                transitionSpec = { Motion.contentSwap() },
                label = "log_match_hint",
            ) { hint ->
                Text(text = " · $hint", color = colors.ink3, maxLines = 1, style = SummaryLineStyle)
            }
        }
    }
}

@Composable
private fun StaticLogSummary(quotaText: String, errText: String?, errColor: Color, matchHint: String?) {
    val colors = AppTheme.colors
    val summary = remember(quotaText, errText, errColor, matchHint, colors) {
        buildAnnotatedString {
            append("消耗 ")
            withStyle(SpanStyle(color = colors.ink, fontWeight = FontWeight.SemiBold)) { append(quotaText) }
            if (errText != null) {
                append(" · 错误 ")
                withStyle(SpanStyle(color = errColor, fontWeight = FontWeight.SemiBold)) { append(errText) }
            }
            if (matchHint != null) {
                withStyle(SpanStyle(color = colors.ink3)) { append(" · $matchHint") }
            }
        }
    }
    Text(text = summary, color = colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, style = SummaryLineStyle)
}
