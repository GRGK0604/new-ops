package com.newapi.ops.ui.channels

import com.newapi.ops.data.ChannelApi
import com.newapi.ops.data.model.Channel
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException

data class GroupChangeRecord(
    val channelId: Long,
    val previousGroup: String,
    val appliedGroup: String,
)

sealed interface BulkGroupPlan {
    data object EmptyGroupNotAllowed : BulkGroupPlan
    data object NoChanges : BulkGroupPlan
    data class Ready(val changedChannels: List<Channel>) : BulkGroupPlan
}

data class BulkGroupApplyResult(
    val succeeded: List<GroupChangeRecord>,
    val failed: List<Pair<Long, String>>,
) {
    fun formatSummary(): String = when {
        failed.isEmpty() && succeeded.isEmpty() -> "所选渠道分组未变化"
        failed.isEmpty() -> "已更新 ${succeeded.size} 个渠道的分组"
        succeeded.isEmpty() -> {
            val detail = failed.joinToString("；") { (id, err) -> "#$id $err" }
            "批量更新分组失败（${failed.size} 个）：$detail"
        }
        else -> {
            val detail = failed.joinToString("；") { (id, err) -> "#$id $err" }
            "已更新 ${succeeded.size} 个，失败 ${failed.size} 个：$detail"
        }
    }
}

data class BulkGroupUndoResult(
    val restored: Int,
    val skipped: List<Long>,
    val failed: List<Pair<Long, String>>,
) {
    fun formatSummary(): String = buildString {
        when {
            failed.isEmpty() && skipped.isEmpty() -> append("已撤销 $restored 个渠道的分组修改")
            restored > 0 -> append("已撤销 $restored 个渠道的分组修改")
            failed.isNotEmpty() -> append("撤销分组修改失败")
            else -> append("未撤销")
        }
        if (skipped.isNotEmpty()) {
            append("；跳过 ${skipped.size} 个已被改动的渠道（")
            append(skipped.joinToString("、") { "#$it" })
            append("）")
        }
        if (failed.isNotEmpty()) {
            append("；失败 ${failed.size} 个：")
            append(failed.joinToString("；") { (id, err) -> "#$id $err" })
        }
    }
}

/**
 * 渠道批量变更执行器：负责批量启停、批量删除、批量分组修改与撤销，
 * 返回逐项成功/失败/跳过与可撤销记录，不直接持有或修改 ViewModel 状态。
 */
class ChannelBatchEditor(
    private val channelApi: ChannelApi,
) {
    suspend fun setStatus(ids: List<Long>, targetStatus: Int) {
        channelApi.batchSetStatus(ids, targetStatus)
    }

    suspend fun restoreStatus(enableIds: List<Long>, disableIds: List<Long>) {
        if (enableIds.isNotEmpty()) {
            channelApi.batchSetStatus(enableIds, Channel.STATUS_ENABLED)
        }
        if (disableIds.isNotEmpty()) {
            channelApi.batchSetStatus(disableIds, Channel.STATUS_MANUAL_DISABLED)
        }
    }

    suspend fun deleteBatch(ids: List<Long>): Int = channelApi.deleteBatch(ids)

    suspend fun deleteDisabled(): Int = channelApi.deleteDisabled()

    suspend fun applyBulkGroups(
        channels: List<Channel>,
        triStates: Map<String, TriGroupState>,
    ): BulkGroupApplyResult {
        val succeeded = mutableListOf<GroupChangeRecord>()
        val failed = mutableListOf<Pair<Long, String>>()
        for (ch in channels) {
            try {
                val fresh = channelApi.getById(ch.id)
                val nextGroups = applyTriStates(fresh.groupList, triStates)
                if (nextGroups.isEmpty()) {
                    failed.add(ch.id to "至少保留一个分组")
                    continue
                }
                val nextGroupCsv = nextGroups.joinToString(",")
                if (nextGroupCsv == fresh.groupList.joinToString(",")) {
                    continue
                }
                channelApi.update(fresh.toUpdateRequest(group = nextGroupCsv))
                succeeded.add(
                    GroupChangeRecord(
                        channelId = ch.id,
                        previousGroup = fresh.group,
                        appliedGroup = nextGroupCsv,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed.add(ch.id to shortenServerMessage(e.message ?: "更新失败", maxChars = 28))
            }
        }
        return BulkGroupApplyResult(succeeded = succeeded, failed = failed)
    }

    /**
     * 撤销批量分组：先重读每个渠道，只有当前分组仍等于这次批改写入的分组（按规范化后的集合比较）才改回；
     * 期间被别处改过的渠道跳过，避免覆盖后来合法的修改。
     */
    suspend fun undoBulkGroups(records: List<GroupChangeRecord>): BulkGroupUndoResult {
        var restored = 0
        val skipped = mutableListOf<Long>()
        val failed = mutableListOf<Pair<Long, String>>()
        for (rec in records) {
            try {
                val fresh = channelApi.getById(rec.channelId)
                if (!sameGroupSet(fresh.group, rec.appliedGroup)) {
                    skipped.add(rec.channelId)
                    continue
                }
                channelApi.update(fresh.toUpdateRequest(group = rec.previousGroup))
                restored++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed.add(rec.channelId to shortenServerMessage(e.message ?: "撤销失败", maxChars = 28))
            }
        }
        return BulkGroupUndoResult(restored = restored, skipped = skipped, failed = failed)
    }

    companion object {
        /** 按规范化后的分组集合比较两个逗号分隔的分组串（忽略顺序、空白和空项）。 */
        fun sameGroupSet(a: String, b: String): Boolean = normalizeGroups(a) == normalizeGroups(b)

        fun normalizeGroups(csv: String): Set<String> =
            csv.split(',').map { it.trim() }.filterTo(HashSet()) { it.isNotEmpty() }

        /** 按三态勾选规则变换单个渠道的分组列表，保持原有顺序并去重。 */
        fun applyTriStates(
            currentGroups: List<String>,
            triStates: Map<String, TriGroupState>,
        ): List<String> {
            val nextSet = LinkedHashSet(currentGroups)
            for ((group, state) in triStates) {
                when (state) {
                    TriGroupState.All -> nextSet.add(group)
                    TriGroupState.None -> nextSet.remove(group)
                    TriGroupState.Some -> Unit
                }
            }
            return nextSet.toList()
        }

        /** 校验并筛出真正需要提交的渠道（纯函数）。 */
        fun planBulkGroups(
            targets: List<Channel>,
            triStates: Map<String, TriGroupState>,
        ): BulkGroupPlan {
            val planned = targets.map { ch -> ch to applyTriStates(ch.groupList, triStates) }
            if (planned.any { it.second.isEmpty() }) return BulkGroupPlan.EmptyGroupNotAllowed
            val changed = planned
                .filter { (ch, next) -> next.joinToString(",") != ch.groupList.joinToString(",") }
                .map { it.first }
            return if (changed.isEmpty()) BulkGroupPlan.NoChanges else BulkGroupPlan.Ready(changed)
        }
    }
}
