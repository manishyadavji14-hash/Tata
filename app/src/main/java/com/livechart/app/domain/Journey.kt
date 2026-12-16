package com.livechart.app.domain

/** One leg of a journey path, with other berths free for exactly the same stretch. */
data class PathLeg(val seat: Vacancy, val boardIdx: Int, val leaveIdx: Int, val alternatives: List<Vacancy>)

data class JourneyPath(
    val direct: Boolean,
    val legs: List<PathLeg>,
    val gaps: List<Gap>,
) {
    val changes: Int get() = (legs.size - 1).coerceAtLeast(0)
    val whole: Boolean get() = gaps.isEmpty() && legs.isNotEmpty()
    val classes: List<String> get() = legs.map { it.seat.cls }.distinct()
    val signature: String get() = legs.joinToString(">") { "${it.seat.key}@${it.boardIdx}" }
    fun seatedHops() = legs.sumOf { it.leaveIdx - it.boardIdx }
}

data class ClassCount(val cls: String, val whole: Int, val part: Int)
data class CoachCount(val cls: String, val coach: String, val position: Int, val whole: Int, val part: Int)

object Journey {

    fun covers(v: Vacancy, from: Int, to: Int) = v.fromIdx <= from && v.toIdx >= to
    fun touches(v: Vacancy, b: Int, d: Int) = v.toIdx > b && v.fromIdx < d

    /** Berths free on each hop b->b+1 ... d-1->d. */
    fun freePerLeg(vs: List<Vacancy>, b: Int, d: Int): IntArray =
        IntArray((d - b).coerceAtLeast(0)) { h -> vs.count { covers(it, b + h, b + h + 1) } }

    fun byClass(vs: List<Vacancy>, b: Int, d: Int, home: String?): List<ClassCount> =
        vs.filter { touches(it, b, d) }.groupBy { it.cls }.map { (cls, list) ->
            val w = list.count { covers(it, b, d) }
            ClassCount(cls, w, list.size - w)
        }.sortedWith(compareBy({ if (it.cls == home) 0 else 1 }, { classRank(it.cls) }))

    fun byCoach(vs: List<Vacancy>, coaches: List<Pair<String, String>>, positions: Map<String, Int>, b: Int, d: Int): List<CoachCount> {
        val grouped = vs.filter { touches(it, b, d) }.groupBy { it.cls to it.coach }
        return coaches.map { (cls, coach) ->
            val list = grouped[cls to coach].orEmpty()
            val w = list.count { covers(it, b, d) }
            CoachCount(cls, coach, positions["$cls|$coach"] ?: 0, w, list.size - w)
        }
    }

    private fun alternativesFor(vs: List<Vacancy>, chosen: Vacancy, from: Int, to: Int, home: String?, prefer: (Vacancy) -> Boolean): List<Vacancy> =
        vs.filter { it.key != chosen.key && covers(it, from, to) }
            .sortedWith(compareBy<Vacancy>({ if (prefer(it)) 0 else 1 }, { if (it.cls == chosen.cls) 0 else 1 }, { if (it.coach == chosen.coach) 0 else 1 })
                .then(Planner.seatOrder(home)))
            .take(30)

    private fun toPath(plan: Plan, vs: List<Vacancy>, home: String?, direct: Boolean, prefer: (Vacancy) -> Boolean) = JourneyPath(
        direct = direct,
        legs = plan.legs.map { PathLeg(it.seat, it.boardIdx, it.leaveIdx, alternativesFor(vs, it.seat, it.boardIdx, it.leaveIdx, home, prefer)) },
        gaps = plan.gaps,
    )

    /**
     * Up to `max` distinct paths:
     *  1. a direct path if any berth is free the whole way (others listed as alternatives),
     *  2. seat-hopping paths, found by re-running the planner while excluding seats already
     *     used, so each path switches at different berths or stations.
     * Paths that cannot cover the whole trip are listed last.
     */
    fun paths(vs: List<Vacancy>, b: Int, d: Int, home: String?, max: Int = 6, prefer: (Vacancy) -> Boolean = { true }): List<JourneyPath> {
        val out = ArrayList<JourneyPath>()
        val seen = HashSet<String>()
        val full = vs.filter { covers(it, b, d) }.sortedWith(compareBy<Vacancy> { if (prefer(it)) 0 else 1 }.then(Planner.seatOrder(home)))
        if (full.isNotEmpty()) {
            val first = full.first()
            out.add(JourneyPath(true, listOf(PathLeg(first, b, d, full.drop(1).take(30))), emptyList()))
            seen.add(first.key)
        }
        val excluded = HashSet<String>()
        val shapes = HashSet<String>()
        val pool = vs.filter { touches(it, b, d) && !covers(it, b, d) }
        var guard = 0
        while (out.size < max && guard++ < max * 8) {
            val plan = Planner.bestPlan(pool.filter { it.key !in excluded }, b, d, home) { if (prefer(it)) 0 else 30 } ?: break
            if (plan.legs.isEmpty()) break
            // Exclude the seat covering the shortest stretch so the next run finds a different path.
            val weakest = plan.legs.minByOrNull { it.leaveIdx - it.boardIdx }!!.seat
            excluded.add(weakest.key)
            if (!seen.add(plan.signature)) continue
            // Same change stations as an existing path: its seats are already listed as alternatives.
            if (!shapes.add(plan.legs.joinToString("|") { "${it.boardIdx}-${it.leaveIdx}" } + plan.gaps.joinToString { "${it.fromIdx}-${it.toIdx}" })) continue
            out.add(toPath(plan, vs, home, direct = false, prefer))
        }
        val anyWhole = out.any { it.whole }
        return out.filter { it.whole || !anyWhole }.sortedWith(compareBy({ if (it.whole) 0 else 1 }, { if (it.direct) 0 else 1 }, { if (it.whole) it.changes else -it.seatedHops() }, { it.changes }))
    }
}
