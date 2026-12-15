package com.newapi.ops.ui.logs

import com.newapi.ops.data.model.LogEntry
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.util.formatClockSeconds
import com.newapi.ops.util.formatCompactTokens
import com.newapi.ops.util.formatLogQuota
import com.newapi.ops.util.formatQuota
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

data class LogListItem(
    val uniqueKey: String,
    val entry: LogEntry,
    val cacheTokens: Long = 0L,
    val titleText: String = "",
    /** 渠道名；没有名字时为 `#ID`；普通用户为空。 */
    val channelText: String = "",
    val subtitleText: String = "",
    val promptTokensText: String = "",
    val completionTokensText: String = "",
    val cacheTokensText: String = "",
    val primaryValueText: String = "",
    val clockText: String = "",
    val accessibilityText: String = "",
)

data class LogDaySection(
    val key: String,
    val title: String,
    val items: List<LogListItem>,
    val sectionQuota: Long,
    val rightSummaryText: String = "",
    val accessibilityText: String = "",
)

/**
 * 原始日志条目与稳定的行标识（[uniqueKey]）、预解析的 [cacheTokens] 绑定在一起，
 * 站点显示配置变化时只需从同一份快照重新格式化，不再重复解析 `other` JSON 或重分配行键。
 */
data class IndexedLogEntry(
    val uniqueKey: String,
    val entry: LogEntry,
    val cacheTokens: Long,
)

/**
 * 日志分页的唯一原始数据源：包含递增的 [version]、条目列表以及详情查找索引 [entryByKey]。
 * 展示分段（[LogDaySection]）由它和站点显示配置共同投影得出，并校验版本后提交。
 */
data class RawLogSnapshot(
    val version: Long = 0L,
    val isAdmin: Boolean = false,
    val entries: List<IndexedLogEntry> = emptyList(),
    val entryByKey: Map<String, LogEntry> = emptyMap(),
) {
    val isEmpty: Boolean
        get() = entries.isEmpty()

    val isNotEmpty: Boolean
        get() = entries.isNotEmpty()
}

data class IndexedBatch(
    val entries: List<IndexedLogEntry>,
    val entryByKey: Map<String, LogEntry>,
    val nextSeq: Long,
)

/**
 * 日志分段与行的纯展示投影器。
 * 支持从原始快照全量构建（站点显示配置变化或首屏加载）以及增量追加（下一页加载）。
 */
object LogSectionPresenter {

    fun indexBatch(
        incoming: List<LogEntry>,
        startSeq: Long,
    ): IndexedBatch {
        if (incoming.isEmpty()) {
            return IndexedBatch(emptyList(), emptyMap(), startSeq)
        }
        val indexed = ArrayList<IndexedLogEntry>(incoming.size)
        val byKey = HashMap<String, LogEntry>(incoming.size * 2)
        var seq = startSeq
        for (entry in incoming) {
            val uKey = "${entry.id}_${seq++}"
            val cacheTokens = if (entry.isConsume) entry.parsedOther.cacheTokens ?: 0L else 0L
            indexed.add(IndexedLogEntry(uniqueKey = uKey, entry = entry, cacheTokens = cacheTokens))
            byKey[uKey] = entry
        }
        return IndexedBatch(entries = indexed, entryByKey = byKey, nextSeq = seq)
    }

