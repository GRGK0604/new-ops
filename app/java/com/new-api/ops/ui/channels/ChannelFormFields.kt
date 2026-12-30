package com.newapi.ops.ui.channels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.model.ChannelTypes
import com.newapi.ops.ui.components.FieldLabel
import com.newapi.ops.ui.components.FormNote
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.PillButton
import com.newapi.ops.ui.components.PillTextField
import com.newapi.ops.ui.components.SelectField
import com.newapi.ops.ui.components.SelectableChip
import com.newapi.ops.ui.components.Stepper
import com.newapi.ops.ui.components.TextLinkAction
import com.newapi.ops.ui.components.ToggleRow
import com.newapi.ops.ui.components.keepInViewWhileEditing
import com.newapi.ops.ui.components.revealFocus
import com.newapi.ops.ui.components.revealTarget
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.FormHintStyle
import com.newapi.ops.ui.theme.FormLabelStyle
import com.newapi.ops.ui.theme.PillInputMonoStyle
import com.newapi.ops.util.formatRatio

@Composable
private fun FormOptionRetry(
    state: ChannelFormState,
    option: ChannelFormOption,
    onRetry: (ChannelFormOption) -> Unit,
) {
    if (option !in state.failedOptions) return
    val colors = AppTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 2.dp, top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(option.failureHint, color = colors.warn, style = FormHintStyle, modifier = Modifier.weight(1f))
        if (option in state.retryingOptions) {
            Text("重试中…", color = colors.ink3, style = FormHintStyle)
        } else {
            TextLinkAction(text = "重试", onClick = { onRetry(option) })
        }
    }
}

@Composable
internal fun ChannelBasicsSection(
    state: ChannelFormState,
    targets: ChannelFormErrorTargets,
    onRetryOption: (ChannelFormOption) -> Unit,
    onOpenTypePicker: () -> Unit,
    onNameChange: (String) -> Unit,
    onBaseUrlChange: (String) -> Unit,
) {
    SelectField(
        label = "类型",
        text = ChannelTypes.nameOf(state.type),
        onClick = onOpenTypePicker,
    )

    FormTextField(
        value = state.name,
        onValueChange = onNameChange,
        label = "名称",
        placeholder = "例如：OpenAI 官方 A",
        error = state.errors[ChannelFormField.Name],
        revealTarget = targets[ChannelFormField.Name],
    )

    FormTextField(
        value = state.baseUrl,
        onValueChange = onBaseUrlChange,
        label = "代理地址",
        placeholder = state.defaultBaseUrlForType ?: "例如：https://api.example.com",
        error = state.errors[ChannelFormField.BaseUrl],
        hint = when {
            ChannelFormOption.DefaultUrls in state.failedOptions -> null
            state.defaultBaseUrlForType != null -> "留空使用官方默认地址"
            else -> "自定义接口请填写完整地址"
        },
        textStyle = PillInputMonoStyle,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        revealTarget = targets[ChannelFormField.BaseUrl],
    )
    FormOptionRetry(state, ChannelFormOption.DefaultUrls, onRetryOption)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChannelModelsSection(
    state: ChannelFormState,
    targets: ChannelFormErrorTargets,
    onRetryOption: (ChannelFormOption) -> Unit,
    onFillDefault: () -> Unit,
    onFetchModels: () -> Unit,
    onClearModels: () -> Unit,
    onRemoveModel: (String) -> Unit,
    onModelInputChange: (String) -> Unit,
    onAddModelsFromInput: () -> Unit,
) {
    val colors = AppTheme.colors
    // 首次组合时已有的模型不播放 tagIn；之后加入的才播放。
    val knownModels = remember { state.models.toHashSet() }
    Column(modifier = Modifier.fillMaxWidth().revealTarget(targets[ChannelFormField.Models])) {
        ModelFieldHeader(state, onFillDefault, onFetchModels, onClearModels)

        FormOptionRetry(state, ChannelFormOption.BuiltinModels, onRetryOption)
        if (state.models.isEmpty()) {
            Text(
                text = "还没有模型，可以填入默认、从上游获取或手动添加",
                color = colors.ink3,
                style = FormHintStyle,
                modifier = Modifier.padding(start = 2.dp, bottom = 10.dp),
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 10.dp),
            ) {
                state.models.forEach { model ->
                    key(model) {
                        val isNew = remember { knownModels.add(model) }
                        RemovableModelChip(model = model, animateIn = isNew, onRemove = { onRemoveModel(model) })
                    }
                }
            }
        }

        // 输入框、「添加」与下方错误提示作为一组：聚焦时一起滚到键盘和保存栏上方。
        Column(modifier = Modifier.fillMaxWidth().keepInViewWhileEditing()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PillTextField(
                    value = state.modelInput,
                    onValueChange = onModelInputChange,
                    placeholder = "模型名",
                    mono = true,
                    isError = state.errors[ChannelFormField.Models] != null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onAddModelsFromInput() }),
                    modifier = Modifier.weight(1f).revealFocus(targets[ChannelFormField.Models]),
                )
                PillButton(text = "添加", onClick = onAddModelsFromInput)
            }
            FormNote(text = state.errors[ChannelFormField.Models], isError = true)
        }
    }
}

