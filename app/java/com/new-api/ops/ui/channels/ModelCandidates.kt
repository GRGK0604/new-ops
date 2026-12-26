package com.newapi.ops.ui.channels

import java.util.Locale

/**
 * 模型选择弹层（「获取上游」多选、模型重定向选目标）共用的候选列表。
 * 只由 [ChannelFormViewModel] 写入（`loadUpstreamModels` 写入结果，连接签名变化时由 `updateFormState` 清空）。
 *
 * [fromUpstream] 为 false 表示拉取失败：[models] 是内置候选（渠道已有 + 类型常用 + 站点内置），
 * 不是上游返回的结果，[error] 是失败原因。界面必须据此标明来源。
 */
data class ModelCandidates(
    val models: List<String>,
    val fromUpstream: Boolean,
    val error: String? = null,
)

/** 拉取失败时的内置候选：渠道已有模型、该类型常用模型、站点内置模型，去重并保持先后顺序。 */
internal fun builtinModelCandidates(
    current: List<String>,
    typeDefaults: List<String>,
    builtin: List<String>,
): List<String> = (current + typeDefaults + builtin).distinct()

/** 搜索：不区分大小写的包含匹配，前缀命中排前，其余按字母序；空查询原样返回。 */
internal fun filterModels(models: List<String>, query: String): List<String> {
    val lower = query.trim().lowercase(Locale.US)
    if (lower.isEmpty()) return models
    return models
        .filter { it.lowercase(Locale.US).contains(lower) }
        .sortedWith(
            compareByDescending<String> { it.lowercase(Locale.US).startsWith(lower) }
                .thenBy { it.lowercase(Locale.US) },
        )
}

/**
 * 确认多选：按候选列表的顺序，返回选中、属于候选、且还不在 [current] 里的模型（去重）。
 * 不在候选里的选择（例如重新获取后上游不再返回的）直接丢弃。
 */
internal fun modelsToAdd(
    current: List<String>,
    candidates: List<String>,
    picked: Set<String>,
): List<String> {
    if (picked.isEmpty()) return emptyList()
    val existing = current.toHashSet()
    return candidates.asSequence()
        .distinct()
        .filter { it in picked && it !in existing }
        .toList()
}

/** 「全选」：把当前可见、还能加入的模型并入已选（搜索时只全选匹配项）。 */
internal fun selectAllVisible(selected: Set<String>, visibleAddable: List<String>): Set<String> =
    if (selected.containsAll(visibleAddable)) selected else selected + visibleAddable
