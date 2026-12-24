package com.livechart.app.data

import kotlinx.coroutines.TimeoutCancellationException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Like Kotlin's runCatching, but a cancelled coroutine stays cancelled: leaving a screen, Stop, or a replaced search
 * is not turned into a "failed" result (which used to mark map trains as failed and retry cancelled requests).
 * Time limits (withTimeout) still count as failures, as before.
 */
inline fun <R> safely(block: () -> R): Result<R> = try {
    Result.success(block())
} catch (e: Throwable) {
    e.rethrowIfCancelled()
    Result.failure(e)
}

/** Rethrows coroutine cancellation (but not a time limit running out). Put first in `catch (e: Exception)` blocks. */
fun Throwable.rethrowIfCancelled() {
    if (this is CancellationException && this !is TimeoutCancellationException) throw this
}
