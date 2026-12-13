package com.newapi.ops.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.common.formatCustomRangeText
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.launch

private val RangeEndLabelStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
private val RangeEndDateStyle = TextStyle(
    fontWeight = FontWeight.SemiBold,
    fontSize = 16.sp,
    lineHeight = 24.sp,
    fontFeatureSettings = "tnum",
)
private val RangeEndTimeStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum")
private val RangeMonthStyle = TextStyle(
    fontWeight = FontWeight.SemiBold,
    fontSize = 15.sp,
    lineHeight = 22.sp,
    fontFeatureSettings = "tnum",
)
private val RangeDayStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum")
private val RangeDayStrongStyle = RangeDayStyle.copy(fontWeight = FontWeight.SemiBold)
private val RangeSummaryStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum")

private data class QuickRangePreset(
    val key: String,
    val label: String,
    val build: (LocalDate) -> Pair<LocalDateTime, LocalDateTime>,
)

private val QUICK_RANGE_PRESETS = listOf(
    QuickRangePreset("today", "今天") { today ->
        today.atStartOfDay() to today.atTime(23, 59)
    },
    QuickRangePreset("yday", "昨天") { today ->
        val y = today.minusDays(1)
        y.atStartOfDay() to y.atTime(23, 59)
    },
    QuickRangePreset("3d", "近 3 天") { today ->
        today.minusDays(2).atStartOfDay() to today.atTime(23, 59)
    },
    QuickRangePreset("week", "本周") { today ->
        val mon = today.minusDays((today.dayOfWeek.value - DayOfWeek.MONDAY.value).toLong())
        mon.atStartOfDay() to today.atTime(23, 59)
    },
    QuickRangePreset("month", "本月") { today ->
        today.withDayOfMonth(1).atStartOfDay() to today.atTime(23, 59)
    },
    QuickRangePreset("lmonth", "上个月") { today ->
        val prev = YearMonth.from(today).minusMonths(1)
        prev.atDay(1).atStartOfDay() to prev.atEndOfMonth().atTime(23, 59)
    },
)

private val WEEKDAY_HEADERS = listOf("一", "二", "三", "四", "五", "六", "日")

private fun formatEndpointDate(dt: LocalDateTime): String {
    val wk = when (dt.dayOfWeek) {
        DayOfWeek.MONDAY -> "一"
        DayOfWeek.TUESDAY -> "二"
        DayOfWeek.WEDNESDAY -> "三"
        DayOfWeek.THURSDAY -> "四"
        DayOfWeek.FRIDAY -> "五"
        DayOfWeek.SATURDAY -> "六"
        DayOfWeek.SUNDAY -> "日"
    }
    return "${dt.monthValue}月${dt.dayOfMonth}日 周$wk"
}

