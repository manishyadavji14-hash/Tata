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

/**
 * Writes a file so a reader never sees half of it: a unique temporary file in the same folder, then one atomic
 * rename over the old file. Two writers of the same file can no longer clash on a shared ".tmp" name.
 */
fun writeAtomically(target: java.io.File, text: String) {
    val dir = target.parentFile ?: throw java.io.IOException("No folder for ${target.name}")
    dir.mkdirs()
    val tmp = java.io.File.createTempFile(target.name + ".", ".tmp", dir)
    try {
        tmp.writeText(text)
        try {
            java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
            java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    } finally {
        if (tmp.exists()) tmp.delete()
    }
}
