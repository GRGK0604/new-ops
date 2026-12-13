package com.newapi.ops.ui.channels

import com.newapi.ops.data.ChannelApi
import com.newapi.ops.util.shortenServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger

sealed interface ChannelTestOutcome {
    val channelId: Long

    data class Passed(
        override val channelId: Long,
        val latencyMs: Int,
        val testedAtSec: Long,
    ) : ChannelTestOutcome

    data class Failed(
        override val channelId: Long,
        val error: String,
    ) : ChannelTestOutcome
}

data class ChannelTestSummary(
    val passed: Int,
    val failed: Int,
)

/**
 * 渠道并发测速调度器，复用在「全部启用测速」和「批量选中测速」两处。
 * 信号量限制并发网络请求数，按渠道 ID 交付不可变结果，由宿主 ViewModel 局部更新受影响的行。
 */
class ChannelTestRunner(
    private val channelApi: ChannelApi,
    private val concurrency: Int = DEFAULT_CONCURRENCY,
    private val clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
) {
    suspend fun run(
        channelIds: List<Long>,
        onOutcome: (ChannelTestOutcome) -> Unit,
    ): ChannelTestSummary {
        val sem = Semaphore(concurrency)
        val passed = AtomicInteger(0)
        val failed = AtomicInteger(0)
        coroutineScope {
            channelIds.map { channelId ->
                async {
                    sem.withPermit {
                        val outcome = try {
                            val res = channelApi.test(channelId)
                            passed.incrementAndGet()
                            ChannelTestOutcome.Passed(
                                channelId = channelId,
                                latencyMs = res.latencyMs,
                                testedAtSec = clockSec(),
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failed.incrementAndGet()
                            ChannelTestOutcome.Failed(
                                channelId = channelId,
                                error = shortenServerMessage(e.message ?: "测速失败"),
                            )
                        }
                        onOutcome(outcome)
                    }
                }
            }.awaitAll()
        }
        return ChannelTestSummary(passed = passed.get(), failed = failed.get())
    }

    companion object {
        const val DEFAULT_CONCURRENCY = 4
    }
}
