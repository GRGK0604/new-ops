package com.newapi.ops.ui.home

import com.newapi.ops.data.model.LogStat
import com.newapi.ops.data.model.QuotaData
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 趋势图的一根柱子。
 * @property axisLabel 横轴上的短标签（「14:00」「12/6」「今天」）。
 * @property title 选中时在图上方显示的完整说明（「今天 14:00–15:00」「12/6 周六」）。
 */
data class UsageBucket(
    val startSec: Long,
    val axisLabel: String,
    val title: String,
    val quota: Long,
    val tokens: Long,
    val requests: Long,
)

data class ModelShareItem(
    val model: String,
    val quota: Long,
    val percent: Float,
    val isOther: Boolean = false,
)

/** 趋势图与模型占比是否显示，不显示时说明原因。 */
enum class Breakdown {
    Available,

    /** 「1 小时」：只有整点小时数据，拆不出这一小时内的分布。 */
    NeedsLongerRange,

    /** 站点关闭了数据看板统计（`enable_data_export=false`），没有按小时数据。 */
    DataExportOff,
}

/**
 * 一个时间窗的概览数字。null 表示拿不到准确值（界面显示「—」），不拿近似值顶替。
 * @property rpm 服务端固定统计最近 60 秒，与时间窗无关。
 */
data class UsageSummary(
    val spendQuota: Long?,
    val requests: Long?,
    val tokens: Long?,
    val successRate: Double?,
    val rpm: Long?,
    val tpm: Long?,
    val breakdown: Breakdown,
    val buckets: List<UsageBucket>,
    val modelShares: List<ModelShareItem>,
)

/** 概览页的按时间窗分桶、模型消耗占比与成功率（纯函数）。 */
object UsageAggregator {

    private val monthDayFmt = DateTimeFormatter.ofPattern("M/d", Locale.US)
    private val hourFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val weekdays = arrayOf("一", "二", "三", "四", "五", "六", "日")

