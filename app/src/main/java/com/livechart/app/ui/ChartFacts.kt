package com.livechart.app.ui

import com.livechart.app.domain.Journey
import com.livechart.app.domain.Planner

/** Compact facts about the current chart, used by both the quick answers and the AI. */
object ChartFacts {
    fun build(r: ChartResult): String {
        val b = r.boardIdx; val d = r.destIdx
        val touching = r.vacancies.filter { Journey.touches(it, b, d) }
        val whole = touching.filter { Journey.covers(it, b, d) }.sortedWith(Planner.seatOrder(r.homeClass))
        val legs = Journey.freePerLeg(r.vacancies, b, d)
        val tight = legs.withIndex().minByOrNull { it.value }
        val byClass = Journey.byClass(r.vacancies, b, d, r.homeClass)
        val paths = Journey.paths(r.vacancies, b, d, r.homeClass, max = 3)
        return buildString {
            appendLine("Train ${r.composition.trainNo} ${r.composition.trainName}. Journey ${r.stations[b].name} (${r.code(b)}) to ${r.stations[d].name} (${r.code(d)}), ${d - b} station hops.")
            appendLine("Chart ${r.chartType} prepared at ${r.composition.remote}. Chart 1: ${r.composition.chartOneDate ?: "not prepared"}. Chart 2: ${r.composition.chartTwoDate ?: "not prepared"}.")
            appendLine("Passenger's class: ${r.homeClass ?: "not set"}.")
            appendLine("Berths free the whole way: ${whole.size}. Free part of the way: ${touching.size - whole.size}.")
            appendLine("By class (whole/part): " + byClass.joinToString { "${it.cls} ${it.whole}/${it.part}" } + ".")
            if (whole.isNotEmpty()) appendLine("Best whole-way berths: " + whole.take(5).joinToString { "${it.coach} berth ${it.berthNo} ${berthName(it.berthCode)} (${it.cls})" } + ".")
            if (tight != null) appendLine("Tightest stretch: ${r.code(b + tight.index)} to ${r.code(b + tight.index + 1)} with ${tight.value} free berths.")
            paths.forEachIndexed { i, p ->
                appendLine("Path ${i + 1}: " + p.legs.joinToString(" then ") { "${it.seat.coach}/${it.seat.berthNo} from ${r.code(it.boardIdx)} to ${r.code(it.leaveIdx)}" } +
                    if (p.gaps.isNotEmpty()) " (no seat on " + p.gaps.joinToString { "${r.code(it.fromIdx)}-${r.code(it.toIdx)}" } + ")" else "")
            }
            if (r.coachCharts.isNotEmpty()) {
                val states = BerthRows.build(r, r.coachCharts).map { it.state }
                appendLine("Full chart read for ${r.coachCharts.size} coaches: ${states.size} berths, ${states.count { it == BerthState.Booked }} booked, ${states.count { it == BerthState.Unknown }} unknown on this stretch.")
                val quotas = whole.filter { it.quota.isNotEmpty() }.groupingBy { it.quota }.eachCount()
                if (quotas.isNotEmpty()) appendLine("Quota of whole-way free berths: " + quotas.entries.joinToString { "${it.key} ${it.value}" } + " (TTE = held for the TTE to allot).")
            }
            if (r.failedClasses.isNotEmpty()) appendLine("Classes not loaded: ${r.failedClasses.joinToString()}.")
            if (r.failedCoaches.isNotEmpty()) appendLine("Coaches not loaded: ${r.failedCoaches.joinToString { it.substringAfter("|") }}.")
        }
    }

