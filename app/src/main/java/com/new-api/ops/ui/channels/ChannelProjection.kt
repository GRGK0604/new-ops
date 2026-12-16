package com.newapi.ops.ui.channels

import com.newapi.ops.data.model.Channel

/**
 * 渠道列表投影的完整输入：原始列表、测速中集合、行内错误。
 *
 * 这三个字段共同决定 [ChannelListItem] 列表，任何一项变化都必须经过同一个提交入口
 * （`ChannelsViewModel.commitProjection`），由 [ChannelProjection.resolve] 核对后再提交，
 * 避免把按旧输入算好的行投影盖到新状态上。
 */
data class ChannelProjectionInput(
    val channels: List<Channel>,
    val testingIds: Set<Long> = emptySet(),
    val inlineTestErrors: Map<Long, String> = emptyMap(),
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
            items = ChannelRowPresenter.presentAll(input.channels, input.testingIds, input.inlineTestErrors),
        )

        /**
         * 在 [previous] 上增量重建：
         * - id 序列一致：只重建渠道内容、测速中或行内错误变化的行，其余复用原实例；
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
                    inlineTestErrors = target.inlineTestErrors,
                )
                return ChannelProjection(target, items)
            }

            val prefixItems = ChannelRowPresenter.rebuildAffected(
                currentItems = previous.items,
                channels = newChannels.subList(0, oldChannels.size),
                affectedIds = affected,
                testingIds = target.testingIds,
                inlineTestErrors = target.inlineTestErrors,
            )
            val appended = newChannels.subList(oldChannels.size, newChannels.size)
            return ChannelProjection(
                input = target,
                items = prefixItems + ChannelRowPresenter.presentAll(appended, target.testingIds, target.inlineTestErrors),
            )
        }

        /**
         * 提交规则：后台按某个输入快照算好的 [prepared] 只有输入与最新 [target] 完全一致时才采用；
         * 期间有新的测速结果、行内错误或渠道修改，就按最新输入在 [current] 上增量重算，
         * 绝不用旧结果的 items 覆盖新状态。
         */
        fun resolve(
            prepared: ChannelProjection?,
            current: ChannelProjection,
            target: ChannelProjectionInput,
        ): ChannelProjection =
            if (prepared != null && prepared.input == target) prepared else rebuild(current, target)

        /** 前 [count] 行里渠道内容、测速中或行内错误发生变化的 id（调用方保证这些行的 id 已对齐）。 */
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
            if (before.inlineTestErrors != after.inlineTestErrors) {
                for (id in before.inlineTestErrors.keys + after.inlineTestErrors.keys) {
                    if (before.inlineTestErrors[id] != after.inlineTestErrors[id]) affected.add(id)
                }
            }
            return affected
        }
    }
}
