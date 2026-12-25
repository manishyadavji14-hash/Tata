package com.livechart.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** A release published on the app's branch. */
data class AppUpdate(val versionCode: Int, val versionName: String, val notes: List<String>, val apk: String, val sizeBytes: Long, val sha256: String = "")

/**
 * Looks for a newer Livechart in `dist/version.json` on the `livechart` branch (the same place the APK is), at most
 * every 6 hours. The user only has a phone, so the app itself says when an update is out and gives the link.
 */
object UpdateChecker {
    const val VERSION_URL = "https://raw.githubusercontent.com/manishyadavji14-hash/Tata/livechart/dist/version.json"
    const val APK_URL = "https://github.com/manishyadavji14-hash/Tata/raw/livechart/dist/livechart.apk"
    private const val GAP_MS = 6 * 3600_000L

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("updates", Context.MODE_PRIVATE)

    /** Only HTTPS links to this repository on GitHub are opened; anything else falls back to the fixed link. */
    internal fun allowedApk(url: String): Boolean = safely {
        val u = java.net.URI(url)
        u.scheme == "https" && u.host in setOf("github.com", "raw.githubusercontent.com") && u.path.startsWith("/manishyadavji14-hash/Tata/") && u.path.endsWith(".apk")
    }.getOrDefault(false)

    fun parse(text: String): AppUpdate? = safely {
        val o = JSONObject(text)
        val notes = o.optJSONArray("notes")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
        val apk = o.optString("apk").takeIf { allowedApk(it) } ?: APK_URL
        val sha = o.optString("sha256").lowercase().takeIf { Regex("[0-9a-f]{64}").matches(it) }.orEmpty()
        AppUpdate(o.getInt("versionCode"), o.optString("versionName"), notes.take(5), apk, o.optLong("size"), sha)
    }.getOrNull()

    /** The last release seen (from the phone, no request). */
    fun cached(ctx: Context): AppUpdate? = prefs(ctx).getString("json", null)?.let { parse(it) }

    /** A release newer than the installed one, or null. `force` asks GitHub now. */
    suspend fun check(ctx: Context, installed: Int, force: Boolean = false): AppUpdate? {
        val p = prefs(ctx)
        val fresh = System.currentTimeMillis() - p.getLong("at", 0L) < GAP_MS
        if (!force && fresh) return cached(ctx)?.takeIf { it.versionCode > installed }
        if (!Net.online(ctx)) return cached(ctx)?.takeIf { it.versionCode > installed }
        val text = withContext(Dispatchers.IO) {
            safely {
                http.newCall(Request.Builder().url(VERSION_URL + "?t=" + System.currentTimeMillis() / 60_000).build()).execute().use { r ->
                    if (r.isSuccessful) r.body?.string() else null
                }
            }.getOrNull()
        }
        val u = text?.let { parse(it) }
        if (u != null) p.edit().putString("json", text).putLong("at", System.currentTimeMillis()).apply()
        return (u ?: cached(ctx))?.takeIf { it.versionCode > installed }
    }

    /** The user closed the banner for this version. */
    fun dismissed(ctx: Context, code: Int) = prefs(ctx).getInt("dismissed", 0) >= code
    fun dismiss(ctx: Context, code: Int) = prefs(ctx).edit().putInt("dismissed", code).apply()
}
