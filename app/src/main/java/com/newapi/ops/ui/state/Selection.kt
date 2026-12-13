package com.newapi.ops.ui.state

/**
 * 列表刷新后协调多选：查询被替换时清空；同一查询刷新后只保留仍在列表里的项。
 * 选择范围是「当前查询已加载且可操作」的项。
 */
fun <K> reconcileSelection(selected: Set<K>, loadedIds: Set<K>, queryReplaced: Boolean): Set<K> = when {
    selected.isEmpty() -> selected
    queryReplaced -> emptySet()
    loadedIds.containsAll(selected) -> selected
    else -> selected.filterTo(LinkedHashSet()) { it in loadedIds }
}

/** 「全选」按集合比较，而不是只比数量。 */
fun <K> isAllSelected(selected: Set<K>, loadedIds: Set<K>): Boolean =
    loadedIds.isNotEmpty() && selected == loadedIds

/** 全选按钮：已全选则清空，否则选中全部已加载项。 */
fun <K> toggleSelectAll(selected: Set<K>, loadedIds: Set<K>): Set<K> =
    if (isAllSelected(selected, loadedIds)) emptySet() else loadedIds

/** 执行批量操作前，把确认时冻结的目标与当前列表比对：[valid] 照常执行，[stale] 已不在列表里，跳过并提示。 */
data class FrozenTargets<K>(val valid: List<K>, val stale: Int)

fun <K> resolveFrozenTargets(frozen: Collection<K>, loadedIds: Set<K>): FrozenTargets<K> {
    val valid = frozen.filter { it in loadedIds }
    return FrozenTargets(valid, frozen.size - valid.size)
}
