package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.app.Application
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livechart.app.data.BetweenTrain
import com.livechart.app.data.ChartWindow
import com.livechart.app.data.Composition
import com.livechart.app.data.ExcpKind
import com.livechart.app.data.IrctcClient
import com.livechart.app.data.IrctcException
import com.livechart.app.data.NtesStation
import com.livechart.app.data.RecentSearch
import com.livechart.app.data.Schedule
import com.livechart.app.data.StationDb
import com.livechart.app.data.TimeUtil
import com.livechart.app.data.TrainAlerts
import com.livechart.app.domain.CoachOrder
import com.livechart.app.domain.Journey
import com.livechart.app.domain.classRank
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class CheckState { Waiting, Queued, Loading, Done, NoChart, Failed, Cancelled }

/** One vacant berth on the user's stretch, for the details under a train. */
data class BerthHit(
    val cls: String,
    val coach: String,
    val no: Int,
    val code: String,
    val whole: Boolean,
    /** Free stretches on the journey as station codes, e.g. CNB → FTP. */
    val stretches: List<Pair<String, String>>,
    val quota: String,
)

data class TrainSeats(
    val train: BetweenTrain,
    val state: CheckState = CheckState.Waiting,
    /** Counts after "Your comfort" (classes, berth positions, whole way only). */
    val whole: Int = 0,
    val part: Int = 0,
    val byClass: List<Triple<String, Int, Int>> = emptyList(),
    val bestSeat: String? = null,
    val message: String? = null,
    val failedClasses: List<String> = emptyList(),
    val failedCoaches: List<String> = emptyList(),
    val percent: Int = 0,
    val window: ChartWindow.Window? = null,
    /** Whether the train runs at the boarding station on the chosen date (null = unknown). */
    val runs: Boolean? = null,
    /** Running days at the boarding station, e.g. "Daily" or "Mon, Wed, Fri". */
    val runsText: String = "",
    /** A notice that does not stop the check, e.g. diverted or rescheduled. */
    val note: String? = null,
    /** Days NTES lists the train as cancelled, when the chosen date is not one of them. */
    val cancelOther: List<LocalDate> = emptyList(),
    /** While checking: coaches read so far, of how many, and berths free on the stretch so far. */
    val scanDone: Int = 0,
    val scanTotal: Int = 0,
    val freeSoFar: Int = 0,
    /** Every vacant berth on the stretch in the classes that were read (before "Your comfort"). */
    val hits: List<BerthHit> = emptyList(),
    /** Classes that were read (null = all of them) and the classes the train has. */
    val classesRead: Set<String>? = null,
    val trainClasses: Set<String> = emptySet(),
    /** When the chart on screen was read from IRCTC, and whether it came from the phone. */
    val readAt: Long? = null,
    val fromSaved: Boolean = false,
    val chartType: Int = 0,
    val chartAt: String? = null,
    val finalChart: Boolean = false,
    /** The chart is being checked or read again; the seats shown stay until it is done. */
    val updating: Boolean = false,
    /** Reading again failed; the seats shown are the earlier ones. */
    val warning: String? = null,
    val kind: TrainKind = TrainKind.Express,
    val depMin: Int? = null,
    val durMin: Int? = null,
) {
    val chartState get() = window?.state ?: ChartWindow.State.Unknown
    val notRunning get() = runs == false

    /** Vacant berths that suit `c`. */
    fun shownHits(c: ComfortPref) = hits.filter { c.allowsClass(it.cls) && c.allowsBerth(it.code) && (!c.wholeOnly || it.whole) }

    /** Classes asked for in `c` (all when none) that the train has but that were not read yet. */
    fun notRead(c: ComfortPref): Set<String> {
        val have = classesRead ?: return emptySet()
        return (c.classes.ifEmpty { trainClasses }.intersect(trainClasses)) - have
    }

    fun withComfort(c: ComfortPref): TrainSeats {
        val shown = shownHits(c)
        val byClass = shown.groupBy { it.cls }.map { (cls, l) -> Triple(cls, l.count { it.whole }, l.count { !it.whole }) }.sortedBy { classRank(it.first) }
        val best = shown.firstOrNull { it.whole } ?: shown.firstOrNull()
        return copy(
            whole = shown.count { it.whole }, part = shown.count { !it.whole }, byClass = byClass,
            bestSeat = best?.let { "${it.coach} ${it.no} ${berthLetter(it.code)} (${it.cls})" },
        )
    }
}

/** "Daily" or "Mon, Wed, Fri" for Monday..Sunday flags. */
fun daysText(runs: List<Boolean>?): String {
    val r = runs?.takeIf { it.size == 7 && it.any { b -> b } } ?: return ""
    if (r.all { it }) return "Daily"
    return listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").filterIndexed { i, _ -> r[i] }.joinToString(", ")
}

/** 465 -> "7h 45m". */
private fun hmText(m: Int?): String = when {
    m == null -> ""
    m % 60 == 0 -> "${m / 60}h"
    m >= 60 -> "${m / 60}h ${m % 60}m"
    else -> "${m}m"
}

private fun tod(s: String?): Int? = Regex("""(\d{1,2}):(\d{2})""").find(s.orEmpty())?.let { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }

enum class SeatSort(val label: String) {
    Departure("Departure time"), Arrival("Arrival time"), Duration("Duration"), Seats("Most seats for you"), Type("Train type"),
}

/** Vacant berths of a chart on the stretch b..d, one per berth, in class, coach and berth order. */
internal fun hitsOf(read: ChartRead, s: Schedule, b: Int, d: Int): List<BerthHit> {
    val (vac, _) = ChartEngine.vacancies(read, s)
    return vac.filter { Journey.touches(it, b, d) }
        .groupBy { Triple(it.cls, it.coach, it.berthNo) }
        .map { (k, l) ->
            BerthHit(
                cls = k.first, coach = k.second, no = k.third,
                code = l.firstOrNull { it.berthCode.isNotEmpty() }?.berthCode.orEmpty(),
                whole = l.any { Journey.covers(it, b, d) },
                stretches = l.sortedBy { it.fromIdx }.map { s.stations[maxOf(it.fromIdx, b)].code to s.stations[minOf(it.toIdx, d)].code },
                quota = l.firstOrNull { it.quota.isNotEmpty() }?.quota.orEmpty(),
            )
        }
        .sortedWith(compareBy<BerthHit>({ classRank(it.cls) }).thenBy(CoachOrder) { it.coach }.thenBy { it.no })
}

