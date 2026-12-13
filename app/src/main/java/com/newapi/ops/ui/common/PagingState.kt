package com.newapi.ops.ui.common

/** 分页的展示状态。查询、游标与结果的归属见 `ui/state/paging/PageSession`。 */
data class PagingState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: String? = null,
    val loadMoreError: String? = null,
    val totalCount: Long = 0L,
    val hasMore: Boolean = false,
)
