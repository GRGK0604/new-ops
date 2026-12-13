package com.newapi.ops.ui.channels

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.data.model.Channel
import com.newapi.ops.data.model.ChannelTypes
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.AppPrimaryButton
import com.newapi.ops.ui.components.LocalMenuBleed
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.RadioDot
import com.newapi.ops.ui.components.SelectableChip
import com.newapi.ops.ui.components.bleedHorizontally
import com.newapi.ops.ui.theme.AppTheme
import com.newapi.ops.ui.theme.AppTypography
import com.newapi.ops.util.formatRatio

private val LabelMediumSemiBoldStyle = AppTypography.labelMedium.copy(fontWeight = FontWeight.SemiBold)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ChannelSortFilterSheet(
    currentSort: ChannelSort,
    currentType: Int?,
    typeCounts: Map<Int, Int>,
    enabledCount: Int,
    groupCount: Int,
    onSelectSort: (ChannelSort) -> Unit,
    onApplyType: (Int?) -> Unit,
    onTestAllEnabled: () -> Unit,
    onCreateChannel: () -> Unit,
    onManageGroups: () -> Unit,
    onDeleteDisabled: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    var pickedType by remember(currentType) { mutableStateOf(currentType) }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "排序与筛选",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = "排序方式",
                color = colors.ink2,
                style = LabelMediumSemiBoldStyle,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            ChannelSort.entries.forEach { sort ->
                val selected = currentSort == sort
                MenuRow(
                    title = sort.label,
                    onClick = {
                        onSelectSort(sort)
                        close()
                    },
                    trailing = {
                        RadioDot(selected = selected)
                    },
                )
            }

            if (typeCounts.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "渠道类型",
                    color = colors.ink2,
                    style = LabelMediumSemiBoldStyle,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                val sortedTypes = remember(typeCounts) { typeCounts.entries.sortedByDescending { it.value } }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sortedTypes.forEach { (typeId, count) ->
                        val isSelected = pickedType == typeId
                        SelectableChip(
                            label = ChannelTypes.nameOf(typeId),
                            badge = count.toString(),
                            selected = isSelected,
                            onClick = { pickedType = if (isSelected) null else typeId },
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = "快捷操作",
                color = colors.ink2,
                style = LabelMediumSemiBoldStyle,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            MenuRow(
                title = "测速全部启用渠道",
                icon = Icons.Default.Bolt,
                trailingText = if (enabledCount > 0) "$enabledCount 个" else null,
                onClick = {
                    onTestAllEnabled()
                    close()
                },
            )
            MenuRow(
                title = "新建渠道",
                icon = Icons.Default.Add,
                onClick = { close(onCreateChannel) },
            )
            MenuRow(
                title = "管理分组",
                icon = Icons.Outlined.Folder,
                trailingText = if (groupCount > 0) "$groupCount 个" else null,
                onClick = { close(onManageGroups) },
            )
            MenuRow(
                title = "清理已禁用渠道",
                icon = Icons.Outlined.Delete,
                danger = true,
                onClick = { close(onDeleteDisabled) },
            )

            if (typeCounts.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                AppPrimaryButton(
                    text = "完成",
                    onClick = {
                        onApplyType(pickedType)
                        close()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BulkGroupSheet(
    selectedChannels: List<Channel>,
    groups: List<GroupInfo>,
    onApply: (Map<String, TriGroupState>) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    val initialStates = remember(selectedChannels, groups) {
        groups.associate { grp ->
            val cnt = selectedChannels.count { grp.name in it.groupList }
            grp.name to when (cnt) {
                selectedChannels.size -> TriGroupState.All
                0 -> TriGroupState.None
                else -> TriGroupState.Some
            }
        }
    }
    val states = remember(initialStates) {
        mutableStateMapOf<String, TriGroupState>().apply { putAll(initialStates) }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "设置 ${selectedChannels.size} 个渠道的分组",
        subtitle = "勾选为全部加入，空白为全部移出，半选保持原样",
    ) {
        val bleed = LocalMenuBleed.current
        Column(
            modifier = Modifier
                .bleedHorizontally(bleed)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = bleed),
        ) {
            groups.forEach { grp ->
                val cur = states[grp.name] ?: TriGroupState.None
                val init = initialStates[grp.name] ?: TriGroupState.None
                val memberCount = selectedChannels.count { grp.name in it.groupList }
                val titleText = if (grp.ratio != null) {
                    "${grp.name} · ${formatRatio(grp.ratio)}"
                } else {
                    grp.name
                }
                val stateLabel = when (cur) {
                    TriGroupState.All -> "全部加入"
                    TriGroupState.Some -> "保持原样"
                    TriGroupState.None -> "全部移出"
                }
                val toggleGroup = {
                    states[grp.name] = when (cur) {
                        TriGroupState.All -> TriGroupState.None
                        TriGroupState.None -> if (init == TriGroupState.Some) TriGroupState.Some else TriGroupState.All
                        TriGroupState.Some -> TriGroupState.All
                    }
                }
                Row(
                    modifier = Modifier
                        .bleedHorizontally(bleed)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = toggleGroup)
                        .clearAndSetSemantics {
                            contentDescription = "$titleText，已选渠道中有 $memberCount 个在此分组"
                            stateDescription = stateLabel
                            role = Role.Checkbox
                            onClick { toggleGroup(); true }
                        }
                        .padding(horizontal = if (bleed > 0.dp) bleed else 8.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TriStateCheckboxBox(state = cur)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = titleText,
                            color = colors.ink,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = "已选渠道中有 $memberCount 个在此分组",
                            color = colors.ink3,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            AppPrimaryButton(
                text = "应用",
                onClick = {
                    onApply(states.toMap())
                    close()
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun TriStateCheckboxBox(state: TriGroupState) {
    val colors = AppTheme.colors
    val filled = state != TriGroupState.None
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(if (filled) colors.primary else Color.Transparent)
            .border(
                width = 1.5.dp,
                color = if (filled) colors.primary else colors.lineStrong,
                shape = RoundedCornerShape(5.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            TriGroupState.All -> Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "全部加入",
                tint = colors.onPrimary,
                modifier = Modifier.size(14.dp),
            )
            TriGroupState.Some -> Icon(
                imageVector = Icons.Default.Remove,
                contentDescription = "保持原样",
                tint = colors.onPrimary,
                modifier = Modifier.size(14.dp),
            )
            TriGroupState.None -> Unit
        }
    }
}
