package com.livechart.app.domain

import com.livechart.app.data.VacantRow

/**
 * A berth that is free between two stations, expressed as indexes into the train's route.
 * `fromIdx` is where the berth becomes free; `toIdx` is where the next passenger boards it.
 */
data class Vacancy(
    val coach: String,
    val cls: String,
    val berthNo: Int,
    val berthCode: String,
    val coachPosition: Int,
    val fromIdx: Int,
    val toIdx: Int,
    /** Quota of the free segment (TTE, GN, ...) when known from the full coach chart. */
    val quota: String = "",
) {
    val key: String get() = "$cls|$coach|$berthNo|$fromIdx|$toIdx"
}

/** One seat you sit on during the journey, from `boardIdx` to `leaveIdx`. */
data class Leg(val seat: Vacancy, val boardIdx: Int, val leaveIdx: Int)

/** A stretch of the journey with no vacant berth found. */
data class Gap(val fromIdx: Int, val toIdx: Int)

data class Plan(val legs: List<Leg>, val gaps: List<Gap>, val cost: Int) {
    val seatChanges: Int get() = (legs.size - 1).coerceAtLeast(0)
    val coversWholeJourney: Boolean get() = gaps.isEmpty() && legs.isNotEmpty()
    val classes: List<String> get() = legs.map { it.seat.cls }.distinct()
    val coaches: List<String> get() = legs.map { it.seat.coach }.distinct()
    val signature: String get() = legs.joinToString(">") { "${it.seat.key}@${it.boardIdx}" }

    /** Number of stations (route hops) where you have a berth. */
    fun seatedHops(): Int = legs.sumOf { it.leaveIdx - it.boardIdx }
}

enum class PlanKind(val title: String, val subtitle: String) {
    SameCoach("Same coach", "Stay in one coach, change berth only if needed"),
    SameClass("Same class", "Any coach of one class, e.g. Sleeper to Sleeper"),
    AnyClass("Any class", "Mix classes and coaches to cover the most distance"),
}

data class PlanOption(val kind: PlanKind, val label: String, val plan: Plan)

/** Class order used by the official IRCTC chart page (highest class first). */
private val CLASS_ORDER = listOf("EA", "1A", "EC", "2A", "FC", "3A", "3E", "CC", "SL", "2S", "VS", "EV", "VC")

fun classRank(cls: String): Int = CLASS_ORDER.indexOf(cls.uppercase()).let { if (it < 0) 99 else it }

/** Natural coach order: S1, S2, ... S10 (not S1, S10, S2); B1 before B2; prefix first. */
val CoachOrder: Comparator<String> = Comparator { a, b ->
    val re = Regex("""^([A-Za-z]*)(\d*)(.*)$""")
    val ma = re.find(a.uppercase())!!.groupValues
    val mb = re.find(b.uppercase())!!.groupValues
    compareValuesBy(ma, mb, { it[1] }, { it[2].toIntOrNull() ?: Int.MAX_VALUE }, { it[3] })
}

object Planner {

    /**
     * IRCTC's vacantBerth reply may contain coaches of other classes. Each row is
     * re-tagged with the class its coach has in the train composition, then exact
     * duplicates (same coach, berth and segment fetched under two classes) are dropped.
     */
    fun normalizeRows(rows: List<VacantRow>, coachClass: Map<String, String>): List<VacantRow> =
        rows.map { r -> coachClass[r.coach]?.let { if (it != r.cls) r.copy(cls = it) else r } ?: r }
            .distinctBy { listOf(it.coach, it.cls, it.berthNo, it.from, it.to) }

    /** Sort order for seat lists: passenger's class first, then class rank, coach, berth. */
    fun seatOrder(homeClass: String?): Comparator<Vacancy> =
        compareBy<Vacancy>({ if (it.cls == homeClass) 0 else 1 }, { classRank(it.cls) })
            .thenBy(CoachOrder) { it.coach }
            .thenBy { it.berthNo }

