package com.newapi.ops.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.newapi.ops.ui.common.TimeRange
import com.newapi.ops.ui.theme.Motion

/**
 * 时间范围选择条的界面状态（日志页、概览页共用）：展开 / 收起交给 [ExpandableStripState]（含返回键收起），
 * 这里只多一个「是否打开自定义区间弹层」，以及「选自定义：先收起，再打开弹层」这段编排。选中的范围本身由页面 ViewModel 持有。
 */
@Stable
class TimeRangeStripState internal constructor(
    internal val strip: ExpandableStripState,
) {
    val expanded: Boolean get() = strip.expanded
    var showPicker by mutableStateOf(false)
        private set

    fun collapse() = strip.collapse()

    fun openPicker() {
        showPicker = true
    }

    fun dismissPicker() {
        showPicker = false
    }

    /** 预设：立即生效，停留片刻后收起（[ExpandableStripState.collapseAfterPick]）；自定义：先收起，[Motion.FexpSheetDelay] 后打开区间弹层。 */
    fun pick(range: TimeRange, onSelect: (TimeRange) -> Unit) {
        if (range == TimeRange.Custom) {
            strip.collapseThen(Motion.FexpSheetDelay) { showPicker = true }
        } else {
            onSelect(range)
            strip.collapseAfterPick()
        }
    }
}

@Composable
fun rememberTimeRangeStripState(): TimeRangeStripState {
    val strip = rememberExpandableStripState()
    return remember(strip) { TimeRangeStripState(strip) }
}

/**
 * 默认收起、只显示当前值的时间范围条；展开后列出 [presets]（默认是日志页那五个），
 * 「自定义」走 [DateRangePickerSheet]（见 [TimeRangePickerHost]）。
 */
@Composable
fun TimeRangeStrip(
    state: TimeRangeStripState,
    selected: TimeRange,
    collapsedLabel: String,
    isActive: Boolean,
    onSelect: (TimeRange) -> Unit,
    modifier: Modifier = Modifier,
    presets: List<TimeRange> = TimeRange.LogPresets,
    trailingContent: (@Composable () -> Unit)? = null,
    restContent: (@Composable RowScope.() -> Unit)? = null,
) {
    val options = remember(presets) { presets.map { it.shortLabel } }
    ExpandableFilterStrip(
        state = state.strip,
        expandedTitle = "时间",
        collapsedLabel = collapsedLabel,
        isActive = isActive,
        options = options,
        selectedOptionIndex = presets.indexOf(selected),
        onOptionClick = { idx -> state.pick(presets[idx], onSelect) },
        modifier = modifier,
        trailingContent = trailingContent,
        restContent = restContent,
    )
}

@Composable
fun TimeRangePickerHost(
    state: TimeRangeStripState,
    customFromSec: Long?,
    customToSec: Long?,
    onApply: (fromSec: Long, toSec: Long) -> Unit,
) {
    if (state.showPicker) {
        DateRangePickerSheet(
            initialFromSec = customFromSec,
            initialToSec = customToSec,
            onApply = onApply,
            onDismiss = state::dismissPicker,
        )
    }
}
