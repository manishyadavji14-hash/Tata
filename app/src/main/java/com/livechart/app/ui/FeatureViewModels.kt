package com.livechart.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livechart.app.data.BetweenTrain
import com.livechart.app.data.BoardTrain
import com.livechart.app.data.IrctcException
import com.livechart.app.data.LiveStatus
import com.livechart.app.data.NtesClient
import com.livechart.app.data.PnrClient
import com.livechart.app.data.PnrStatus
import com.livechart.app.data.TimeUtil
import com.livechart.app.data.TrainInstance
import com.livechart.app.data.fullRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDate

/** Shared NTES client so every screen reuses one connection pool. */
object Ntes {
    val client by lazy { NtesClient() }
}

private fun msg(e: Exception) = (e as? IrctcException)?.message ?: "Something went wrong: ${e.message ?: e.javaClass.simpleName}"

// ------------------------------------------------------------------ live status

class LiveViewModel(app: android.app.Application) : androidx.lifecycle.AndroidViewModel(app) {
    var trainNo by mutableStateOf("")
        private set
    var trainName by mutableStateOf("")
        private set
    var instances by mutableStateOf<List<TrainInstance>>(emptyList())
        private set
    var startDate by mutableStateOf("")
        private set
    var status by mutableStateOf<LiveStatus?>(null)
        private set
    /** Every route station by timetable serial, used for "N passing stations". */
    var route by mutableStateOf<Map<Int, Pair<String, String>>>(emptyMap())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var updatedAt by mutableStateOf(0L)
        private set
    var tracking by mutableStateOf(false)
        private set
    /** Names for passing stations missing from the offline list, looked up from NTES. */
    var extraNames by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    private var poll: Job? = null

    private fun fillNames() {
        val missing = route.values.map { it.first }.filter { com.livechart.app.data.StationDb.name(it) == null }.distinct().take(25)
        if (missing.isEmpty()) return
        viewModelScope.launch {
            val found = HashMap<String, String>()
            for (code in missing) {
                runCatching { Ntes.client.findStations(code) }.getOrNull()
                    ?.firstOrNull { it.code.equals(code, true) }
                    ?.let { found[code] = com.livechart.app.data.StationDb.titleCase(it.name) }
            }
            extraNames = found + ("" to "")
        }
    }

    fun open(no: String, date: String?) {
        if (no == trainNo && status != null && (date == null || date == startDate)) return
        trainNo = no
        status = null
        error = null
        instances = emptyList()
        route = emptyMap()
        viewModelScope.launch {
            loading = true
            try {
                val (name, list) = Ntes.client.instances(no)
                trainName = name
                instances = list
                // Prefer a running instance, then the most recent one that has started.
                startDate = date ?: list.firstOrNull { it.status == 1 }?.startDate
                    ?: list.firstOrNull { it.status != 0 }?.startDate
                    ?: list.firstOrNull()?.startDate
                    ?: NtesClient.date(LocalDate.now())
            } catch (e: Exception) {
                startDate = date ?: NtesClient.date(LocalDate.now())
            }
            load()
            startPolling()
        }
    }

    fun selectDate(d: String) {
        startDate = d
        status = null
        route = emptyMap()
        viewModelScope.launch { load() }
    }

    fun refresh() {
        viewModelScope.launch { load() }
    }

    fun toggleTracking() {
        tracking = !tracking
        if (tracking) status?.let { postTracking(it) } else com.livechart.app.work.Notifier.cancel(getApplication(), trackingId())
    }

    private fun trackingId() = ("track" + trainNo).hashCode()