    private const val LEG = 100          // every extra seat change
    private const val COACH_CHANGE = 25  // walking to another coach
    private const val CLASS_CHANGE = 60  // switching to another class
    private const val OTHER_CLASS = 40   // per leg outside the passenger's own class
    private const val GAP = 10_000       // per route hop with no berth

    /**
     * Converts raw vacantBerth rows into route-indexed vacancies.
     * Adjacent free segments of the same berth are merged (A->B and B->C become A->C).
     * Rows whose stations are not on the route are dropped and counted.
     */
    fun buildVacancies(rows: List<VacantRow>, stationIndex: Map<String, Int>, coachPos: Map<String, Int>): Pair<List<Vacancy>, Int> {
        var skipped = 0
        val mapped = rows.mapNotNull { r ->
            val f = stationIndex[r.from]
            val t = stationIndex[r.to]
            if (f == null || t == null || t <= f) {
                skipped++
                null
            } else {
                Vacancy(r.coach, r.cls, r.berthNo, r.berthCode, coachPos["${r.cls}|${r.coach}"] ?: 0, f, t, r.quota)
            }
        }
        val merged = mapped
            .groupBy { Triple(it.cls, it.coach, it.berthNo) }
            .values
            .flatMap { list ->
                val sorted = list.sortedBy { it.fromIdx }
                val out = ArrayList<Vacancy>()
                for (v in sorted) {
                    val last = out.lastOrNull()
                    if (last != null && v.fromIdx <= last.toIdx) {
                        out[out.size - 1] = last.copy(toIdx = maxOf(last.toIdx, v.toIdx), quota = last.quota.ifEmpty { v.quota },
                            berthCode = last.berthCode.ifEmpty { v.berthCode })
                    } else {
                        out.add(v)
                    }
                }
                out
            }
        return merged to skipped
    }

    /** Berths free for the whole stretch boarding -> destination (they may stay free longer). */
    fun fullJourneySeats(vacancies: List<Vacancy>, b: Int, d: Int): List<Vacancy> =
        vacancies.filter { it.fromIdx <= b && it.toIdx >= d }

    /** Berths free for only part of the stretch, ordered by how much of the journey they cover. */
    fun partialSeats(vacancies: List<Vacancy>, b: Int, d: Int): List<Vacancy> =
        vacancies.filter { it.toIdx > b && it.fromIdx < d && !(it.fromIdx <= b && it.toIdx >= d) }
            .sortedByDescending { minOf(it.toIdx, d) - maxOf(it.fromIdx, b) }

