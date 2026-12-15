package com.newapi.ops.ui.components

import android.content.Context
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.newapi.ops.ui.common.TimeRange
import com.newapi.ops.ui.theme.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 时间范围选择条的界面状态（日志页、概览页共用）：是否展开、是否打开自定义区间弹层，
 * 以及「选中后停留片刻再收起」「先收起再打开弹层」这两段编排。选中的范围本身由页面 ViewModel 持有。
 */
@Stable
class TimeRangeStripState internal constructor(
    private val scope: CoroutineScope,
    private val context: Context,
) {
    var expanded by mutableStateOf(false)
        private set
    var showPicker by mutableStateOf(false)
        private set

    private var actionJob: Job? = null

    fun toggle() {
        actionJob?.cancel()
        expanded = !expanded
    }

    fun collapse() {
        actionJob?.cancel()
        expanded = false
    }

    fun openPicker() {
        showPicker = true
    }

    fun dismissPicker() {
        showPicker = false
    }

    /** 预设：立即生效，停留 [Motion.FexpPickDwell] 后收起；自定义：先收起，[Motion.FexpSheetDelay] 后打开区间弹层。 */
    fun pick(range: TimeRange, onSelect: (TimeRange) -> Unit) {
        actionJob?.cancel()
        if (range == TimeRange.Custom) {
            expanded = false
            actionJob = scope.launch {
                val waitMs = Motion.effectiveDelay(context, Motion.FexpSheetDelay)
                if (waitMs > 0L) delay(waitMs)
                showPicker = true
            }
        } else {
            onSelect(range)
            actionJob = scope.launch {
                val dwell = Motion.effectiveDelay(context, Motion.FexpPickDwell)
                if (dwell > 0L) delay(dwell)
                expanded = false
            }
        }
    }
}

@Composable
fun rememberTimeRangeStripState(): TimeRangeStripState {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    return remember(scope, context) { TimeRangeStripState(scope, context) }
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
        expanded = state.expanded,
        onToggleExpand = state::toggle,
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
