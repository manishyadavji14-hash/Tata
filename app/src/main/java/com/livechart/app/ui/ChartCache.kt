package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.content.Context
import com.livechart.app.data.BerthSegment
import com.livechart.app.data.Coach
import com.livechart.app.data.CoachBerth
import com.livechart.app.data.Composition
import com.livechart.app.data.TimeUtil
import com.livechart.app.data.VacantRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A chart read kept on the phone. An IRCTC chart only changes when a new one is prepared (chart 2, or the chart
 * of a later charting station), so a chart read once is shown again at once and is only read again when IRCTC
 * reports a newer chart, or when the user asks for a rescan.
 */
data class SavedChart(
    val trainNo: String,
    /** Journey date at the boarding station, yyyy-MM-dd. */
    val date: String,
    val board: String,
    val read: ChartRead,
    /** Classes that were read; null = every class of the train. */
    val classes: Set<String>?,
    /** When the chart was read from IRCTC. */
    val scannedAt: Long,
    /** When IRCTC last confirmed that no newer chart exists. */
    val checkedAt: Long,
) {
    val comp: Composition get() = read.composition
    val trainClasses: Set<String> get() = comp.coaches.map { it.cls }.toSet()

    /** Whether every class in `want` (null = all) of this train has been read. */
    fun covers(want: Set<String>?): Boolean {
        val have = classes ?: return true
        val need = (want ?: return false).intersect(trainClasses)
        return have.containsAll(need)
    }

    /** Classes of `want` (null = all) that the train has but were not read yet. */
    fun missing(want: Set<String>?): Set<String> {
        val have = classes ?: return emptySet()
        return (want ?: trainClasses).intersect(trainClasses) - have
    }

    /** Chart 2 is out and IRCTC names no later charting station: nothing newer will come for this boarding station. */
    val final: Boolean get() = comp.chartTwoDate != null && comp.nextRemote.isNullOrBlank()

    /** No need to ask IRCTC again yet. */
    val fresh: Boolean get() = final || System.currentTimeMillis() - checkedAt < ChartCache.CHECK_GAP_MS
}

/** What the check for a newer chart found, for the line under the chart status. */
enum class ChartCheck { None, Checking, NoNewer, Final, NewerLoading, CheckFailed, NewerFailed, Offline }

/** Where the chart on screen came from: read just now, or saved on the phone earlier. */
data class ChartSource(val readAt: Long, val saved: Boolean, val check: ChartCheck, val checkedAt: Long, val classes: Set<String>?)

object ChartCache {
    /** A saved chart is confirmed with IRCTC (one small request) at most this often. */
    const val CHECK_GAP_MS = 3 * 60_000L
    private const val KEEP_DAYS = 2L
    private const val MAX_FILES = 60
    private const val IN_MEMORY = 6

