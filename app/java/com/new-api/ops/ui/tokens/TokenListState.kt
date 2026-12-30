package com.newapi.ops.ui.tokens

import com.newapi.ops.data.model.Token
import com.newapi.ops.ui.common.ClipboardCopy
import com.newapi.ops.ui.common.PagingState
import com.newapi.ops.ui.common.StatusLevel
import com.newapi.ops.ui.common.UiMessage

enum class TokenStatusFilter(val label: String) {
    All("全部"),
    Available("可用"),
    Attention("需注意"),
    Inactive("已停用"),
}

enum class TokenSort(val label: String) {
    Recent("最近使用"),
    Created("创建时间（新→旧）"),
    Remain("剩余额度（少→多）"),
    Used("已用额度（多→少）"),
    Name("名称"),
}

data class TokenListItem(
    val token: Token,
    val displayName: String,
    val subtitleText: String,
    val quotaText: String,
    val isZeroQuota: Boolean,
    val usedFraction: Float?,
    val level: StatusLevel,
    val accessibilityText: String,
)

data class TokensState(
    val paging: PagingState = PagingState(),
    val isBatchBusy: Boolean = false,
    val rawTokens: List<Token> = emptyList(),
    val tokens: List<Token> = emptyList(),
    val items: List<TokenListItem> = emptyList(),
    val statusCounts: List<Int>? = null,
    val snapshotNowSec: Long = System.currentTimeMillis() / 1000L,
    val query: String = "",
    val isSearching: Boolean = false,
    val statusFilter: TokenStatusFilter = TokenStatusFilter.All,
    val sort: TokenSort = TokenSort.Created,
    val selectedIds: Set<Long> = emptySet(),
    val message: UiMessage? = null,
    val clipboardCopy: ClipboardCopy? = null,
) {
    val isSelecting: Boolean
        get() = selectedIds.isNotEmpty()

    val hasNonDefaultSort: Boolean
        get() = sort != TokenSort.Created
}
