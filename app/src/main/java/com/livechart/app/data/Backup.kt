package com.livechart.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * One file with everything the user set up: saved PNRs, seat searches and alerts, seat watches, routes, alarms,
 * recent searches, comfort choice and settings. Charts and live data are left out (they are read again).
 * The AI key is never included.
 */
object Backup {
    /** SharedPreferences files that hold the user's own data. */
    private val FILES = listOf("livechart_store", "comfort", "livechart", "all_seats", "train_alerts")
    /** Keys that are only caches or one-off flags inside those files. */
    private fun skip(file: String, key: String) = key.startsWith("reminded:") || (file == "train_alerts" && key !in setOf("known_specials", "new_specials"))

    fun export(ctx: Context): String {
        val root = JSONObject().put("app", "livechart").put("format", 1).put("exportedAt", System.currentTimeMillis())
        val files = JSONObject()
        FILES.forEach { name ->
            val all = ctx.getSharedPreferences(name, Context.MODE_PRIVATE).all
            val o = JSONObject()
            all.forEach { (k, v) ->
                if (skip(name, k)) return@forEach
                val typed = when (v) {
                    is Boolean -> JSONObject().put("t", "b").put("v", v)
                    is Int -> JSONObject().put("t", "i").put("v", v)
                    is Long -> JSONObject().put("t", "l").put("v", v)
                    is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                    is String -> JSONObject().put("t", "s").put("v", v)
                    is Set<*> -> JSONObject().put("t", "set").put("v", JSONArray(v.map { it.toString() }))
                    else -> null
                }
                if (typed != null) o.put(k, typed)
            }
            files.put(name, o)
        }
        return root.put("prefs", files).toString(1)
    }

    /** Short summary of what a backup holds, e.g. "4 PNRs · 6 journeys · 2 watches · 3 alarms". */
    fun summary(text: String): String? = safely {
        val store = JSONObject(text).getJSONObject("prefs").getJSONObject("livechart_store")
        fun count(k: String) = store.optJSONObject(k)?.optString("v")?.let { safely { JSONArray(it).length() }.getOrDefault(0) } ?: 0
        "${count("trips")} PNRs · ${count("journeys")} journeys · ${count("watches")} watches · ${count("alarms")} alarms · ${count("routes")} routes"
    }.getOrNull()

    /** Replaces the user's data with the backup. Returns false when the file is not a Livechart backup. */
    fun restore(ctx: Context, text: String): Boolean {
        val root = safely { JSONObject(text) }.getOrNull() ?: return false
        if (root.optString("app") != "livechart") return false
        val files = root.optJSONObject("prefs") ?: return false
        // Check the whole file first: a damaged backup changes nothing instead of half the settings.
        val ok = safely {
            files.keys().forEach { name ->
                if (name !in FILES) return@forEach
                val o = files.getJSONObject(name)
                o.keys().forEach { k ->
                    val x = o.getJSONObject(k)
                    when (x.getString("t")) {
                        "b" -> x.getBoolean("v"); "i" -> x.getInt("v"); "l" -> x.getLong("v"); "f" -> x.getDouble("v"); "s" -> x.getString("v")
                        "set" -> x.getJSONArray("v").let { a -> (0 until a.length()).forEach { a.getString(it) } }
                        else -> error("unknown type")
                    }
                    // Lists of trips, journeys and the like must still be readable JSON.
                    if (name == "livechart_store" && x.getString("t") == "s" && x.getString("v").trimStart().startsWith("[")) org.json.JSONArray(x.getString("v"))
                }
            }
        }.isSuccess
        if (!ok) return false
        files.keys().forEach { name ->
            if (name !in FILES) return@forEach
            val o = files.getJSONObject(name)
            val e = ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
            o.keys().forEach { k ->
                val x = o.getJSONObject(k)
                when (x.optString("t")) {
                    "b" -> e.putBoolean(k, x.getBoolean("v"))
                    "i" -> e.putInt(k, x.getInt("v"))
                    "l" -> e.putLong(k, x.getLong("v"))
                    "f" -> e.putFloat(k, x.getDouble("v").toFloat())
                    "s" -> e.putString(k, x.getString("v"))
                    "set" -> e.putStringSet(k, x.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() })
                }
            }
            e.commit()
        }
        return true
    }

    suspend fun write(ctx: Context, uri: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
        safely { ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } != null }.getOrDefault(false)
    }

    suspend fun read(ctx: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        safely { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
    }
}
