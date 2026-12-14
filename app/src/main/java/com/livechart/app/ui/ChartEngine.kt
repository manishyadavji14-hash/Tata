package com.livechart.app.ui

import com.livechart.app.data.CoachBerth
import com.livechart.app.data.Composition
import com.livechart.app.data.IrctcClient
import com.livechart.app.data.IrctcException
import com.livechart.app.data.Schedule
import com.livechart.app.data.VacantRow
import com.livechart.app.domain.Planner
import com.livechart.app.domain.Vacancy
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDate

/** Step-by-step progress for the "Finding vacant seats…" screen. */
data class LoadProgress(
    /** 0 schedule, 1 composition, 2 coaches, 3 vacancy lists, 4 journey paths, 5 done. */
    val step: Int = 0,
    val percent: Int = 0,
    val message: String = "",
    val retry: String? = null,
    val classesTotal: Int = 0,
    val classesDone: Int = 0,
    /** coach -> berths free on the user's stretch (null = loading, -1 = failed). */
    val coaches: List<Pair<String, Int?>> = emptyList(),
    val coachesDone: Int = 0,
    val vacantSoFar: Int = 0,
)

/** Result of reading a chart, before journey planning. */
data class ChartRead(
    val composition: Composition,
    val chartType: Int,
    /** Vacant segments from IRCTC's class lists plus free segments of the full coach charts. */
    val rows: List<VacantRow>,
    val failedClasses: List<String>,
    /** Full chart of every coach that loaded, keyed "cls|coach". */
    val coachCharts: Map<String, List<CoachBerth>> = emptyMap(),
    /** "cls|coach" keys whose full chart did not load after retries. */
    val failedCoaches: List<String> = emptyList(),
    /** False when an older chart was chosen, so full coach charts (always the latest) were not merged. */
    val usedCoachCharts: Boolean = true,
)

/**
 * Reads a train's chart the way the IRCTC chart page does, but completely:
 *  1. every coach's full chart (coachComposition): each berth with its booked and
 *     free segments and the quota of each segment. This is the only place berths
 *     held under quotas like TTE show up, and it gives booked counts;
 *  2. each class's vacant-berth list (vacantBerth) for the chosen chart, used
 *     as a second source and as a fallback when a coach chart fails.
 * Every request is retried up to 3 times by the client.
 */
object ChartEngine {