    /**
     * Finds the cheapest chain of berths from `b` to `d`.
     * Because each next berth must stay free past the current one's end, the graph is
     * a DAG ordered by `toIdx`, so a simple O(n^2) dynamic program is enough.
     */
    fun bestPlan(all: List<Vacancy>, b: Int, d: Int, homeClass: String?, penalty: (Vacancy) -> Int = { 0 }): Plan? {
        val nodes = all.filter { it.toIdx > b && it.fromIdx < d }.sortedBy { it.toIdx }
        if (nodes.isEmpty()) return null
        val n = nodes.size
        val cost = IntArray(n) { Int.MAX_VALUE }
        val prev = IntArray(n) { -1 }

        // Other classes and berth positions the passenger does not want cost a little, so they are used only when needed.
        fun classPenalty(v: Vacancy) = (if (homeClass != null && v.cls != homeClass) OTHER_CLASS else 0) + penalty(v)

        for (i in 0 until n) {
            val v = nodes[i]
            val boardAt = maxOf(b, v.fromIdx)
            cost[i] = (boardAt - b) * GAP + classPenalty(v)
            for (k in 0 until i) {
                val p = nodes[k]
                if (cost[k] == Int.MAX_VALUE || p.toIdx >= v.toIdx || p.toIdx >= d) continue
                val gap = (v.fromIdx - p.toIdx).coerceAtLeast(0)
                var c = cost[k] + LEG + gap * GAP + classPenalty(v)
                if (p.coach != v.coach || p.cls != v.cls) c += COACH_CHANGE
                if (p.cls != v.cls) c += CLASS_CHANGE
                if (c < cost[i]) {
                    cost[i] = c
                    prev[i] = k
                }
            }
        }

        var best = -1
        var bestCost = Int.MAX_VALUE
        for (i in 0 until n) {
            if (cost[i] == Int.MAX_VALUE) continue
            val total = cost[i] + (d - minOf(nodes[i].toIdx, d)) * GAP
            if (total < bestCost) {
                bestCost = total
                best = i
            }
        }
        if (best < 0) return null

        val chain = ArrayList<Vacancy>()
        var cur = best
        while (cur >= 0) {
            chain.add(nodes[cur])
            cur = prev[cur]
        }
        chain.reverse()

        // Turn the chain into legs: stay on each berth until its next passenger boards
        // (its toIdx), then move. If the next berth frees up later, that stretch is a gap.
        val legs = ArrayList<Leg>()
        val gaps = ArrayList<Gap>()
        var pos = b
        for (v in chain) {
            val board = maxOf(pos, v.fromIdx)
            if (board > pos) gaps.add(Gap(pos, board))
            val leave = minOf(v.toIdx, d)
            legs.add(Leg(v, board, leave))
            pos = leave
        }
        if (pos < d) gaps.add(Gap(pos, d))
        return Plan(legs, gaps, bestCost)
    }

    /** Builds the three kinds of journey plans the user asked for. */
    fun planOptions(vacancies: List<Vacancy>, b: Int, d: Int, homeClass: String?): List<PlanOption> {
        val out = ArrayList<PlanOption>()
        val seen = HashSet<String>()
        val kindsWithFull = HashSet<PlanKind>()
        fun add(kind: PlanKind, label: String, plan: Plan?) {
            if (plan == null || plan.legs.isEmpty()) return
            if (plan.coversWholeJourney) kindsWithFull.add(kind)
            if (seen.add(plan.signature)) out.add(PlanOption(kind, label, plan))
        }

        // 1) Same coach: best plan inside each coach, keep the top 3.
        vacancies.groupBy { it.cls to it.coach }
            .mapNotNull { (k, list) -> bestPlan(list, b, d, homeClass)?.let { Triple(k, it, list) } }
            .sortedWith(
                compareBy<Triple<Pair<String, String>, Plan, List<Vacancy>>>(
                    { if (homeClass != null && it.first.first != homeClass) 1 else 0 },
                    { if (it.second.coversWholeJourney) 0 else 1 },
                    { it.second.cost },
                ).thenBy(CoachOrder) { it.first.second }
            )
            .take(3)
            .forEach { (k, plan, _) -> add(PlanKind.SameCoach, "Coach ${k.second} (${k.first})", plan) }

        // 2) Same class: best plan per class, own class first.
        vacancies.groupBy { it.cls }
            .mapNotNull { (cls, list) -> bestPlan(list, b, d, cls)?.let { cls to it } }
            .sortedWith(compareBy({ if (it.first == homeClass) 0 else 1 }, { if (it.second.coversWholeJourney) 0 else 1 }, { it.second.cost }, { classRank(it.first) }))
            .forEach { (cls, plan) -> add(PlanKind.SameClass, "$cls class", plan) }

        // 3) Any class: one plan across everything.
        add(PlanKind.AnyClass, "Best across all classes", bestPlan(vacancies, b, d, homeClass))

        // Within each kind, hide partial plans when a whole-journey plan exists.
        return out.filter { it.plan.coversWholeJourney || it.kind !in kindsWithFull }
    }

    /** Difference between two chart snapshots, by seat segment. */
    fun diff(old: Set<String>, new: Set<String>): Pair<Set<String>, Set<String>> = (new - old) to (old - new)
}
