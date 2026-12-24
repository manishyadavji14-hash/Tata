package com.livechart.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A train journey the user looked up for vacant seats. Used for "Chart coming up" and alerts. */
data class RecentJourney(
    val trainNo: String,
    val trainName: String,
    val from: String,
    val to: String,
    /** yyyy-MM-dd at boarding station. */
    val date: String,
    /** "HH:mm" departure from boarding station, if known. */
    val departure: String,
    /** Epoch millis when the train leaves its source station (charts are made 4-8 h before). */
    val srcDepartureMs: Long,
    val alert: Boolean = false,
    val alerted: Boolean = false,
    /** "Chart 2 is out" was told for this journey (after the first chart alert). */
    val chart2: Boolean = false,
) {
    val key get() = "$trainNo|$from|$to|$date"
}

/** "Tatkal opens at 10:00 AM" reminder; `key` = journey key + AC/SL. */
data class TatkalReminder(val key: String, val at: Long, val title: String, val text: String)

data class SavedTrip(
    val pnr: String,
    val trainNo: String,
    val trainName: String,
    val date: String,
    val from: String,
    val to: String,
    val cls: String,
    val lastStatus: String,
    val savedAt: Long,
)

/** A seat plan the user saved ("Save as my route"). */
data class SavedRoute(
    val trainNo: String,
    val trainName: String,
    val date: String,
    val from: String,
    val to: String,
    val legs: String,
    val savedAt: Long,
)

data class StationAlarm(
    val trainNo: String,
    val trainName: String,
    /** NTES start date dd-MMM-yyyy. */
    val startDate: String,
    val station: String,
    val stationName: String,
    val minutesBefore: Int,
    val fired: Boolean = false,
    /**
     * "time": NTES expected arrival. "gps": the phone's distance to the station. "prev": when the train leaves the
     * halt before the station (the time check stays on as a backup).
     */
    val mode: String = "time",
    val kmBefore: Int = 5,
    val enabled: Boolean = true,
    val id: Long = System.currentTimeMillis(),
    /** Last computed expected arrival (epoch ms), shown in the list. */
    val etaMs: Long = 0L,
    /** Silent wake-up: vibration and a brightening screen first, a soft sound only after a minute. */
    val gentle: Boolean = false,
) {
    val active: Boolean get() = enabled && !fired
}

data class RecentSearch(val kind: String, val title: String, val subtitle: String, val a: String, val b: String)

/**
 * "Tell me when a 3A lower berth is free on my stretch." Checked in the background: one small IRCTC request per run,
 * and the chart is read only when a new one is out. Berths already reported are not reported again.
 */
data class SeatWatch(
    val id: Long,
    val trainNo: String,
    val trainName: String,
    /** yyyy-MM-dd at the boarding station. */
    val date: String,
    val from: String,
    val to: String,
    /** Classes to look in; empty = every class. */
    val classes: Set<String>,
    /** Berth positions (BerthKind names); empty = any berth. */
    val berths: Set<String>,
    val wholeOnly: Boolean,
    /** "cls|coach|berth" keys already told to the user. */
    val reported: Set<String> = emptySet(),
    val active: Boolean = true,
    /** The chart last looked at (chart times and charting station), so the same chart is not read twice. */
    val chartKey: String = "",
    /** Matching berths in that chart; -1 = not checked yet. */
    val found: Int = -1,
    val checkedAt: Long = 0L,
    /** Why the watch stopped or what the last check said, for the list. */
    val note: String = "",
)

/** Small JSON-in-SharedPreferences store. Everything stays on the phone. */
class LocalStore(context: Context) {
    private val p = context.getSharedPreferences("livechart_store", Context.MODE_PRIVATE)

    var language: String
        get() = p.getString("language", "en") ?: "en"
        set(v) = p.edit().putString("language", v).apply()

    /** "light" (default, the app's own look), "dark" or "system" (follow the phone). */
    var theme: String
        get() = p.getString("theme", "light") ?: "light"
        set(v) = p.edit().putString("theme", v).apply()

    var notifications: Boolean
        get() = p.getBoolean("notifications", true)
        set(v) = p.edit().putBoolean("notifications", v).apply()

    var journeyReminders: Boolean
        get() = p.getBoolean("journeyReminders", true)
        set(v) = p.edit().putBoolean("journeyReminders", v).apply()

    /** Pinned notification on the day of a journey (platform, delay, when to be at the station). */
    var journeyDay: Boolean
        get() = p.getBoolean("journeyDay", true)
        set(v) = p.edit().putBoolean("journeyDay", v).apply()

    /** Text size: 1.0 normal, 1.15 large, 1.3 extra large (on top of the phone's own setting). */
    var textScale: Float
        get() = p.getFloat("textScale", 1f)
        set(v) = p.edit().putFloat("textScale", v).apply()

    /** Background checks: "normal" (every 15 min), "saver" (every hour) or "journeys" (only near a journey). */
    var bgMode: String
        get() = p.getString("bgMode", "normal") ?: "normal"
        set(v) = p.edit().putString("bgMode", v).apply()