    suspend fun read(
        client: IrctcClient,
        trainNo: String,
        date: LocalDate,
        boardCode: String,
        chartChoice: Int,
        onlyClasses: Set<String>? = null,
        known: Composition? = null,
        onlyCoaches: Set<String>? = null,
        stretch: Triple<Map<String, Int>, Int, Int>? = null,
        progress: (LoadProgress) -> Unit = {},
    ): ChartRead {
        var p = LoadProgress(step = 1, percent = 8, message = "Fetching train composition")
        progress(p)
        val lock = Any()
        client.onRetry = { n, _ -> synchronized(lock) { p = p.copy(retry = "IRCTC is slow to respond. Retrying ($n of 3)…") }; progress(p) }
        try {
            val comp = known ?: client.composition(trainNo, date.toString(), boardCode)
            val latest = if (comp.chartTwoDate != null) 2 else 1
            val chartType = when (chartChoice) { 1 -> 1; 2 -> 2; else -> latest }
            val useCoach = chartType == latest
            val coaches = comp.coaches.filter { (onlyClasses == null || it.cls in onlyClasses) && (onlyCoaches == null || "${it.cls}|${it.name}" in onlyCoaches) }
            val classes = coaches.map { it.cls }.distinct().filter { onlyClasses == null || it in onlyClasses }
            val counts = LinkedHashMap<String, Int?>().apply { coaches.forEach { put(it.name, null) } }
            p = p.copy(step = 2, percent = 12, retry = null, classesTotal = classes.size, message = "Reading the chart · coach 0 of ${coaches.size}", coaches = counts.toList())
            progress(p)

            val gate = Semaphore(4)
            val charts = HashMap<String, List<CoachBerth>>()
            val failedCoaches = ArrayList<String>()
            var vacant = 0
            if (useCoach) coroutineScope {
                coaches.map { c ->
                    async {
                        gate.withPermit {
                            val key = "${c.cls}|${c.name}"
                            val list = runCatching { client.coachLayout(trainNo, boardCode, comp, c.name, c.cls) }.getOrNull()
                            synchronized(lock) {
                                if (list == null) { failedCoaches += key; counts[c.name] = -1 } else {
                                    charts[key] = list
                                    val n = stretch?.let { (idx, b, d) -> list.count { chartState(it, idx, b, d).let { s -> s == BerthState.FullFree || s == BerthState.PartFree } } }
                                        ?: list.count { it.segments.any { s -> !s.occupied } }
                                    counts[c.name] = n
                                    vacant += n
                                }
                                val done = p.coachesDone + 1
                                p = p.copy(coachesDone = done, percent = 12 + 63 * done / coaches.size.coerceAtLeast(1), coaches = counts.toList(),
                                    vacantSoFar = vacant, retry = null, message = "Reading the chart · coach $done of ${coaches.size}")
                            }
                            progress(p)
                        }
                    }
                }.awaitAll()
            }

            p = p.copy(step = 3, percent = 78, message = "Checking vacancy lists" + if (chartType == 2) " (second chart)" else " (first chart)")
            progress(p)
            val failedClasses = ArrayList<String>()
            val listRows: List<VacantRow> = coroutineScope {
                classes.map { cls ->
                    async {
                        gate.withPermit {
                            val r = try {
                                client.vacantBerths(trainNo, boardCode, comp, cls, chartType)
                            } catch (e: IrctcException) {
                                if (e.message?.contains("vacant", ignoreCase = true) != true) synchronized(lock) { failedClasses.add(cls) }
                                emptyList()
                            } catch (e: Exception) {
                                synchronized(lock) { failedClasses.add(cls) }
                                emptyList()
                            }
                            synchronized(lock) {
                                p = p.copy(classesDone = p.classesDone + 1, percent = 78 + 12 * (p.classesDone + 1) / classes.size.coerceAtLeast(1))
                                if (!useCoach) {
                                    val byCoach = r.groupingBy { it.coach }.eachCount()
                                    comp.coaches.filter { it.cls == cls }.forEach { c -> counts[c.name] = byCoach[c.name] ?: 0 }
                                    p = p.copy(coaches = counts.toList())
                                }
                            }
                            progress(p)
                            r
                        }
                    }
                }.awaitAll().flatten()
            }

            // Free segments from the full coach charts (includes quota-held berths such as TTE).
            val chartRows = charts.flatMap { (key, berths) ->
                val (cls, coach) = key.split("|").let { it[0] to it[1] }
                berths.flatMap { b ->
                    b.segments.filter { !it.occupied && it.from.isNotEmpty() && it.to.isNotEmpty() }
                        .map { s -> VacantRow(coach, cls, b.berthNo, b.code, b.cabin, s.from, s.to, s.quota) }
                }
            }
            // A class counts as failed only if neither source could read it.
            val reallyFailed = failedClasses.filter { cls -> comp.coaches.filter { it.cls == cls }.all { "${it.cls}|${it.name}" in failedCoaches || !useCoach } }
            return ChartRead(comp, chartType, chartRows + listRows, reallyFailed.sorted(), charts, failedCoaches.sorted(), useCoach)
        } finally {
            client.onRetry = null
        }
    }

    fun stationIndex(s: Schedule): Map<String, Int> {
        val m = HashMap<String, Int>()
        s.stations.forEachIndexed { i, st -> m.putIfAbsent(st.code, i) }
        return m
    }

    /** Turns raw rows into route-indexed vacancies (duplicates from the two sources are merged). */
    fun vacancies(read: ChartRead, s: Schedule): Pair<List<Vacancy>, Int> {
        val comp = read.composition
        val coachPos = comp.coaches.associate { "${it.cls}|${it.name}" to it.positionFromEngine }
        val coachClass = comp.coaches.groupBy { it.name }.filterValues { list -> list.map { it.cls }.distinct().size == 1 }
            .mapValues { it.value.first().cls }
        return Planner.buildVacancies(Planner.normalizeRows(read.rows, coachClass), stationIndex(s), coachPos)
    }
}
