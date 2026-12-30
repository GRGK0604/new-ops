package com.newapi.ops.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.Motion
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.util.Locale

private val RangeEndLabelStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
private val RangeEndDateStyle = TextStyle(
    fontWeight = FontWeight.SemiBold,
    fontSize = 16.sp,
    lineHeight = 24.sp,
    fontFeatureSettings = "tnum",
)
private val RangeEndTimeStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum")

private val RangeDayStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum")
private val RangeDayStrongStyle = RangeDayStyle.copy(fontWeight = FontWeight.SemiBold)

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

/** 未激活的端点保持透明，选中后突出显示日期和可点击的时间。 */
@Composable
internal fun RangeEndpointCard(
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
internal fun MonthGrid(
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
