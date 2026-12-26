package com.newapi.ops.ui.channels

import com.newapi.ops.ui.components.keepInViewWhileEditing
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.SubdirectoryArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.newapi.ops.ui.components.FormNote
import com.newapi.ops.ui.components.FormTextField
import com.newapi.ops.ui.components.PillButton
import com.newapi.ops.ui.components.PillTextField
import com.newapi.ops.ui.components.SegmentedControl
import com.newapi.ops.ui.components.TextLinkAction
import com.newapi.ops.ui.components.flashBackground
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.FormHintStyle
import com.newapi.ops.ui.theme.FormLabelStyle
import com.newapi.ops.ui.theme.MonoTextStyle
import com.newapi.ops.ui.theme.Motion
import com.newapi.ops.ui.theme.PillInputMonoStyle
import com.newapi.ops.ui.theme.PillInputStyle

@Composable
internal fun ModelMappingSection(
    mode: MappingEditMode,
    rows: List<MappingRow>,
    jsonText: String,
    error: String?,
    onSwitchMode: (MappingEditMode) -> Unit,
    onAddRow: () -> Long,
    onUpdateFrom: (Long, String) -> Unit,
    onRemoveRow: (Long) -> Unit,
    onOpenPicker: (Long) -> Unit,
    onUpdateJson: (String) -> Unit,
    onApplyTemplate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val density = LocalDensity.current
    val modeLabels = remember { MappingEditMode.entries.map { it.label } }
    val swapOffsetPx = remember(density) { with(density) { 4.dp.roundToPx() } }
    // 首次组合时已有的行不播放 mapIn；之后新加入的行才播放。
    val knownIds = remember { rows.mapTo(HashSet()) { it.id } }
    // 仅由点击「添加映射」触发一次自动聚焦，与入场动画集合解耦。
    var pendingFocusRowId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(mode) {
        if (mode != MappingEditMode.Visual) pendingFocusRowId = null
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "模型重定向", color = colors.ink2, style = FormLabelStyle, modifier = Modifier.padding(start = 2.dp))
            SegmentedControl(
                options = modeLabels,
                selectedIndex = mode.ordinal,
                onSelect = { onSwitchMode(MappingEditMode.entries[it]) },
                compact = true,
            )
        }
        Text(
            text = "请求里用的模型名 → 实际发给上游的模型名",
            color = colors.ink3,
            style = FormHintStyle,
            modifier = Modifier.padding(start = 2.dp, end = 2.dp, bottom = 12.dp),
        )

        // JSON 模式下输入框、「填入模板」和下方错误是一组，聚焦时一起停在键盘和保存栏上方；
        // 可视模式由每一行自己成组（见 MappingVisualRow），这里不再套一层。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (mode == MappingEditMode.Json) Modifier.keepInViewWhileEditing() else Modifier),
        ) {
            AnimatedContent(
                targetState = mode,
                transitionSpec = { Motion.swapInContent(swapOffsetPx) },
                label = "mapping_mode",
            ) { activeMode ->
                when (activeMode) {
                    MappingEditMode.Visual -> Column(modifier = Modifier.fillMaxWidth()) {
                        if (rows.isEmpty()) {
                            Text(
                                text = "还没有映射，请求里的模型名会原样发给上游",
                                color = colors.ink3,
                                style = FormHintStyle,
                                modifier = Modifier.padding(start = 2.dp, end = 2.dp, bottom = 12.dp),
                            )
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                rows.forEach { row ->
                                    key(row.id) {
                                        val isNew = remember { knownIds.add(row.id) }
                                        MappingVisualRow(
                                            row = row,
                                            animateIn = isNew,
                                            requestFocus = pendingFocusRowId == row.id,
                                            onFocusHandled = {
                                                if (pendingFocusRowId == row.id) pendingFocusRowId = null
                                            },
                                            onFromChange = { onUpdateFrom(row.id, it) },
                                            onPickTarget = { onOpenPicker(row.id) },
                                            onRemove = { onRemoveRow(row.id) },
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PillButton(
                                text = "添加映射",
                                icon = Icons.Default.Add,
                                onClick = { pendingFocusRowId = onAddRow() },
                                modifier = Modifier.weight(1f),
                            )
                            TextLinkAction(text = "填入模板", onClick = onApplyTemplate)
                        }
                    }
                    MappingEditMode.Json -> Column(modifier = Modifier.fillMaxWidth()) {
                        FormTextField(
                            value = jsonText,
                            onValueChange = onUpdateJson,
                            placeholder = "{\"gpt-4o\": \"gpt-4.1\"}",
                            singleLine = false,
                            textStyle = JsonInputStyle,
                            isError = error != null,
                            modifier = Modifier.heightIn(min = 136.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextLinkAction(text = "填入模板", onClick = onApplyTemplate)
                        }
                    }
                }
            }

            FormNote(text = error, isError = true)
        }
    }
}

private val JsonInputStyle = MonoTextStyle.copy(fontSize = 13.sp, lineHeight = 20.sp)

/**
 * 原型 `.map-r`：上行是描边输入胶囊（请求模型，可输入）+ 36dp 删除钮，
 * 下行缩进一格、带折线箭头，是填充底色的选择胶囊（目标模型，点开选择）。
 * 新行 `mapIn`（200ms 淡入 + 上移 6dp），删除 `tagOut`（120ms 淡出 + 缩到 0.85）后再移除，
 * 选完目标模型后选择胶囊 700ms primary-soft 闪烁。
 */
@Composable
private fun MappingVisualRow(
    row: MappingRow,
    animateIn: Boolean,
    requestFocus: Boolean,
    onFocusHandled: () -> Unit,
    onFromChange: (String) -> Unit,
    onPickTarget: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = AppTheme.colors
    val density = LocalDensity.current
    val appear = remember { Animatable(if (animateIn) 0f else 1f) }
    val leave = remember { Animatable(1f) }
    var removing by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val liftPx = remember(density) { with(density) { 6.dp.toPx() } }

    LaunchedEffect(Unit) {
        if (animateIn) {
            appear.animateTo(1f, Motion.enterTween(Motion.Medium))
        }
    }
    // 「添加映射」这一次点击的聚焦请求：等这一行进入组合（输入框的 focusRequester 已挂上）后才执行，随即消费。
    LaunchedEffect(requestFocus) {
        if (requestFocus) {
            focusRequester.requestFocus()
            onFocusHandled()
        }
    }
    LaunchedEffect(removing) {
        if (removing) {
            leave.animateTo(0f, Motion.exitTween(Motion.Fast))
            onRemove()
        }
    }

    // 请求模型输入 + 目标模型选择是一组：聚焦输入框时整组滚到键盘和保存栏上方，输完可以直接点下一行去选目标模型。
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .keepInViewWhileEditing()
            .graphicsLayer {
                val a = appear.value
                val l = leave.value
                alpha = a * l
                translationY = -liftPx * (1f - a)
                val s = 0.85f + 0.15f * l
                scaleX = s
                scaleY = s
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PillTextField(
                value = row.from,
                onValueChange = onFromChange,
                placeholder = "请求里的模型名",
                mono = true,
                focusRequester = focusRequester,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(enabled = !removing) { removing = true }
                    .semantics {
                        contentDescription = "删除映射 ${row.from}"
                        role = Role.Button
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Close, contentDescription = null, tint = colors.ink3, modifier = Modifier.size(20.dp))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.SubdirectoryArrowRight,
                contentDescription = null,
                tint = colors.ink3,
                modifier = Modifier.width(22.dp).size(18.dp),
            )
            val hasTarget = row.to.isNotBlank()
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .flashBackground(flashKey = row.to, base = colors.bg2, shapeRadius = 20.dp)
                    .clickable(onClick = onPickTarget)
                    .clearAndSetSemantics {
                        contentDescription = if (hasTarget) "实际调用 ${row.to}" else "选择实际调用的模型"
                        role = Role.DropdownList
                        onClick { onPickTarget(); true }
                    }
                    .padding(start = 14.dp, end = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (hasTarget) row.to else "选择实际调用的模型",
                    color = if (hasTarget) colors.ink else colors.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = if (hasTarget) PillInputMonoStyle else PillInputStyle,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = colors.ink3, modifier = Modifier.size(18.dp))
            }
        }
    }
}
