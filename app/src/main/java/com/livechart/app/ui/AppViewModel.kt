package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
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

    /** A search is on its way (route loading, or a saved chart opening): screens show a short spinner, not the empty form. */
    var opening by mutableStateOf(false)
        private set

    /** Where the chart on screen came from (saved on the phone or read just now) and what the check for a newer one found. */
    var source by mutableStateOf<ChartSource?>(null)
        private set
    /** The saved copy of the chart on screen. */
    private var lastSaved: SavedChart? = null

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
            } catch (e: Exception) { e.rethrowIfCancelled();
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
        viewModelScope.launch { safely { trainList = client.trainList(force = true) } }
    }

    fun ensureTrainList() {
        if (trainList.isNotEmpty()) return
        viewModelScope.launch { safely { trainList = client.trainList() } }
    }

    init {
        ComfortPrefs.load(app)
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
        opening = autoSearch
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
                if (autoSearch && boarding != null && destination != null) search() else opening = false
            } catch (e: IrctcException) {
                scheduleError = e.message
                opening = false
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { e.rethrowIfCancelled();
                scheduleError = "Could not load route: ${e.message}"
                opening = false
            } finally {
                scheduleLoading = false
            }
        }
    }

    fun clearResult() {
        stopAutoRefresh()
        result = null
        error = null
        source = null
        lastSaved = null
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
        // A new search shows the latest chart (a chart picked by hand applied to the last search only).
        chartChoice = 0
        opening = true
        fetchJob = viewModelScope.launch {
            try { fetch(s, bi, di) } finally { opening = false }
        }
    }

    private var fetchJob: Job? = null

    fun cancelLoad() {
        opening = false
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
        val srcMs = safely {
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

    /** "Rescan chart": reads the whole chart from IRCTC again, even if no newer chart is out. The old one stays until it is done. */
    fun refresh() {
        val r = result ?: return
        stopRunningScan()
        fetchJob = viewModelScope.launch { fetch(r.schedule, r.boardIdx, r.destIdx, force = true) }
    }

    /** The saved chart has only some classes (read for "Your comfort" on the all-trains screen): read the others and add them. */
    fun readAllClasses() {
        val r = result ?: return
        val saved = lastSaved ?: return
        val missing = saved.missing(null)
        if (missing.isEmpty() || loading) return
        stopRunningScan()
        val id = ++scanId
        fetchJob = viewModelScope.launch {
            loading = true
            showPartial = true
            error = null
            val board = r.code(r.boardIdx)
            try {
                // Classes from a newer chart cannot be mixed with the saved ones: then read everything again.
                val comp = client.composition(trainNo, date.toString(), board)
                if (!ChartCache.sameChart(comp, saved.comp)) {
                    loading = false
                    if (id == scanId) scan(r.schedule, r.boardIdx, r.destIdx, comp, saved)
                    return@launch
                }
                val more = ChartEngine.read(client, trainNo, date, board, saved.read.chartType, missing, comp,
                    stretch = Triple(ChartEngine.stationIndex(r.schedule), r.boardIdx, r.destIdx)) { loadProgress = it }
                if (id != scanId) return@launch
                val merged = ChartEngine.merge(saved.read, more, missing)
                val now = System.currentTimeMillis()
                val ns = saved.copy(read = merged, classes = null, checkedAt = now)
                publish(r.schedule, r.boardIdx, r.destIdx, merged, saveHistory = true, scan = id, fetchedAt = saved.scannedAt)
                ChartCache.put(getApplication(), ns)
                lastSaved = ns
                source = source?.copy(classes = null, check = if (ns.final) ChartCheck.Final else ChartCheck.NoNewer, checkedAt = now)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { e.rethrowIfCancelled();
                if (id == scanId) error = (e as? IrctcException)?.message ?: "Something went wrong: ${e.message}"
            } finally {
                if (id == scanId) loading = false
            }
        }
    }

    fun selectChart(choice: Int) {
        chartChoice = choice
        val r = result ?: return
        stopRunningScan()
        // The saved chart is used when it is the one asked for; another chart is read from IRCTC.
        fetchJob = viewModelScope.launch { fetch(r.schedule, r.boardIdx, r.destIdx) }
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
                publish(r.schedule, r.boardIdx, r.destIdx, merged, saveHistory = true, scan = id, fetchedAt = r.fetchedAt)
                // The saved copy gets the coaches that loaded this time.
                if (id == scanId) lastSaved?.takeIf { ChartCache.sameChart(it.comp, merged.composition) }?.let { sv ->
                    val ns = sv.copy(read = merged)
                    ChartCache.put(getApplication(), ns)
                    lastSaved = ns
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { e.rethrowIfCancelled();
                if (id == scanId) error = (e as? IrctcException)?.message ?: "Something went wrong: ${e.message}"
            } finally {
                if (id == scanId) loading = false
            }
        }
    }

    private suspend fun publish(
        s: Schedule, bi: Int, di: Int, read: ChartRead, saveHistory: Boolean, partial: Boolean = false, scan: Int = -1,
        fetchedAt: Long = System.currentTimeMillis(),
    ) {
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
                fetchedAt = fetchedAt, skippedRows = skipped, failedClasses = read.failedClasses, history = emptyList(),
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
        if (!partial) loadLiveStops(built.composition)
        // A finished read has every coach chart it could get; while reading, charts are added as they come.
        coachCharts = if (partial) coachCharts + read.coachCharts else read.coachCharts
        if (!partial) {
            result?.let { r -> safely { com.livechart.app.data.AiMemory.saveChart(getApplication(), ChartFacts.build(r)) } }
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

    /**
     * Shows the chart for the current journey. A chart read before (on this or the all-trains screen) is shown at once
     * from the phone; IRCTC is then asked with one small request whether a newer chart exists, and the whole chart is
     * read again only if it does. `force` (Rescan chart) reads it again anyway.
     */
    private suspend fun fetch(s: Schedule, bi: Int, di: Int, force: Boolean = false) {
        if (loading) return
        val board = s.stations[bi].code
        val prev = ChartCache.get(getApplication(), trainNo, date, board)?.takeIf { chartChoice == 0 || chartChoice == it.read.chartType }
        if (force || prev == null) {
            scan(s, bi, di, null, prev)
            return
        }
        val id = ++scanId
        error = null
        // Already on screen (for example auto refresh): only the check below is needed.
        val shown = result != null && lastSaved?.let { it.scannedAt == prev.scannedAt && it.board == prev.board && it.trainNo == prev.trainNo } == true &&
            result?.destIdx == di
        lastSaved = prev
        if (!shown) {
            coachErrors = emptyMap()
            publish(s, bi, di, prev.read, saveHistory = false, scan = id, fetchedAt = prev.scannedAt)
        }
        opening = false
        source = ChartSource(prev.scannedAt, saved = true, check = if (prev.final) ChartCheck.Final else ChartCheck.NoNewer, checkedAt = prev.checkedAt, classes = prev.classes)
        // Without internet the saved chart is all there is: say so at once instead of waiting for the check to fail.
        if (!prev.final && !com.livechart.app.data.Net.online(getApplication())) {
            source = source?.copy(check = ChartCheck.Offline)
            return
        }
        if (prev.fresh) return
        source = source?.copy(check = ChartCheck.Checking)
        val comp = kotlinx.coroutines.withTimeoutOrNull(20_000) { safely { client.composition(trainNo, date.toString(), board) }.getOrNull() }
        if (id != scanId) return
        when {
            comp == null -> source = source?.copy(check = ChartCheck.CheckFailed)
            ChartCache.sameChart(comp, prev.comp) -> {
                val t = ChartCache.touch(getApplication(), prev)
                lastSaved = t
                source = source?.copy(check = if (t.final) ChartCheck.Final else ChartCheck.NoNewer, checkedAt = t.checkedAt)
            }
            else -> {
                // A newer chart is out: read it while the saved one stays on screen.
                source = source?.copy(check = ChartCheck.NewerLoading)
                scan(s, bi, di, comp, prev)
            }
        }
    }

    /** Reads the chart from IRCTC. `known` = composition fetched already; `prev` = the saved read, kept on screen until this one is done. */
    private suspend fun scan(s: Schedule, bi: Int, di: Int, known: Composition?, prev: SavedChart?) {
        if (loading) return
        if (!com.livechart.app.data.Net.online(getApplication())) {
            opening = false
            error = if (result != null) "No internet. Showing the chart saved on this phone."
            else "No internet connection. Charts you read before open without internet from Saved charts."
            source = source?.copy(check = ChartCheck.Offline)
            return
        }
        val id = ++scanId
        loading = true
        opening = false
        val onScreen = result != null
        // A first scan shows seats as coaches load. With a chart on screen, it stays until the new read is done.
        val livePartial = !onScreen
        showPartial = onScreen
        scanReady = false
        if (!onScreen) coachCharts = emptyMap()
        coachErrors = emptyMap()
        error = null
        loadProgress = LoadProgress(step = 1, percent = 8, message = "Fetching train composition")
        val board = s.stations[bi].code
        var pending: ChartRead? = null
        try {
            var read = ChartEngine.read(
                client, trainNo, date, board, chartChoice, known = known,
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
            // Coaches IRCTC did not send this time are taken from the saved read of the same chart.
            if (prev != null) read = ChartCache.fillGaps(read, prev.read)
            if (ChartEngine.empty(read, null)) {
                throw IrctcException("IRCTC did not return vacancy data after 3 retries. The chart may not be ready yet; tap Retry.")
            }
            val now = System.currentTimeMillis()
            publish(s, bi, di, read, saveHistory = true, scan = id, fetchedAt = now)
            if (id != scanId) return
            // Only the latest chart is saved: it is what every later look at this journey needs.
            if (read.chartType == latestChart(read.composition)) {
                val sc = SavedChart(trainNo, date.toString(), board, read, null, now, now)
                ChartCache.put(getApplication(), sc)
                lastSaved = sc
            }
            // An older chart picked by hand is not saved, so there is nothing to say about saving it.
            source = if (read.chartType == latestChart(read.composition))
                ChartSource(now, saved = false, check = if (lastSaved?.final == true) ChartCheck.Final else ChartCheck.None, checkedAt = now, classes = null)
            else null
            finishedScan()
        } catch (e: IrctcException) {
            if (id == scanId) {
                error = e.message
                markReadFailed(prev)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { e.rethrowIfCancelled();
            if (id == scanId) {
                error = "Something went wrong: ${e.message ?: e.javaClass.simpleName}"
                markReadFailed(prev)
            }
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

    /** A read failed while a saved chart is on screen: say so and keep showing it. */
    private fun markReadFailed(prev: SavedChart?) {
        if (prev == null || result == null) return
        val src = source ?: return
        source = src.copy(check = if (src.check == ChartCheck.NewerLoading) ChartCheck.NewerFailed else src.check)
    }

    private val fares = HashMap<String, Int?>()

    /** Fare difference per person between two classes for this journey (IRCTC fare enquiry); null if unknown. */
    suspend fun fareDifference(from: String, to: String): Int? {
        val r = result ?: return null
        suspend fun fare(cls: String): Int? {
            val k = "$trainNo|$date|${r.code(r.boardIdx)}|${r.code(r.destIdx)}|$cls"
            if (k in fares) return fares[k]
            val v = safely { client.fare(trainNo, date, r.code(r.boardIdx), r.code(r.destIdx), cls).totalFare.toDoubleOrNull()?.toInt() }.getOrNull()
            fares[k] = v
            return v
        }
        val a = fare(from) ?: return null
        val b = fare(to) ?: return null
        return (b - a).takeIf { it > 0 }
    }

    /** This run's stops from NTES (platform and coach order at each station), for the coach position guide. */
    var liveStops by mutableStateOf<Map<String, com.livechart.app.data.LiveStop>>(emptyMap())
        private set
    private var liveStopsKey = ""

    private fun loadLiveStops(comp: Composition) {
        val key = "$trainNo|${comp.trainStartDate}"
        if (key == liveStopsKey) return
        liveStopsKey = key
        liveStops = emptyMap()
        val no = trainNo
        viewModelScope.launch {
            val sd = safely { LocalDate.parse(comp.trainStartDate.take(10)) }.getOrNull() ?: return@launch
            val st = safely { Ntes.client.liveStatus(no, com.livechart.app.data.NtesClient.date(sd), keep = true) }.getOrNull() ?: return@launch
            if (liveStopsKey == key) liveStops = st.stops.associateBy { it.code }
        }
    }

    /**
     * "Tell me when a berth like this is free." From a chart on screen, the berths that already match are counted as
     * told, so only berths that free up in a later chart are notified.
     */
    fun addWatch(pref: ComfortPref) {
        val app = getApplication<Application>()
        val r = result
        val s = schedule ?: r?.schedule ?: return
        val from = r?.code(r.boardIdx) ?: boarding ?: return
        val to = r?.code(r.destIdx) ?: destination ?: return
        val read = lastRead
        var reported = emptySet<String>()
        var key = ""
        var found = -1
        if (r != null && read != null && !r.scanning && read.chartType == latestChart(read.composition)) {
            val hits = hitsOf(read, r.schedule, r.boardIdx, r.destIdx)
            val match = com.livechart.app.work.ChartReader.matching(hits, pref)
            reported = match.map { "${it.cls}|${it.coach}|${it.no}" }.toSet()
            key = com.livechart.app.work.ChartReader.chartKey(read.composition)
            found = match.size
        }
        store.upsertWatch(
            com.livechart.app.data.SeatWatch(
                id = System.currentTimeMillis(), trainNo = trainNo, trainName = r?.composition?.trainName?.ifBlank { null } ?: s.trainName,
                date = date.toString(), from = from, to = to, classes = pref.classes, berths = pref.berths.map { it.name }.toSet(),
                wholeOnly = pref.wholeOnly, reported = reported, chartKey = key, found = found, checkedAt = if (key.isNotEmpty()) System.currentTimeMillis() else 0L,
            )
        )
        com.livechart.app.work.BackgroundWorker.runNow(app)
        onJourneysChanged()
    }

    companion object {
        const val SCAN_NOTIFICATION = 7301
    }
}
