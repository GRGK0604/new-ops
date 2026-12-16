package com.newapi.ops.ui.logs

import com.newapi.ops.data.model.AuditLogEntry
import com.newapi.ops.data.model.SiteStatus
import com.newapi.ops.util.formatClockSeconds
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

/** 审计日志列表的一行：做了什么 / 谁 · 分类 / 成功或失败 / 时间。 */
data class AuditListItem(
    val uniqueKey: String,
    val entry: AuditLogEntry,
    val titleText: String,
    val subtitleText: String,
    val statusText: String,
    val clockText: String,
    val accessibilityText: String,
) {
    val isFailure: Boolean
        get() = !entry.success
}

/** 与 [LogDaySection] 同样按整点小时分段。 */
data class AuditSection(
    val key: String,
    val title: String,
    val items: List<AuditListItem>,
    val rightSummaryText: String,
    val accessibilityText: String,
)

/** 审计分页的原始快照：条目按行键索引，详情页据此反查。 */
data class AuditSnapshot(
    val entries: List<Pair<String, AuditLogEntry>> = emptyList(),
    val entryByKey: Map<String, AuditLogEntry> = emptyMap(),
)

/** 审计日志的分段投影（纯函数）。 */
object AuditSectionPresenter {

    fun index(
        incoming: List<AuditLogEntry>,
        committedKeys: Set<String> = emptySet(),
    ): List<Pair<String, AuditLogEntry>> {
        val keys = LogRowKeys(committedKeys)
        return incoming.map { entry ->
            val base = when {
                entry.eventId.isNotBlank() -> "a_e_${entry.eventId.logKeyPart()}_${entry.id}"
                entry.id > 0L -> "a_i_${entry.id}"
                else -> "a_f_${entry.createdAt}_${entry.userId}_${entry.action.hashCode()}_" +
                    "${entry.requestId.logKeyPart()}_${entry.content.hashCode()}"
            }
            keys.next(base) to entry
        }
    }

    private fun buildItem(
        uniqueKey: String,
        entry: AuditLogEntry,
        siteStatus: SiteStatus?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): AuditListItem {
        val presentation = AuditFormat.present(entry, siteStatus)
        val subtitle = AuditFormat.subtitle(entry, presentation)
        val clock = formatClockSeconds(entry.createdAt, zone)
        val status = if (entry.success) "成功" else "失败"
        val a11y = buildString {
            append(presentation.summary)
            append("，")
            append(status)
            append("，操作者 ")
            append(presentation.actor)
            append("，")
            append(presentation.categoryLabel)
            if (!entry.success && entry.status >= 400) {
                append("，HTTP ")
                append(entry.status)
            }
            append("，时间 ")
            append(clock)
        }
        return AuditListItem(
            uniqueKey = uniqueKey,
            entry = entry,
            titleText = presentation.summary,
            subtitleText = subtitle,
            statusText = status,
            clockText = clock,
            accessibilityText = a11y,
        )
    }

    /** 追加到已有分段：同一小时并入原分段，新的小时依次追加在末尾（服务端按时间倒序返回）。 */
    fun merge(
        existing: List<AuditSection>,
        incoming: List<Pair<String, AuditLogEntry>>,
        siteStatus: SiteStatus?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<AuditSection> {
        if (incoming.isEmpty()) return existing
        val result = existing.toMutableList()
        val keyToIndex = HashMap<String, Int>(existing.size * 2)
        existing.forEachIndexed { i, sec -> keyToIndex[sec.key] = i }
        val byHour = LinkedHashMap<String, MutableList<AuditListItem>>()
        val titles = HashMap<String, String>()
        for ((key, entry) in incoming) {
            val zdt = Instant.ofEpochSecond(entry.createdAt).atZone(zone)
            val hourKey = "ah_${zdt.truncatedTo(ChronoUnit.HOURS).toEpochSecond()}"
            byHour.getOrPut(hourKey) { mutableListOf() }.add(buildItem(key, entry, siteStatus, zone))
            if (hourKey !in titles) {
                titles[hourKey] = String.format(Locale.US, "%02d:00 – %02d:59", zdt.hour, zdt.hour)
            }
        }
        for ((hourKey, items) in byHour) {
            val idx = keyToIndex[hourKey]
            if (idx != null) {
                val prev = result[idx]
                result[idx] = section(hourKey, prev.title, prev.items + items)
            } else {
                keyToIndex[hourKey] = result.size
                result.add(section(hourKey, titles[hourKey].orEmpty(), items))
            }
        }
        return result
    }

    private fun sectionRight(count: Int, failures: Int): String =
        if (failures > 0) "$count 条 · 失败 $failures" else "$count 条"

    private fun section(key: String, title: String, items: List<AuditListItem>): AuditSection {
        val failures = items.count { it.isFailure }
        val right = sectionRight(items.size, failures)
        return AuditSection(
            key = key,
            title = title,
            items = items,
            rightSummaryText = right,
            accessibilityText = "$title，$right",
        )
    }
}
