package com.newapi.ops.ui.channels

import com.newapi.ops.ChannelTestOutcome
import com.newapi.ops.data.model.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * 渠道列表投影的完整输入：原始列表、测速中集合、会话测速结果。
 *
 * 这三个字段共同决定 [ChannelListItem] 列表，任何一项变化都必须经过同一个提交入口
 * （`commitProjection`），由 [ChannelProjection.resolve] 核对后再提交，
 * 避免把按旧输入算好的行投影盖到新状态上。
 */
data class ChannelProjectionInput(
    val channels: List<Channel>,
    val testingIds: Set<Long> = emptySet(),
    val testResults: Map<Long, ChannelTestOutcome> = emptyMap(),
)

/**
 * 一次投影的结果：完整输入 + 对应的行列表。两者总是一起提交，并作为下一轮增量重建的基线。
 *
 * 纯值对象：不含协程与可变状态；输入没变的行直接复用原 [ChannelListItem] 实例。
 */
data class ChannelProjection(
    val input: ChannelProjectionInput,
    val items: List<ChannelListItem>,
) {
    companion object {

        /** 全量投影。首屏替换、删除或重排这类整体变化的场景用它。 */
        fun of(input: ChannelProjectionInput): ChannelProjection = ChannelProjection(
            input = input,
            items = ChannelRowPresenter.presentAll(input.channels, input.testingIds, input.testResults),
        )

        /**
         * 在 [previous] 上增量重建：
         * - id 序列一致：只重建渠道内容、测速中或会话测速结果变化的行，其余复用原实例；
         * - 只在尾部追加：前缀按上面的规则增量重建，新行单独投影；
         * - 删除或重排：退回 [of] 全量重建，行按 id 重新对齐。
         */
        fun rebuild(previous: ChannelProjection?, target: ChannelProjectionInput): ChannelProjection {
            if (previous == null) return of(target)
            val before = previous.input
            if (before == target) return previous
            val oldChannels = before.channels
            val newChannels = target.channels
            if (oldChannels.isEmpty() || previous.items.size != oldChannels.size) return of(target)

            val shared = minOf(oldChannels.size, newChannels.size)
            for (i in 0 until shared) {
                if (oldChannels[i].id != newChannels[i].id) return of(target)
            }
            // 变短只能来自删除（尾部或中间），语义上等同删除，按 id 全量重建。
            if (newChannels.size < oldChannels.size) return of(target)

            val affected = changedIds(before, target, shared)
            if (newChannels.size == oldChannels.size) {
                val items = ChannelRowPresenter.rebuildAffected(
                    currentItems = previous.items,
                    channels = newChannels,
                    affectedIds = affected,
                    testingIds = target.testingIds,
                    testResults = target.testResults,
                )
                return ChannelProjection(target, items)
            }

            val prefixItems = ChannelRowPresenter.rebuildAffected(
                currentItems = previous.items,
                channels = newChannels.subList(0, oldChannels.size),
                affectedIds = affected,
                testingIds = target.testingIds,
                testResults = target.testResults,
            )
            val appended = newChannels.subList(oldChannels.size, newChannels.size)
            return ChannelProjection(
                input = target,
                items = prefixItems + ChannelRowPresenter.presentAll(appended, target.testingIds, target.testResults),
            )
        }

        /**
         * 提交规则：后台按某个输入快照算好的 [prepared] 只有输入与最新 [target] 完全一致时才采用；
         * 期间有新的测速结果或渠道修改，就按最新输入在 [current] 上增量重算，
         * 绝不用旧结果的 items 覆盖新状态。
         */
        fun resolve(
            prepared: ChannelProjection?,
            current: ChannelProjection,
            target: ChannelProjectionInput,
        ): ChannelProjection =
            if (prepared != null && prepared.input == target) prepared else rebuild(current, target)

        /** 前 [count] 行里渠道内容、测速中或会话测速结果发生变化的 id（调用方保证这些行的 id 已对齐）。 */
        private fun changedIds(
            before: ChannelProjectionInput,
            after: ChannelProjectionInput,
            count: Int,
        ): Set<Long> {
            val affected = HashSet<Long>()
            for (i in 0 until count) {
                val previousChannel = before.channels[i]
                val nextChannel = after.channels[i]
                // Channel 的 equals 先比实例，前缀里没变的行是 O(1)。
                if (previousChannel != nextChannel) affected.add(nextChannel.id)
            }
            if (before.testingIds != after.testingIds) {
                for (id in before.testingIds + after.testingIds) {
                    if ((id in before.testingIds) != (id in after.testingIds)) affected.add(id)
                }
            }
            affected.addAll(diffTestResultIds(before.testResults, after.testResults))
            return affected
        }

        internal fun diffTestResultIds(
            previous: Map<Long, ChannelTestOutcome>,
            current: Map<Long, ChannelTestOutcome>,
        ): Set<Long> {
            if (previous === current) return emptySet()
            val changed = HashSet<Long>()
            for ((id, outcome) in current) if (previous[id] != outcome) changed.add(id)
            for (id in previous.keys) if (id !in current) changed.add(id)
            return changed
        }
    }
}

/** 当前状态对应的投影：channels / testingIds / testResults 与 items 由同一个提交入口写入，总是自洽。 */
internal fun ChannelsState.projection() = ChannelProjection(
    input = ChannelProjectionInput(channels, testingIds, testResults),
    items = items,
)

/**
 * 渠道列表投影的唯一提交入口。所有会改动原始列表、测速中集合或会话测速结果的路径都必须经过这里：
 *
 * - [next] 在最新状态上求值，给出本次操作想要的完整投影输入：首屏是整体替换，追加是与最新列表合并，
 *   局部操作是在最新列表上改写；测速中集合与会话测速结果一律取最新值。
 * - [prepared] 是提前在后台按某个快照算好的结果，只在输入与 [next] 完全一致时才采用；
 *   期间有新的测速结果、错误或渠道修改，就按最新输入在现有行上增量重算。
 * - [apply] 只负责其他字段（分页、选择、提示），三个投影字段统一由这里写回。
 */
internal fun MutableStateFlow<ChannelsState>.commitProjection(
    prepared: ChannelProjection? = null,
    next: (ChannelsState) -> ChannelProjectionInput,
    apply: (ChannelsState, ChannelProjection) -> ChannelsState = { st, _ -> st },
) {
    update { st ->
        val target = next(st)
        val projection = ChannelProjection.resolve(prepared, st.projection(), target)
        apply(st, projection).copy(
            channels = projection.input.channels,
            items = projection.items,
            testingIds = projection.input.testingIds,
            testResults = projection.input.testResults,
        )
    }
}