    // ---- Tatkal reminders: (key, epoch ms, title, text)
    fun tatkal(): List<TatkalReminder> = list("tatkal").map { TatkalReminder(it.s("key"), it.optLong("at"), it.s("title"), it.s("text")) }

    fun saveTatkal(items: List<TatkalReminder>) = save("tatkal", items.map {
        JSONObject().put("key", it.key).put("at", it.at).put("title", it.title).put("text", it.text)
    })

    private fun list(key: String): List<JSONObject> =
        safely { JSONArray(p.getString(key, "[]")).objects() }.getOrDefault(emptyList())

    private fun save(key: String, items: List<JSONObject>) =
        p.edit().putString(key, JSONArray(items).toString()).apply()

    // ---- recent journeys (chart searches)
    fun journeys(): List<RecentJourney> = list("journeys").map {
        RecentJourney(
            it.s("trainNo"), it.s("trainName"), it.s("from"), it.s("to"), it.s("date"), it.s("departure"),
            it.optLong("srcDepartureMs"), it.optBoolean("alert"), it.optBoolean("alerted"), it.optBoolean("chart2"),
        )
    }

    fun saveJourneys(items: List<RecentJourney>) = save("journeys", items.take(12).map {
        JSONObject().put("trainNo", it.trainNo).put("trainName", it.trainName).put("from", it.from).put("to", it.to)
            .put("date", it.date).put("departure", it.departure).put("srcDepartureMs", it.srcDepartureMs)
            .put("alert", it.alert).put("alerted", it.alerted).put("chart2", it.chart2)
    })

    fun addJourney(j: RecentJourney) {
        val old = journeys().firstOrNull { it.key == j.key }
        saveJourneys(listOf(j.copy(alert = old?.alert ?: j.alert, alerted = old?.alerted ?: false, chart2 = old?.chart2 ?: false)) + journeys().filter { it.key != j.key })
    }

    // ---- trips (saved PNRs)
    fun trips(): List<SavedTrip> = list("trips").map {
        SavedTrip(it.s("pnr"), it.s("trainNo"), it.s("trainName"), it.s("date"), it.s("from"), it.s("to"), it.s("cls"), it.s("lastStatus"), it.optLong("savedAt"))
    }

    fun saveTrip(t: SavedTrip) = save("trips", (listOf(t) + trips().filter { it.pnr != t.pnr }).take(30).map {
        JSONObject().put("pnr", it.pnr).put("trainNo", it.trainNo).put("trainName", it.trainName).put("date", it.date)
            .put("from", it.from).put("to", it.to).put("cls", it.cls).put("lastStatus", it.lastStatus).put("savedAt", it.savedAt)
    })

    fun removeTrip(pnr: String) = save("trips", list("trips").filter { it.s("pnr") != pnr })

    // ---- favourite trains (map)
    var favourites: Set<String>
        get() = p.getStringSet("favTrains", emptySet())?.toSet() ?: emptySet()
        set(v) = p.edit().putStringSet("favTrains", v).apply()

    // ---- saved routes
    fun routes(): List<SavedRoute> = list("routes").map {
        SavedRoute(it.s("trainNo"), it.s("trainName"), it.s("date"), it.s("from"), it.s("to"), it.s("legs"), it.optLong("savedAt"))
    }

    fun saveRoute(r: SavedRoute) = save("routes", (listOf(r) + routes().filterNot { it.trainNo == r.trainNo && it.date == r.date && it.legs == r.legs }).take(30).map {
        JSONObject().put("trainNo", it.trainNo).put("trainName", it.trainName).put("date", it.date).put("from", it.from)
            .put("to", it.to).put("legs", it.legs).put("savedAt", it.savedAt)
    })

    fun removeRoute(savedAt: Long) = save("routes", list("routes").filter { it.optLong("savedAt") != savedAt })

    // ---- station alarms
    fun alarms(): List<StationAlarm> = list("alarms").map {
        StationAlarm(
            it.s("trainNo"), it.s("trainName"), it.s("startDate"), it.s("station"), it.s("stationName"),
            it.optInt("minutesBefore", 30), it.optBoolean("fired"),
            it.s("mode").ifEmpty { "time" }, it.optInt("kmBefore", 5), it.optBoolean("enabled", true),
            it.optLong("id").takeIf { v -> v > 0 } ?: (it.s("trainNo") + it.s("station")).hashCode().toLong(), it.optLong("etaMs"),
            it.optBoolean("gentle"),
        )
    }

    fun saveAlarms(items: List<StationAlarm>) = save("alarms", items.map {
        JSONObject().put("trainNo", it.trainNo).put("trainName", it.trainName).put("startDate", it.startDate)
            .put("station", it.station).put("stationName", it.stationName).put("minutesBefore", it.minutesBefore).put("fired", it.fired)
            .put("mode", it.mode).put("kmBefore", it.kmBefore).put("enabled", it.enabled).put("id", it.id).put("etaMs", it.etaMs).put("gentle", it.gentle)
    })

    fun upsertAlarm(a: StationAlarm) = saveAlarms(listOf(a) + alarms().filter { it.id != a.id })