    fun presentAll(
        snapshot: RawLogSnapshot,
        siteStatus: SiteStatus?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<LogDaySection> = mergeIndexed(
        existing = emptyList(),
        incoming = snapshot.entries,
        isAdmin = snapshot.isAdmin,
        siteStatus = siteStatus,
        zone = zone,
    )

    fun mergeIndexed(
        existing: List<LogDaySection>,
        incoming: List<IndexedLogEntry>,
        isAdmin: Boolean,
        siteStatus: SiteStatus?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<LogDaySection> {
        if (incoming.isEmpty()) return existing

        val result = existing.toMutableList()
        val keyToIndex = HashMap<String, Int>(existing.size * 2)
        existing.forEachIndexed { i, sec -> keyToIndex[sec.key] = i }

        val appendedByHour = LinkedHashMap<String, MutableList<LogListItem>>()
        val hourTitles = HashMap<String, String>()

        for (indexed in incoming) {
            val entry = indexed.entry
            val zdt = Instant.ofEpochSecond(entry.createdAt).atZone(zone)
            val hourStartSec = zdt.truncatedTo(ChronoUnit.HOURS).toEpochSecond()
            val hourKey = "h_$hourStartSec"
            val item = buildLogListItem(
                uniqueKey = indexed.uniqueKey,
                entry = entry,
                cacheTokens = indexed.cacheTokens,
                isAdmin = isAdmin,
                siteStatus = siteStatus,
                zone = zone,
            )
            appendedByHour.getOrPut(hourKey) { mutableListOf() }.add(item)
            if (hourKey !in hourTitles && hourKey !in keyToIndex) {
                val h = zdt.hour
                hourTitles[hourKey] = String.format(Locale.US, "%02d:00 – %02d:59", h, h)
            }
        }

        for ((hourKey, newItems) in appendedByHour) {
            val deltaQuota = newItems.sumOf { if (it.entry.isError) 0L else it.entry.quota }
            val existingIdx = keyToIndex[hourKey]
            if (existingIdx != null) {
                val prev = result[existingIdx]
                val mergedItems = prev.items + newItems
                val totalQuota = prev.sectionQuota + deltaQuota
                val right = formatSectionRight(mergedItems.size, totalQuota, siteStatus)
                result[existingIdx] = prev.copy(
                    items = mergedItems,
                    sectionQuota = totalQuota,
                    rightSummaryText = right,
                    accessibilityText = "${prev.title}，$right",
                )
            } else {
                keyToIndex[hourKey] = result.size
                val title = hourTitles[hourKey].orEmpty()
                val right = formatSectionRight(newItems.size, deltaQuota, siteStatus)
                result.add(
                    LogDaySection(
                        key = hourKey,
                        title = title,
                        items = newItems,
                        sectionQuota = deltaQuota,
                        rightSummaryText = right,
                        accessibilityText = "$title，$right",
                    ),
                )
            }
        }

        return result
    }

    private fun buildLogListItem(
        uniqueKey: String,
        entry: LogEntry,
        cacheTokens: Long,
        isAdmin: Boolean,
        siteStatus: SiteStatus?,
        zone: ZoneId,
    ): LogListItem {
        // 管理 / 登录记录：标题写做了什么，副标题写谁做的、对谁做的（见 [ManageLogFormat]）。
        val manage = ManageLogFormat.present(entry, isAdmin, siteStatus)
        val titleText = manage?.title ?: entry.modelName.ifBlank { entry.typeLabel }
        val channelText = LogDetailFormat.channelLabel(entry, isAdmin)
        val clockText = formatClockSeconds(entry.createdAt, zone)
        val primaryValueText = when {
            entry.isError -> "失败"
            entry.quota > 0L || entry.isConsume -> formatLogQuota(entry.quota, siteStatus)
            else -> entry.typeLabel
        }
        val promptTokensText: String
        val completionTokensText: String
        val cacheTokensText: String
        val subtitleText: String
        if (entry.isError) {
            promptTokensText = ""
            completionTokensText = ""
            cacheTokensText = ""
            subtitleText = entry.content.ifBlank { "请求失败" }
        } else if (entry.isConsume) {
            promptTokensText = formatCompactTokens(entry.promptTokens)
            completionTokensText = formatCompactTokens(entry.completionTokens)
            cacheTokensText = if (cacheTokens > 0L) formatCompactTokens(cacheTokens) else ""
            subtitleText = ""
        } else if (manage != null) {
            promptTokensText = ""
            completionTokensText = ""
            cacheTokensText = ""
            subtitleText = manage.subtitle
        } else {
            promptTokensText = ""
            completionTokensText = ""
            cacheTokensText = ""
            subtitleText = listOfNotNull(
                entry.content.takeIf { it.isNotBlank() },
                entry.tokenName.takeIf { it.isNotBlank() },
                if (isAdmin && entry.username.isNotBlank()) "@${entry.username}" else null,
            ).joinToString(" · ").ifBlank { entry.typeLabel }
        }
        val a11y = buildString {
            append(titleText)
            if (channelText.isNotEmpty()) {
                append("，渠道 ")
                append(LogDetailFormat.channelSpoken(entry, isAdmin))
            }
            when {
                entry.isError -> {
                    append("，失败，")
                    append(subtitleText)
                }
                entry.isConsume -> {
                    append("，消耗 ")
                    append(primaryValueText)
                    append("，输入 ")
                    append(promptTokensText)
                    append("，输出 ")
                    append(completionTokensText)
                    if (cacheTokensText.isNotEmpty()) {
                        append("，缓存 ")
                        append(cacheTokensText)
                    }
                }
                else -> {
                    if (primaryValueText.isNotBlank() && primaryValueText != titleText) {
                        append("，")
                        append(primaryValueText)
                    }
                    if (subtitleText.isNotBlank() && subtitleText != primaryValueText && subtitleText != titleText) {
                        append("，")
                        append(subtitleText)
                    }
                }
            }
            append("，时间 ")
            append(clockText)
        }
        return LogListItem(
            uniqueKey = uniqueKey,
            entry = entry,
            cacheTokens = cacheTokens,
            titleText = titleText,
            channelText = channelText,
            subtitleText = subtitleText,
            promptTokensText = promptTokensText,
            completionTokensText = completionTokensText,
            cacheTokensText = cacheTokensText,
            primaryValueText = primaryValueText,
            clockText = clockText,
            accessibilityText = a11y,
        )
    }

    private fun formatSectionRight(count: Int, quotaSum: Long, siteStatus: SiteStatus?): String =
        if (quotaSum > 0L) "$count 条 · ${formatQuota(quotaSum, siteStatus)}" else "$count 条"
}