    private val mem = object : LinkedHashMap<String, SavedChart>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SavedChart>?) = size > IN_MEMORY
    }

    fun key(trainNo: String, date: String, board: String) =
        "${trainNo.trim()}_${date}_${board.trim().uppercase()}".replace(Regex("[^A-Za-z0-9_-]"), "_")

    private fun dir(ctx: Context) = File(ctx.filesDir, "charts").apply { mkdirs() }

    suspend fun get(ctx: Context, trainNo: String, date: LocalDate, board: String): SavedChart? {
        val k = key(trainNo, date.toString(), board)
        synchronized(mem) { mem[k] }?.let { return it }
        val s = withContext(Dispatchers.IO) {
            val f = File(dir(ctx), "$k.json")
            if (!f.exists()) null else safely { decode(JSONObject(f.readText())) }.getOrNull()
        } ?: return null
        synchronized(mem) { mem[k] = s }
        return s
    }

    suspend fun put(ctx: Context, s: SavedChart) {
        val k = key(s.trainNo, s.date, s.board)
        synchronized(mem) { mem[k] = s }
        withContext(Dispatchers.IO) {
            safely {
                val d = dir(ctx)
                val tmp = File(d, "$k.tmp")
                tmp.writeText(encode(s).toString())
                if (!tmp.renameTo(File(d, "$k.json"))) { File(d, "$k.json").delete(); tmp.renameTo(File(d, "$k.json")) }
                prune(d)
            }
        }
    }

    /** Every chart saved on the phone (kept two days back), newest journey first. */
    suspend fun all(ctx: Context): List<SavedChart> = withContext(Dispatchers.IO) {
        val files = dir(ctx).listFiles { f -> f.name.endsWith(".json") }?.toList().orEmpty()
        files.mapNotNull { f ->
            val k = f.name.removeSuffix(".json")
            synchronized(mem) { mem[k] } ?: safely { decode(JSONObject(f.readText())) }.getOrNull()
        }.sortedWith(compareByDescending<SavedChart> { it.date }.thenByDescending { it.scannedAt })
    }

    /** Deletes one saved chart (long press in Saved charts). */
    suspend fun remove(ctx: Context, trainNo: String, date: String, board: String) {
        val k = key(trainNo, date, board)
        synchronized(mem) { mem.remove(k) }
        withContext(Dispatchers.IO) { File(dir(ctx), "$k.json").delete() }
    }

    suspend fun removeAll(ctx: Context) {
        synchronized(mem) { mem.clear() }
        withContext(Dispatchers.IO) { dir(ctx).listFiles { f -> f.name.endsWith(".json") }?.forEach { it.delete() } }
    }

    /** Extra time after the scheduled arrival before a chart counts as finished (trains run late). */
    const val LATE_MARGIN_H = 6L

    /**
     * When the journey of a saved chart is over: scheduled arrival at `to` (the user's destination, else the train's
     * last station) on this run, plus [LATE_MARGIN_H]. Null when the route is not known.
     */
    fun journeyEnd(s: com.livechart.app.data.Schedule, sv: SavedChart, to: String?): java.time.LocalDateTime? {
        val b = s.stations.indexOfFirst { it.code == sv.board }.takeIf { it >= 0 } ?: return null
        val d = to?.let { c -> s.stations.indexOfFirst { it.code == c } }?.takeIf { it > b } ?: s.stations.lastIndex
        val board = s.stations[b]; val dest = s.stations[d]
        val date = safely { LocalDate.parse(sv.date) }.getOrNull() ?: return null
        val t = Regex("""(\d{1,2}):(\d{2})""").find(dest.arrival.ifBlank { dest.departure }) ?: return null
        val day = date.plusDays((dest.day - board.day).toLong().coerceAtLeast(0))
        return day.atTime(t.groupValues[1].toInt().coerceIn(0, 23), t.groupValues[2].toInt().coerceIn(0, 59)).plusHours(LATE_MARGIN_H)
    }

    /**
     * Deletes charts whose journey is over (the train has reached the user's destination, with a margin for delays).
     * `destOf` gives the user's destination for a chart, when known. Returns how many were deleted.
     */
    suspend fun pruneFinished(ctx: Context, destOf: (SavedChart) -> String?): Int {
        val now = TimeUtil.nowIst()
        val irctc = com.livechart.app.data.IrctcClient(ctx)
        var n = 0
        for (sv in all(ctx)) {
            // The route is saved on the phone for 3 days; no network is needed for charts read recently.
            val s = safely { irctc.schedule(sv.trainNo) }.getOrNull() ?: continue
            val end = journeyEnd(s, sv, destOf(sv)) ?: continue
            if (now.isAfter(end)) { remove(ctx, sv.trainNo, sv.date, sv.board); n++ }
        }
        return n
    }

    /** How many charts are saved, without reading them. */
    fun count(ctx: Context): Int = dir(ctx).listFiles { f -> f.name.endsWith(".json") }?.size ?: 0

    /** IRCTC confirmed the saved chart is still the newest. */
    suspend fun touch(ctx: Context, s: SavedChart): SavedChart = s.copy(checkedAt = System.currentTimeMillis()).also { put(ctx, it) }

    /** Charts of past journeys are of no use: keep two days back and at most [MAX_FILES] files. */
    private fun prune(d: File) {
        val oldest = LocalDate.now(TimeUtil.IST).minusDays(KEEP_DAYS).toString()
        val files = d.listFiles { f -> f.name.endsWith(".json") }?.toList().orEmpty()
        files.forEach { f -> val day = f.name.split("_").getOrNull(1); if (day != null && day < oldest) f.delete() }
        val left = d.listFiles { f -> f.name.endsWith(".json") }?.sortedByDescending { it.lastModified() }.orEmpty()
        left.drop(MAX_FILES).forEach { it.delete() }
    }

    /** Same chart = same chart times and same charting station. */
    fun sameChart(a: Composition, b: Composition) =
        a.chartOneDate == b.chartOneDate && a.chartTwoDate == b.chartTwoDate && a.remote.equals(b.remote, true)

    /** A new read of the same chart that missed some coaches or classes takes those from the saved read. */
    fun fillGaps(new: ChartRead, old: ChartRead): ChartRead {
        if (!sameChart(new.composition, old.composition)) return new
        val coaches = new.failedCoaches.filter { it in old.coachCharts }
        val classes = new.failedClasses.filter { cls -> cls !in old.failedClasses && old.rows.any { it.cls == cls } }
        if (coaches.isEmpty() && classes.isEmpty()) return new
        val borrowed = coaches.associateWith { old.coachCharts.getValue(it) }
        return new.copy(
            coachCharts = new.coachCharts + borrowed,
            failedCoaches = new.failedCoaches - coaches.toSet(),
            // A coach chart counts only through its free segments, so those come along with it.
            rows = new.rows + ChartEngine.freeRows(borrowed) + old.rows.filter { it.cls in classes },
            failedClasses = new.failedClasses - classes.toSet(),
        )
    }

    // ---------------------------------------------------------------- file format (compact arrays)

    internal fun encode(s: SavedChart): JSONObject {
        val r = s.read
        val c = r.composition
        val charts = JSONObject()
        r.coachCharts.forEach { (k, berths) ->
            charts.put(k, JSONArray(berths.map { b ->
                JSONArray().put(b.berthNo).put(b.code).put(b.cabin.orEmpty()).put(if (b.enabled) 1 else 0)
                    .put(JSONArray(b.segments.map { g -> JSONArray().put(g.from).put(g.to).put(g.quota).put(if (g.occupied) 1 else 0) }))
            }))
        }
        return JSONObject()
            .put("v", 1).put("trainNo", s.trainNo).put("date", s.date).put("board", s.board)
            .put("classes", s.classes?.let { JSONArray(it.toList()) } ?: JSONObject.NULL)
            .put("scannedAt", s.scannedAt).put("checkedAt", s.checkedAt)
            .put("chartType", r.chartType).put("usedCoachCharts", r.usedCoachCharts)
            .put("failedClasses", JSONArray(r.failedClasses)).put("failedCoaches", JSONArray(r.failedCoaches))
            .put(
                "comp",
                JSONObject().put("trainNo", c.trainNo).put("trainName", c.trainName).put("from", c.from).put("to", c.to)
                    .put("start", c.trainStartDate).put("remote", c.remote).put("nextRemote", c.nextRemote.orEmpty())
                    .put("c1", c.chartOneDate.orEmpty()).put("c2", c.chartTwoDate.orEmpty())
                    .put("coaches", JSONArray(c.coaches.map { JSONArray().put(it.name).put(it.cls).put(it.positionFromEngine) })),
            )
            .put("rows", JSONArray(r.rows.map {
                JSONArray().put(it.coach).put(it.cls).put(it.berthNo).put(it.berthCode).put(it.cabin.orEmpty()).put(it.from).put(it.to).put(it.quota)
            }))
            .put("charts", charts)
    }

    internal fun decode(o: JSONObject): SavedChart? {
        if (o.optInt("v") != 1) return null
        fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
        fun JSONObject.opt0(k: String) = optString(k).takeIf { it.isNotEmpty() }
        val c = o.getJSONObject("comp")
        val ca = c.getJSONArray("coaches")
        val comp = Composition(
            trainNo = c.optString("trainNo"), trainName = c.optString("trainName"), from = c.optString("from"), to = c.optString("to"),
            trainStartDate = c.optString("start"), remote = c.optString("remote"), nextRemote = c.opt0("nextRemote"),
            chartOneDate = c.opt0("c1"), chartTwoDate = c.opt0("c2"),
            coaches = (0 until ca.length()).map { i -> ca.getJSONArray(i).let { a -> Coach(a.getString(0), a.getString(1), a.optInt(2)) } },
        )
        val ra = o.getJSONArray("rows")
        val rows = (0 until ra.length()).map { i ->
            ra.getJSONArray(i).let { a ->
                VacantRow(a.getString(0), a.getString(1), a.getInt(2), a.getString(3), a.getString(4).ifEmpty { null }, a.getString(5), a.getString(6), a.optString(7))
            }
        }
        val co = o.getJSONObject("charts")
        val charts = co.keys().asSequence().toList().associateWith { k ->
            val arr = co.getJSONArray(k)
            (0 until arr.length()).map { i ->
                val b = arr.getJSONArray(i)
                val sg = b.getJSONArray(4)
                CoachBerth(
                    b.getInt(0), b.getString(1), b.getString(2).ifEmpty { null }, b.getInt(3) == 1,
                    (0 until sg.length()).map { j -> sg.getJSONArray(j).let { g -> BerthSegment(g.getString(0), g.getString(1), g.getString(2), g.getInt(3) == 1) } },
                )
            }
        }
        val read = ChartRead(
            comp, o.optInt("chartType", 1), rows, strings(o.getJSONArray("failedClasses")), charts,
            strings(o.getJSONArray("failedCoaches")), o.optBoolean("usedCoachCharts", true),
        )
        val classes = if (o.isNull("classes")) null else strings(o.getJSONArray("classes")).toSet()
        return SavedChart(o.getString("trainNo"), o.getString("date"), o.getString("board"), read, classes, o.getLong("scannedAt"), o.optLong("checkedAt"))
    }
}

/** "2:16 AM", or "14 Dec, 2:16 AM" when it was not today. */
fun clock(ms: Long): String {
    val t = Instant.ofEpochMilli(ms).atZone(TimeUtil.IST)
    val today = TimeUtil.nowIst().toLocalDate()
    return if (t.toLocalDate() == today) t.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
    else t.format(DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH))
}

/** "1:01 AM" from an IRCTC chart time such as "2026-12-15 01:01:00", or "--". */
fun chartClock(s: String?): String =
    s?.let { Regex("""(\d{2}):(\d{2})""").find(it)?.let { m -> TimeUtil.hhmmTo12h(m.value) } } ?: "--"

/** Latest chart of a composition: 2 once the second chart is prepared. */
fun latestChart(c: Composition): Int = if (c.chartTwoDate != null) 2 else 1