private fun formatHm(dt: LocalDateTime): String =
    String.format(Locale.US, "%02d:%02d", dt.hour, dt.minute)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateRangePickerSheet(
    initialFromSec: Long?,
    initialToSec: Long?,
    onApply: (fromSec: Long, toSec: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val currentMonth = remember(today) { YearMonth.from(today) }

    val initialPair = remember(initialFromSec, initialToSec) {
        if (initialFromSec != null && initialToSec != null && initialFromSec > 0L && initialToSec > 0L) {
            Instant.ofEpochSecond(initialFromSec).atZone(zone).toLocalDateTime().truncatedTo(ChronoUnit.MINUTES) to
                Instant.ofEpochSecond(initialToSec).atZone(zone).toLocalDateTime().truncatedTo(ChronoUnit.MINUTES)
        } else {
            QUICK_RANGE_PRESETS[2].build(today)
        }
    }

    var fromDt by remember { mutableStateOf(initialPair.first) }
    var toDt by remember { mutableStateOf(initialPair.second) }
    var editingFrom by remember { mutableStateOf(true) }
    var shownMonth by remember { mutableStateOf(YearMonth.from(initialPair.second.toLocalDate())) }
    var editingTimeForFrom by remember { mutableStateOf<Boolean?>(null) }

    val isInvalid = !fromDt.isBefore(toDt)
    val daySpan = remember(fromDt, toDt) {
        ChronoUnit.DAYS.between(fromDt.toLocalDate(), toDt.toLocalDate()) + 1L
    }

    val matchedQuickKey = remember(fromDt, toDt, today) {
        QUICK_RANGE_PRESETS.firstOrNull { preset ->
            val (a, b) = preset.build(today)
            a == fromDt && b == toDt
        }?.key
    }

    val quickLabels = remember { QUICK_RANGE_PRESETS.map { it.label } }
    val matchedQuickIndex = QUICK_RANGE_PRESETS.indexOfFirst { it.key == matchedQuickKey }
    val hit = remember { Animatable(1f) }
    var hitDate by remember { mutableStateOf<LocalDate?>(null) }
    val scope = rememberCoroutineScope()

    fun onPickDate(date: LocalDate) {
        if (editingFrom) {
            val candidate = LocalDateTime.of(date, fromDt.toLocalTime())
            fromDt = candidate
            if (!candidate.isBefore(toDt)) toDt = date.atTime(23, 59)
            editingFrom = false
        } else if (date.isBefore(fromDt.toLocalDate())) {
            fromDt = LocalDateTime.of(date, fromDt.toLocalTime())
        } else {
            val candidate = LocalDateTime.of(date, toDt.toLocalTime())
            toDt = if (candidate.isAfter(fromDt)) candidate else date.atTime(23, 59)
            editingFrom = true
        }
        hitDate = date
        scope.launch {
            hit.snapTo(0.8f)
            hit.animateTo(1f, Motion.enterTween(Motion.Medium))
        }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "自定义时间范围",
    ) {
        // 快捷范围：深色滑块（`.rp-q` 内嵌 `.fgrp`）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .bleedHorizontally(4.dp)
                .padding(bottom = 14.dp)
                .horizontalScroll(rememberScrollState()),
        ) {
            FilterPillGroup(
                options = quickLabels,
                selectedIndex = matchedQuickIndex,
                onSelect = { idx ->
                    val (a, b) = QUICK_RANGE_PRESETS[idx].build(today)
                    fromDt = a
                    toDt = b
                    editingFrom = true
                    shownMonth = YearMonth.from(b.toLocalDate())
                },
            )
        }

        // 起止两端：正在编辑的一端是 bg-2 输入态
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            RangeEndpointCard(
                label = "开始",
                dt = fromDt,
                active = editingFrom,
                onSelectCard = {
                    editingFrom = true
                    shownMonth = YearMonth.from(fromDt.toLocalDate())
                },
                onEditTime = { editingTimeForFrom = true },
                modifier = Modifier.weight(1f),
            )
            Box(modifier = Modifier.width(24.dp).padding(top = 24.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.ink3,
                    modifier = Modifier.size(18.dp),
                )
            }
            RangeEndpointCard(
                label = "结束",
                dt = toDt,
                active = !editingFrom,
                onSelectCard = {
                    editingFrom = false
                    shownMonth = YearMonth.from(toDt.toLocalDate())
                },
                onEditTime = { editingTimeForFrom = false },
                modifier = Modifier.weight(1f),
            )
        }

        // 月份切换
        val canGoNext = shownMonth.isBefore(currentMonth)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .bleedHorizontally(8.dp)
                .padding(top = 6.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { shownMonth = shownMonth.minusMonths(1) }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "上个月",
                    tint = colors.ink2,
                )
            }
            Text(
                text = "${shownMonth.year} 年 ${shownMonth.monthValue} 月",
                color = colors.ink,
                style = RangeMonthStyle,
            )
            IconButton(
                onClick = { if (canGoNext) shownMonth = shownMonth.plusMonths(1) },
                enabled = canGoNext,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "下个月",
                    tint = if (canGoNext) colors.ink2 else colors.ink3.copy(alpha = 0.35f),
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            WEEKDAY_HEADERS.forEach { w ->
                Box(modifier = Modifier.weight(1f).height(28.dp), contentAlignment = Alignment.Center) {
                    Text(text = w, color = colors.ink3, style = RangeSummaryStyle)
                }
            }
        }

        // 日历：切月时新月份从切换方向 32dp 处滑入（t3），旧月份向反方向移出一半距离并用 t1 淡出，新月份在其后 t2 淡入
        var dragAccum by remember { mutableFloatStateOf(0f) }
        val fromDate = fromDt.toLocalDate()
        val toDate = toDt.toLocalDate()
        val slidePx = with(LocalDensity.current) { 32.dp.roundToPx() }
        AnimatedContent(
            targetState = shownMonth,
            transitionSpec = {
                val dir = if (targetState.isAfter(initialState)) 1 else -1
                (slideInHorizontally(Motion.moveTween(Motion.Slow)) { dir * slidePx } + fadeIn(Motion.fadeInAfterExit())) togetherWith
                    (slideOutHorizontally(Motion.moveTween(Motion.Slow)) { -dir * slidePx / 2 } + fadeOut(Motion.fadeOutFast())) using
                    SizeTransform(clip = true) { _, _ -> Motion.moveTween(Motion.Slow) }
            },
            label = "range_month",
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds()
                .pointerInput(canGoNext) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragAccum = 0f },
                        onHorizontalDrag = { _, dragAmount -> dragAccum += dragAmount },
                        onDragEnd = {
                            if (dragAccum < -90f && canGoNext) {
                                shownMonth = shownMonth.plusMonths(1)
                            } else if (dragAccum > 90f) {
                                shownMonth = shownMonth.minusMonths(1)
                            }
                            dragAccum = 0f
                        },
                    )
                },
        ) { month ->
            MonthGrid(
                month = month,
                today = today,
                fromDate = fromDate,
                toDate = toDate,
                hitDate = hitDate,
                hitScale = { hit.value },
                onPick = ::onPickDate,
            )
        }

        Text(
            text = if (isInvalid) {
                "结束时间要晚于开始时间"
            } else {
                "共 ${daySpan.coerceAtLeast(1L)} 天 · ${formatCustomRangeText(fromDt, toDt)}"
            },
            color = if (isInvalid) colors.crit else colors.ink3,
            style = RangeSummaryStyle,
            modifier = Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 10.dp),
        )

        Spacer(Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppSecondaryButton(
                text = "取消",
                onClick = { close() },
                large = false,
                modifier = Modifier.weight(1f),
            )
            AppPrimaryButton(
                text = "应用",
                enabled = !isInvalid,
                onClick = {
                    val fromSec = fromDt.atZone(zone).toEpochSecond()
                    val toSec = toDt.withSecond(59).atZone(zone).toEpochSecond()
                    onApply(fromSec, toSec)
                    close()
                },
                large = false,
                modifier = Modifier.weight(1f),
            )
        }
    }

    // Time picker dialog when tapping the HH:mm chip on start/end
    val timeTargetFrom = editingTimeForFrom
    if (timeTargetFrom != null) {
        val current = if (timeTargetFrom) fromDt else toDt
        val timeState = rememberTimePickerState(
            initialHour = current.hour,
            initialMinute = current.minute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { editingTimeForFrom = null },
            shape = RoundedCornerShape(24.dp),
            containerColor = colors.bg,
            title = {
                Text(
                    text = if (timeTargetFrom) "开始时间" else "结束时间",
                    color = colors.ink,
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    TimePicker(state = timeState)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingTimeForFrom = null }) {
                    Text("取消", color = colors.ink2)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val pickedTime = LocalTime.of(timeState.hour, timeState.minute)
                        if (timeTargetFrom) {
                            fromDt = LocalDateTime.of(fromDt.toLocalDate(), pickedTime)
                        } else {
                            toDt = LocalDateTime.of(toDt.toLocalDate(), pickedTime)
                        }
                        editingTimeForFrom = null
                    },
                ) {
                    Text("确定", color = colors.primary, fontWeight = FontWeight.SemiBold)
                }
            },
        )
    }
}

