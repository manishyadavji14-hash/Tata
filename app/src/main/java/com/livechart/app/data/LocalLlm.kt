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

    /**
     * Streams the answer; `onPart` gets the text so far. Throws IllegalStateException
     * with a readable message if the phone cannot run the model.
     */
    suspend fun ask(ctx: Context, system: String, user: String, onPart: (String) -> Unit): String {
        val eng = try {
            engine(ctx)
        } catch (e: Throwable) {
            throw IllegalStateException("This phone could not start the AI model (${e.javaClass.simpleName}). It needs a 64-bit phone with about 2 GB free memory.")
        }
        // Keep the prompt inside the model's 1280-token window.
        var u = user
        while (runCatching { eng.sizeInTokens(prompt(system, u)) }.getOrDefault(0) > 900 && u.length > 400) u = u.take((u.length * 0.8).toInt())
        val sb = StringBuilder()
        return suspendCancellableCoroutine { cont ->
            val fut = eng.generateResponseAsync(prompt(system, u)) { part, done ->
                if (part != null) { sb.append(part); onPart(sb.toString().replace("<|im_end|>", "").trim()) }
                if (done && cont.isActive) cont.resumeWith(Result.success(sb.toString().replace("<|im_end|>", "").trim()))
            }
            cont.invokeOnCancellation { runCatching { fut.cancel(true) } }
        }
    }
}
