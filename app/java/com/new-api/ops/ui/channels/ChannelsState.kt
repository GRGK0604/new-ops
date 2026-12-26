package com.newapi.ops.ui.channels

import com.newapi.ops.ChannelTestOutcome
import com.newapi.ops.data.GroupInfo
import com.newapi.ops.data.model.Channel
import com.newapi.ops.ui.common.PagingState
import com.newapi.ops.ui.common.UiMessage

enum class ChannelStatusFilter(val label: String, val serverParam: String?) {
    All("全部", null),
    Enabled("启用", "enabled"),
    Disabled("已禁用", "disabled"),
}

enum class ChannelSort(
    val label: String,
    val sortBy: String?,
    val sortOrder: String?,
    /** 测速会改写此排序依据的服务端列（`response_time` / `test_time`），测速后需作废旧分页并重取首屏。 */
    val affectedByTest: Boolean = false,
) {
    Priority("默认（优先级）", null, null),
    Id("ID", "id", "desc"),
    Name("名称", "name", "asc"),
    Balance("余额", "balance", "desc"),
    ResponseTime("响应时间", "response_time", "desc", affectedByTest = true),
    TestTime("测试时间", "test_time", "desc", affectedByTest = true),
    ;

    companion object {
        fun fromStoredName(raw: String?): ChannelSort =
            entries.firstOrNull { it.name == raw } ?: Priority
    }
}

enum class TriGroupState {
    All,
    Some,
    None,
}

data class ChannelsState(
    val paging: PagingState = PagingState(),
    val isBatchBusy: Boolean = false,
    val channels: List<Channel> = emptyList(),
    val items: List<ChannelListItem> = emptyList(),
    val statusCounts: List<Int>? = null,
    val typeCounts: Map<Int, Int> = emptyMap(),
    val groups: List<GroupInfo> = emptyList(),
    val query: String = "",
    val isSearching: Boolean = false,
    val statusFilter: ChannelStatusFilter = ChannelStatusFilter.All,
    val selectedType: Int? = null,
    val selectedGroup: String? = null,
    val sort: ChannelSort = ChannelSort.Priority,
    val testingIds: Set<Long> = emptySet(),
    val testResults: Map<Long, ChannelTestOutcome> = emptyMap(),
    val selectedIds: Set<Long> = emptySet(),
    val message: UiMessage? = null,
) {
    val isSelecting: Boolean
        get() = selectedIds.isNotEmpty()

    val hasNonDefaultSortOrType: Boolean
        get() = sort != ChannelSort.Priority || selectedType != null

    val enabledCount: Int
        get() = channels.count { it.isEnabled }
}

/** 已提交给服务端的查询条件。分页会话按它比对首屏与追加。 */
internal data class ChannelQuery(
    val keyword: String,
    val status: ChannelStatusFilter,
    val type: Int?,
    val group: String?,
    val sort: ChannelSort,
)

internal fun ChannelsState.toQuery() = ChannelQuery(
    keyword = query.trim(),
    status = statusFilter,
    type = selectedType,
    group = selectedGroup,
    sort = sort,
)
