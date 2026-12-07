package com.livechart.app.ui

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.livechart.app.data.Composition
import com.livechart.app.data.HistoryStore
import com.livechart.app.data.IrctcClient
import com.livechart.app.data.IrctcException
import com.livechart.app.data.LocalStore
import com.livechart.app.data.RecentJourney
import com.livechart.app.data.Schedule
import com.livechart.app.data.TimeUtil
import com.livechart.app.data.Snapshot
import com.livechart.app.data.TrainListItem
import com.livechart.app.data.VacantRow
import com.livechart.app.domain.PlanOption
import com.livechart.app.domain.Planner
import com.livechart.app.domain.Vacancy
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDate

data class ChartResult(
    val schedule: Schedule,
    val composition: Composition,
    val boardIdx: Int,
    val destIdx: Int,
    val chartType: Int,
    val homeClass: String?,
    val vacancies: List<Vacancy>,
    val fullSeats: List<Vacancy>,
    val partialSeats: List<Vacancy>,
    val plans: List<PlanOption>,
    val fetchedAt: Long,
    val skippedRows: Int,
    val failedClasses: List<String>,
    val history: List<Snapshot>,
) {
    val stations get() = schedule.stations
    fun code(i: Int) = stations[i].code
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val client = IrctcClient(app)
    private val history = HistoryStore(app)
    private val prefs = app.getSharedPreferences("livechart", Context.MODE_PRIVATE)
    private val store = LocalStore(app)

    var trainNo by mutableStateOf(prefs.getString("trainNo", "") ?: "")
        private set
    var date by mutableStateOf(LocalDate.now())
    var boarding by mutableStateOf<String?>(prefs.getString("boarding", null))
    var destination by mutableStateOf<String?>(prefs.getString("destination", null))
    var homeClass by mutableStateOf<String?>(prefs.getString("homeClass", null))
    /** 0 = automatic (latest chart), 1 = first chart, 2 = second chart. */
    var chartChoice by mutableStateOf(0)

    var trainList by mutableStateOf<List<TrainListItem>>(emptyList())
        private set
    var schedule by mutableStateOf<Schedule?>(null)
        private set
    var scheduleLoading by mutableStateOf(false)
        private set
    var scheduleError by mutableStateOf<String?>(null)
        private set

    var loading by mutableStateOf(false)
        private set
    var progress by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var result by mutableStateOf<ChartResult?>(null)
        private set

    var autoRefresh by mutableStateOf(false)
        private set

    /** Full coach charts loaded on demand, keyed "cls|coach". */
    var coachCharts by mutableStateOf<Map<String, List<com.livechart.app.data.CoachBerth>>>(emptyMap())
        private set
    var coachLoading by mutableStateOf<Set<String>>(emptySet())
        private set
    var coachErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    fun loadCoach(cls: String, coach: String) {
        val r = result ?: return
        val key = "$cls|$coach"
        if (key in coachCharts || key in coachLoading) return
        coachLoading = coachLoading + key
        viewModelScope.launch {
            try {
                val list = client.coachLayout(trainNo, r.code(r.boardIdx), r.composition, coach, cls)
                coachCharts = coachCharts + (key to list)
                coachErrors = coachErrors - key
            } catch (e: Exception) {
                coachErrors = coachErrors + (key to (e.message ?: "Could not load coach"))
            } finally {
                coachLoading = coachLoading - key
            }
        }
    }

    fun saveRoute(r: ChartResult, path: com.livechart.app.domain.JourneyPath) {
        val legs = path.legs.joinToString(" → ") { "${it.seat.coach}/${it.seat.berthNo} ${r.code(it.boardIdx)}-${r.code(it.leaveIdx)}" }
        store.saveRoute(
            com.livechart.app.data.SavedRoute(
                trainNo = trainNo, trainName = r.composition.trainName.ifBlank { r.schedule.trainName },
                date = date.toString(), from = r.code(r.boardIdx), to = r.code(r.destIdx), legs = legs, savedAt = System.currentTimeMillis(),
            )
        )
        onJourneysChanged()
    }
    private var autoJob: Job? = null
    private var scheduleJob: Job? = null

    fun ensureTrainList() {
        if (trainList.isNotEmpty()) return
        viewModelScope.launch { runCatching { trainList = client.trainList() } }
    }

    init {
        ensureTrainList()
        if (trainNo.length >= 4) loadSchedule(trainNo)
    }

    fun suggestions(query: String): List<TrainListItem> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        return trainList.asSequence()
            .filter { it.number.startsWith(q) || it.name.contains(q, ignoreCase = true) }
            .take(8).toList()
    }

    fun updateTrainNo(value: String) {
        val clean = value.filter { it.isDigit() }.take(5)
        if (clean == trainNo) return
        trainNo = clean
        schedule = null
        scheduleError = null
        boarding = null
        destination = null
        if (clean.length == 5) loadSchedule(clean)
    }

    /**
     * Fills the form from another screen (PNR, trains between, notification) and,
     * when `autoSearch` is set, searches as soon as the route is loaded.
     */
    fun prefill(no: String, from: String?, to: String?, day: LocalDate?, cls: String?, autoSearch: Boolean) {
        clearResult()
        trainNo = no.filter { it.isDigit() }.take(5)
        boarding = from?.uppercase()
        destination = to?.uppercase()
        if (day != null) date = day
        if (cls != null) homeClass = cls.uppercase()
        schedule = null
        loadSchedule(trainNo, autoSearch)
    }

    fun loadSchedule(no: String = trainNo, autoSearch: Boolean = false) {
        scheduleJob?.cancel()
        scheduleJob = viewModelScope.launch {
            scheduleLoading = true
            scheduleError = null
            try {
                val s = client.schedule(no)
                schedule = s
                val codes = s.stations.map { it.code }
                if (boarding !in codes) boarding = null
                if (destination !in codes) destination = null
                if (autoSearch && boarding != null && destination != null) search()
            } catch (e: IrctcException) {
                scheduleError = e.message
            } catch (e: Exception) {
                scheduleError = "Could not load route: ${e.message}"
            } finally {
                scheduleLoading = false
            }
        }
    }

    fun clearResult() {
        stopAutoRefresh()
        result = null
        error = null
    }

    fun search() {
        val s = schedule ?: return
        val b = boarding ?: return
        val d = destination ?: return
        val bi = s.stations.indexOfFirst { it.code == b }
        val di = s.stations.indexOfFirst { it.code == d }
        if (bi < 0 || di <= bi) {
            error = "Destination must come after the boarding station on this train's route."
            return
        }
        prefs.edit().putString("trainNo", trainNo).putString("boarding", b).putString("destination", d)
            .putString("homeClass", homeClass).apply()
        rememberJourney(s, bi, di)
        viewModelScope.launch { fetch(s, bi, di) }
    }

    private fun rememberJourney(s: Schedule, bi: Int, di: Int) {
        val board = s.stations[bi]
        val src = s.stations[0]
        val srcMs = runCatching {
            val srcDate = date.minusDays((board.day - 1).toLong().coerceAtLeast(0))
            java.time.LocalDateTime.of(srcDate, java.time.LocalTime.parse(TimeUtil.hhmm(src.departure)))
                .atZone(TimeUtil.IST).toInstant().toEpochMilli()
        }.getOrDefault(0L)
        store.addJourney(
            RecentJourney(
                trainNo = trainNo,
                trainName = s.trainName,
                from = board.code,
                to = s.stations[di].code,
                date = date.toString(),
                departure = TimeUtil.hhmm(board.departure),
                srcDepartureMs = srcMs,
            )
        )
        onJourneysChanged()
    }

    /** Set by the UI so the home screen list refreshes after a search. */
    var onJourneysChanged: () -> Unit = {}

    fun refresh() {
        val r = result ?: return
        viewModelScope.launch { fetch(r.schedule, r.boardIdx, r.destIdx) }
    }

    fun selectChart(choice: Int) {
        chartChoice = choice
        refresh()
    }

    fun changeHomeClass(cls: String?) {
        homeClass = cls
        prefs.edit().putString("homeClass", cls).apply()
        val r = result ?: return
        result = r.copy(
            homeClass = cls,
            plans = Planner.planOptions(r.vacancies, r.boardIdx, r.destIdx, cls),
            fullSeats = r.fullSeats.sortedWith(Planner.seatOrder(cls)),
        )
    }

    fun toggleAutoRefresh() {
        if (autoRefresh) {
            stopAutoRefresh()
            return
        }
        autoRefresh = true
        autoJob = viewModelScope.launch {
            while (isActive) {
                delay(5 * 60 * 1000L)
                val r = result ?: break
                fetch(r.schedule, r.boardIdx, r.destIdx)
            }
        }
    }

    private fun stopAutoRefresh() {
        autoRefresh = false
        autoJob?.cancel()
        autoJob = null
    }

    private suspend fun fetch(s: Schedule, bi: Int, di: Int) {
        if (loading) return
        loading = true
        coachCharts = emptyMap()
        coachErrors = emptyMap()
        error = null
        try {
            val boardCode = s.stations[bi].code
            progress = "Checking chart status…"
            val comp = client.composition(trainNo, date.toString(), boardCode)
            val chartType = when (chartChoice) {
                1 -> 1
                2 -> 2
                else -> if (comp.chartTwoDate != null) 2 else 1
            }
            val classes = comp.coaches.map { it.cls }.distinct()
            val failed = ArrayList<String>()
            val gate = Semaphore(3)
            var done = 0
            progress = "Scanning ${classes.size} classes, ${comp.coaches.size} coaches…"
            val rows: List<VacantRow> = kotlinx.coroutines.coroutineScope {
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
                            done++
                            progress = "Scanned $done of ${classes.size} classes…"
                            r
                        }
                    }
                }.awaitAll().flatten()
            }
            if (rows.isEmpty() && failed.size == classes.size) {
                throw IrctcException("IRCTC did not return vacancy data. The chart may not be ready yet; try again shortly.")
            }

            val stationIndex = HashMap<String, Int>()
            s.stations.forEachIndexed { i, st -> stationIndex.putIfAbsent(st.code, i) }
            val coachPos = comp.coaches.associate { "${it.cls}|${it.name}" to it.positionFromEngine }
            // Coach names are unique within a class but can repeat across classes; only
            // re-tag rows whose coach name belongs to exactly one class.
            val coachClass = comp.coaches.groupBy { it.name }.filterValues { list -> list.map { it.cls }.distinct().size == 1 }
                .mapValues { it.value.first().cls }
            val clean = Planner.normalizeRows(rows, coachClass)
            val (vacancies, skipped) = Planner.buildVacancies(clean, stationIndex, coachPos)

            val now = System.currentTimeMillis()
            val snapshot = Snapshot(
                fetchedAt = now,
                chartType = chartType,
                remote = comp.remote,
                segments = vacancies.map { "${it.cls}|${it.coach}|${it.berthNo}|${s.stations[it.fromIdx].code}|${s.stations[it.toIdx].code}" }.toSet(),
            )
            val hist = history.add(trainNo, comp.trainStartDate, boardCode, snapshot)
            val home = homeClass?.takeIf { it in classes }

            result = ChartResult(
                schedule = s,
                composition = comp,
                boardIdx = bi,
                destIdx = di,
                chartType = chartType,
                homeClass = home,
                vacancies = vacancies,
                fullSeats = Planner.fullJourneySeats(vacancies, bi, di).sortedWith(Planner.seatOrder(home)),
                partialSeats = Planner.partialSeats(vacancies, bi, di),
                plans = Planner.planOptions(vacancies, bi, di, home),
                fetchedAt = now,
                skippedRows = skipped,
                failedClasses = failed.sorted(),
                history = hist,
            )
        } catch (e: IrctcException) {
            error = e.message
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "Something went wrong: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            loading = false
            progress = ""
        }
    }
}