    /** Instant answers that need no AI model. */
    fun quick(r: ChartResult?, q: Int): String {
        if (r == null && q != 4 && q != 5 && q != 6) return "Search vacant seats for a train first (Seats tab), then ask again. I explain the chart you are looking at."
        return when (q) {
            0 -> {
                r!!
                val b = r.boardIdx; val d = r.destIdx
                val whole = r.vacancies.filter { Journey.covers(it, b, d) }.sortedWith(Planner.seatOrder(r.homeClass))
                val mine = whole.filter { it.cls == r.homeClass }
                when {
                    mine.isNotEmpty() -> "In your class (${r.homeClass}) ${mine.size} berths are free all the way. Try ${mine.take(3).joinToString { "${it.coach} berth ${it.berthNo} (${berthName(it.berthCode)})" }}. Lower berths are easiest to ask the TTE for."
                    whole.isNotEmpty() -> "No whole-way berth in ${r.homeClass ?: "your class"}, but ${whole.size} in other classes, e.g. ${whole.take(3).joinToString { "${it.coach} ${it.berthNo} (${it.cls})" }}. Another class needs the TTE's permission and may need a fare difference."
                    else -> {
                        val p = Journey.paths(r.vacancies, b, d, r.homeClass, 1).firstOrNull()
                        if (p == null) "No vacant berth touches your stretch in this chart. Check again after the next chart."
                        else "No single berth is free the whole way. Best plan: " + p.legs.joinToString(", then ") { "${it.seat.coach} ${it.seat.berthNo} from ${r.code(it.boardIdx)} to ${r.code(it.leaveIdx)}" } + "."
                    }
                }
            }
            1 -> {
                r!!
                val own = r.homeClass?.let { c -> Journey.paths(r.vacancies.filter { it.cls == c }, r.boardIdx, r.destIdx, c, 3) }.orEmpty()
                val paths = own.takeIf { it.any { p -> p.whole } } ?: Journey.paths(r.vacancies, r.boardIdx, r.destIdx, r.homeClass, 3)
                val prefix = if (r.homeClass != null && paths !== own) "Not possible within ${r.homeClass} alone. " else if (r.homeClass != null) "In ${r.homeClass}: " else ""
                prefix + when {
                    paths.isEmpty() -> "No vacant seat on your stretch in this chart."
                    paths.first().direct -> "No change needed: ${paths.first().legs.first().seat.let { "${it.coach} berth ${it.berthNo}" }} is free for your whole journey."
                    paths.first().whole -> "Yes, ${paths.first().changes} change. " + paths.first().legs.joinToString(" → ") { "${it.seat.coach} ${it.seat.berthNo} till ${r.code(it.leaveIdx)}" } + ". See the Paths tab for more options."
                    else -> "Seats cover only part of your trip. " + paths.first().gaps.joinToString { "No seat from ${r.code(it.fromIdx)} to ${r.code(it.toIdx)}" } + "."
                }
            }
            2 -> {
                r!!
                val c = r.vacancies.filter { Journey.covers(it, r.boardIdx, r.destIdx) }.groupBy { it.cls to it.coach }.maxByOrNull { it.value.size }
                if (c == null) "No coach has a berth free for your whole stretch."
                else "${c.key.second} (${c.key.first}) has the most room: ${c.value.size} berths free all the way. Open it in All Seats to see the layout."
            }
            3 -> {
                r!!
                val legs = Journey.freePerLeg(r.vacancies, r.boardIdx, r.destIdx)
                val tight = legs.withIndex().minByOrNull { it.value } ?: return "Not enough data."
                val loose = legs.withIndex().maxByOrNull { it.value }!!
                if (tight.value == loose.value) return "Free berths stay the same (${tight.value}) on every stretch of your journey."
                "Most crowded between ${r.stations[r.boardIdx + tight.index].name} and ${r.stations[r.boardIdx + tight.index + 1].name} (${tight.value} free). Most room between ${r.stations[r.boardIdx + loose.index].name} and ${r.stations[r.boardIdx + loose.index + 1].name} (${loose.value} free)."
            }
            4 -> "Chart 1 is made about 4 hours before the train leaves its first station. Chart 2 is made about 30 minutes before departure, after current bookings and cancellations. Big stations down the route make their own charts, so free berths can change at each one." +
                (r?.let { " This train: Chart 1 ${it.composition.chartOneDate ?: "not ready"}, Chart 2 ${it.composition.chartTwoDate ?: "not ready yet"}." } ?: "")
            5 -> "Berth codes: L lower, M middle, U upper, R side lower, P side upper, D side middle. Chair cars: W window, M middle, S/A aisle. Green = free the whole way, amber = free part of the way."
            else -> "Vacant berths are allotted by the TTE, usually first to RAC and waiting-list passengers. Show the TTE the berth number from the chart and ask. Sitting in a higher class needs a valid ticket or paying the fare difference."
        }
    }

    val QUICK = listOf(
        "Which seat is best for me?", "Will I need to change seats?", "Which coach has the most room?",
        "Where does the train get full?", "Explain chart 1 and chart 2", "What do berth codes mean?", "Can I take a vacant berth?",
    )
}

