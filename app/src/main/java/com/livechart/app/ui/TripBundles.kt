package com.livechart.app.ui

import android.content.Context
import com.livechart.app.data.after
import com.livechart.app.data.ChartWindow
import com.livechart.app.data.Composition
import com.livechart.app.data.DelayStats
import com.livechart.app.data.IrctcClient
import com.livechart.app.data.LocalStore
import com.livechart.app.data.NtesClient
import com.livechart.app.data.StationDb
import com.livechart.app.data.StationLayouts
import com.livechart.app.data.TimeUtil
import com.livechart.app.data.safely
import com.livechart.app.work.ChartReader
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** One stop of the saved timetable: code, name, arrival, departure, day, platform. */
data class BundleStop(val code: String, val name: String, val arr: String, val dep: String, val day: Int, val platform: String)

/**
 * Everything about one trip in one file, readable with no signal: seats from the chart, where the coach stops, the
 * timetable with platforms, the last live status, the PNR, and the two station maps (saved with the station layouts).
 */
data class TripBundle(
    val key: String, val trainNo: String, val trainName: String, val from: String, val to: String, val date: String,
    val cls: String?, val pnr: String?, val pnrStatus: String?, val savedAt: Long, val endsAt: Long,
    val leaves: String, val headline: String?, val delayMin: Int?, val liveAt: Long, val platform: String?, val towards: String?,
    val coach: String?, val coachPos: Int?, val coachFrac: Float?, val rake: List<RakeCoach>,
    val chartNo: Int?, val chartAt: String?, val whole: Int, val part: Int, val berths: List<String>,
    val stops: List<BundleStop>, val mapFrom: Boolean, val mapTo: Boolean, val usualLate: Int?,
)

object TripBundles {
    /** Goes up on every save or delete, so lists of saved trips read the folder again. */
    var version by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    private fun dir(ctx: Context) = File(ctx.filesDir, "trips_offline").apply { mkdirs() }

    fun key(trainNo: String, date: String, from: String, to: String) = "${trainNo}_${date}_${from}_$to".replace(Regex("[^A-Za-z0-9_-]"), "_")

    fun load(ctx: Context, key: String): TripBundle? = safely { decode(JSONObject(File(dir(ctx), "$key.json").readText())) }.getOrNull()