class AllSeatsViewModel(app: Application) : AndroidViewModel(app) {
    private val irctc = IrctcClient(app)
    private val prefs = app.getSharedPreferences("all_seats", Context.MODE_PRIVATE)
    var from by mutableStateOf<Pair<String, String>?>(null)
    var to by mutableStateOf<Pair<String, String>?>(null)
    var date by mutableStateOf(todayIst())
    /** Departure window at the boarding station, hours 0..24. */
    var window by mutableStateOf(0f..24f)
    var sort by mutableStateOf(SeatSort.entries.getOrNull(prefs.getInt("sort", 0)) ?: SeatSort.Departure)
        private set
    var trains by mutableStateOf<List<TrainSeats>>(emptyList())
        private set
    var selected by mutableStateOf<Set<String>>(emptySet())
    var listing by mutableStateOf(false)
        private set
    var checking by mutableStateOf(false)
        private set
    /** Trains waiting or being read in the current check. */
    var left by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var windowsLoading by mutableStateOf(false)
        private set
    /** Route and date the list was loaded for, so coming back to the screen does not load it again. */
    var listedFor: String? = null
        private set

    private var listJob: Job? = null
    private val workerJobs = ArrayList<Job>()
    private val queue = ArrayDeque<Pair<String, Boolean>>()
    private val active = HashSet<String>()
    /** Workers reading trains now (at most two), and the round they belong to; Stop starts a new round. */
    private var running = 0
    private var round = 0
    private val schedules = ConcurrentHashMap<String, Schedule>()
    private val comfort get() = ComfortPrefs.current

    init { ComfortPrefs.load(app) }

    fun inWindow(t: BetweenTrain): Boolean {
        val m = tod(t.dep) ?: return true
        val h = m / 60f
        return h >= window.start && h <= window.endInclusive
    }

    private fun blank(t: BetweenTrain) = TrainSeats(t, kind = TrainKind.of(t.number, t.name, t.type), depMin = tod(t.dep), durMin = TrainSearchLogic.travelMinutes(t.duration))

