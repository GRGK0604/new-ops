package com.newapi.ops.ui.channels

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.newapi.ops.data.model.ChannelTypes
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.MenuRow
import com.newapi.ops.ui.components.RadioDot
import com.newapi.ops.ui.components.SearchField
import java.util.Locale

@Composable
internal fun ChannelTypePickerSheet(
    selectedType: Int,
    defaultBaseUrls: Map<Int, String>,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query) {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) {
            ChannelTypes.selectableOptions
        } else {
            ChannelTypes.selectableOptions.filter {
                it.name.lowercase(Locale.US).contains(q) || it.id.toString() == q
            }
        }
    }

    // 半屏打开：列表上下滑只滚列表；向上拖顶部栏或点搜索框展开为全屏（点搜索框时展开与键盘上升是同一段位移）。
    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "选择渠道类型",
        expandable = true,
    ) {
        SearchField(
            query = query,
            onQueryChange = { query = it },
            placeholder = "搜索类型名称或 ID",
            modifier = Modifier.expandSheetOnFocus(),
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            items(
                items = filtered,
                key = { it.id },
                contentType = { "type" },
            ) { option ->
                MenuRow(
                    title = "${option.name} (#${option.id})",
                    subtitle = defaultBaseUrls[option.id]?.takeIf { it.isNotBlank() },
                    onClick = {
                        onSelect(option.id)
                        close()
                    },
                    trailing = { RadioDot(selected = option.id == selectedType) },
                )
            }
        }
    }
}