    /**
     * 把按「模型 × 小时」聚合的 [rows] 归入 [window] 的各根柱子：每行按 `created_at`（该小时的起点）
     * 落进起点不晚于它的最后一根柱子；时间窗之外的行忽略。
     */
    fun aggregate(
        rows: List<QuotaData>,
        window: UsageWindow,
        nowSec: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<UsageBucket> {
        val unit = window.unit ?: return emptyList()
        val starts = window.bucketStarts
        if (starts.isEmpty()) return emptyList()
        val quota = LongArray(starts.size)
        val tokens = LongArray(starts.size)
        val requests = LongArray(starts.size)
        for (row in rows) {
            val t = row.createdAt
            if (t < window.startSec || t > window.endSec) continue
            val idx = bucketIndexOf(starts, t)
            if (idx < 0) continue
            quota[idx] += row.quota
            tokens[idx] += row.tokenUsed
            requests[idx] += row.count
        }
        val today = Instant.ofEpochSecond(nowSec).atZone(zone).toLocalDate()
        val crossesYear = Instant.ofEpochSecond(window.startSec).atZone(zone).year != today.year
        return starts.mapIndexed { i, start ->
            val (axis, title) = labelsFor(unit, start, starts.getOrNull(i + 1), window, today, crossesYear, zone)
            UsageBucket(
                startSec = start,
                axisLabel = axis,
                title = title,
                quota = quota[i],
                tokens = tokens[i],
                requests = requests[i],
            )
        }
    }

    /** [starts] 升序；返回起点 ≤ [t] 的最后一个下标，[t] 早于第一根时返回 -1。 */
    internal fun bucketIndexOf(starts: List<Long>, t: Long): Int {
        var lo = 0
        var hi = starts.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (starts[mid] <= t) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }

    private fun labelsFor(
        unit: BucketUnit,
        start: Long,
        nextStart: Long?,
        window: UsageWindow,
        today: LocalDate,
        crossesYear: Boolean,
        zone: ZoneId,
    ): Pair<String, String> {
        val dt = Instant.ofEpochSecond(start).atZone(zone)
        val date = dt.toLocalDate()
        return when (unit) {
            BucketUnit.Hour -> {
                val hour = dt.format(hourFmt)
                val endHour = dt.plusHours(1).format(hourFmt)
                hour to "${UsageWindowResolver.dayWord(date, today)} $hour–$endHour"
            }
            BucketUnit.Day -> {
                val axis = if (date == today) "今天" else date.format(monthDayFmt)
                val title = when (date) {
                    today -> "今天"
                    today.minusDays(1) -> "昨天"
                    else -> "${UsageWindowResolver.dayWord(date, today)} 周${weekdays[date.dayOfWeek.value - 1]}"
                }
                axis to title
            }
            BucketUnit.Week -> {
                val last = (nextStart?.let { Instant.ofEpochSecond(it - 1) } ?: Instant.ofEpochSecond(window.endSec))
                    .atZone(zone).toLocalDate()
                date.format(monthDayFmt) to
                    "${UsageWindowResolver.dayWord(date, today)} – ${UsageWindowResolver.dayWord(last, today)}"
            }
            BucketUnit.Month -> {
                val axis = if (crossesYear) "${date.year % 100}/${date.monthValue}" else "${date.monthValue}月"
                axis to "${date.year} 年 ${date.monthValue} 月"
            }
        }
    }

    fun aggregateModelShare(rows: List<QuotaData>): List<ModelShareItem> {
        val byModel = LinkedHashMap<String, Long>()
        for (row in rows) {
            val name = row.modelName.ifBlank { "未知模型" }
            if (row.quota <= 0L) continue
            byModel[name] = (byModel[name] ?: 0L) + row.quota
        }
        val total = byModel.values.sum()
        if (total <= 0L) return emptyList()

        val sorted = byModel.entries.sortedByDescending { it.value }
        val top = sorted.take(5)
        val restQuota = sorted.drop(5).sumOf { it.value }

        val list = top.map { (model, quota) ->
            ModelShareItem(
                model = model,
                quota = quota,
                percent = (quota.toFloat() / total.toFloat()) * 100f,
                isOther = false,
            )
        }.toMutableList()

        if (restQuota > 0L) {
            list.add(
                ModelShareItem(
                    model = "其他",
                    quota = restQuota,
                    percent = (restQuota.toFloat() / total.toFloat()) * 100f,
                    isOther = true,
                ),
            )
        }
        return list
    }

    /** 成功率 = 消费日志 /（消费 + 错误日志）；任一计数拿不到或两者都为 0 时返回 null（显示「—」），不做猜测。 */
    fun computeSuccessRate(consumeCount: Long?, errorCount: Long?): Double? =
        if (consumeCount != null && errorCount != null && (consumeCount + errorCount) > 0L) {
            (consumeCount.toDouble() / (consumeCount + errorCount).toDouble()) * 100.0
        } else {
            null
        }

    /**
     * 汇总一个时间窗：消耗、请求数来自按秒精确统计的日志接口（失败时才退回小时数据之和）；
     * Tokens、趋势与模型占比只有小时数据这一个来源，时间窗不能按整点拆分（「1 小时」）或站点没开统计时不给。
     */
    fun summarize(
        window: UsageWindow,
        rows: List<QuotaData>,
        stat: LogStat?,
        consumeCount: Long?,
        errorCount: Long?,
        dataExportEnabled: Boolean?,
        nowSec: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): UsageSummary {
        val breakdown = when {
            window.unit == null -> Breakdown.NeedsLongerRange
            rows.isEmpty() && dataExportEnabled == false -> Breakdown.DataExportOff
            else -> Breakdown.Available
        }
        val available = breakdown == Breakdown.Available
        val inWindow = if (available) rows.filter { it.createdAt in window.startSec..window.endSec } else emptyList()
        val buckets = if (available) aggregate(inWindow, window, nowSec, zone) else emptyList()
        return UsageSummary(
            spendQuota = stat?.quota ?: if (available) buckets.sumOf { it.quota } else null,
            requests = consumeCount ?: if (available) buckets.sumOf { it.requests } else null,
            tokens = if (available) buckets.sumOf { it.tokens } else null,
            successRate = computeSuccessRate(consumeCount, errorCount),
            rpm = stat?.rpm,
            tpm = stat?.tpm,
            breakdown = breakdown,
            buckets = buckets,
            modelShares = if (available) aggregateModelShare(inWindow) else emptyList(),
        )
    }
}
