package com.newapi.ops.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import kotlinx.coroutines.launch

private val RangeMonthStyle = TextStyle(
    fontWeight = FontWeight.SemiBold,
    fontSize = 15.sp,
    lineHeight = 22.sp,
    fontFeatureSettings = "tnum",
)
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

@Composable
fun DateRangePickerSheet(
    initialFromSec: Long?,
    initialToSec: Long?,
    onApply: (fromSec: Long, toSec: Long) -> Unit,
    onDismiss: () -> Unit,
) {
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

    val selection = remember { RangeSelection(initialPair) }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "自定义时间范围",
    ) {
        selection.QuickRanges(today)

        selection.RangeEndpoints()

        val canGoNext = selection.shownMonth.isBefore(currentMonth)
        selection.MonthHeader(canGoNext)

        selection.RangeCalendar(today, canGoNext)

        RangeSummary(selection.fromDt, selection.toDt, zone, onApply)
    }

    selection.TimeDialog()
}

private class RangeSelection(initialPair: Pair<LocalDateTime, LocalDateTime>) {
    var fromDt by mutableStateOf(initialPair.first)
    var toDt by mutableStateOf(initialPair.second)
    var editingFrom by mutableStateOf(true)
    var shownMonth by mutableStateOf(YearMonth.from(initialPair.second.toLocalDate()))
    var editingTimeForFrom by mutableStateOf<Boolean?>(null)
}

@Composable
private fun RangeSelection.QuickRanges(today: LocalDate) {
    val matchedQuickKey = remember(fromDt, toDt, today) {
        QUICK_RANGE_PRESETS.firstOrNull { preset ->
            val (a, b) = preset.build(today)
            a == fromDt && b == toDt
        }?.key
    }

    val quickLabels = remember { QUICK_RANGE_PRESETS.map { it.label } }
    val matchedQuickIndex = QUICK_RANGE_PRESETS.indexOfFirst { it.key == matchedQuickKey }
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
}

@Composable
private fun RangeSelection.RangeEndpoints() {
    val colors = AppTheme.colors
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
}

@Composable
private fun RangeSelection.MonthHeader(canGoNext: Boolean) {
    val colors = AppTheme.colors
    // 月份切换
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
}

@Composable
private fun RangeSelection.RangeCalendar(today: LocalDate, canGoNext: Boolean) {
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
}

@Composable
private fun AppSheetScope.RangeSummary(
    fromDt: LocalDateTime,
    toDt: LocalDateTime,
    zone: ZoneId,
    onApply: (Long, Long) -> Unit,
) {
    val colors = AppTheme.colors
    val isInvalid = !fromDt.isBefore(toDt)
    val daySpan = remember(fromDt, toDt) {
        ChronoUnit.DAYS.between(fromDt.toLocalDate(), toDt.toLocalDate()) + 1L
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangeSelection.TimeDialog() {
    val colors = AppTheme.colors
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