    /** Loads the trains between the two stations. With `autoCheck`, every train whose chart is out is checked too. */
    fun findTrains(autoCheck: Boolean = false) {
        val f = from ?: return; val tt = to ?: return
        stopChecks()
        listJob?.cancel()
        listedFor = "${f.first}|${tt.first}|$date"
        listJob = viewModelScope.launch {
            listing = true; error = null; trains = emptyList(); selected = emptySet()
            try {
                val list = Ntes.client.trainsBetween(f.first, tt.first)
                trains = list.map { blank(it) }
                if (list.isEmpty()) error = "No direct trains found between ${f.first} and ${tt.first}."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { e.rethrowIfCancelled();
                error = (e as? IrctcException)?.message ?: e.message
                listedFor = null
                return@launch
            } finally {
                listing = false
            }
            prepare(f.first, tt.first)
            if (autoCheck) checkAllReady()
        }
    }

    fun changeDate(d: LocalDate) {
        if (d == date) return
        date = d
        stopChecks()
        trains = trains.map { blank(it.train) }
        selected = emptySet()
        val f = from ?: return; val tt = to ?: return
        if (trains.isEmpty()) return
        listedFor = "${f.first}|${tt.first}|$date"
        listJob?.cancel()
        listJob = viewModelScope.launch { prepare(f.first, tt.first) }
    }

    fun changeSort(s: SeatSort) {
        sort = s
        prefs.edit().putInt("sort", s.ordinal).apply()
    }

    fun changeComfort(c: ComfortPref) {
        ComfortPrefs.update(getApplication(), c)
        trains = trains.map { if (it.readAt != null) it.withComfort(c) else it }
    }

    private suspend fun prepare(fromCode: String, toCode: String) {
        loadWindows(fromCode)
        loadSaved(fromCode, toCode)
    }

    /**
     * Reads each train's route to work out when its chart is out and when it leaves the boarding station,
     * then asks NTES whether trains whose chart is out are cancelled on this date.
     */
    private suspend fun loadWindows(fromCode: String) {
        windowsLoading = true
        val day = date
        val gate = Semaphore(4)
        try {
            coroutineScope {
                trains.forEach { ts ->
                    launch {
                        gate.withPermit {
                            val no = ts.train.number
                            val sch = schedules[no] ?: safely { irctc.schedule(no) }.getOrNull()?.also { schedules[no] = it }
                            val bi = sch?.stations?.indexOfFirst { it.code == fromCode } ?: -1
                            val w = if (sch != null && bi >= 0) ChartWindow.of(sch, bi, day) else null
                            val runs = if (sch != null && bi >= 0) sch.runsOnDate(bi, day) else null
                            val boardRuns = if (sch != null && bi >= 0) sch.runsOn?.let { TrainSearchLogic.shiftRuns(it, sch.stations[bi].day) } else null
                            update(no) {
                                it.copy(
                                    window = w, runs = runs, runsText = daysText(boardRuns).ifEmpty { it.train.days.trim() },
                                    state = if (it.state == CheckState.Cancelled) CheckState.Waiting else it.state, message = if (it.state == CheckState.Cancelled) null else it.message,
                                    note = null, cancelOther = emptyList(),
                                )
                            }
                            // Only trains whose chart is out are worth an NTES call (answers are cached for 3 hours).
                            if (w?.state == ChartWindow.State.Ready && runs != false) applyNotices(no, sch, bi, day)
                        }
                    }
                }
            }
        } finally {
            windowsLoading = false
        }
    }

    /**
     * Charts read before for this date show their seats at once. Ones that may be out of date are checked with IRCTC
     * (one small request each) and read again only if a newer chart is out.
     */
    private suspend fun loadSaved(fromCode: String, toCode: String) {
        val day = date
        val stale = ArrayList<String>()
        for (ts in trains) {
            if (date != day) return
            if (ts.state == CheckState.Cancelled || ts.notRunning) continue
            val no = ts.train.number
            val saved = ChartCache.get(getApplication(), no, day, fromCode) ?: continue
            val s = schedules[no] ?: continue
            val b = s.stations.indexOfFirst { it.code == fromCode }
            val d = s.stations.indexOfFirst { it.code == toCode }
            if (b < 0 || d <= b) continue
            show(no, s, b, d, saved, fromSaved = true)
            if (!saved.fresh) stale += no
        }
        if (stale.isNotEmpty()) enqueue(stale)
    }

    /** Marks the train cancelled for this run, or adds a note when NTES reports something else. Returns true if cancelled. */
    private suspend fun applyNotices(no: String, sch: Schedule?, bi: Int, day: LocalDate): Boolean {
        val e = TrainAlerts.get(getApplication(), Ntes.client, no) ?: return false
        if (!e.isProblem) return false
        val srcDate = sch?.stations?.getOrNull(bi)?.let { day.minusDays((it.day - 1).toLong().coerceAtLeast(0)) }
        val text = e.notices().joinToString("\n") { it.readable() }.ifBlank { excpLabel(e.kind) }
        return if (e.cancelledFor(srcDate ?: day)) {
            update(no) { it.copy(state = CheckState.Cancelled, message = text, updating = false) }
            selected = selected - no
            true
        } else {
            if (e.kind == ExcpKind.Cancelled) update(no) { it.copy(cancelOther = e.dates()) } else update(no) { it.copy(note = text) }
            false
        }
    }

    private fun update(no: String, f: (TrainSeats) -> TrainSeats) {
        trains = trains.map { if (it.train.number == no) f(it) else it }
    }

    /** Trains whose chart is out, that run on the date, are not cancelled and leave in the chosen time. */
    fun readyTrains(): List<String> = trains.filter {
        inWindow(it.train) && !it.notRunning && it.state != CheckState.Cancelled && it.chartState == ChartWindow.State.Ready
    }.map { it.train.number }

    fun checkAllReady() = enqueue(readyTrains())

    /**
     * Adds trains to the line of trains to check. Two are read at a time; a train added while others are being
     * checked simply waits its turn, so checking one more train never stops the others.
     * `force` (Rescan) reads the chart again even if a saved one is still the newest.
     */
    fun enqueue(nos: Collection<String>, force: Boolean = false) {
        val f = from ?: return; val tt = to ?: return
        nos.forEach { no ->
            if (no in active || queue.any { it.first == no }) return@forEach
            val ts = trains.firstOrNull { it.train.number == no } ?: return@forEach
            if (ts.state == CheckState.Cancelled) return@forEach
            queue.addLast(no to force)
            update(no) { if (it.state == CheckState.Done) it.copy(updating = true, warning = null) else it.copy(state = CheckState.Queued, message = null) }
        }
        left = queue.size + active.size
        startWorkers(f, tt)
    }

    /**
     * Starts workers until two are running or the line is empty. Everything here runs on the main thread, and a
     * worker gives up its place in the same step in which it finds the line empty, so a train added at any moment
     * is always picked up.
     */
    private fun startWorkers(f: Pair<String, String>, tt: Pair<String, String>) {
        workerJobs.removeAll { !it.isActive }
        val myRound = round
        val day = date
        while (running < 2 && queue.isNotEmpty()) {
            running++
            checking = true
            workerJobs += viewModelScope.launch {
                var finished = false
                try {
                    while (myRound == round) {
                        val (no, force1) = queue.removeFirstOrNull() ?: break
                        active += no
                        try {
                            checkOne(no, f.first, tt.first, force1)
                        } finally {
                            active -= no
                            left = queue.size + active.size
                        }
                    }
                    finished = true
                } finally {
                    if (myRound == round) {
                        running--
                        if (running == 0) {
                            checking = false
                            left = 0
                            if (finished && date == day) com.livechart.app.data.AiMemory.saveMulti(getApplication(), f, tt, day, trains)
                        }
                    }
                }
            }
        }
    }

    fun stopChecks() {
        round++
        workerJobs.forEach { it.cancel() }
        workerJobs.clear()
        queue.clear()
        active.clear()
        running = 0
        checking = false
        left = 0
        trains = trains.map {
            when {
                it.state == CheckState.Queued || it.state == CheckState.Loading ->
                    it.copy(state = if (it.readAt != null) CheckState.Done else CheckState.Waiting, updating = false, message = null, percent = 0)
                it.updating -> it.copy(updating = false, message = null)
                else -> it
            }
        }
    }

    private suspend fun checkOne(no: String, fromCode: String, toCode: String, force: Boolean) {
        val day = date
        val hadSeats = trains.firstOrNull { it.train.number == no }?.readAt != null
        if (!hadSeats) update(no) { it.copy(state = CheckState.Loading, percent = 5, message = "Checking schedule") }
        try {
            val s = schedules[no] ?: irctc.schedule(no).also { schedules[no] = it }
            val b = s.stations.indexOfFirst { it.code == fromCode }
            val d = s.stations.indexOfFirst { it.code == toCode }
            if (b < 0 || d <= b) { update(no) { it.copy(state = CheckState.Failed, updating = false, message = "Stations not on this train's route") }; return }
            // Cancelled on this date: no chart to read.
            if (applyNotices(no, s, b, day)) return
            val want = comfort.classes.takeIf { it.isNotEmpty() }
            val saved = ChartCache.get(getApplication(), no, day, fromCode)
            if (!force && saved != null) {
                var sv: SavedChart = saved
                if (!sv.fresh) {
                    update(no) { it.copy(message = "Checking for a newer chart…") }
                    val comp = withTimeoutOrNull(20_000) { safely { irctc.composition(no, day.toString(), fromCode) }.getOrNull() }
                    if (comp != null && !ChartCache.sameChart(comp, sv.comp)) {
                        // A newer chart is out: read it. The seats on screen stay until it is ready.
                        readChart(no, s, b, d, want, comp, null)
                        return
                    }
                    if (comp != null) sv = ChartCache.touch(getApplication(), sv)
                }
                if (sv.covers(want)) { show(no, s, b, d, sv, fromSaved = true); return }
                // Same chart, but a class asked for now was not read before: read only that class and add it.
                val missing = sv.missing(want)
                val more = ChartEngine.read(irctc, no, day, fromCode, sv.read.chartType, missing, sv.comp,
                    stretch = Triple(ChartEngine.stationIndex(s), b, d)) { p -> progress(no, p) }
                val merged = ChartEngine.merge(sv.read, more, missing)
                val classes = sv.classes?.plus(missing)?.takeIf { !it.containsAll(sv.trainClasses) }
                val ns = sv.copy(read = merged, classes = classes)
                ChartCache.put(getApplication(), ns)
                show(no, s, b, d, ns, fromSaved = false)
                return
            }
            readChart(no, s, b, d, want, null, saved)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { e.rethrowIfCancelled();
            val m = (e as? IrctcException)?.message ?: e.message.orEmpty()
            update(no) {
                if (it.readAt != null) it.copy(state = CheckState.Done, updating = false, message = null, warning = m)
                else it.copy(state = if (m.contains("not prepared", true)) CheckState.NoChart else CheckState.Failed, message = m, updating = false)
            }
        }
    }

    private fun progress(no: String, p: LoadProgress) = update(no) {
        it.copy(percent = p.percent, message = p.retry ?: p.message, scanDone = p.coachesDone, scanTotal = p.coaches.size, freeSoFar = p.vacantSoFar)
    }

    /** Reads the chart from IRCTC (only the classes in `want`, all when null) and saves it on the phone. */
    private suspend fun readChart(no: String, s: Schedule, b: Int, d: Int, want: Set<String>?, known: Composition?, old: SavedChart?) {
        val day = date
        val fromCode = s.stations[b].code
        update(no) { if (it.readAt != null) it.copy(updating = true, message = "Reading the chart") else it.copy(state = CheckState.Loading) }
        var read = ChartEngine.read(irctc, no, day, fromCode, 0, want, known, stretch = Triple(ChartEngine.stationIndex(s), b, d)) { p -> progress(no, p) }
        if (old != null) read = ChartCache.fillGaps(read, old.read)
        if (ChartEngine.empty(read, want)) throw IrctcException("IRCTC did not return vacancy data after 3 retries. The chart may not be ready yet; tap Retry.")
        val trainClasses = read.composition.coaches.map { it.cls }.toSet()
        val asked = want?.intersect(trainClasses)
        var classes = asked?.takeIf { !it.containsAll(trainClasses) }
        if (old != null && asked != null && ChartCache.sameChart(read.composition, old.comp)) {
            // A rescan of some classes keeps the other classes read earlier from the same chart.
            read = ChartEngine.merge(old.read, read, asked)
            classes = old.classes?.let { (it + asked).takeIf { all -> !all.containsAll(trainClasses) } }
        }
        val now = System.currentTimeMillis()
        val sv = SavedChart(no, day.toString(), fromCode, read, classes, now, now)
        if (read.chartType == latestChart(read.composition)) ChartCache.put(getApplication(), sv)
        show(no, s, b, d, sv, fromSaved = false)
    }

    private suspend fun show(no: String, s: Schedule, b: Int, d: Int, sv: SavedChart, fromSaved: Boolean) {
        val hits = withContext(Dispatchers.Default) { hitsOf(sv.read, s, b, d) }
        val c = sv.comp
        update(no) {
            it.copy(
                state = CheckState.Done, updating = false, percent = 100, message = null, warning = null,
                hits = hits, classesRead = sv.classes, trainClasses = sv.trainClasses,
                readAt = sv.scannedAt, fromSaved = fromSaved, chartType = sv.read.chartType,
                chartAt = chartClock(if (sv.read.chartType == 2) c.chartTwoDate else c.chartOneDate), finalChart = sv.final,
                failedClasses = sv.read.failedClasses, failedCoaches = sv.read.failedCoaches,
            ).withComfort(comfort)
        }
    }

    /** The list in the chosen order. */
    fun ordered(list: List<TrainSeats>): List<TrainSeats> {
        fun arrival(t: TrainSeats) = t.depMin?.let { d -> t.durMin?.let { d + it } } ?: tod(t.train.arr) ?: Int.MAX_VALUE
        return when (sort) {
            SeatSort.Departure -> list.sortedBy { it.depMin ?: Int.MAX_VALUE }
            SeatSort.Arrival -> list.sortedBy { arrival(it) }
            SeatSort.Duration -> list.sortedBy { it.durMin ?: Int.MAX_VALUE }
            SeatSort.Seats -> list.sortedWith(compareBy({ if (it.readAt != null) 0 else 1 }, { -it.whole }, { -it.part }, { it.depMin ?: Int.MAX_VALUE }))
            SeatSort.Type -> list.sortedWith(compareBy({ it.kind.ordinal }, { it.depMin ?: Int.MAX_VALUE }))
        }
    }

    override fun onCleared() {
        workerJobs.forEach { it.cancel() }
        listJob?.cancel()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllTrainsSeatsScreen(nav: MainViewModel, chart: AppViewModel, route: Route.SeatsAll) {
    val vm: AllSeatsViewModel = viewModel()
    val ctx = LocalContext.current
    LaunchedEffect(route) {
        ComfortPrefs.load(ctx)
        fun named(code: String, name: String?) = code to (name ?: StationDb.name(code) ?: code)
        // Stations given by the screen that opened this one win; otherwise the user's last journey.
        val rf = route.from?.let { named(it, route.fromName) }
        val rt = route.to?.let { named(it, route.toName) }
        if (rf != null) vm.from = rf else if (vm.from == null) vm.from = nav.journeyFrom
        if (rt != null) vm.to = rt else if (vm.to == null) vm.to = nav.journeyTo
        route.date?.let { d -> safely { LocalDate.parse(d) }.getOrNull()?.let { vm.date = it } }
        val f = vm.from; val tt = vm.to
        // The list loads by itself; seats are checked when asked (or straight away when the opener asked for it).
        if (f != null && tt != null) {
            if (vm.listedFor != "${f.first}|${tt.first}|${vm.date}" || vm.trains.isEmpty()) vm.findTrains(autoCheck = route.autoCheck)
            else if (route.autoCheck) vm.checkAllReady()
        }
    }
    var pick by remember { mutableStateOf<String?>(null) }
    var sortMenu by remember { mutableStateOf(false) }
    // The search form folds into one line once trains are listed, so the trains start near the top.
    var formOpen by rememberSaveable { mutableStateOf(vm.trains.isEmpty()) }
    var hit by remember { mutableStateOf<Pair<TrainSeats, BerthHit>?>(null) }
    val comfort = ComfortPrefs.current
    val recentStations = nav.searches.filter { it.kind == "station" }.map { NtesStation(it.a, it.title) }
    val windows = listOf("Any time" to 0f..24f, "Early (0–6)" to 0f..6f, "Morning (6–12)" to 6f..12f, "Afternoon (12–17)" to 12f..17f, "Evening (17–21)" to 17f..21f, "Night (21–24)" to 21f..24f)

    val lblReady = t("Chart ready · can be checked now"); val lblNotYet = t("Chart not prepared yet")
    val lblUnknown = t("Chart time unknown"); val lblLeft = t("Scheduled departure has passed")
    val lblNotRun = t("Does not run on this date"); val lblCancelled = t("Cancelled on this date")
    fun openChart(ts: TrainSeats) {
        val f = vm.from ?: return; val tt = vm.to ?: return
        chart.prefill(ts.train.number, f.first, tt.first, vm.date, comfort.classes.singleOrNull(), autoSearch = true)
        nav.open(Route.Chart)
    }
    Scaffold(topBar = {
        GradientTopBar(t("Vacant seats on all trains"), t("Between two stations, after chart preparation"), onBack = { nav.back() })
    }) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!formOpen && vm.trains.isNotEmpty()) item {
                val win = windows.firstOrNull { it.second == vm.window }?.first ?: "Any time"
                SectionCard(onClick = { formOpen = true }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("🔎", fontSize = 18.sp)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${vm.from?.first.orEmpty()} → ${vm.to?.first.orEmpty()}", fontWeight = FontWeight.Bold)
                            Text("${dayLabelOf(vm.date.toString())} · ${t(win)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(t("Change"), color = Brand.blue, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                        Icon(Icons.Default.ExpandMore, null, tint = Brand.blue)
                    }
                }
            }
            if (formOpen || vm.trains.isEmpty()) item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            StationPickRow(Icons.Default.TripOrigin, vm.from, t("From station"), VacantGreen) { pick = "from" }
                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                            StationPickRow(Icons.Default.Flag, vm.to, t("To station"), LateRed) { pick = "to" }
                        }
                        Surface(onClick = { val f = vm.from; vm.from = vm.to; vm.to = f; nav.setJourney(vm.from, vm.to); vm.findTrains() }, shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                            Icon(Icons.Default.SwapVert, t("Swap"), Modifier.padding(10.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                    FilterLabel(t("Journey date (at your boarding station)"))
                    DayChips(vm.date, { vm.changeDate(it) })
                    FilterLabel(t("Departure from your boarding station"))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        windows.forEach { (l, w) -> ChoicePill(t(l), vm.window == w, { vm.window = w }) }
                    }
                    Spacer(Modifier.height(12.dp))
                    PrimaryCta(if (vm.trains.isEmpty()) t("Find trains") else t("Load trains again"), Icons.Default.Search, enabled = vm.from != null && vm.to != null, loading = vm.listing, onClick = {
                        val f = vm.from; val tt = vm.to
                        if (f != null && tt != null) nav.rememberRoute(f, tt)
                        vm.findTrains()
                        formOpen = false
                    })
                }
            }
            // Before checking: which seats are worth reading at all.
            item { ComfortCard(comfort, { vm.changeComfort(it) }, showClasses = true) }
            vm.error?.let { e -> item { SectionCard { Text(t(e), color = MaterialTheme.colorScheme.error) } } }
            // The list is on its way: placeholder cards in its place.
            if (vm.listing) item { SkeletonCards(4) }
            // No direct seat (or no direct train): two trains with a change at a junction.
            val f0 = vm.from; val t0 = vm.to
            if (f0 != null && t0 != null && !vm.listing && (vm.trains.isNotEmpty() || vm.error != null)) item {
                val checked = vm.trains.filter { it.readAt != null }
                val noWhole = checked.isNotEmpty() && checked.all { it.whole == 0 }
                Surface(
                    onClick = { nav.open(Route.OneChange(f0.first, f0.second, t0.first, t0.second, vm.date.toString())) },
                    color = soft(if (noWhole || vm.trains.isEmpty()) Brand.peach else Brand.blue, 0.08f), shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, (if (noWhole || vm.trains.isEmpty()) Brand.peach else Brand.blue).copy(alpha = 0.3f)),
                ) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.SwapHoriz, null, tint = Brand.peach)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                when {
                                    vm.trains.isEmpty() -> t("No direct train? Go with one change")
                                    noWhole -> t("No berth the whole way? Try one change at a junction")
                                    else -> t("Journeys with one change")
                                }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
                            )
                            Text(t("Two trains via a big junction on the way, with a 30 minute to 8 hour change."), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Brand.blue)
                    }
                }
            }
            if (vm.trains.isNotEmpty()) {
                val visible = vm.trains.filter { vm.inWindow(it.train) }
                val ready = vm.readyTrains()
                item {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t("{0} trains · {1} charts ready").withArgs("${visible.size}", "${ready.size}"), fontWeight = FontWeight.Bold)
                                val saved = visible.count { it.fromSaved }
                                Text(
                                    when {
                                        vm.windowsLoading -> t("Working out chart times…")
                                        saved > 0 -> t("{0} charts are saved on this phone and open at once.").withArgs("$saved")
                                        else -> t("Tap Check on the train you want, or check every train whose chart is out.")
                                    },
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Box {
                                Surface(onClick = { sortMenu = true }, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
                                    Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.AutoMirrored.Filled.Sort, null, Modifier.size(16.dp), tint = Brand.blue)
                                        Spacer(Modifier.width(4.dp))
                                        Text(t(vm.sort.label), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                                        Icon(Icons.Default.ArrowDropDown, null)
                                    }
                                }
                                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                    SeatSort.entries.forEach { s ->
                                        DropdownMenuItem(
                                            text = { Text(t(s.label), fontWeight = if (s == vm.sort) FontWeight.Bold else FontWeight.Normal) },
                                            leadingIcon = { if (s == vm.sort) Icon(Icons.Default.Check, null, tint = Brand.green) },
                                            onClick = { sortMenu = false; vm.changeSort(s) },
                                        )
                                    }
                                }
                            }
                        }
                        if (vm.windowsLoading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                        Spacer(Modifier.height(10.dp))
                        if (vm.checking) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Brand.green)
                                Spacer(Modifier.width(10.dp))
                                Text(t("{0} trains left to check").withArgs("${vm.left}"), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                OutlinedButton(onClick = { vm.stopChecks() }, shape = RoundedCornerShape(50)) { Icon(Icons.Default.Stop, null); Spacer(Modifier.width(4.dp)); Text(t("Stop")) }
                            }
                            Text(t("Checking keeps going if you leave this screen; a banner shows its progress."), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                        } else {
                            Button(
                                onClick = { vm.checkAllReady() }, enabled = ready.isNotEmpty(), shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth().height(50.dp), colors = solidButton(Brand.green),
                            ) { Icon(Icons.Default.AirlineSeatReclineNormal, null); Spacer(Modifier.width(8.dp)); Text(t("Check all ready trains ({0})").withArgs("${ready.size}"), fontWeight = FontWeight.SemiBold) }
                            if (vm.selected.isNotEmpty()) OutlinedButton(
                                onClick = { vm.enqueue(vm.selected); vm.selected = emptySet() }, shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            ) { Text(t("Check ticked trains ({0})").withArgs("${vm.selected.size}"), fontWeight = FontWeight.SemiBold) }
                        }
                        val done = visible.filter { it.readAt != null }
                        done.maxByOrNull { it.whole }?.takeIf { it.whole > 0 }?.let { best ->
                            Text(
                                "🏆 ${t("Most seats for you")}: ${best.train.number} ${best.train.name.toTitleCase()} · ${best.whole} ${t("free the whole way")}",
                                style = MaterialTheme.typography.labelMedium, color = FreeTint, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
                val cancelled = visible.filter { it.state == CheckState.Cancelled }
                val running = visible.filterNot { it.notRunning || it.state == CheckState.Cancelled }
                val groups = listOf(
                    Triple(lblReady, FreeTint, running.filter { it.chartState == ChartWindow.State.Ready || it.readAt != null }),
                    Triple(lblNotYet, PartTint, running.filter { it.chartState == ChartWindow.State.NotYet && it.readAt == null }),
                    Triple(lblUnknown, UnknownTint, running.filter { it.chartState == ChartWindow.State.Unknown && it.readAt == null }),
                    Triple(lblLeft, BookedTint, running.filter { it.chartState == ChartWindow.State.Departed && it.readAt == null }),
                    Triple(lblCancelled, BookedTint, cancelled),
                    Triple(lblNotRun, UnknownTint, visible.filter { it.notRunning && it.state != CheckState.Cancelled }),
                )
                groups.forEach { (title, col, list) ->
                    if (list.isEmpty()) return@forEach
                    item(key = "h-$title") {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                            Box(Modifier.size(10.dp).background(col, CircleShape)); Spacer(Modifier.width(8.dp))
                            Text("$title (${list.size})", fontWeight = FontWeight.Bold, color = col)
                        }
                    }
                    items(vm.ordered(list), key = { it.train.number }) { ts ->
                        TrainSeatsCard(
                            vm, ts, comfort,
                            onCheck = { vm.enqueue(listOf(ts.train.number)) },
                            onRescan = { vm.enqueue(listOf(ts.train.number), force = true) },
                            onOpen = { openChart(ts) },
                            onLive = { nav.open(Route.Live(ts.train.number, null, vm.from?.first, vm.to?.first, vm.date.toString())) },
                            onBerth = { h -> hit = ts to h },
                        )
                    }
                }
            }
        }
    }
    pick?.let { which ->
        StationSearchDialog(recentStations, onPick = { s ->
            pick = null
            val picked = s.code to (StationDb.name(s.code) ?: s.name).toTitleCase()
            nav.addSearch(RecentSearch("station", picked.second, "", s.code, ""))
            if (which == "from") vm.from = picked else vm.to = picked
            nav.setJourney(vm.from, vm.to)
            if (vm.from != null && vm.to != null) vm.findTrains()
        }, onDismiss = { pick = null })
    }
    hit?.let { (ts, h) -> BerthHitDialog(ts, h, onOpen = { hit = null; openChart(ts) }) { hit = null } }
}

