package com.newapi.ops.util

import kotlinx.coroutines.CancellationException

/** 同 [runCatching]，但不吞掉协程取消。 */
inline fun <T> runSuspendCatching(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }
