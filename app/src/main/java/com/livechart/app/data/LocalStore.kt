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
) {
    val key get() = "$trainNo|$from|$to|$date"
}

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
    /** "time": uses NTES expected arrival. "gps": uses the phone's distance to the station. */
    val mode: String = "time",
    val kmBefore: Int = 5,
    val enabled: Boolean = true,
    val id: Long = System.currentTimeMillis(),
    /** Last computed expected arrival (epoch ms), shown in the list. */
    val etaMs: Long = 0L,
) {
    val active: Boolean get() = enabled && !fired
}

data class RecentSearch(val kind: String, val title: String, val subtitle: String, val a: String, val b: String)

/** Small JSON-in-SharedPreferences store. Everything stays on the phone. */
class LocalStore(context: Context) {
    private val p = context.getSharedPreferences("livechart_store", Context.MODE_PRIVATE)

    var language: String
        get() = p.getString("language", "en") ?: "en"
        set(v) = p.edit().putString("language", v).apply()

    var notifications: Boolean
        get() = p.getBoolean("notifications", true)
        set(v) = p.edit().putBoolean("notifications", v).apply()

    var journeyReminders: Boolean
        get() = p.getBoolean("journeyReminders", true)
        set(v) = p.edit().putBoolean("journeyReminders", v).apply()

    private fun list(key: String): List<JSONObject> =
        runCatching { JSONArray(p.getString(key, "[]")).objects() }.getOrDefault(emptyList())

    private fun save(key: String, items: List<JSONObject>) =
        p.edit().putString(key, JSONArray(items).toString()).apply()

    // ---- recent journeys (chart searches)
    fun journeys(): List<RecentJourney> = list("journeys").map {
        RecentJourney(
            it.s("trainNo"), it.s("trainName"), it.s("from"), it.s("to"), it.s("date"), it.s("departure"),
            it.optLong("srcDepartureMs"), it.optBoolean("alert"), it.optBoolean("alerted"),
        )
    }

    fun saveJourneys(items: List<RecentJourney>) = save("journeys", items.take(12).map {
        JSONObject().put("trainNo", it.trainNo).put("trainName", it.trainName).put("from", it.from).put("to", it.to)
            .put("date", it.date).put("departure", it.departure).put("srcDepartureMs", it.srcDepartureMs)
            .put("alert", it.alert).put("alerted", it.alerted)
    })

    fun addJourney(j: RecentJourney) {
        val old = journeys().firstOrNull { it.key == j.key }
        saveJourneys(listOf(j.copy(alert = old?.alert ?: j.alert, alerted = old?.alerted ?: false)) + journeys().filter { it.key != j.key })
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
        )
    }

    fun saveAlarms(items: List<StationAlarm>) = save("alarms", items.map {
        JSONObject().put("trainNo", it.trainNo).put("trainName", it.trainName).put("startDate", it.startDate)
            .put("station", it.station).put("stationName", it.stationName).put("minutesBefore", it.minutesBefore).put("fired", it.fired)
            .put("mode", it.mode).put("kmBefore", it.kmBefore).put("enabled", it.enabled).put("id", it.id).put("etaMs", it.etaMs)
    })

    fun upsertAlarm(a: StationAlarm) = saveAlarms(listOf(a) + alarms().filter { it.id != a.id })

    fun updateAlarm(id: Long, f: (StationAlarm) -> StationAlarm) = saveAlarms(alarms().map { if (it.id == id) f(it) else it })

    fun deleteAlarm(id: Long) = saveAlarms(alarms().filter { it.id != id })

    // ---- generic search history
    fun searches(): List<RecentSearch> = list("searches").map { RecentSearch(it.s("kind"), it.s("title"), it.s("subtitle"), it.s("a"), it.s("b")) }

    fun addSearch(s: RecentSearch) = save("searches", (listOf(s) + searches().filterNot { it.kind == s.kind && it.a == s.a && it.b == s.b }).take(15).map {
        JSONObject().put("kind", it.kind).put("title", it.title).put("subtitle", it.subtitle).put("a", it.a).put("b", it.b)
    })

    fun clearSearches() = p.edit().remove("searches").apply()
}