    private fun postTracking(s: LiveStatus) {
        val ctx = getApplication<android.app.Application>()
        val hi = com.livechart.app.data.LocalStore(ctx).language == "hi"
        val e = com.livechart.app.data.LivePosition.estimate(s)
        val p = e.position
        val next = p?.nextIdx?.let { s.stops[it] }
        val title = when {
            s.reachedDestination -> Lang.t(hi, "Reached destination")
            p?.atStation == true && p.estimated -> "${Lang.t(hi, "Probably at")} ${s.stops[p.anchorIdx].name}"
            next != null && e.kmToNextNow != null -> "${if (p?.estimated == true) "~" else ""}${e.kmToNextNow} km ${Lang.t(hi, "to")} ${next.name}"
            next != null -> "${Lang.t(hi, "Next stop")}: ${next.name}"
            else -> s.position
        }
        val delay = TimeUtil.delayText(s.delayMin.toIntOrNull())
        com.livechart.app.work.Notifier.showOngoing(
            ctx, trackingId(), "$trainNo $trainName · $title", listOf(delay, s.lastUpdate).filter { it.isNotBlank() }.joinToString(" · "),
            mapOf("open" to "live", "trainNo" to trainNo, "date" to startDate),
        )
    }

    private fun startPolling() {
        poll?.cancel()
        poll = viewModelScope.launch {
            while (isActive) {
                // NTES reports are often late; check every 30 s so new reports show quickly.
                delay(30_000)
                load(quiet = true)
            }
        }
    }

    private suspend fun load(quiet: Boolean = false) {
        if (loading && quiet) return
        loading = true
        if (!quiet) error = null
        try {
            if (route.isEmpty()) route = runCatching { Ntes.client.fullRoute(trainNo, startDate) }.getOrDefault(emptyMap())
            if (route.isNotEmpty() && extraNames.isEmpty()) fillNames()
            val st = Ntes.client.liveStatus(trainNo, startDate)
            status = st
            if (trainName.isEmpty()) trainName = st.trainName
            updatedAt = System.currentTimeMillis()
            error = null
            if (tracking) postTracking(st)
            com.livechart.app.work.LiveWidget.pushStatus(getApplication(), st)
        } catch (e: Exception) {
            if (!quiet || status == null) error = msg(e)
        } finally {
            loading = false
        }
    }

    fun raw() = Ntes.client.lastRaw

    /** Past runs (start date -> status), for the run history comparison. */
    var history by mutableStateOf<Map<String, LiveStatus?>>(emptyMap())
        private set
    var historyLoading by mutableStateOf(false)
        private set

    fun loadHistory(days: Int = 7) {
        if (historyLoading) return
        viewModelScope.launch {
            historyLoading = true
            val today = LocalDate.now()
            val dates = (0 until days).map { NtesClient.date(today.minusDays(it.toLong())) }
            val out = LinkedHashMap<String, LiveStatus?>()
            for (d in dates) {
                out[d] = history[d] ?: runCatching { Ntes.client.liveStatus(trainNo, d) }.getOrNull()
                history = LinkedHashMap(out)
            }
            historyLoading = false
        }
    }

    override fun onCleared() {
        poll?.cancel()
    }
}

// ------------------------------------------------------------------ station board

enum class BoardFilter { All, Local, NonLocal }

enum class BoardSort { Expected, Scheduled }

class BoardViewModel : ViewModel() {
    var station by mutableStateOf("")
        private set
    var stationName by mutableStateOf("")
        private set
    var toStation by mutableStateOf<Pair<String, String>?>(null)
        private set
    var hours by mutableStateOf(8)
        private set
    var filter by mutableStateOf(BoardFilter.All)
    var sort by mutableStateOf(BoardSort.Expected)
    var items by mutableStateOf<List<com.livechart.app.data.BoardItem>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var loadedAt by mutableStateOf(0L)
        private set

    fun open(code: String, name: String, h: Int? = null, to: Pair<String, String>? = null) {
        val same = code == station
        station = code
        stationName = name
        hours = h ?: if (same) hours else 8
        if (to != null || !same) toStation = to
        if (!same || items.isEmpty() || to != null) load()
    }

    fun setTo(to: Pair<String, String>?) {
        toStation = to
        load()
    }

    /** Window is applied on the phone; NTES is always asked for the full 8 hours. */
    fun changeHours(h: Int) {
        hours = h
    }

    fun load() {
        viewModelScope.launch {
            loading = true
            error = null
            try {
                val (name, list) = Ntes.client.trainsAtStation(station, 8, toStation?.first)
                if (name.isNotBlank()) stationName = name
                val now = TimeUtil.nowIst()
                items = list.map { com.livechart.app.data.BoardTiming.item(it, now) }
                    .distinctBy { it.train.number + "|" + it.train.startDate }
                loadedAt = System.currentTimeMillis()
            } catch (e: Exception) {
                error = msg(e)
                items = emptyList()
            } finally {
                loading = false
            }
        }
    }

