package com.newapi.ops.ui.channels

import com.newapi.ops.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelPresenterAndBatchTest {

    private fun ch(id: Long, name: String = "ch-$id", group: String = "default", status: Int = Channel.STATUS_ENABLED, latency: Int = 120) =
        Channel(id = id, name = name, group = group, status = status, responseTime = latency)

    @Test
    fun rebuildAffectedOnlyReconstructsTargetedRows() {
        val channels = listOf(ch(1), ch(2), ch(3))
        val initial = ChannelRowPresenter.presentAll(channels, emptySet(), emptyMap())

        val updatedChannels = channels.map { if (it.id == 2L) it.copy(responseTime = 450) else it }
        val rebuilt = ChannelRowPresenter.rebuildAffected(
            currentItems = initial,
            channels = updatedChannels,
            affectedIds = setOf(2L),
            testingIds = emptySet(),
            inlineTestErrors = emptyMap(),
        )

        assertSame(initial[0], rebuilt[0])
        assertNotSame(initial[1], rebuilt[1])
        assertSame(initial[2], rebuilt[2])
        assertEquals(450, rebuilt[1].channel.responseTime)
    }

    @Test
    fun applyTriStatesRespectsAllNoneAndSome() {
        val next = ChannelBatchEditor.applyTriStates(
            currentGroups = listOf("default", "vip"),
            triStates = mapOf(
                "vip" to TriGroupState.None,
                "svip" to TriGroupState.All,
                "default" to TriGroupState.Some,
            ),
        )
        assertEquals(listOf("default", "svip"), next)
    }

    @Test
    fun planBulkGroupsRejectsEmptyResultAndSkipsUnchanged() {
        val targets = listOf(ch(1, group = "default"), ch(2, group = "default,vip"))
        assertEquals(
            BulkGroupPlan.EmptyGroupNotAllowed,
            ChannelBatchEditor.planBulkGroups(targets, mapOf("default" to TriGroupState.None)),
        )
        val plan = ChannelBatchEditor.planBulkGroups(targets, mapOf("vip" to TriGroupState.All))
        assertTrue(plan is BulkGroupPlan.Ready)
        assertEquals(listOf(1L), (plan as BulkGroupPlan.Ready).changedChannels.map { it.id })
    }
}