/**
 * 原型 `.rp-end`：未激活端透明、日期 ink-3；激活端 bg-2 输入态、日期 ink，时间胶囊升为 raised + 浅阴影。颜色 200ms 过渡。
 */
@Composable
private fun RangeEndpointCard(
    label: String,
    dt: LocalDateTime,
    active: Boolean,
    onSelectCard: () -> Unit,
    onEditTime: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val bg by animateColorAsState(
        targetValue = if (active) colors.bg2 else colors.bg2.copy(alpha = 0f),
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "rp_end_bg",
    )
    val dateColor by animateColorAsState(
        targetValue = if (active) colors.ink else colors.ink3,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "rp_end_date",
    )
    val timeBg by animateColorAsState(
        targetValue = if (active) colors.raised else colors.bg3,
        animationSpec = Motion.standardTween(Motion.Medium),
        label = "rp_end_time",
    )
    val dateText = remember(dt) { formatEndpointDate(dt) }
    val timeText = remember(dt) { formatHm(dt) }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .drawBehind { drawRect(bg) }
            .clickable(onClick = onSelectCard)
            .semantics(mergeDescendants = true) {
                contentDescription = "$label $dateText $timeText"
                selected = active
            }
            .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 10.dp),
    ) {
        Text(text = label, color = colors.ink3, style = RangeEndLabelStyle)
        Text(text = dateText, color = dateColor, maxLines = 1, style = RangeEndDateStyle)
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .height(32.dp)
                .shadow(if (active) 1.dp else 0.dp, RoundedCornerShape(16.dp), clip = false)
                .clip(RoundedCornerShape(16.dp))
                .drawBehind { drawRect(timeBg) }
                .clickable(onClick = onEditTime)
                .semantics { contentDescription = "修改${label}时间，当前 $timeText" }
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(text = timeText, color = colors.ink, style = RangeEndTimeStyle)
                Icon(Icons.Outlined.Schedule, contentDescription = null, tint = colors.ink, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/**
 * 一个月的日历网格：格高 42dp、日期圆 36dp、区间色带上下各内缩 3dp；
 * 周一 / 周日两端的色带用 18dp 圆角封口，起点落在周日或终点落在周一时不画半格色带。
 */
@Composable
private fun MonthGrid(
    month: YearMonth,
    today: LocalDate,
    fromDate: LocalDate,
    toDate: LocalDate,
    hitDate: LocalDate?,
    hitScale: () -> Float,
    onPick: (LocalDate) -> Unit,
) {
    val colors = AppTheme.colors
    val leadBlanks = month.atDay(1).dayOfWeek.value - 1
    val daysInMonth = month.lengthOfMonth()
    val rows = (leadBlanks + daysInMonth + 6) / 7
    val isMultiDay = fromDate.isBefore(toDate)
    Column(modifier = Modifier.fillMaxWidth()) {
        for (r in 0 until rows) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (c in 0 until 7) {
                    val dayNum = r * 7 + c - leadBlanks + 1
                    if (dayNum !in 1..daysInMonth) {
                        Spacer(Modifier.weight(1f).height(42.dp))
                        continue
                    }
                    val date = month.atDay(dayNum)
                    val isFuture = date.isAfter(today)
                    val isStart = date == fromDate
                    val isEnd = date == toDate
                    val inRange = isMultiDay && date.isAfter(fromDate) && date.isBefore(toDate)
                    val band = when {
                        !isMultiDay -> RangeBand.None
                        inRange -> RangeBand.Full
                        isStart && c != 6 -> RangeBand.Right
                        isEnd && c != 0 -> RangeBand.Left
                        else -> RangeBand.None
                    }
                    val capLeft = c == 0 && (band == RangeBand.Full || band == RangeBand.Left)
                    val capRight = c == 6 && (band == RangeBand.Full || band == RangeBand.Right)
                    val endpoint = isStart || isEnd
                    val isToday = date == today
                    DayCell(
                        day = dayNum,
                        band = band,
                        capLeft = capLeft,
                        capRight = capRight,
                        endpoint = endpoint,
                        isToday = isToday,
                        enabled = !isFuture,
                        bandColor = colors.primarySoft,
                        hitScale = if (date == hitDate) hitScale else null,
                        description = "${month.monthValue}月${dayNum}日",
                        onClick = { onPick(date) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

private enum class RangeBand { None, Full, Left, Right }

@Composable
private fun DayCell(
    day: Int,
    band: RangeBand,
    capLeft: Boolean,
    capRight: Boolean,
    endpoint: Boolean,
    isToday: Boolean,
    enabled: Boolean,
    bandColor: Color,
    hitScale: (() -> Float)?,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val bandPath = remember { Path() }
    Box(
        modifier = modifier
            .height(42.dp)
            .drawBehind {
                if (band == RangeBand.None) return@drawBehind
                val inset = 3.dp.toPx()
                val radius = 18.dp.toPx()
                var left = if (band == RangeBand.Right) size.width / 2f else 0f
                var right = if (band == RangeBand.Left) size.width / 2f else size.width
                if (capLeft) left = inset
                if (capRight) right = size.width - inset
                val top = inset
                val bottom = size.height - inset
                bandPath.reset()
                bandPath.addRoundRect(
                    RoundRect(
                        left = left,
                        top = top,
                        right = right,
                        bottom = bottom,
                        topLeftCornerRadius = if (capLeft) CornerRadius(radius) else CornerRadius.Zero,
                        bottomLeftCornerRadius = if (capLeft) CornerRadius(radius) else CornerRadius.Zero,
                        topRightCornerRadius = if (capRight) CornerRadius(radius) else CornerRadius.Zero,
                        bottomRightCornerRadius = if (capRight) CornerRadius(radius) else CornerRadius.Zero,
                    ),
                )
                drawPath(bandPath, bandColor)
            }
            .clickable(enabled = enabled, onClick = onClick)
            .semantics {
                contentDescription = description
                selected = endpoint
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .graphicsLayer {
                    val s = hitScale?.invoke() ?: 1f
                    scaleX = s
                    scaleY = s
                }
                .drawBehind {
                    when {
                        endpoint -> drawCircle(colors.primary)
                        isToday -> drawCircle(colors.primary, radius = size.minDimension / 2f - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = day.toString(),
                color = when {
                    !enabled -> colors.ink3.copy(alpha = 0.45f)
                    endpoint -> colors.onPrimary
                    else -> colors.ink
                },
                style = if (endpoint) RangeDayStrongStyle else RangeDayStyle,
            )
        }
    }
}
