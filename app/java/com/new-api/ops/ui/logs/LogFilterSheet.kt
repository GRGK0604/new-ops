package com.newapi.ops.ui.logs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.model.LogType
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.AppSecondaryButton
import com.newapi.ops.ui.components.FieldLabel
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.SelectableChip
import com.newapi.ops.ui.components.SelectableChipPadding
import com.newapi.ops.ui.theme.ChipLabelStyle
import com.newapi.ops.ui.theme.AppTheme

/**
 * 日志筛选弹层：类型、模型，管理员另有渠道与用户名。令牌筛选不在这里（从令牌详情进入、搜索框按令牌名解析，
 * 筛选条下方的「令牌」条件胶囊可以清除），「查看结果」保留已有的令牌筛选，「重置」连同它一起清空。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun LogFilterSheet(
    state: LogsState,
    onApply: (logType: LogType, modelName: String, channelId: Long?, username: String) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    var pickedType by remember(state.logType) { mutableStateOf(state.logType) }
    var modelInput by remember(state.modelName) { mutableStateOf(state.modelName) }
    var channelInput by remember(state.channelId) { mutableStateOf(state.channelId?.toString().orEmpty()) }
    var usernameInput by remember(state.username) { mutableStateOf(state.username) }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "筛选日志",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Log types
            Column {
                FieldLabel("类型")
                LogTypeChips(picked = pickedType, onPick = { pickedType = it })
            }

            // Model name
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FormTextField(
                    value = modelInput,
                    onValueChange = { modelInput = it },
                    label = "模型",
                    placeholder = "输入模型名，留空不限",
                )
                if (state.modelOptions.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        state.modelOptions.take(14).forEach { m ->
                            SelectableChip(
                                label = m,
                                selected = modelInput == m,
                                mono = true,
                                onClick = { modelInput = if (modelInput == m) "" else m },
                            )
                        }
                    }
                }
            }

            // Admin-only filters
            if (state.isAdmin) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormTextField(
                        value = channelInput,
                        onValueChange = { input -> channelInput = input.filter { it.isDigit() } },
                        label = "渠道 ID",
                        placeholder = "输入渠道编号，留空不限",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    if (state.channelOptions.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            state.channelOptions.take(12).forEach { ch ->
                                val selected = channelInput == ch.id.toString()
                                SelectableChip(
                                    label = "#${ch.id} ${ch.name}",
                                    selected = selected,
                                    onClick = { channelInput = if (selected) "" else ch.id.toString() },
                                )
                            }
                        }
                    }
                }

                FormTextField(
                    value = usernameInput,
                    onValueChange = { usernameInput = it },
                    label = "用户名",
                    placeholder = "输入用户名，留空不限",
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = colors.line)
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppSecondaryButton(
                text = "重置",
                onClick = {
                    onReset()
                    close()
                },
                large = true,
                modifier = Modifier.weight(1f),
            )
            AppPrimaryButton(
                text = "查看结果",
                onClick = {
                    onApply(
                        pickedType,
                        modelInput,
                        channelInput.toLongOrNull()?.takeIf { it > 0L },
                        usernameInput,
                    )
                    close()
                },
                large = true,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * 「类型」选项：常见手机宽度（360–412dp）上一行排下。标准尺寸（间距 8dp、胶囊内边距 14dp）放不下时，先把间距收到
 * [TypeGapMin]，再把内边距收到 [TypePaddingMin]（见 [fitChipLine]）；收到最紧还放不下（大字号、窄屏）才按标准尺寸换行。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogTypeChips(picked: LogType, onPick: (LogType) -> Unit) {
    val options = LogType.SheetOptions
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val availablePx = constraints.maxWidth
        val fit = remember(options, availablePx, density, textMeasurer) {
            val labelWidths = options.map { textMeasurer.measure(it.label, ChipLabelStyle, maxLines = 1).size.width }
            with(density) {
                fitChipLine(
                    labelWidthsPx = labelWidths,
                    availablePx = availablePx,
                    paddingPx = TypePaddingMin.roundToPx()..SelectableChipPadding.roundToPx(),
                    gapPx = TypeGapMin.roundToPx()..TypeGap.roundToPx(),
                )
            }
        }
        val chip: @Composable (LogType, Dp) -> Unit = { type, padding ->
            SelectableChip(
                label = type.label,
                selected = picked == type,
                onClick = { onPick(type) },
                horizontalPadding = padding,
            )
        }
        if (fit != null) {
            val padding = with(density) { fit.paddingPx.toDp() }
            Row(horizontalArrangement = Arrangement.spacedBy(with(density) { fit.gapPx.toDp() })) {
                options.forEach { chip(it, padding) }
            }
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(TypeGap),
                verticalArrangement = Arrangement.spacedBy(TypeGap),
            ) {
                options.forEach { chip(it, SelectableChipPadding) }
            }
        }
    }
}

private val TypeGap = 8.dp
private val TypeGapMin = 6.dp
private val TypePaddingMin = 10.dp

/** 一行排下全部芯片时用的内边距（每侧）和间距，整数像素。 */
internal data class ChipLineFit(val paddingPx: Int, val gapPx: Int)

/**
 * 一行芯片（各自文字宽 [labelWidthsPx]，两侧内边距相同，芯片之间等距）怎样排进 [availablePx]（纯函数）：
 * 标准尺寸（两个范围的上限）放得下就用标准尺寸；否则先在 [gapPx] 范围内收间距，再在 [paddingPx] 范围内收内边距，
 * 都取放得下的最大值。收到两者的下限仍放不下返回 null，由调用方换行。结果向下取整，排出来的总宽不超过 [availablePx]。
 */
internal fun fitChipLine(
    labelWidthsPx: List<Int>,
    availablePx: Int,
    paddingPx: IntRange,
    gapPx: IntRange,
): ChipLineFit? {
    val count = labelWidthsPx.size
    if (count == 0) return ChipLineFit(paddingPx.last, gapPx.last)
    val text = labelWidthsPx.sum()
    val gaps = count - 1
    val room = availablePx - text
    fun width(padding: Int, gap: Int) = 2 * count * padding + gaps * gap
    if (width(paddingPx.last, gapPx.last) <= room) return ChipLineFit(paddingPx.last, gapPx.last)
    if (gaps > 0) {
        val gap = Math.floorDiv(room - 2 * count * paddingPx.last, gaps)
        if (gap >= gapPx.first) return ChipLineFit(paddingPx.last, gap.coerceAtMost(gapPx.last))
    }
    val padding = Math.floorDiv(room - gaps * gapPx.first, 2 * count)
    if (padding >= paddingPx.first) return ChipLineFit(padding.coerceAtMost(paddingPx.last), gapPx.first)
    return null
}