    fun visible(): List<com.livechart.app.data.BoardItem> {
        val byType = when (filter) {
            BoardFilter.All -> items
            BoardFilter.Local -> items.filter { it.train.isLocal }
            BoardFilter.NonLocal -> items.filterNot { it.train.isLocal }
        }
        val windowed = com.livechart.app.data.BoardTiming.window(byType, hours)
        return when (sort) {
            BoardSort.Expected -> windowed.sortedWith(compareBy(nullsLast()) { it.sortAt })
            BoardSort.Scheduled -> windowed.sortedWith(compareBy(nullsLast()) { it.scheduledAt })
        }
    }
}

// ------------------------------------------------------------------ trains between

class BetweenViewModel(app: android.app.Application) : androidx.lifecycle.AndroidViewModel(app) {
    private val irctc = com.livechart.app.data.IrctcClient(app)
    var key by mutableStateOf("")
        private set
    var trains by mutableStateOf<List<BetweenTrain>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var date by mutableStateOf(LocalDate.now())
    /** train -> schedule, for running days and chart times. */
    var schedules by mutableStateOf<Map<String, com.livechart.app.data.Schedule>>(emptyMap())
        private set
    private var fromCode = ""

    fun open(from: String, to: String) {
        val k = "$from|$to"
        if (k == key && trains.isNotEmpty()) return
        key = k
        fromCode = from
        viewModelScope.launch {
            loading = true
            error = null
            trains = emptyList()
            try {
                trains = Ntes.client.trainsBetween(from, to).sortedBy { TimeUtil.hhmm(it.dep) }
                if (trains.isEmpty()) error = "No direct trains found between $from and $to."
            } catch (e: Exception) {
                error = msg(e)
            } finally {
                loading = false
            }
            val gate = kotlinx.coroutines.sync.Semaphore(4)
            kotlinx.coroutines.coroutineScope {
                trains.forEach { t ->
                    launch {
                        gate.withPermit {
                            runCatching { irctc.schedule(t.number) }.getOrNull()?.let { sc -> schedules = schedules + (t.number to sc) }
                        }
                    }
                }
            }
        }
    }

    fun runs(t: BetweenTrain): Boolean? {
        val sc = schedules[t.number] ?: return null
        val i = sc.stations.indexOfFirst { it.code == fromCode }.takeIf { it >= 0 } ?: return null
        return sc.runsOnDate(i, date)
    }

    fun window(t: BetweenTrain): com.livechart.app.data.ChartWindow.Window? {
        val sc = schedules[t.number] ?: return null
        val i = sc.stations.indexOfFirst { it.code == fromCode }.takeIf { it >= 0 } ?: return null
        return com.livechart.app.data.ChartWindow.of(sc, i, date)
    }
}

// ------------------------------------------------------------------ PNR

class PnrViewModel : ViewModel() {
    private val client = PnrClient()
    var pnr by mutableStateOf("")
    var answer by mutableStateOf("")
    var captcha by mutableStateOf<Bitmap?>(null)
        private set
    var captchaLoading by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var result by mutableStateOf<PnrStatus?>(null)
        private set

    fun loadCaptcha() {
        viewModelScope.launch {
            captchaLoading = true
            answer = ""
            try {
                val bytes = client.captcha()
                captcha = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } catch (e: Exception) {
                error = msg(e)
            } finally {
                captchaLoading = false
            }
        }
    }

    fun check(onResult: (PnrStatus) -> Unit) {
        if (pnr.length != 10) {
            error = "PNR must be 10 digits."
            return
        }
        if (answer.isBlank()) {
            error = "Type the answer shown in the picture."
            return
        }
        viewModelScope.launch {
            loading = true
            error = null
            try {
                val r = client.status(pnr, answer)
                result = r
                onResult(r)
            } catch (e: Exception) {
                error = msg(e)
            } finally {
                loading = false
                loadCaptcha()
            }
        }
    }
}