@Composable
private fun FilterLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
}

@Composable
private fun StationPickRow(icon: androidx.compose.ui.graphics.vector.ImageVector, v: Pair<String, String>?, hint: String, tint: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        if (v != null) { CodeBadge(v.first, 48); Spacer(Modifier.width(10.dp)); Text((StationDb.name(v.first) ?: v.second).toTitleCase(), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        else Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Colour of a train type tag. */
fun kindColor(k: TrainKind): Color = when (k) {
    TrainKind.VandeBharat -> Color(0xFF1E4FD8)
    TrainKind.Superfast -> Color(0xFFD93A3A)
    TrainKind.Express -> Color(0xFF1F3C88)
    TrainKind.Passenger -> Color(0xFF1E8E4E)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrainSeatsCard(
    vm: AllSeatsViewModel,
    ts: TrainSeats,
    comfort: ComfortPref,
    onCheck: () -> Unit,
    onRescan: () -> Unit,
    onOpen: () -> Unit,
    onLive: () -> Unit,
    onBerth: (BerthHit) -> Unit,
) {
    val tr = ts.train
    val cancelled = ts.state == CheckState.Cancelled
    var open by rememberSaveable(tr.number) { mutableStateOf(false) }
    SectionCard {
        Row(verticalAlignment = Alignment.Top) {
            Checkbox(checked = tr.number in vm.selected, enabled = !cancelled, onCheckedChange = { vm.selected = if (it) vm.selected + tr.number else vm.selected - tr.number })
            // The train itself opens its live status.
            Column(Modifier.weight(1f).padding(top = 4.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onLive)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${tr.number} · ${tr.name.toTitleCase()}", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Brand.blue, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(6.dp))
                    OutlinePill(ts.kind.short, kindColor(ts.kind))
                }
                if (!ts.notRunning) DelayBadge(tr.number, vm.from?.first, Modifier.padding(top = 3.dp))
                Text(
                    "${TimeUtil.hhmmTo12h(tr.dep)} → ${TimeUtil.hhmmTo12h(tr.arr)}" + (hmText(ts.durMin).takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") +
                        (ts.runsText.takeIf { it.isNotEmpty() }?.let { " · ${t("Runs")} ${t(it)}" } ?: ""),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (ts.notRunning) Text(t("Does not run on this date"), style = MaterialTheme.typography.labelSmall, color = BookedTint, modifier = Modifier.padding(start = 12.dp, top = 2.dp))
        if (cancelled) {
            Surface(color = soft(BookedTint, 0.12f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Block, null, tint = BookedTint, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(ts.message ?: t("Cancelled"), style = MaterialTheme.typography.labelMedium, color = BookedTint, fontWeight = FontWeight.SemiBold)
                }
            }
            return@SectionCard
        }
        if (!ts.notRunning && ts.readAt == null) ts.window?.let { w ->
            Text(t(w.label()), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                color = when (w.state) { ChartWindow.State.Ready -> FreeTint; ChartWindow.State.NotYet -> PartTint; ChartWindow.State.Departed -> BookedTint; else -> UnknownTint },
                modifier = Modifier.padding(start = 12.dp, top = 2.dp))
        }
        if (ts.cancelOther.isNotEmpty()) {
            val f = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
            InfoLine(t("Cancelled on {0}, not on your date").withArgs(ts.cancelOther.joinToString(", ") { it.format(f) }))
        }
        ts.note?.let { InfoLine(it) }
        Spacer(Modifier.height(6.dp))
        when (ts.state) {
            CheckState.Waiting -> if (!ts.notRunning) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("Not checked yet"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f).padding(start = 12.dp))
                Button(onClick = onCheck, shape = RoundedCornerShape(50), colors = solidButton(Brand.green), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    Icon(Icons.Default.AirlineSeatReclineNormal, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(t("Check seats"), fontWeight = FontWeight.Bold)
                }
            }
            CheckState.Queued -> Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.HourglassTop, null, Modifier.size(16.dp), tint = UnknownTint)
                Spacer(Modifier.width(6.dp))
                Text(t("Waiting its turn…"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            CheckState.Loading -> Column(Modifier.padding(horizontal = 12.dp)) {
                LinearProgressIndicator(progress = { ts.percent / 100f }, modifier = Modifier.fillMaxWidth(), color = Brand.green)
                Text(
                    if (ts.scanTotal > 0) t("Coach {0} of {1} · {2} free so far").withArgs("${ts.scanDone}", "${ts.scanTotal}", "${ts.freeSoFar}") else t(ts.message ?: "Starting…"),
                    style = MaterialTheme.typography.labelSmall, color = Brand.green, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 3.dp),
                )
            }
            CheckState.NoChart, CheckState.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t(ts.message ?: if (ts.state == CheckState.NoChart) "Chart not prepared" else "Failed"), style = MaterialTheme.typography.labelSmall,
                    color = if (ts.state == CheckState.Failed) BookedTint else PartTint, modifier = Modifier.weight(1f).padding(start = 12.dp))
                TextButton(onClick = onCheck) { Text(if (ts.state == CheckState.NoChart) t("Check again") else t("Retry"), fontWeight = FontWeight.Bold) }
            }
            CheckState.Done, CheckState.Cancelled -> SeatsResult(ts, comfort, open, { open = !open }, onCheck, onRescan, onOpen, onBerth)
        }
    }
}

@Composable
private fun InfoLine(text: String) {
    Row(Modifier.padding(start = 12.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Info, null, tint = PartTint, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = PartTint)
    }
}

/** What a checked train has for the user: counts, classes, berth positions, where the chart came from, and the seats themselves. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeatsResult(
    ts: TrainSeats,
    comfort: ComfortPref,
    open: Boolean,
    toggle: () -> Unit,
    onCheck: () -> Unit,
    onRescan: () -> Unit,
    onOpen: () -> Unit,
    onBerth: (BerthHit) -> Unit,
) {
    val shown = remember(ts.hits, comfort) { ts.shownHits(comfort) }
    Surface(color = soft(if (ts.whole > 0) FreeTint else PartTint, 0.07f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${ts.whole}", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = if (ts.whole > 0) FreeTint else MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f)) {
                    Text(t("free the whole way"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    if (ts.part > 0) Text("+${ts.part} ${t("part of the way")}", style = MaterialTheme.typography.labelMedium, color = PartTint, fontWeight = FontWeight.SemiBold)
                }
                if (ts.updating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Brand.blue)
            }
            if (!comfort.isDefault) Text("💺 ${t("For your comfort")}: ${comfortText(comfort, withClasses = true)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (ts.byClass.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ts.byClass.forEach { (c, w, p) ->
                    Surface(shape = RoundedCornerShape(8.dp), color = soft(if (w > 0) FreeTint else PartTint, 0.12f)) {
                        Text("$c  $w" + if (p > 0) " +$p" else "", Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium,
                            color = if (w > 0) FreeTint else PartTint, fontWeight = FontWeight.Bold)
                    }
                }
            }
            // How many of each berth position, for people who want only lower or only side berths.
            val kinds = shown.filter { it.whole }.mapNotNull { berthKind(it.code) }.groupingBy { it }.eachCount()
            val hi = LocalHindi.current
            if (kinds.isNotEmpty()) Text(
                BerthKind.entries.filter { it in kinds }.joinToString(" · ") { "${Lang.t(hi, it.label)} ${kinds[it]}" },
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (comfort.classes.isNotEmpty() && ts.trainClasses.isNotEmpty() && comfort.classes.intersect(ts.trainClasses).isEmpty()) Text(
                t("This train has none of the classes in your comfort choice.") + " (" + ts.trainClasses.sortedBy { classRank(it) }.joinToString(", ") + ")",
                style = MaterialTheme.typography.labelSmall, color = PartTint,
            )
            val notRead = ts.notRead(comfort)
            if (notRead.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("{0} not read yet").withArgs(notRead.sortedBy { classRank(it) }.joinToString(", ")), style = MaterialTheme.typography.labelSmall, color = PartTint, modifier = Modifier.weight(1f))
                TextButton(onClick = onCheck, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(t("Read them"), fontWeight = FontWeight.Bold) }
            }
            val missing = ts.failedClasses + ts.failedCoaches.map { it.substringAfter("|") }
            if (missing.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("{0} not loaded ({1})").withArgs("${missing.size}", missing.joinToString(", ")), style = MaterialTheme.typography.labelSmall, color = BookedTint, modifier = Modifier.weight(1f), maxLines = 2)
                TextButton(onClick = onRescan, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(t("Retry"), color = BookedTint, fontWeight = FontWeight.Bold) }
            }
            // Where this chart came from.
            Text(
                (if (ts.fromSaved) "💾 " + t("Saved chart") else "📡 " + t("Chart read now")) + " · " +
                    t("Chart {0} · {1}").withArgs("${ts.chartType}", ts.chartAt ?: "--") + " · " + t("read {0}").withArgs(clock(ts.readAt ?: 0)) +
                    (if (ts.finalChart) " · " + t("final") else ""),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (ts.updating) Text(t(ts.message ?: "Checking for a newer chart…"), style = MaterialTheme.typography.labelSmall, color = Brand.blue, fontWeight = FontWeight.SemiBold)
            ts.warning?.let { Text(t("Could not read it again ({0}). Showing the chart read at {1}.").withArgs(t(it), clock(ts.readAt ?: 0)), style = MaterialTheme.typography.labelSmall, color = BookedTint) }
        }
    }
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = toggle, enabled = shown.isNotEmpty(), shape = RoundedCornerShape(50), contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.weight(1f)) {
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(if (open) t("Hide seats") else t("Show seats ({0})").withArgs("${shown.size}"), maxLines = 1, fontWeight = FontWeight.SemiBold)
        }
        Button(onClick = onOpen, shape = RoundedCornerShape(50), colors = solidButton(Brand.blue), contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.weight(1f)) {
            Text(t("Full chart"), maxLines = 1, fontWeight = FontWeight.Bold)
            Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp))
        }
        OutlinedIconButton(onClick = onRescan, enabled = !ts.updating) { Icon(Icons.Default.Refresh, t("Rescan chart"), tint = Brand.blue) }
    }
    if (open) SeatDetails(shown, onBerth)
}

/** The seats themselves: class by class, coach by coach, each berth with its number and position. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeatDetails(hits: List<BerthHit>, onBerth: (BerthHit) -> Unit) {
    val limit = 90
    Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        var count = 0
        hits.groupBy { it.cls }.toSortedMap(compareBy { classRank(it) }).forEach { (cls, list) ->
            if (count >= limit) return@forEach
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.background(soft(classTint(cls), 0.14f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                    Text(cls, color = classTint(cls), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.width(6.dp))
                Text(t(className(cls)), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("${list.count { it.whole }} ${t("whole")} · ${list.count { !it.whole }} ${t("part")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            list.groupBy { it.coach }.toSortedMap(CoachOrder).forEach { (coach, berths) ->
                if (count >= limit) return@forEach
                Row(verticalAlignment = Alignment.Top) {
                    Text(coach, Modifier.width(40.dp).padding(top = 10.dp), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                    FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        berths.sortedWith(compareBy({ if (it.whole) 0 else 1 }, { it.no })).forEach { h ->
                            if (count < limit) { BerthHitChip(h) { onBerth(h) }; count++ }
                        }
                    }
                }
            }
        }
        if (hits.size > limit) Text(t("+{0} more seats · open the full chart to see all").withArgs("${hits.size - limit}"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LegendTile(FreeTint, t("Free the whole way")); LegendTile(PartTint, t("Free part of the way"))
        }
    }
}

@Composable
private fun LegendTile(c: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(c, RoundedCornerShape(3.dp))); Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

/** Berth number with its position letter; green border = free the whole way, amber = part of the way. */
@Composable
private fun BerthHitChip(h: BerthHit, onClick: () -> Unit) {
    val c = if (h.whole) FreeTint else PartTint
    Surface(onClick = onClick, shape = RoundedCornerShape(10.dp), color = soft(c, 0.08f), border = BorderStroke(1.dp, c.copy(alpha = 0.7f))) {
        Column(Modifier.widthIn(min = 44.dp).padding(horizontal = 8.dp, vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${h.no}", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(berthLetter(h.code), style = MaterialTheme.typography.labelSmall, color = c, fontWeight = FontWeight.Bold)
        }
    }
}

/** One berth: where it is, from where to where it is free, its quota, and a way to the full chart. */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun BerthHitDialog(ts: TrainSeats, h: BerthHit, onOpen: () -> Unit, onDismiss: () -> Unit) {
    // A bottom sheet: one hand, swipe down to close.
    ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BerthAvatar(h.code, if (h.whole) FreeTint else PartTint)
                    Spacer(Modifier.width(12.dp))
                    Text("${h.coach} · ${t("Berth")} ${h.no} · ${t(berthName(h.code))}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
                Text("${t(className(h.cls))} · ${ts.train.number} ${ts.train.name.toTitleCase()}", style = MaterialTheme.typography.bodyMedium)
                OutlinePill(if (h.whole) t("Free the whole way") else t("Free part of the way"), if (h.whole) FreeTint else PartTint)
                h.stretches.forEach { (a, b) -> Text("${t("Free")}: $a → $b", fontWeight = FontWeight.SemiBold) }
                if (h.quota.isNotEmpty()) Text(
                    if (h.quota.equals("TTE", true)) t("TTE quota: held for the TTE to allot on the train. Ask the TTE for it.") else "${t("Quota")}: ${h.quota}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                )
                Text(t("The TTE allots vacant berths. Show this to the TTE and ask before sitting."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                PrimaryCta(t("Open full chart"), null, onClick = onOpen, modifier = Modifier.padding(top = 6.dp))
            }
    }
}
