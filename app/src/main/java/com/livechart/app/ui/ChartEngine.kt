package com.livechart.app.ui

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
    /** 0 schedule, 1 composition, 2 classes, 3 second chart check, 4 journey paths, 5 done. */
    val step: Int = 0,
    val percent: Int = 0,
    val message: String = "",
    val retry: String? = null,
    val classesTotal: Int = 0,
    val classesDone: Int = 0,
    /** coach -> vacant berth rows read so far (null = still loading). */
    val coaches: List<Pair<String, Int?>> = emptyList(),
    val vacantSoFar: Int = 0,
)

/** Result of reading a chart, before journey planning. */
data class ChartRead(
    val composition: Composition,
    val chartType: Int,
    val rows: List<VacantRow>,
    val failedClasses: List<String>,
)

object ChartEngine {

    /**
     * Reads the chart for every class. Each class is tried up to 3 more times by the
     * client; classes that still fail are reported so the user can retry just those.
     */
    suspend fun read(
        client: IrctcClient,
        trainNo: String,
        date: LocalDate,
        boardCode: String,
        chartChoice: Int,
        onlyClasses: Set<String>? = null,
        known: Composition? = null,
        progress: (LoadProgress) -> Unit = {},
    ): ChartRead {
        var p = LoadProgress(step = 1, percent = 10, message = "Fetching train composition")
        progress(p)
        client.onRetry = { n, why -> p = p.copy(retry = "IRCTC is slow to respond. Retrying ($n of 3)…"); progress(p) }
        try {
            val comp = known ?: client.composition(trainNo, date.toString(), boardCode)
            val chartType = when (chartChoice) {
                1 -> 1
                2 -> 2
                else -> if (comp.chartTwoDate != null) 2 else 1
            }
            val classes = comp.coaches.map { it.cls }.distinct().filter { onlyClasses == null || it in onlyClasses }
            val coachOrder = comp.coaches.filter { it.cls in classes }.map { it.name }
            val counts = LinkedHashMap<String, Int?>().apply { coachOrder.forEach { put(it, null) } }
            p = p.copy(step = 2, percent = 20, retry = null, classesTotal = classes.size, message = "Analyzing coaches", coaches = counts.toList())
            progress(p)
            val failed = ArrayList<String>()
            val gate = Semaphore(3)
            var vacant = 0
            val rows: List<VacantRow> = coroutineScope {
                classes.map { cls ->
                    async {
                        gate.withPermit {
                            val r = try {
                                client.vacantBerths(trainNo, boardCode, comp, cls, chartType)
                            } catch (e: IrctcException) {
                                // "No vacant berth" style replies just mean zero rows.
                                if (e.message?.contains("vacant", ignoreCase = true) != true) synchronized(failed) { failed.add(cls) }
                                emptyList()
                            } catch (e: Exception) {
                                synchronized(failed) { failed.add(cls) }
                                emptyList()
                            }
                            synchronized(counts) {
                                val byCoach = r.groupingBy { it.coach }.eachCount()
                                comp.coaches.filter { it.cls == cls }.forEach { c -> counts[c.name] = if (cls in failed) -1 else byCoach[c.name] ?: 0 }
                                vacant += r.size
                                val done = p.classesDone + 1
                                p = p.copy(
                                    classesDone = done, percent = 20 + 65 * done / classes.size.coerceAtLeast(1),
                                    coaches = counts.toList(), vacantSoFar = vacant, retry = null,
                                    message = "Reading the chart · class $done of ${classes.size}",
                                )
                                progress(p)
                            }
                            r
                        }
                    }
                }.awaitAll().flatten()
            }
            p = p.copy(step = 3, percent = 88, message = if (comp.chartTwoDate != null) "Checking second chart" else "Second chart not prepared yet")
            progress(p)
            return ChartRead(comp, chartType, rows, failed.sorted())
        } finally {
            client.onRetry = null
        }
    }

    /** Turns raw rows into route-indexed vacancies (same rules as the single-train screen). */
    fun vacancies(read: ChartRead, s: Schedule): Pair<List<Vacancy>, Int> {
        val stationIndex = HashMap<String, Int>()
        s.stations.forEachIndexed { i, st -> stationIndex.putIfAbsent(st.code, i) }
        val comp = read.composition
        val coachPos = comp.coaches.associate { "${it.cls}|${it.name}" to it.positionFromEngine }
        val coachClass = comp.coaches.groupBy { it.name }.filterValues { list -> list.map { it.cls }.distinct().size == 1 }
            .mapValues { it.value.first().cls }
        return Planner.buildVacancies(Planner.normalizeRows(read.rows, coachClass), stationIndex, coachPos)
    }
}
