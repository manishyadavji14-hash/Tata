package com.livechart.app.ui

import android.content.Context
import com.livechart.app.data.AiMemory
import com.livechart.app.data.LivePosition
import com.livechart.app.data.StationDb
import com.livechart.app.data.TimeUtil

/** Something the assistant can open for the user. */
sealed interface AiAction {
    val label: String
    data class SeatsAll(val from: String, val fromName: String, val to: String, val toName: String, override val label: String = "Check vacant seats on these trains") : AiAction
    data class Live(val trainNo: String, override val label: String = "Open live status") : AiAction
    data class Seats(val trainNo: String, override val label: String = "Find vacant seats in this train") : AiAction
}

data class AiReply(val text: String, val actions: List<AiAction> = emptyList(), val source: String = "From app data")

/**
 * Understands requests the app can answer with real data, so the small model
 * never has to guess: station pairs, train numbers and the common chart questions.
 */
object AssistantBrain {
    private val SEAT = Regex("(seat|berth|vacant|khali|chart|sit)", RegexOption.IGNORE_CASE)
    private val LIVE = Regex("(where|status|live|running|kahan|late|reach|position|kab)", RegexOption.IGNORE_CASE)

    private val QUICK_KEYS = listOf(
        0 to listOf("best seat", "which seat", "best berth", "konsi seat", "sabse achi"),
        1 to listOf("change seat", "switch", "seat change", "badalni", "hop"),
        2 to listOf("which coach", "most room", "coach has", "konsa coach"),
        3 to listOf("crowd", "get full", "tightest", "bheed", "full on"),
        4 to listOf("chart 1", "chart 2", "first chart", "second chart", "when chart", "chart kab"),
        5 to listOf("berth code", "what is l", "side upper", "side lower", "codes mean"),
        6 to listOf("tte", "allowed", "can i take", "can i sit", "le sakta"),
    )

    fun quickIndex(text: String): Int? {
        val q = text.lowercase()
        ChartFacts.QUICK.indexOf(text).takeIf { it >= 0 }?.let { return it }
        return QUICK_KEYS.firstOrNull { (_, keys) -> keys.any { it in q } }?.first
    }

    /** "orai to bhopal", "trains between new delhi and prayagraj jn", "from MZP to PRYJ seats". */
    fun stationPair(text: String): Pair<StationDb.Info, StationDb.Info>? {
        var q = " " + text.lowercase().replace(Regex("[?.,!]"), " ") + " "
        listOf("search", "find", "show", "check", "trains", "train", "between", "vacant", "seats", "seat", "berths", "berth", "please", "all", "me", "for", "any", "the", "available", "list")
            .forEach { q = q.replace(" $it ", " ") }
        q = q.trim().removePrefix("from ").trim()
        val m = Regex("^(.+?)\\s+(?:to|and|se|→|->|-|tak)\\s+(.+?)$").find(q) ?: return null
        val a = StationDb.find(m.groupValues[1].removeSuffix(" se")) ?: return null
        val b = StationDb.find(m.groupValues[2].removeSuffix(" tak").removeSuffix(" ke liye")) ?: return null
        return if (a.code == b.code) null else a to b
    }

    suspend fun handle(ctx: Context, text: String, r: ChartResult?): AiReply? {
        val q = text.trim()
        // 1) Station to station
        stationPair(q)?.let { (a, b) ->
            val list = runCatching { Ntes.client.trainsBetween(a.code, b.code) }.getOrElse {
                return AiReply("I understood ${a.name} (${a.code}) → ${b.name} (${b.code}), but NTES did not answer (${it.message}). Try again in a minute.")
            }.sortedBy { TimeUtil.hhmm(it.dep) }
            if (list.isEmpty()) return AiReply("No direct trains found from ${a.name} (${a.code}) to ${b.name} (${b.code}). Try a nearby junction.")
            val lines = list.take(12).joinToString("\n") { "• ${it.number} ${it.name.toTitleCase()} · ${TimeUtil.hhmmTo12h(it.dep)} → ${TimeUtil.hhmmTo12h(it.arr)}" }
            return AiReply(
                "${list.size} direct trains from ${a.name} (${a.code}) to ${b.name} (${b.code}):\n$lines" +
                    (if (list.size > 12) "\n…and ${list.size - 12} more." else "") +
                    "\n\nVacant seats can only be checked on trains whose chart is out (about 10 hours before the train leaves its first station; morning trains around 8 PM the night before) and that have not left ${a.name} yet. Tap below and I will check only those.",
                listOf(AiAction.SeatsAll(a.code, a.name, b.code, b.name)),
            )
        }
        // 2) Train number
        Regex("\\b(\\d{5})\\b").find(q)?.groupValues?.get(1)?.let { no ->
            if (SEAT.containsMatchIn(q)) return AiReply("Opening the seat finder for $no. Choose your boarding and destination stations there.", listOf(AiAction.Seats(no), AiAction.Live(no)))
            val (_, inst) = runCatching { Ntes.client.instances(no) }.getOrElse { return AiReply("Could not reach NTES for $no.", listOf(AiAction.Live(no))) }
            val sd = inst.firstOrNull { it.status == 1 }?.startDate ?: inst.firstOrNull()?.startDate
                ?: return AiReply("NTES has no running data for $no.", listOf(AiAction.Live(no)))
            val s = runCatching { Ntes.client.liveStatus(no, sd) }.getOrNull()
                ?: return AiReply(inst.joinToString("\n") { "${it.startDate}: ${it.position}" }, listOf(AiAction.Live(no)))
            val est = LivePosition.estimate(s)
            val next = est.position?.nextIdx?.let { s.stops[it] }
            val d = s.delayMin.toIntOrNull()
            return AiReply(
                "${s.trainNo} ${StationDb.titleCase(s.trainName)} (started $sd)\n${s.position.ifEmpty { s.lastUpdate }}" +
                    (next?.let { "\nNext stop: ${StationDb.titleCase(it.name)}" + (est.nextEta?.let { e -> " around ${TimeUtil.hhmmTo12h(e.toLocalTime().toString().take(5))}" } ?: "") } ?: "") +
                    "\n" + TimeUtil.delayText(d).ifEmpty { "Delay unknown" } +
                    (est.reportAgeMin?.let { "\nNTES report is $it min old." } ?: ""),
                listOf(AiAction.Live(no), AiAction.Seats(no)),
            )
        }
        // 3) Chart questions answered from the chart itself
        quickIndex(q)?.let { i ->
            if (r != null || i >= 4) return AiReply(ChartFacts.quick(r, i))
        }
        return null
    }

    /** Everything the model should know before answering. */
    fun context(ctx: Context, r: ChartResult?): String = buildString {
        appendLine(AiMemory.APP_KNOWLEDGE)
        appendLine()
        val chart = r?.let { "Chart the user has open now:\n" + ChartFacts.build(it) } ?: AiMemory.chart(ctx)?.let { "Last chart the user searched:\n$it" }
        appendLine(chart ?: "The user has not searched any train chart yet.")
        AiMemory.multi(ctx)?.let { appendLine(); appendLine(it) }
    }
}
