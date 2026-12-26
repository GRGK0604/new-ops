package com.newapi.ops.ui.channels

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.newapi.ops.ui.components.AppBottomSheet
import com.newapi.ops.ui.components.SearchField
import com.newapi.ops.ui.components.bleedHorizontally
import com.newapi.ops.ui.theme.AppTheme

private val PickerDefaultSelectedStyle = PickerCustomRowStyle.copy(fontWeight = FontWeight.SemiBold)

/**
 * 渠道详情「测试模型」单选：候选只来自渠道自己的模型列表，第一行是「默认」（不指定模型，由服务端用渠道的测试模型）。
 * 只影响接下来的测速，不改渠道设置。模型多时以半屏打开、支持搜索（拖顶部栏或点搜索框展开为全屏）；
 * 选中项与 [TargetModelPickerSheet] 一样只把文字变 primary + 对勾。
 */
@Composable
internal fun TestModelPickerSheet(
    models: List<String>,
    current: String?,
    channelTestModel: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    var query by remember { mutableStateOf("") }
    val trimmed = query.trim()
    val filtered = remember(models, trimmed) { filterModels(models.distinct(), trimmed) }
    val searchable = models.size > TestModelSearchThreshold

    AppBottomSheet(
        onDismissRequest = onDismiss,
        expandable = searchable,
        title = "测试模型",
        subtitle = "只用于这次测速，不会改动渠道设置",
    ) {
        if (searchable) {
            SearchField(
                query = query,
                onQueryChange = { query = it },
                placeholder = "搜索渠道里的模型",
                onSearch = {
                    filtered.firstOrNull()?.let {
                        onSelect(it)
                        close()
                    }
                },
                modifier = Modifier.expandSheetOnFocus(),
            )
            Spacer(Modifier.height(8.dp))
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = searchable)
                .bleedHorizontally(12.dp),
        ) {
            if (trimmed.isEmpty()) {
                item(key = "default", contentType = "default") {
                    val isCurrent = current == null
                    val hint = channelTestModel?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { "使用渠道的测试模型 $it" }
                        ?: "渠道没有设置测试模型，由服务端选择"
                    PickerRow(
                        onClick = {
                            onSelect(null)
                            close()
                        },
                        description = if (isCurrent) "默认，$hint，当前选中" else "默认，$hint",
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "默认",
                                color = if (isCurrent) colors.primary else colors.ink,
                                style = if (isCurrent) PickerDefaultSelectedStyle else PickerCustomRowStyle,
                            )
                            Text(text = hint, color = colors.ink3, style = PickerCountStyle)
                        }
                        if (isCurrent) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            modelChoices(filtered, trimmed, current) { model ->
                onSelect(model)
                close()
            }
            if (filtered.isEmpty()) {
                item(key = "no_hits", contentType = "hint") {
                    PickerHint("渠道的模型里没有包含「$trimmed」的")
                }
            }
        }
    }
}

/** 模型超过这个数才给搜索框并用半屏可展开弹层；少的时候按内容高度弹出。 */
private const val TestModelSearchThreshold = 8

/**
 * 渠道详情「测试协议」单选：第一行是「自动」（不传 endpoint_type，按渠道类型自动选择）。
 * 只影响接下来的测速，不改渠道设置；选中项样式与 [TestModelPickerSheet] 一致。
 */
@Composable
internal fun TestEndpointPickerSheet(
    current: ChannelTestEndpoint,
    onSelect: (ChannelTestEndpoint) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = "测试协议",
        subtitle = "只用于这次测速，不会改动渠道设置",
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .bleedHorizontally(12.dp),
        ) {
            items(
                items = ChannelTestEndpoint.entries,
                key = { it.name },
                contentType = { "endpoint" },
            ) { endpoint ->
                val isCurrent = endpoint == current
                val hint = if (endpoint == ChannelTestEndpoint.Auto) "按渠道类型自动选择" else null
                val desc = listOfNotNull(
                    endpoint.label,
                    hint,
                    "当前选中".takeIf { isCurrent },
                ).joinToString("，")
                PickerRow(
                    onClick = {
                        onSelect(endpoint)
                        close()
                    },
                    description = desc,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = endpoint.label,
                            color = if (isCurrent) colors.primary else colors.ink,
                            style = if (isCurrent) PickerDefaultSelectedStyle else PickerCustomRowStyle,
                        )
                        if (hint != null) {
                            Text(text = hint, color = colors.ink3, style = PickerCountStyle)
                        }
                    }
                    if (isCurrent) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
