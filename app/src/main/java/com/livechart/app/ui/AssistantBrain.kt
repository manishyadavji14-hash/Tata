package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.content.Context
import com.livechart.app.data.AiMemory
import com.livechart.app.data.ChartWindow
import com.livechart.app.data.IrctcClient
import com.livechart.app.data.LivePosition
import com.livechart.app.data.StationDb
import com.livechart.app.data.TimeUtil
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Something the assistant can open for the user. */
sealed interface AiAction {
    val label: String
    data class SeatsAll(val from: String, val fromName: String, val to: String, val toName: String, val date: LocalDate? = null, override val label: String = "Check vacant seats on these trains") : AiAction
    data class Live(val trainNo: String, val from: String? = null, val to: String? = null, val date: LocalDate? = null, override val label: String = "Open live status") : AiAction
    data class Seats(val trainNo: String, val from: String? = null, val to: String? = null, val date: LocalDate? = null, override val label: String = "Find vacant seats in this train") : AiAction
}

/** A result card shown above the assistant's words. */
sealed interface AiCard {
    data class TimetableRow(val no: String, val name: String, val dep: String, val arr: String, val duration: String, val runs: Boolean?, val runsText: String, val chart: String?)
    data class Timetable(val from: String, val fromName: String, val to: String, val toName: String, val date: LocalDate, val rows: List<TimetableRow>) : AiCard
    data class Live(val no: String, val name: String, val headline: String, val next: String?, val eta: String?, val delay: Int?, val reportAge: Long?, val progress: Float) : AiCard
}

data class AiReply(val text: String, val actions: List<AiAction> = emptyList(), val source: String = "From app data", val card: AiCard? = null)

/**
 * Understands requests the app can answer with real data, so the model never has
 * to guess: station pairs (with dates), train numbers, follow-ups and chart questions.
 */
object AssistantBrain {
    private val SEAT = Regex("(seat|berth|vacant|khali|chart|sit|jagah)", RegexOption.IGNORE_CASE)

    /** Last route asked about, for follow-ups like "tomorrow?" or "check seats". */
    @Volatile var lastPair: Pair<StationDb.Info, StationDb.Info>? = null
    @Volatile var lastDate: LocalDate? = null
    @Volatile var lastTimetable: AiCard.Timetable? = null

    private val QUICK_KEYS = listOf(
        0 to listOf("best seat", "which seat", "best berth", "konsi seat", "sabse achi", "kaun si seat"),
        1 to listOf("change seat", "switch", "seat change", "badalni", "hop"),
        2 to listOf("which coach", "most room", "coach has", "konsa coach", "kaunsa coach"),
        3 to listOf("crowd", "get full", "tightest", "bheed", "full on"),
        4 to listOf("chart 1", "chart 2", "first chart", "second chart", "when chart", "chart kab", "chart time"),
        5 to listOf("berth code", "what is l", "side upper", "side lower", "codes mean"),
        6 to listOf("tte", "allowed", "can i take", "can i sit", "le sakta", "quota"),
    )

