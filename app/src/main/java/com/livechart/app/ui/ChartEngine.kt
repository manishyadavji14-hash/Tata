package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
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
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

/** Step-by-step progress for the "Finding vacant seats…" screen. */
data class LoadProgress(
    /** 0 schedule, 1 composition, 2 vacancy lists, 3 coach charts, 4 journey paths, 5 done. */
    val step: Int = 0,
    val percent: Int = 0,
    val message: String = "",
    val retry: String? = null,
    val classesTotal: Int = 0,
    val classesDone: Int = 0,
    /** coach -> berths free on the user's stretch (null = not known yet, -1 = failed). */
    val coaches: List<Pair<String, Int?>> = emptyList(),
    val coachesDone: Int = 0,
    val vacantSoFar: Int = 0,
    /** Coaches whose full chart has been read (their numbers are final). */
    val read: Set<String> = emptySet(),
    /** Coaches being read right now. */
    val inFlight: Set<String> = emptySet(),
    /** coach -> class, for the class icon on each coach. */
    val classes: Map<String, String> = emptyMap(),
    /** When anything last changed, to tell a slow IRCTC from a stuck one. */
    val updatedAt: Long = System.currentTimeMillis(),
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
    /** True while coaches are still being read; the rows so far are already usable. */
    val partial: Boolean = false,
)

/**
 * Reads a train's chart the way the IRCTC chart page does, but completely:
 *  1. each class's vacant-berth list (vacantBerth) for the chosen chart: a few quick calls that give a first
 *     answer within seconds;
 *  2. every coach's full chart (coachComposition): each berth with its booked and free segments and the quota
 *     of each segment. This is the only place berths held under quotas like TTE show up.
 * `onPartial` gets the rows found so far after step 1 and after every coach, so screens can show seats while
 * the rest is still loading. Every request is retried by the client, and no single coach or class can hold
 * the scan for more than [PER_CALL_MS]; ones that run out of time are listed as not loaded and can be retried.
 */
object ChartEngine {

    /** Longest wait for one coach chart or class list, including the client's retries. */
    const val PER_CALL_MS = 60_000L

