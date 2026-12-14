package com.livechart.app.data

import android.content.Context
import com.livechart.app.ui.CheckState
import com.livechart.app.ui.TrainSeats
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

/**
 * What the user has searched and found, saved as short plain-text "facts" the
 * assistant reads before answering. Kept on the phone only.
 */
object AiMemory {
    private fun p(ctx: Context) = ctx.getSharedPreferences("ai_memory", Context.MODE_PRIVATE)
    private fun stamp() = SimpleDateFormat("d MMM h:mm a", Locale.ENGLISH).format(Date())

    fun saveChart(ctx: Context, facts: String) {
        p(ctx).edit().putString("chart", "Searched at ${stamp()}.\n$facts").apply()
    }

    fun saveMulti(ctx: Context, from: Pair<String, String>, to: Pair<String, String>, date: LocalDate, trains: List<TrainSeats>) {
        val sb = StringBuilder("All-trains seat search ${from.first} (${from.second}) to ${to.first} (${to.second}) for $date, at ${stamp()}:\n")
        trains.sortedByDescending { it.whole }.forEach { ts ->
            val tr = ts.train
            val st = when (ts.state) {
                CheckState.Done -> "${ts.whole} berths free whole way, ${ts.part} part way" +
                    (if (ts.byClass.isNotEmpty()) " (" + ts.byClass.joinToString { "${it.first} ${it.second}/${it.third}" } + ")" else "") +
                    (ts.bestSeat?.let { ", try $it" } ?: "")
                CheckState.NoChart -> "chart not ready" + (ts.window?.let { " (${it.label()})" } ?: "")
                CheckState.Cancelled -> "cancelled"
                CheckState.Failed -> "could not load"
                else -> ts.window?.label() ?: "not checked"
            }
            sb.append("- ${tr.number} ${tr.name}, dep ${tr.dep} arr ${tr.arr}: $st\n")
        }
        p(ctx).edit().putString("multi", sb.toString().take(2500)).apply()
    }

    fun saveTimetable(ctx: Context, t: com.livechart.app.ui.AiCard.Timetable) {
        val sb = StringBuilder("Timetable ${t.from} (${t.fromName}) to ${t.to} (${t.toName}) for ${t.date}:\n")
        t.rows.forEach { r ->
            sb.append("- ${r.no} ${r.name} dep ${r.dep} arr ${r.arr}" + (if (r.runs == false) " (does NOT run that day; runs ${r.runsText})" else if (r.runsText.isNotEmpty()) " (runs ${r.runsText})" else "") + (r.chart?.let { "; $it" } ?: "") + "\n")
        }
        p(ctx).edit().putString("timetable", sb.toString().take(2500)).apply()
    }

    fun timetable(ctx: Context): String? = p(ctx).getString("timetable", null)

    /** Chat history (last 60 messages) kept on the phone. */
    fun saveChat(ctx: Context, items: List<Triple<Boolean, String, String>>) {
        val a = org.json.JSONArray()
        items.takeLast(60).forEach { (u, t, s) -> a.put(org.json.JSONObject().put("u", u).put("t", t).put("s", s)) }
        p(ctx).edit().putString("chat", a.toString()).apply()
    }

    fun loadChat(ctx: Context): List<Triple<Boolean, String, String>> = runCatching {
        val a = org.json.JSONArray(p(ctx).getString("chat", "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Triple(it.getBoolean("u"), it.getString("t"), it.optString("s")) } }
    }.getOrDefault(emptyList())

    fun chart(ctx: Context): String? = p(ctx).getString("chart", null)
    fun multi(ctx: Context): String? = p(ctx).getString("multi", null)

    fun clear(ctx: Context) = p(ctx).edit().clear().apply()

    /** How the app and Indian Railways charting work, given to the model every time. */
    const val APP_KNOWLEDGE = """About Livechart (the app you are inside):
- It reads the public IRCTC reservation chart after it is prepared and finds berths nobody booked, between the user's boarding and destination stations.
- "Free the whole way" = one berth free for the entire journey. "Part way" = free only for some stations; the user may switch seats (a seat-hopping path).
- Chart timing (Railway Board rule, Dec 2025): trains leaving their first station 05:01-14:00 get the first chart around 8 PM the previous day; other trains about 10 hours before departure. A second chart is made about 30 minutes before departure. Big stations on the route make their own charts.
- Vacant berths are given by the TTE, usually first to RAC and waiting-list passengers. Sitting in another class needs the TTE's permission and fare difference. Never promise a seat.
- Berth codes: L lower, M middle, U upper, R side lower, P side upper, D side middle; chair car W window, S/A aisle.
- App screens: Seats tab (one train), Seats on all trains (between two stations), Live status, Live station, Train map, Alarms, PNR, Special trains."""
}