    fun updateAlarm(id: Long, f: (StationAlarm) -> StationAlarm) = saveAlarms(alarms().map { if (it.id == id) f(it) else it })

    fun deleteAlarm(id: Long) = saveAlarms(alarms().filter { it.id != id })

    // ---- seat watches
    fun watches(): List<SeatWatch> = list("watches").map {
        fun set(k: String) = it.optJSONArray(k)?.let { a -> (0 until a.length()).map { i -> a.optString(i) }.filter { x -> x.isNotEmpty() }.toSet() } ?: emptySet()
        SeatWatch(
            it.optLong("id"), it.s("trainNo"), it.s("trainName"), it.s("date"), it.s("from"), it.s("to"),
            set("classes"), set("berths"), it.optBoolean("wholeOnly"), set("reported"), it.optBoolean("active", true),
            it.s("chartKey"), it.optInt("found", -1), it.optLong("checkedAt"), it.s("note"),
        )
    }

    fun saveWatches(items: List<SeatWatch>) = save("watches", items.take(20).map {
        JSONObject().put("id", it.id).put("trainNo", it.trainNo).put("trainName", it.trainName).put("date", it.date)
            .put("from", it.from).put("to", it.to).put("classes", JSONArray(it.classes.toList())).put("berths", JSONArray(it.berths.toList()))
            .put("wholeOnly", it.wholeOnly).put("reported", JSONArray(it.reported.toList())).put("active", it.active)
            .put("chartKey", it.chartKey).put("found", it.found).put("checkedAt", it.checkedAt).put("note", it.note)
    })

    /** One watch per train, date and stretch: a new one replaces the old. */
    fun upsertWatch(w: SeatWatch) =
        saveWatches(listOf(w) + watches().filterNot { it.id == w.id || (it.trainNo == w.trainNo && it.date == w.date && it.from == w.from && it.to == w.to) })

    fun updateWatch(id: Long, f: (SeatWatch) -> SeatWatch) = saveWatches(watches().map { if (it.id == id) f(it) else it })

    fun removeWatch(id: Long) = saveWatches(watches().filter { it.id != id })

    // ---- one-off flags (a notification already sent, and so on)
    fun flag(key: String): Boolean = p.getBoolean("flag:$key", false)

    fun setFlag(key: String) = p.edit().putBoolean("flag:$key", true).apply()

    // ---- generic search history (trains viewed, stations, routes), most recent first
    fun searches(): List<RecentSearch> = list("searches").map { RecentSearch(it.s("kind"), it.s("title"), it.s("subtitle"), it.s("a"), it.s("b")) }

    /** Routes are the same route whatever the station names were spelt like. */
    private fun sameItem(x: RecentSearch, y: RecentSearch) =
        x.kind == y.kind && x.a.substringBefore("|") == y.a.substringBefore("|") && x.b.substringBefore("|") == y.b.substringBefore("|")

    private fun saveSearches(items: List<RecentSearch>) {
        // Each kind keeps its own number of entries, so many station searches never push out recent trains.
        val counts = HashMap<String, Int>()
        val kept = items.filter { val n = (counts[it.kind] ?: 0) + 1; counts[it.kind] = n; n <= (SEARCH_CAPS[it.kind] ?: 10) }
        save("searches", kept.map { JSONObject().put("kind", it.kind).put("title", it.title).put("subtitle", it.subtitle).put("a", it.a).put("b", it.b) })
    }

    fun addSearch(s: RecentSearch) = saveSearches(listOf(s) + searches().filterNot { sameItem(it, s) })

    fun removeSearch(s: RecentSearch) = saveSearches(searches().filterNot { sameItem(it, s) })

    fun clearSearches(kind: String? = null) =
        if (kind == null) p.edit().remove("searches").apply() else saveSearches(searches().filterNot { it.kind == kind })

    // ---- stations picked last time, so every screen starts with the user's journey
    private fun pair(key: String): Pair<String, String>? =
        p.getString(key, null)?.split("|", limit = 2)?.takeIf { it.size == 2 && it[0].isNotBlank() }?.let { it[0] to it[1] }

    private fun putPair(key: String, v: Pair<String, String>?) = p.edit().putString(key, v?.let { "${it.first}|${it.second}" }).apply()

    var lastFrom: Pair<String, String>?
        get() = pair("lastFrom")
        set(v) = putPair("lastFrom", v)

    var lastTo: Pair<String, String>?
        get() = pair("lastTo")
        set(v) = putPair("lastTo", v)

    /** Live station board: station, optional "to" station and hours. */
    var boardAt: Pair<String, String>?
        get() = pair("boardAt")
        set(v) = putPair("boardAt", v)

    var boardTo: Pair<String, String>?
        get() = pair("boardTo")
        set(v) = putPair("boardTo", v)

    var boardHours: Int
        get() = p.getInt("boardHours", 8)
        set(v) = p.edit().putInt("boardHours", v).apply()

    private companion object {
        val SEARCH_CAPS = mapOf("train" to 20, "station" to 15, "between" to 12)
    }
}