@Composable
private fun ModelFieldHeader(
    state: ChannelFormState,
    onFillDefault: () -> Unit,
    onFetchModels: () -> Unit,
    onClearModels: () -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "模型 · ${state.models.size}",
            color = colors.ink2,
            style = FormLabelStyle,
            modifier = Modifier.padding(start = 2.dp),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextLinkAction(text = "填入默认", onClick = onFillDefault)
            TextLinkAction(text = "获取上游", onClick = onFetchModels)
            TextLinkAction(
                text = "清空",
                color = if (state.models.isEmpty()) colors.ink3 else colors.primary,
                onClick = { if (state.models.isNotEmpty()) onClearModels() },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChannelGroupsSection(
    state: ChannelFormState,
    targets: ChannelFormErrorTargets,
    onRetryOption: (ChannelFormOption) -> Unit,
    onToggleGroup: (String) -> Unit,
    onOpenNewGroup: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().revealTarget(targets[ChannelFormField.Groups])) {
        FieldLabel("分组")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.availableGroups.forEach { grp ->
                SelectableChip(
                    label = grp.name,
                    badge = grp.ratio?.let(::formatRatio),
                    selected = grp.name in state.selectedGroups,
                    onClick = { onToggleGroup(grp.name) },
                )
            }
            if (state.isRoot) {
                NewGroupChip(onClick = onOpenNewGroup)
            }
        }
        FormNote(text = state.errors[ChannelFormField.Groups], isError = true)
        FormOptionRetry(state, ChannelFormOption.Groups, onRetryOption)
    }
}

@Composable
internal fun ChannelPriorityWeightSection(
    priority: Long,
    weight: Int,
    onPriorityChange: (Long) -> Unit,
    onWeightChange: (Int) -> Unit,
) {
    val colors = AppTheme.colors
    Column(modifier = Modifier.fillMaxWidth().keepInViewWhileEditing()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                FieldLabel("优先级")
                Stepper(
                    value = priority,
                    onValueChange = onPriorityChange,
                    inputLabel = "优先级",
                    minValue = Long.MIN_VALUE,
                    maxValue = Long.MAX_VALUE,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                FieldLabel("权重")
                Stepper(
                    value = weight,
                    onValueChange = onWeightChange,
                    inputLabel = "权重",
                    minValue = 0,
                    maxValue = 100,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Text(
            text = "优先级高的渠道先用；同一优先级内按权重分配。",
            color = colors.ink3,
            style = FormHintStyle,
            modifier = Modifier.padding(start = 2.dp, top = 6.dp),
        )
    }
}

@Composable
internal fun TestAndNotesFields(
    state: ChannelFormState,
    targets: ChannelFormErrorTargets,
    onTestModelChange: (String) -> Unit,
    onAutoBanChange: (Boolean) -> Unit,
    onTagChange: (String) -> Unit,
    onRemarkChange: (String) -> Unit,
) {
    FormTextField(
        value = state.testModel,
        onValueChange = onTestModelChange,
        label = "测试模型",
        placeholder = state.models.firstOrNull() ?: "默认使用第一个模型",
        textStyle = PillInputMonoStyle,
        error = state.errors[ChannelFormField.TestModel],
        revealTarget = targets[ChannelFormField.TestModel],
    )
    ToggleRow(
        title = "失败时自动禁用",
        subtitle = "上游返回鉴权失败或额度耗尽时自动停用",
        checked = state.autoBan,
        onCheckedChange = onAutoBanChange,
    )
    Spacer(Modifier.height(6.dp))
    FormTextField(
        value = state.tag,
        onValueChange = onTagChange,
        label = "标签",
        placeholder = "可选，用于批量管理",
        error = state.errors[ChannelFormField.Tag],
        revealTarget = targets[ChannelFormField.Tag],
    )
    Spacer(Modifier.height(6.dp))
    FormTextField(
        value = state.remark,
        onValueChange = onRemarkChange,
        label = "备注",
        placeholder = "仅管理员可见",
        singleLine = false,
    )
}
