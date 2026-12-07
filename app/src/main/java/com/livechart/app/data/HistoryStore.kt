package com.livechart.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One saved look at the chart: when it was fetched, which chart, and every vacant segment. */
data class Snapshot(
    val fetchedAt: Long,
    val chartType: Int,
    val remote: String,
    /** Segment keys: "cls|coach|berthNo|fromCode|toCode". */
    val segments: Set<String>,
)

/** Keeps the last few snapshots per train + date + boarding station on the phone. */
class HistoryStore(context: Context) {
    private val dir = File(context.filesDir, "chart_history").apply { mkdirs() }
    private val maxSnapshots = 40

    private fun file(trainNo: String, startDate: String, boarding: String) =
        File(dir, "${trainNo}_${startDate}_${boarding}.json".replace(Regex("[^A-Za-z0-9_.-]"), "_"))

    suspend fun load(trainNo: String, startDate: String, boarding: String): List<Snapshot> = withContext(Dispatchers.IO) {
        val f = file(trainNo, startDate, boarding)
        if (!f.exists()) return@withContext emptyList()
        runCatching {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val segs = o.getJSONArray("segments")
                Snapshot(
                    fetchedAt = o.getLong("fetchedAt"),
                    chartType = o.getInt("chartType"),
                    remote = o.optString("remote"),
                    segments = (0 until segs.length()).map { segs.getString(it) }.toSet(),
                )
            }
        }.getOrDefault(emptyList())
    }

    /** Appends a snapshot unless it is identical to the latest one of the same chart. Returns the full list. */
    suspend fun add(trainNo: String, startDate: String, boarding: String, snap: Snapshot): List<Snapshot> {
        val existing = load(trainNo, startDate, boarding)
        val lastSame = existing.lastOrNull { it.chartType == snap.chartType }
        val list = if (lastSame != null && lastSame.segments == snap.segments && existing.last() === lastSame) {
            existing.dropLast(1) + lastSame.copy(fetchedAt = snap.fetchedAt)
        } else {
            existing + snap
        }.takeLast(maxSnapshots)
        withContext(Dispatchers.IO) {
            val arr = JSONArray()
            list.forEach { s ->
                arr.put(
                    JSONObject()
                        .put("fetchedAt", s.fetchedAt)
                        .put("chartType", s.chartType)
                        .put("remote", s.remote)
                        .put("segments", JSONArray(s.segments.toList()))
                )
            }
            runCatching { file(trainNo, startDate, boarding).writeText(arr.toString()) }
        }
        return list
    }
}