    /** Every saved trip, soonest first; trips already over are deleted. */
    fun all(ctx: Context): List<TripBundle> {
        val now = System.currentTimeMillis()
        return dir(ctx).listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
            val b = safely { decode(JSONObject(f.readText())) }.getOrNull()
            if (b == null || (b.endsAt in 1 until now)) { f.delete(); null } else b
        }.sortedBy { it.date + it.leaves }
    }

    fun delete(ctx: Context, key: String) { File(dir(ctx), "$key.json").delete(); version++ }

    /**
     * Collects everything for the trip and saves it. Each part is optional: what cannot be fetched (no chart yet, no
     * signal) is left out and the rest is still saved. `step` reports progress.
     */
    suspend fun save(ctx: Context, j: JourneyRef, step: (String) -> Unit): TripBundle = withContext(Dispatchers.IO) {
        val store = LocalStore(ctx)
        val irctc = IrctcClient(ctx)
        try {
            val date = LocalDate.parse(j.date)
            step("Timetable")
            val s = irctc.schedule(j.trainNo)
            val b = s.stations.indexOfFirst { it.code == j.from }
            val d = s.stations.indexOfFirst { it.code == j.to }
            val srcDate = j.srcDate ?: if (b >= 0) date.minusDays((s.stations[b].day - 1).toLong().coerceAtLeast(0)) else date
            // Chart: the saved one, else read it now when it is out.
            step("Chart")
            var saved = ChartCache.get(ctx, j.trainNo, date, j.from)
            if (saved == null && b >= 0 && ChartWindow.of(s, b, date).state == ChartWindow.State.Ready) {
                saved = withTimeoutOrNull(120_000) {
                    safely { ChartReader.ensure(ctx, irctc, j.trainNo, date, j.from, j.to, j.cls?.takeIf { it.isNotBlank() }?.let { setOf(it.uppercase()) }) }.getOrNull()?.saved
                }
            }
            val hits = if (saved != null && b >= 0 && d > b) hitsOf(saved.read, s, b, d) else emptyList()
            val comfort = ComfortPrefs.load(ctx)
            val shown = hits.filter { (j.cls.isNullOrBlank() || it.cls.equals(j.cls, true)) && comfort.allowsBerth(it.code) }.ifEmpty { hits }
            // Live status (kept on the phone too) for platforms and where the train is.
            step("Live status")
            val live = safely { Ntes.client.liveStatus(j.trainNo, NtesClient.date(srcDate), keep = true) }.getOrNull()
            val byCode = live?.stops?.associateBy { it.code }.orEmpty()
            val stop = byCode[j.from]
            val trip = store.trips().firstOrNull { it.trainNo == j.trainNo && parsePnrDate(it.date) == date }
            val coach = trip?.lastStatus?.let { coachOf(it) }
            val comp = saved?.comp ?: Composition(j.trainNo, j.trainName, "", "", "", "", null, null, null, emptyList())
            val spot = coach?.let { coachSpot(comp, it, j.cls.orEmpty(), j.from, stop) }
                ?: stop?.coachPosition?.takeIf { it.isNotBlank() }?.let { CoachSpot("", null, "ntes", stop.platform, j.from, rakeFrom(it, stop.coachClasses)) }
            // Station maps: saved by the station layout itself for 30 days.
            step("Station maps")
            val mapFrom = withTimeoutOrNull(50_000) { safely { StationLayouts.get(ctx, j.from) }.getOrNull() }?.empty == false
            val mapTo = withTimeoutOrNull(50_000) { safely { StationLayouts.get(ctx, j.to) }.getOrNull() }?.empty == false
            step("Delay history")
            val usual = withTimeoutOrNull(30_000) { safely { DelayStats.get(ctx, Ntes.client, j.trainNo, j.from) }.getOrNull() }
            val stops = if (b >= 0 && d > b) s.stations.subList(b, d + 1).map { st ->
                BundleStop(st.code, StationDb.name(st.code)?.let { StationDb.titleCase(it) } ?: StationDb.titleCase(st.name), st.arrival, st.departure, st.day,
                    byCode[st.code]?.platform?.takeIf { it.isNotBlank() && it != "0" && it != "-" }.orEmpty())
            } else emptyList()
            // Kept until the train has reached the destination, plus 6 hours for delays.
            val endsAt = safely {
                val dest = s.stations[if (d > b) d else s.stations.lastIndex]
                val t = Regex("""(\d{1,2}):(\d{2})""").find(dest.arrival.ifBlank { dest.departure })!!
                date.plusDays((dest.day - s.stations[maxOf(b, 0)].day).toLong().coerceAtLeast(0)).atTime(t.groupValues[1].toInt(), t.groupValues[2].toInt())
                    .plusHours(6).atZone(TimeUtil.IST).toInstant().toEpochMilli()
            }.getOrDefault(0L)
            val c = saved?.comp
            val bundle = TripBundle(
                key = key(j.trainNo, j.date, j.from, j.to), trainNo = j.trainNo, trainName = j.trainName.ifBlank { s.trainName }, from = j.from, to = j.to, date = j.date,
                cls = j.cls, pnr = trip?.pnr, pnrStatus = trip?.lastStatus, savedAt = System.currentTimeMillis(), endsAt = endsAt,
                leaves = if (b >= 0) TimeUtil.hhmm(s.stations[b].departure.ifBlank { s.stations[b].arrival }) else "",
                headline = live?.let { liveSummary(it)?.headline }, delayMin = live?.delayMin?.toIntOrNull(), liveAt = if (live != null) (live.savedAt.takeIf { it > 0 } ?: System.currentTimeMillis()) else 0L,
                platform = stop?.platform?.takeIf { it.isNotBlank() && it != "0" && it != "-" },
                towards = live?.stops?.after(j.from) { it.code }?.code ?: s.stations.after(j.from) { it.code }?.code,
                coach = spot?.coach?.takeIf { it.isNotBlank() }, coachPos = spot?.pos, coachFrac = spot?.fraction(), rake = spot?.rake.orEmpty(),
                chartNo = saved?.read?.chartType, chartAt = c?.let { chartClock(if (saved.read.chartType == 2) it.chartTwoDate else it.chartOneDate) },
                whole = shown.count { it.whole }, part = shown.count { !it.whole },
                berths = ChartReader.berthLines(shown, 12, store.language == "hi").lines().filter { it.isNotBlank() },
                stops = stops, mapFrom = mapFrom, mapTo = mapTo, usualLate = usual?.avgMin,
            )
            com.livechart.app.data.writeAtomically(File(dir(ctx), "${bundle.key}.json"), encode(bundle).toString())
            withContext(Dispatchers.Main) { version++ }
            bundle
        } finally {
            irctc.close()
        }
    }

    private fun encode(b: TripBundle): JSONObject = JSONObject()
        .put("v", 1).put("key", b.key).put("trainNo", b.trainNo).put("trainName", b.trainName).put("from", b.from).put("to", b.to).put("date", b.date)
        .put("cls", b.cls.orEmpty()).put("pnr", b.pnr.orEmpty()).put("pnrStatus", b.pnrStatus.orEmpty()).put("savedAt", b.savedAt).put("endsAt", b.endsAt)
        .put("leaves", b.leaves).put("headline", b.headline.orEmpty()).put("delay", b.delayMin ?: Int.MIN_VALUE).put("liveAt", b.liveAt)
        .put("platform", b.platform.orEmpty()).put("towards", b.towards.orEmpty()).put("coach", b.coach.orEmpty()).put("coachPos", b.coachPos ?: 0)
        .put("coachFrac", (b.coachFrac ?: -1f).toDouble()).put("rake", JSONArray(b.rake.map { "${it.label}|${it.cls}" }))
        .put("chartNo", b.chartNo ?: 0).put("chartAt", b.chartAt.orEmpty()).put("whole", b.whole).put("part", b.part).put("berths", JSONArray(b.berths))
        .put("stops", JSONArray(b.stops.map { JSONArray().put(it.code).put(it.name).put(it.arr).put(it.dep).put(it.day).put(it.platform) }))
        .put("mapFrom", b.mapFrom).put("mapTo", b.mapTo).put("usual", b.usualLate ?: Int.MIN_VALUE)

    private fun decode(o: JSONObject): TripBundle {
        fun str(k: String) = o.optString(k).takeIf { it.isNotEmpty() }
        fun strings(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        val st = o.optJSONArray("stops") ?: JSONArray()
        return TripBundle(
            o.getString("key"), o.getString("trainNo"), o.optString("trainName"), o.getString("from"), o.getString("to"), o.getString("date"),
            str("cls"), str("pnr"), str("pnrStatus"), o.optLong("savedAt"), o.optLong("endsAt"), o.optString("leaves"), str("headline"),
            o.optInt("delay", Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }, o.optLong("liveAt"), str("platform"), str("towards"), str("coach"),
            o.optInt("coachPos").takeIf { it > 0 }, o.optDouble("coachFrac", -1.0).toFloat().takeIf { it >= 0 },
            strings("rake").map { val p = it.split("|"); RakeCoach(p[0], p.getOrElse(1) { "" }) },
            o.optInt("chartNo").takeIf { it > 0 }, str("chartAt"), o.optInt("whole"), o.optInt("part"), strings("berths"),
            (0 until st.length()).map { i -> st.getJSONArray(i).let { a -> BundleStop(a.getString(0), a.getString(1), a.getString(2), a.getString(3), a.getInt(4), a.getString(5)) } },
            o.optBoolean("mapFrom"), o.optBoolean("mapTo"), o.optInt("usual", Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE },
        )
    }
}