    /** Free segments of full coach charts as vacancy rows (this is how quota-held berths such as TTE get in). */
    internal fun freeRows(charts: Map<String, List<CoachBerth>>): List<VacantRow> = charts.flatMap { (key, berths) ->
        val (cls, coach) = key.split("|").let { it[0] to it[1] }
        berths.flatMap { b ->
            b.segments.filter { !it.occupied && it.from.isNotEmpty() && it.to.isNotEmpty() }
                .map { s -> VacantRow(coach, cls, b.berthNo, b.code, b.cabin, s.from, s.to, s.quota) }
        }
    }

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
        onPartial: ((ChartRead) -> Unit)? = null,
        progress: (LoadProgress) -> Unit = {},
    ): ChartRead {
        var p = LoadProgress(step = 1, percent = 8, message = "Fetching train composition")
        progress(p)
        val lock = Any()
        // Every change is made from the latest state inside the lock, so updates from coaches read at the same time
        // are never lost (each used to copy its own older state).
        fun emit(change: (LoadProgress) -> LoadProgress) {
            val snap = synchronized(lock) { p = change(p).copy(updatedAt = System.currentTimeMillis()); p }
            progress(snap)
        }
        return kotlinx.coroutines.withContext(IrctcClient.Retries { n, _ -> emit { it.copy(retry = "IRCTC is slow to respond. Retrying ($n of 3)…") } }) {
            val comp = known ?: client.composition(trainNo, date.toString(), boardCode)
            val latest = if (comp.chartTwoDate != null) 2 else 1
            val chartType = when (chartChoice) { 1 -> 1; 2 -> 2; else -> latest }
            val useCoach = chartType == latest
            val coaches = comp.coaches.filter { (onlyClasses == null || it.cls in onlyClasses) && (onlyCoaches == null || "${it.cls}|${it.name}" in onlyCoaches) }
            val classes = coaches.map { it.cls }.distinct().filter { onlyClasses == null || it in onlyClasses }
            val counts = LinkedHashMap<String, Int?>().apply { coaches.forEach { put(it.name, null) } }

            // Is a vacant row on the user's stretch? (Without a stretch every row counts.)
            fun onStretch(from: String, to: String): Boolean {
                val (idx, b, d) = stretch ?: return true
                val f = idx[from] ?: return false
                val t = idx[to] ?: return false
                return f < d && t > b
            }

            // 1) Class vacancy lists: one call per class, a quick first answer.
            emit { it.copy(step = 2, percent = 12, retry = null, classesTotal = classes.size, coaches = counts.toList(), classes = coaches.associate { it.name to it.cls },
                message = "Checking vacancy lists" + if (chartType == 2) " (second chart)" else " (first chart)") }
            val gate = Semaphore(4)
            val failedClasses = ArrayList<String>()
            val listFree = HashMap<String, Int>() // coach -> berths free on the stretch, from the lists
            val listRows: List<VacantRow> = coroutineScope {
                classes.map { cls ->
                    async {
                        gate.withPermit {
                            var failed = false
                            val r = withTimeoutOrNull(PER_CALL_MS) {
                                try {
                                    client.vacantBerths(trainNo, boardCode, comp, cls, chartType)
                                } catch (e: IrctcException) {
                                    // "No vacant berth" is an answer, not a failure.
                                    if (e.message?.contains("vacant", ignoreCase = true) != true) failed = true
                                    emptyList()
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (e: Exception) { e.rethrowIfCancelled();
                                    failed = true
                                    emptyList()
                                }
                            } ?: run { failed = true; emptyList() }
                            synchronized(lock) {
                                if (failed) failedClasses.add(cls)
                                r.filter { onStretch(it.from, it.to) }.groupBy { it.coach }.forEach { (coach, rows) ->
                                    listFree[coach] = (listFree[coach] ?: 0) + rows.map { it.berthNo }.distinct().size
                                }
                                // A class whose list failed stays "not known" until its coach charts are read.
                                if (!failed) comp.coaches.filter { it.cls == cls && it.name in counts }.forEach { c -> if (counts[c.name] == null) counts[c.name] = listFree[c.name] ?: 0 }
                            }
                            emit { it.copy(classesDone = it.classesDone + 1, percent = 12 + 18 * (it.classesDone + 1) / classes.size.coerceAtLeast(1), coaches = counts.toList(),
                                vacantSoFar = listFree.values.sum(), retry = null) }
                            r
                        }
                    }
                }.awaitAll().flatten()
            }
            onPartial?.invoke(ChartRead(comp, chartType, listRows, failedClasses.sorted(), emptyMap(), emptyList(), useCoach, partial = useCoach && coaches.isNotEmpty()))

            // 2) Every coach's full chart (adds berths held under quotas such as TTE).
            val charts = HashMap<String, List<CoachBerth>>()
            val failedCoaches = ArrayList<String>()
            val chartFree = HashMap<String, Int>()
            val readSet = LinkedHashSet<String>()
            val inFlight = LinkedHashSet<String>()
            fun soFar() = counts.keys.sumOf { c -> chartFree[c] ?: listFree[c] ?: 0 }
            if (useCoach && coaches.isNotEmpty()) {
                emit { it.copy(step = 3, percent = 30, message = "Reading the chart · coach 0 of ${coaches.size}") }
                coroutineScope {
                    coaches.map { c ->
                        async {
                            gate.withPermit {
                                val key = "${c.cls}|${c.name}"
                                synchronized(lock) { inFlight += c.name }
                                emit { it.copy(inFlight = inFlight.toSet(), message = "Reading coach ${c.name} · ${it.coachesDone} of ${coaches.size} done") }
                                val list = withTimeoutOrNull(PER_CALL_MS) {
                                    try { client.coachLayout(trainNo, boardCode, comp, c.name, c.cls) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { e.rethrowIfCancelled(); null }
                                }
                                val snapshot: ChartRead
                                synchronized(lock) {
                                    inFlight -= c.name
                                    if (list == null) {
                                        failedCoaches += key
                                        if (counts[c.name] == null) counts[c.name] = -1
                                    } else {
                                        charts[key] = list
                                        val n = stretch?.let { (idx, b, d) -> list.count { chartState(it, idx, b, d).let { s -> s == BerthState.FullFree || s == BerthState.PartFree } } }
                                            ?: list.count { it.segments.any { s -> !s.occupied } }
                                        chartFree[c.name] = n
                                        counts[c.name] = n
                                        readSet += c.name
                                    }
                                    snapshot = ChartRead(comp, chartType, freeRows(charts) + listRows, failedClasses.sorted(), HashMap(charts), failedCoaches.sorted(), useCoach, partial = true)
                                }
                                emit { it.copy(coachesDone = it.coachesDone + 1, percent = 30 + 60 * (it.coachesDone + 1) / coaches.size.coerceAtLeast(1), coaches = counts.toList(),
                                    vacantSoFar = soFar(), retry = null, read = readSet.toSet(), inFlight = inFlight.toSet(),
                                    message = "Reading the chart · coach ${it.coachesDone + 1} of ${coaches.size}") }
                                onPartial?.invoke(snapshot)
                            }
                        }
                    }.awaitAll()
                }
            }

            // A class counts as failed only if neither source could read it.
            val reallyFailed = failedClasses.filter { cls -> comp.coaches.filter { it.cls == cls }.all { "${it.cls}|${it.name}" in failedCoaches || !useCoach } }
            ChartRead(comp, chartType, freeRows(charts) + listRows, reallyFailed.sorted(), charts, failedCoaches.sorted(), useCoach)
        }
    }

    /** Adds classes read later from the same chart to an earlier read (both are from one chart). */
    fun merge(old: ChartRead, add: ChartRead, classes: Set<String>): ChartRead = old.copy(
        rows = old.rows.filter { it.cls !in classes } + add.rows,
        coachCharts = old.coachCharts.filterKeys { it.substringBefore('|') !in classes } + add.coachCharts,
        failedClasses = (old.failedClasses.filter { it !in classes } + add.failedClasses).distinct().sorted(),
        failedCoaches = (old.failedCoaches.filter { it.substringBefore('|') !in classes } + add.failedCoaches).distinct().sorted(),
        partial = false,
    )

    /** True when IRCTC gave nothing at all for the classes asked. */
    fun empty(read: ChartRead, classes: Set<String>?): Boolean {
        val asked = read.composition.coaches.map { it.cls }.distinct().filter { classes == null || it in classes }
        return asked.isNotEmpty() && read.rows.isEmpty() && read.coachCharts.isEmpty() && read.failedClasses.size >= asked.size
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
