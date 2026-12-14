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
    /** Full chart of every coach ("cls|coach" -> berths), when read. */
    val coachCharts: Map<String, List<com.livechart.app.data.CoachBerth>> = emptyMap(),
    val failedCoaches: List<String> = emptyList(),
    val usedCoachCharts: Boolean = true,
    /** True while coaches are still being read: what is shown is what has been found so far. */
    val scanning: Boolean = false,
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
    var date by mutableStateOf(todayIst())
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

    /** While a scan runs, show the seats found so far (updating live) instead of the loading screen. */
    var showPartial by mutableStateOf(false)
    /** The user chose "Check in background": keep scanning and tell them when it is done. */
    var scanInBackground by mutableStateOf(false)
        private set
    /** A background scan finished and the result has not been looked at yet. */
    var scanReady by mutableStateOf(false)
        private set

    fun runInBackground() { scanInBackground = true }

    fun seenScan() { scanReady = false }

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

    fun refreshTrainList() {
        viewModelScope.launch { runCatching { trainList = client.trainList(force = true) } }
    }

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
                // Start from the user's journey (the two stations picked last anywhere in the app) when this train serves them.
                if (boarding == null || destination == null) {
                    val jf = store.lastFrom?.first
                    val jt = store.lastTo?.first
                    val fi = codes.indexOf(jf)
                    val di0 = codes.indexOf(destination)
                    if (boarding == null && fi >= 0 && (di0 < 0 || fi < di0)) boarding = jf
                    val bi = codes.indexOf(boarding)
                    val ti = codes.indexOf(jt)
                    if (destination == null && ti >= 0 && ti > bi) destination = jt
                }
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

    /** Back from the results: while a first scan runs, go back to its progress screen; otherwise leave. */
    fun leaveResult() {
        if (loading && result?.scanning == true) { showPartial = false; return }
        if (loading) cancelLoad()
        clearResult()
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
        fun named(i: Int) = s.stations[i].code to (com.livechart.app.data.StationDb.name(s.stations[i].code) ?: com.livechart.app.data.StationDb.titleCase(s.stations[i].name))
        store.lastFrom = named(bi)
        store.lastTo = named(di)
        rememberJourney(s, bi, di)
        // A new search replaces a scan that is still running (for example one left in the background).
        stopRunningScan()
        scanInBackground = false
        fetchJob = viewModelScope.launch { fetch(s, bi, di) }
    }

    private var fetchJob: Job? = null

    fun cancelLoad() {
        stopRunningScan()
        scanInBackground = false
        com.livechart.app.work.Notifier.cancel(getApplication(), SCAN_NOTIFICATION)
    }

    /** Each scan has an id; a stopped or replaced scan can no longer change what is on screen. */
    private var scanId = 0
    private var partialJob: Job? = null

    private fun stopRunningScan() {
        fetchJob?.cancel()
        partialJob?.cancel()
        scanId++
        loading = false
        result?.takeIf { it.scanning }?.let { result = it.copy(scanning = false) }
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
        stopRunningScan()
        fetchJob = viewModelScope.launch { fetch(r.schedule, r.boardIdx, r.destIdx) }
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

    /** Live step-by-step progress for the loading screen. */
    var loadProgress by mutableStateOf(LoadProgress())
        private set
    /** Raw rows of the current chart, kept so failed classes can be retried and merged. */
    private var lastRead: ChartRead? = null

    /** Re-reads only the classes that failed and merges them into the result. */
    fun retryFailed() {
        val r = result ?: return
        val prev = lastRead ?: return
        if ((r.failedClasses.isEmpty() && r.failedCoaches.isEmpty()) || loading) return
        val id = ++scanId
        fetchJob = viewModelScope.launch {
            loading = true
            showPartial = true
            error = null
            try {
                val classes = (r.failedClasses + r.failedCoaches.map { it.substringBefore("|") }).toSet()
                val coaches = (r.failedCoaches + prev.composition.coaches.filter { it.cls in r.failedClasses }.map { "${it.cls}|${it.name}" }).toSet()
                val again = ChartEngine.read(client, trainNo, date, r.code(r.boardIdx), r.chartType, classes, prev.composition, coaches,
                    Triple(ChartEngine.stationIndex(r.schedule), r.boardIdx, r.destIdx)) { loadProgress = it }
                val merged = prev.copy(
                    rows = prev.rows + again.rows, failedClasses = again.failedClasses,
                    coachCharts = prev.coachCharts + again.coachCharts, failedCoaches = again.failedCoaches,
                )
                publish(r.schedule, r.boardIdx, r.destIdx, merged, saveHistory = true, scan = id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (id == scanId) error = (e as? IrctcException)?.message ?: "Something went wrong: ${e.message}"
            } finally {
                if (id == scanId) loading = false
            }
        }
    }

    private suspend fun publish(s: Schedule, bi: Int, di: Int, read: ChartRead, saveHistory: Boolean, partial: Boolean = false, scan: Int = -1) {
        if (!partial) {
            lastRead = read
            loadProgress = loadProgress.copy(step = 4, percent = 95, message = "Computing journey paths")
        }
        val home0 = homeClass
        // Journey planning is real work on big trains; keep it off the main thread so the screen stays smooth.
        val built = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val (vacancies, skipped) = ChartEngine.vacancies(read, s)
            val comp = read.composition
            val classes = comp.coaches.map { it.cls }.distinct()
            val home = home0?.takeIf { it in classes }
            ChartResult(
                schedule = s, composition = comp, boardIdx = bi, destIdx = di, chartType = read.chartType, homeClass = home,
                vacancies = vacancies,
                fullSeats = Planner.fullJourneySeats(vacancies, bi, di).sortedWith(Planner.seatOrder(home)),
                partialSeats = Planner.partialSeats(vacancies, bi, di),
                plans = Planner.planOptions(vacancies, bi, di, home),
                fetchedAt = System.currentTimeMillis(), skippedRows = skipped, failedClasses = read.failedClasses, history = emptyList(),
                coachCharts = read.coachCharts, failedCoaches = read.failedCoaches, usedCoachCharts = read.usedCoachCharts,
                scanning = partial,
            )
        }
        // A scan that was stopped or replaced meanwhile must not show its rows.
        if (scan >= 0 && scan != scanId) return
        val boardCode = s.stations[bi].code
        val hist = if (saveHistory) history.add(
            trainNo, built.composition.trainStartDate, boardCode,
            Snapshot(built.fetchedAt, read.chartType, built.composition.remote, built.vacancies.map { "${it.cls}|${it.coach}|${it.berthNo}|${s.stations[it.fromIdx].code}|${s.stations[it.toIdx].code}" }.toSet()),
        ) else result?.history.orEmpty()
        result = built.copy(history = hist)
        coachCharts = coachCharts + read.coachCharts
        if (!partial) {
            result?.let { r -> runCatching { com.livechart.app.data.AiMemory.saveChart(getApplication(), ChartFacts.build(r)) } }
            loadProgress = loadProgress.copy(step = 5, percent = 100, message = "Done")
        }
    }

    private var lastNotified = 0L

    /** While scanning in the background with the app closed: a quiet notification with the progress. */
    private fun notifyProgress(p: LoadProgress) {
        if (!scanInBackground || com.livechart.app.data.AppState.foreground) return
        val now = System.currentTimeMillis()
        if (now - lastNotified < 1500) return
        lastNotified = now
        val hi = store.language == "hi"
        val total = p.coaches.size
        com.livechart.app.work.Notifier.showOngoing(
            getApplication(), SCAN_NOTIFICATION,
            "${Lang.t(hi, "Checking vacant seats")} · $trainNo ${boarding.orEmpty()} → ${destination.orEmpty()}",
            (if (total > 0) "${p.coachesDone}/$total ${Lang.t(hi, "coaches")} · " else "") + "${p.vacantSoFar} ${Lang.t(hi, "free so far")}",
            mapOf("open" to "seats", "trainNo" to trainNo),
        )
    }

    /** End of a background scan: a banner in the app, or a notification when the app is closed. */
    private fun finishedScan() {
        val app = getApplication<Application>()
        com.livechart.app.work.Notifier.cancel(app, SCAN_NOTIFICATION)
        if (!scanInBackground) return
        scanInBackground = false
        scanReady = true
        val r = result ?: return
        if (!com.livechart.app.data.AppState.foreground) {
            val hi = store.language == "hi"
            com.livechart.app.work.Notifier.show(
                app, SCAN_NOTIFICATION + 1, com.livechart.app.work.Notifier.CHANNEL_ALERTS,
                "${Lang.t(hi, "Vacant seats ready")} · $trainNo",
                "${r.fullSeats.size} ${Lang.t(hi, "berths free the whole way")} · ${r.code(r.boardIdx)} → ${r.code(r.destIdx)}",
                mapOf("open" to "seats", "trainNo" to trainNo),
            )
        }
    }

    private suspend fun fetch(s: Schedule, bi: Int, di: Int) {
        if (loading) return
        val id = ++scanId
        loading = true
        // A first scan shows seats as coaches load. A refresh keeps the full old result on screen until the new one is done.
        val livePartial = result == null
        showPartial = result != null
        scanReady = false
        coachCharts = emptyMap()
        coachErrors = emptyMap()
        error = null
        loadProgress = LoadProgress(step = 1, percent = 8, message = "Fetching train composition")
        var pending: ChartRead? = null
        try {
            val read = ChartEngine.read(
                client, trainNo, date, s.stations[bi].code, chartChoice,
                stretch = Triple(ChartEngine.stationIndex(s), bi, di),
                onPartial = onPartial@{ pr ->
                    if (!livePartial) return@onPartial
                    // At most two updates a second; the newest rows win.
                    pending = pr
                    if (partialJob?.isActive != true) partialJob = viewModelScope.launch {
                        delay(500)
                        val x = pending ?: return@launch
                        pending = null
                        publish(s, bi, di, x, saveHistory = false, partial = true, scan = id)
                    }
                },
            ) { loadProgress = it; progress = it.message; notifyProgress(it) }
            partialJob?.cancel()
            if (id != scanId) return
            if (read.rows.isEmpty() && read.coachCharts.isEmpty() && read.failedClasses.size == read.composition.coaches.map { it.cls }.distinct().size) {
                throw IrctcException("IRCTC did not return vacancy data after 3 retries. The chart may not be ready yet; tap Retry.")
            }
            publish(s, bi, di, read, saveHistory = true, scan = id)
            if (id == scanId) finishedScan()
        } catch (e: IrctcException) {
            error = e.message
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "Something went wrong: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            // Only the current scan may change the state; a replaced one just stops.
            if (id == scanId) {
                partialJob?.cancel()
                loading = false
                progress = ""
                // Whatever is on screen now is final.
                result?.takeIf { it.scanning }?.let { result = it.copy(scanning = false) }
                if (error != null) { com.livechart.app.work.Notifier.cancel(getApplication(), SCAN_NOTIFICATION); scanInBackground = false }
            }
        }
    }

    companion object {
        const val SCAN_NOTIFICATION = 7301
    }
}
