package com.newapi.ops.ui.home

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

/** 模型排行里的一行；[value] 是所选指标的值（消耗额度、Tokens 或请求数）。 */
data class ModelShareItem(
    val model: String,
    val value: Long,
    val percent: Float,
    val isOther: Boolean = false,
)

/** 趋势图与模型占比是否显示，不显示时说明原因。 */
enum class Breakdown {
    Available,

    /** 站点关闭了数据看板统计（`enable_data_export=false`），没有按小时数据。 */
    DataExportOff,
}

/**
 * 一个时间窗的概览数字。null 表示拿不到准确值（界面显示「—」），不拿近似值顶替。
 */
data class UsageSummary(
    val spendQuota: Long?,
    val requests: Long?,
    val tokens: Long?,
    /** 平均 RPM / TPM：区间内请求数、Tokens 除以区间分钟数（与网页端数据看板的「平均 RPM / TPM」同口径）。 */
    val avgRpm: Double? = null,
    val avgTpm: Double? = null,
    val breakdown: Breakdown,
    val buckets: List<UsageBucket>,
    /** 按指标分别排好的模型排行（前 [UsageAggregator.TopModels] 个 + 「其他」），切换指标时直接取用。 */
    val modelShares: Map<TrendMetric, List<ModelShareItem>>,
)

/** 概览页的按时间窗分桶与模型消耗占比（纯函数）。 */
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
        val unit = window.unit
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
            BucketUnit.ThreeDays, BucketUnit.Week -> {
                val last = (nextStart?.let { Instant.ofEpochSecond(it - 1) } ?: Instant.ofEpochSecond(window.endSec))
                    .atZone(zone).toLocalDate()
                date.format(monthDayFmt) to
                    "${UsageWindowResolver.dayWord(date, today)} – ${UsageWindowResolver.dayWord(last, today)}"
            }
            is BucketUnit.Months -> {
                val axis = if (crossesYear) "${date.year % 100}/${date.monthValue}" else "${date.monthValue}月"
                val last = Instant.ofEpochSecond(nextStart?.minus(1) ?: window.endSec).atZone(zone)
                val firstMonth = "${date.year} 年 ${date.monthValue} 月"
                val lastMonth = "${last.year} 年 ${last.monthValue} 月"
                axis to if (firstMonth == lastMonth) firstMonth else "$firstMonth – $lastMonth"
            }
        }
    }

    /** 模型消耗列出的模型数，其余合并成「其他」。 */
    const val TopModels = 6

    fun aggregateModelShare(
        rows: List<QuotaData>,
        metric: TrendMetric = TrendMetric.Spend,
        top: Int = TopModels,
    ): List<ModelShareItem> {
        val byModel = LinkedHashMap<String, Long>()
        for (row in rows) {
            val name = row.modelName.ifBlank { "未知模型" }
            val v = when (metric) {
                TrendMetric.Spend -> row.quota
                TrendMetric.Tokens -> row.tokenUsed
                TrendMetric.Requests -> row.count
            }
            if (v <= 0L) continue
            byModel[name] = (byModel[name] ?: 0L) + v
        }
        val total = byModel.values.sum()
        if (total <= 0L) return emptyList()

        val sorted = byModel.entries.sortedByDescending { it.value }
        val restQuota = sorted.drop(top).sumOf { it.value }

        val list = sorted.take(top).map { (model, quota) ->
            ModelShareItem(
                model = model,
                value = quota,
                percent = (quota.toFloat() / total.toFloat()) * 100f,
                isOther = false,
            )
        }.toMutableList()

        if (restQuota > 0L) {
            list.add(
                ModelShareItem(
                    model = "其他",
                    value = restQuota,
                    percent = (restQuota.toFloat() / total.toFloat()) * 100f,
                    isOther = true,
                ),
            )
        }
        return list
    }

    /**
     * 汇总一个时间窗：消耗、请求数、Tokens、趋势与模型占比全部由 `/api/data` 的按小时预聚合行 [rows] 一次算出；
     * 站点关闭了数据看板统计且无数据时返回 [Breakdown.DataExportOff]，各项置 null（显示「—」），不拿 0 误导用户。
     */
    fun summarize(
        window: UsageWindow,
        rows: List<QuotaData>,
        dataExportEnabled: Boolean?,
        nowSec: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): UsageSummary {
        if (rows.isEmpty() && dataExportEnabled == false) {
            return UsageSummary(
                spendQuota = null,
                requests = null,
                tokens = null,
                breakdown = Breakdown.DataExportOff,
                buckets = emptyList(),
                modelShares = emptyMap(),
            )
        }
        val inWindow = rows.filter { it.createdAt in window.startSec..window.endSec }
        val buckets = aggregate(inWindow, window, nowSec, zone)
        val requests = buckets.sumOf { it.requests }
        val tokens = buckets.sumOf { it.tokens }
        val minutes = windowMinutes(window, nowSec)
        return UsageSummary(
            spendQuota = buckets.sumOf { it.quota },
            requests = requests,
            tokens = tokens,
            avgRpm = requests / minutes,
            avgTpm = tokens / minutes,
            breakdown = Breakdown.Available,
            buckets = buckets,
            modelShares = TrendMetric.entries.associateWith { aggregateModelShare(inWindow, it) },
        )
    }

    /** 区间已经过去的分钟数：终点取「现在」与区间终点里较早的一个，至少按 1 分钟算。 */
    fun windowMinutes(window: UsageWindow, nowSec: Long): Double {
        val end = minOf(window.endSec, nowSec)
        return ((end - window.startSec + 1).toDouble() / 60.0).coerceAtLeast(1.0)
    }
}
