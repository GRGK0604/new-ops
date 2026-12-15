package com.newapi.ops.ui.logs

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.model.LogType
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.AppSecondaryButton
import com.newapi.ops.ui.components.FieldLabel
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.SelectableChip
import com.newapi.ops.ui.theme.AppTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun LogFilterSheet(
    state: LogsState,
    onApply: (LogType, String, String, Long?, String) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    var pickedType by remember(state.logType) { mutableStateOf(state.logType) }
    var modelInput by remember(state.modelName) { mutableStateOf(state.modelName) }
    var tokenInput by remember(state.tokenName) { mutableStateOf(state.tokenName) }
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
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LogType.SheetOptions.forEach { t ->
                        SelectableChip(
                            label = t.label,
                            selected = pickedType == t,
                            onClick = { pickedType = t },
                        )
                    }
                }
            }

            // Token name
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FormTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = "令牌名称",
                    placeholder = "精确匹配令牌名，留空不限",
                )
                if (state.tokenOptions.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        state.tokenOptions.take(12).forEach { tk ->
                            SelectableChip(
                                label = tk,
                                selected = tokenInput == tk,
                                onClick = { tokenInput = if (tokenInput == tk) "" else tk },
                            )
                        }
                    }
                }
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
                        tokenInput,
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
