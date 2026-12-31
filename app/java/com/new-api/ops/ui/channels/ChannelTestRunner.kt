package com.newapi.ops.ui.channels

import com.newapi.ops.ChannelTestOutcome
import com.newapi.ops.data.ChannelApi
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class ChannelTestSummary(
    val passed: Int,
    val failed: Int,
)

/**
 * 渠道并发测速调度器，复用在「全部启用测速」和「批量选中测速」两处。
 * 信号量限制并发网络请求数，按渠道 ID 交付不可变结果，由宿主 ViewModel 局部更新受影响的行。
 */
class ChannelTestRunner(private val channelApi: ChannelApi) {
    // 单个测速和批量测速可同时发起，同一列表的所有任务共享并发上限。
    private val permits = Semaphore(4)

    suspend fun run(
        channelIds: List<Long>,
        onOutcome: (ChannelTestOutcome) -> Unit,
    ): ChannelTestSummary {
        val passed = coroutineScope {
            channelIds.map { channelId ->
                async {
                    permits.withPermit {
                        val outcome = try {
                            val res = channelApi.test(channelId)
                            ChannelTestOutcome.Passed(
                                channelId = channelId,
                                latencyMs = res.latencyMs,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            ChannelTestOutcome.Failed(
                                channelId = channelId,
                                error = shortenServerMessage(e.message ?: "测速失败"),
                            )
                        }
                        onOutcome(outcome)
                        outcome is ChannelTestOutcome.Passed
                    }
                }
            }.awaitAll().count { it }
        }
        return ChannelTestSummary(passed = passed, failed = channelIds.size - passed)
    }
}