    fun quickIndex(text: String): Int? {
        val q = text.lowercase()
        ChartFacts.QUICK.indexOf(text).takeIf { it >= 0 }?.let { return it }
        return QUICK_KEYS.firstOrNull { (_, keys) -> keys.any { it in q } }?.first
    }

    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /** "today/aaj", "tomorrow/kal", "parso", "monday", "15 dec", "15/12", "2026-12-15". */
    fun parseDate(text: String, today: LocalDate = LocalDate.now()): LocalDate? {
        val q = " " + text.lowercase() + " "
        when {
            Regex("\\b(day after tomorrow|parso|parson)\\b").containsMatchIn(q) -> return today.plusDays(2)
            Regex("\\b(tomorrow|tmrw|kal|kl)\\b").containsMatchIn(q) -> return today.plusDays(1)
            Regex("\\b(today|tonight|aaj|abhi|now)\\b").containsMatchIn(q) -> return today
        }
        Regex("(\\d{4})-(\\d{2})-(\\d{2})").find(q)?.let { m -> return safely { LocalDate.parse(m.value) }.getOrNull() }
        Regex("\\b(\\d{1,2})[/.-](\\d{1,2})(?:[/.-](\\d{2,4}))?\\b").find(q)?.let { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt()
            val y = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt()?.let { if (it < 100) 2000 + it else it } ?: today.year
            return safely { LocalDate.of(y, mo, d) }.getOrNull()?.let { if (m.groupValues[3].isEmpty() && it.isBefore(today)) it.plusYears(1) else it }
        }
        Regex("\\b(\\d{1,2})\\s*(?:st|nd|rd|th)?\\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\b").find(q)?.let { m ->
            val dt = safely { LocalDate.of(today.year, MONTHS.indexOf(m.groupValues[2]) + 1, m.groupValues[1].toInt()) }.getOrNull() ?: return null
            return if (dt.isBefore(today)) dt.plusYears(1) else dt
        }
        DayOfWeek.entries.forEach { dw ->
            val name = dw.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH).lowercase()
            if (Regex("\\b(${name}|${name.take(3)})\\b").containsMatchIn(q)) {
                var dt = today
                while (dt.dayOfWeek != dw) dt = dt.plusDays(1)
                return dt
            }
        }
        return null
    }

    /** "orai to bhopal", "trains between new delhi and prayagraj jn", "kanpur se jhansi tak kal". */
    fun stationPair(text: String): Pair<StationDb.Info, StationDb.Info>? {
        var q = " " + text.lowercase().replace(Regex("[?.,!]"), " ") + " "
        q = q.replace(Regex("\\b(day after tomorrow|tomorrow|today|tonight|parso|kal|aaj|on|for|ke liye|wali|wala|ki|ka)\\b"), " ")
            .replace(Regex("\\b\\d{1,2}\\s*(st|nd|rd|th)?\\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\b"), " ")
            .replace(Regex("\\b\\d{1,2}[/.-]\\d{1,2}([/.-]\\d{2,4})?\\b"), " ")
            .replace(Regex("\\b(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b"), " ")
        listOf("search", "find", "show", "check", "trains", "train", "between", "vacant", "seats", "seat", "berths", "berth", "please", "all", "me", "any", "the", "available", "list", "koi", "batao", "dikhao", "gadi", "gaadi")
            .forEach { q = q.replace(" $it ", " ") }
        q = q.replace(Regex("\\s+"), " ").trim().removePrefix("from ").trim()
        val m = Regex("^(.+?)\\s+(?:to|and|se|→|->|-|tak)\\s+(.+?)$").find(q) ?: return null
        val a = StationDb.find(m.groupValues[1].removeSuffix(" se")) ?: return null
        val b = StationDb.find(m.groupValues[2].removeSuffix(" tak").trim()) ?: return null
        return if (a.code == b.code) null else a to b
    }

    private fun day(d: LocalDate) = d.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))

    /** Trains between two stations on a date, with running days and chart status. */
    suspend fun timetable(ctx: Context, a: StationDb.Info, b: StationDb.Info, date: LocalDate): AiReply {
        val list = safely { Ntes.client.trainsBetween(a.code, b.code) }.getOrElse {
            return AiReply("I understood ${a.name} (${a.code}) → ${b.name} (${b.code}), but NTES did not answer (${it.message}). Try again in a minute.")
        }.sortedBy { TimeUtil.hhmm(it.dep) }
        if (list.isEmpty()) return AiReply("No direct trains found from ${a.name} (${a.code}) to ${b.name} (${b.code}). Try a nearby junction.")
        val irctc = IrctcClient(ctx)
        val gate = Semaphore(4)
        val rows = coroutineScope {
            list.take(25).map { tr ->
                async {
                    gate.withPermit {
                        val sch = safely { irctc.schedule(tr.number) }.getOrNull()
                        val bi = sch?.stations?.indexOfFirst { it.code == a.code } ?: -1
                        val runs = if (sch != null && bi >= 0) sch.runsOnDate(bi, date) else null
                        val win = if (sch != null && bi >= 0 && runs != false) ChartWindow.of(sch, bi, date) else null
                        AiCard.TimetableRow(tr.number, tr.name.toTitleCase(), TimeUtil.hhmmTo12h(tr.dep), TimeUtil.hhmmTo12h(tr.arr), tr.duration, runs,
                            sch?.runsText().orEmpty().ifEmpty { tr.days }, win?.label())
                    }
                }
            }.awaitAll()
        }
        val card = AiCard.Timetable(a.code, a.name, b.code, b.name, date, rows)
        lastPair = a to b; lastDate = date; lastTimetable = card
        val running = rows.filter { it.runs != false }
        val off = rows.filter { it.runs == false }
        val ready = running.filter { it.chart?.startsWith("Chart ready") == true }
        val text = buildString {
            append("${list.size} direct trains from ${a.name} (${a.code}) to ${b.name} (${b.code}). ")
            append("On ${day(date)}, ${running.size} run")
            if (off.isNotEmpty()) append("; ${off.size} do not run that day")
            append(". ")
            when {
                ready.isNotEmpty() -> append("${ready.size} already have their chart, so I can check vacant seats on them now.")
                running.isNotEmpty() -> append("None has its chart yet. Charts come out about 10 hours before the train leaves its first station (morning trains around 8 PM the night before).")
            }
        }
        AiMemory.saveTimetable(ctx, card)
        return AiReply(text, listOf(AiAction.SeatsAll(a.code, a.name, b.code, b.name, date)), "From NTES timetable", card)
    }

    suspend fun handle(ctx: Context, text: String, r: ChartResult?): AiReply? {
        val q = text.trim()
        val date = parseDate(q)
        // 1) Station to station (with an optional date)
        stationPair(q)?.let { (a, b) -> return timetable(ctx, a, b, date ?: LocalDate.now()) }
        // 2) Follow-ups about the last route: "tomorrow?", "kal ke liye", "check seats"
        val pair = lastPair
        if (pair != null && Regex("\\b\\d{5}\\b").find(q) == null) {
            if (date != null && q.split(Regex("\\s+")).size <= 5) return timetable(ctx, pair.first, pair.second, date)
            if (SEAT.containsMatchIn(q) && quickIndex(q) == null) {
                val d = date ?: lastDate ?: LocalDate.now()
                return AiReply(
                    "I will check vacant seats from ${pair.first.name} to ${pair.second.name} on ${day(d)}, only on trains that run that day and already have their chart.",
                    listOf(AiAction.SeatsAll(pair.first.code, pair.first.name, pair.second.code, pair.second.name, d)),
                )
            }
        }
        // 3) Train number
        Regex("\\b(\\d{5})\\b").find(q)?.groupValues?.get(1)?.let { no ->
            if (SEAT.containsMatchIn(q)) {
                val pr = lastPair
                return AiReply("Opening the seat finder for $no" + (pr?.let { " from ${it.first.code} to ${it.second.code}" } ?: "") + ".",
                    listOf(AiAction.Seats(no, pr?.first?.code, pr?.second?.code, date ?: lastDate), AiAction.Live(no)))
            }
            val (_, inst) = safely { Ntes.client.instances(no) }.getOrElse { return AiReply("Could not reach NTES for $no.", listOf(AiAction.Live(no))) }
            val sd = inst.firstOrNull { it.status == 1 }?.startDate ?: inst.firstOrNull()?.startDate
                ?: return AiReply("NTES has no running data for $no.", listOf(AiAction.Live(no)))
            val s = safely { Ntes.client.liveStatus(no, sd) }.getOrNull()
                ?: return AiReply(inst.joinToString("\n") { "${it.startDate}: ${it.position}" }, listOf(AiAction.Live(no)))
            val est = LivePosition.estimate(s)
            val next = est.position?.nextIdx?.let { s.stops[it] }
            val d = s.delayMin.toIntOrNull()
            val head = s.position.ifEmpty { s.lastUpdate }
            val card = AiCard.Live(
                s.trainNo, StationDb.titleCase(s.trainName), head, next?.let { StationDb.titleCase(it.name) },
                est.nextEta?.let { TimeUtil.hhmmTo12h(it.toLocalTime().toString().take(5)) }, d, est.reportAgeMin,
                if (s.totalKm > 0) (s.coveredKm.toFloat() / s.totalKm).coerceIn(0f, 1f) else 0f,
            )
            return AiReply(
                "${s.trainNo} ${StationDb.titleCase(s.trainName)} (started $sd): $head. " +
                    (next?.let { "Next stop ${StationDb.titleCase(it.name)}" + (card.eta?.let { e -> " around $e" } ?: "") + ". " } ?: "") +
                    TimeUtil.delayText(d).ifEmpty { "" },
                listOf(AiAction.Live(no), AiAction.Seats(no)), "From NTES live status", card,
            )
        }
        // 4) Chart questions answered from the chart itself
        quickIndex(q)?.let { i -> if (r != null || i >= 4) return AiReply(ChartFacts.quick(r, i), source = "From your chart") }
        return null
    }

    /** Everything the model should know before answering. */
    fun context(ctx: Context, r: ChartResult?): String = buildString {
        appendLine(AiMemory.APP_KNOWLEDGE)
        appendLine("Today is ${day(LocalDate.now())}.")
        appendLine()
        val chart = r?.let { "Chart the user has open now:\n" + ChartFacts.build(it) } ?: AiMemory.chart(ctx)?.let { "Last chart the user searched:\n$it" }
        appendLine(chart ?: "The user has not searched any train chart yet.")
        AiMemory.timetable(ctx)?.let { appendLine(); appendLine(it) }
        AiMemory.multi(ctx)?.let { appendLine(); appendLine(it) }
    }
}
