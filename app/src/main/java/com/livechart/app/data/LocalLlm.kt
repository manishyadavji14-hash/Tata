package com.livechart.app.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Optional on-device language model (Qwen2.5-0.5B-Instruct, 8-bit, ~550 MB) run with
 * Google MediaPipe LLM Inference. Nothing is sent to any server; the model is only
 * downloaded once if the user chooses to.
 */
object LocalLlm {
    const val MODEL_URL =
        "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"
    const val MODEL_BYTES = 546_660_344L
    private const val FILE = "qwen2.5-0.5b-q8.task"

    @Volatile private var engine: LlmInference? = null

    fun file(ctx: Context): File = File(ctx.getExternalFilesDir("models") ?: File(ctx.filesDir, "models").apply { mkdirs() }, FILE)

    fun installed(ctx: Context): Boolean = file(ctx).let { it.exists() && it.length() >= MODEL_BYTES * 0.98 }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("llm", Context.MODE_PRIVATE)

    /** Starts (or resumes) the download with Android's download manager; survives app close. */
    fun startDownload(ctx: Context): Long {
        val dm = ctx.getSystemService(DownloadManager::class.java)
        currentDownload(ctx)?.let { return it }
        file(ctx).delete()
        val req = DownloadManager.Request(Uri.parse(MODEL_URL))
            .setTitle("Livechart AI model")
            .setDescription("Qwen2.5 0.5B for offline chart help")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(ctx, "models", FILE)
            .setAllowedOverMetered(true)
        val id = dm.enqueue(req)
        prefs(ctx).edit().putLong("dl", id).apply()
        return id
    }

    fun currentDownload(ctx: Context): Long? {
        val id = prefs(ctx).getLong("dl", -1L).takeIf { it > 0 } ?: return null
        val st = progress(ctx, id)
        return if (st != null && (st.status == DownloadManager.STATUS_RUNNING || st.status == DownloadManager.STATUS_PENDING || st.status == DownloadManager.STATUS_PAUSED)) id else null
    }

    data class Dl(val status: Int, val done: Long, val total: Long, val reason: Int)

    fun progress(ctx: Context, id: Long = prefs(ctx).getLong("dl", -1L)): Dl? {
        if (id <= 0) return null
        val dm = ctx.getSystemService(DownloadManager::class.java)
        dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (!c.moveToFirst()) return null
            return Dl(
                c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)).takeIf { it > 0 } ?: MODEL_BYTES,
                c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)),
            )
        }
    }

    fun cancelDownload(ctx: Context) {
        val id = prefs(ctx).getLong("dl", -1L)
        if (id > 0) ctx.getSystemService(DownloadManager::class.java).remove(id)
        prefs(ctx).edit().remove("dl").apply()
    }

    fun delete(ctx: Context) {
        close()
        cancelDownload(ctx)
        file(ctx).delete()
    }

    fun close() {
        runCatching { engine?.close() }
        engine = null
    }

    private suspend fun engine(ctx: Context): LlmInference = withContext(Dispatchers.IO) {
        engine ?: run {
            val opts = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(file(ctx).absolutePath)
                .setMaxTokens(1280)
                .setMaxTopK(40)
                .setPreferredBackend(LlmInference.Backend.CPU)
                .build()
            LlmInference.createFromOptions(ctx.applicationContext, opts).also { engine = it }
        }
    }

    /** Qwen chat format. */
    fun prompt(system: String, user: String): String =
        "<|im_start|>system\n$system<|im_end|>\n<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n"

    /** Fixes model output: literal "\\n" escapes, runs of blank lines, chat tokens. */
    fun clean(raw: String): String = raw
        .replace("<|im_end|>", "").replace("<|im_start|>", "").replace("<|endoftext|>", "")
        .replace("\\n", "\n").replace("\\t", " ")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()

    /** True when the model is looping (same line again and again, or empty lines only). */
    private fun looping(t: String): Boolean {
        if (Regex("(\\\\n|\n){6,}").containsMatchIn(t.takeLast(80))) return true
        val lines = t.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return lines.size >= 4 && lines.takeLast(3).distinct().size == 1
    }

    /**
     * Streams the answer; `onPart` gets the cleaned text so far. Stops early when the
     * model starts repeating itself. Throws IllegalStateException with a readable
     * message if the phone cannot run the model.
     */
    suspend fun ask(ctx: Context, system: String, user: String, onPart: (String) -> Unit): String {
        val eng = try {
            engine(ctx)
        } catch (e: Throwable) {
            throw IllegalStateException("This phone could not start the AI model (${e.javaClass.simpleName}). It needs a 64-bit phone with about 2 GB free memory.")
        }
        var u = user
        while (runCatching { eng.sizeInTokens(prompt(system, u)) }.getOrDefault(0) > 950 && u.length > 400) u = u.take((u.length * 0.8).toInt())
        val session = com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession.createFromOptions(
            eng,
            com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession.LlmInferenceSessionOptions.builder()
                .setTemperature(0.2f).setTopK(20).setTopP(0.9f).build(),
        )
        val sb = StringBuilder()
        return try {
            suspendCancellableCoroutine { cont ->
                session.addQueryChunk(prompt(system, u))
                session.generateResponseAsync { part, done ->
                    if (part != null) sb.append(part)
                    val text = clean(sb.toString())
                    val stop = looping(sb.toString()) || text.length > 900
                    if (!done) onPart(text)
                    if ((done || stop) && cont.isActive) {
                        if (stop && !done) runCatching { session.cancelGenerateResponseAsync() }
                        cont.resumeWith(Result.success(text.lines().dropLastWhile { it.isBlank() }.joinToString("\n")))
                    }
                }
                cont.invokeOnCancellation { runCatching { session.cancelGenerateResponseAsync() } }
            }
        } finally {
            runCatching { session.close() }
        }
    }
}
