package com.livechart.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livechart.app.data.LivePosition
import com.livechart.app.data.LiveStatus
import com.livechart.app.data.NtesClient
import com.livechart.app.data.StationDb
import com.livechart.app.data.TimeUtil
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Duration
import java.time.LocalDate

/** A train placed on the map. */
data class MapTrain(
    val trainNo: String,
    val name: String,
    val startDate: String,
    val lat: Double,
    val lon: Double,
    val delayMin: Int?,
    val headline: String,
    val nextName: String?,
    val nextEta: String?,
    val reportAgeMin: Long?,
    val estimated: Boolean,
    val atStation: Boolean,
    /** Halts with known coordinates, for drawing the route. */
    val route: List<Pair<Double, Double>>,
    val passedCount: Int,
)

class MapViewModel : ViewModel() {
    var trains by mutableStateOf<List<MapTrain>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var progress by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** "station" = trains near a station, "mine" = my trains. */
    var source by mutableStateOf("mine")
        private set
    var station by mutableStateOf<Pair<String, String>?>(null)
        private set
    var focus by mutableStateOf<String?>(null)
    var missing by mutableStateOf(0)
        private set
    private var job: Job? = null
    private var auto: Job? = null
    private var lastMine: List<String> = emptyList()

    fun showMine(trainNos: List<String>, focusTrain: String? = null) {
        source = "mine"
        lastMine = trainNos.distinct().take(25)
        focus = focusTrain
        load()
    }

    fun showStation(code: String, name: String) {
        source = "station"
        station = code to name
        load()
    }

    fun refresh() = load()

    fun startAuto() {
        if (auto != null) return
        auto = viewModelScope.launch { while (isActive) { delay(120_000); load(quiet = true) } }
    }

    fun stopAuto() { auto?.cancel(); auto = null }

    private fun load(quiet: Boolean = false) {
        job?.cancel()
        job = viewModelScope.launch {
            loading = true
            if (!quiet) error = null
            try {
                // (trainNo, startDate?) pairs to locate
                val targets: List<Pair<String, String?>> = when (source) {
                    "station" -> {
                        val st = station ?: return@launch
                        progress = "Finding trains near ${st.second}…"
                        val (_, list) = Ntes.client.trainsAtStation(st.first, 4, null)
                        list.filterNot { it.cancelled }.map { it.number to it.startDate.ifEmpty { null } }.distinct().take(30)
                    }
                    else -> lastMine.map { it to null }
                }
                if (targets.isEmpty()) {
                    trains = emptyList()
                    error = if (source == "mine") "No trains yet. Search a train's live status, or pick a station to see trains near it." else "No running trains found near this station."
                    return@launch
                }
                val gate = Semaphore(4)
                var done = 0
                val located = coroutineScope {
                    targets.map { (no, sd) ->
                        async {
                            gate.withPermit {
                                val r = runCatching { locate(no, sd) }.getOrNull()
                                done++
                                progress = "Locating trains $done/${targets.size}"
                                r
                            }
                        }
                    }.awaitAll()
                }
                trains = located.filterNotNull()
                missing = located.count { it == null }
                if (trains.isEmpty()) error = "Could not place any train. NTES may be busy; try Refresh."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            } finally {
                loading = false
                progress = ""
            }
        }
    }

    private suspend fun locate(no: String, startDate: String?): MapTrain? {
        val sd = startDate ?: run {
            val (_, inst) = Ntes.client.instances(no)
            inst.firstOrNull { it.status == 1 }?.startDate ?: return null // only running trains
        }
        val s = Ntes.client.liveStatus(no, sd)
        return place(s)
    }

    companion object {
        /** Latitude/longitude of a train from its last NTES report, moved along by time. */
        fun place(s: LiveStatus): MapTrain? {
            val est = LivePosition.estimate(s)
            val p = est.position ?: return null
            if (p.notStarted || s.reachedDestination) return null
            val anchor = s.stops[p.anchorIdx]
            val next = p.nextIdx?.let { s.stops[it] }
            val a = StationDb.latLon(anchor.code)
            val reported = StationDb.latLon(s.lastStation)
            val n = next?.let { StationDb.latLon(it.code) }
            val (lat, lon) = when {
                p.atStation && a != null -> a
                n != null && (reported ?: a) != null -> {
                    val from = reported ?: a!!
                    // fraction from the reported station towards the next halt, by time
                    val f = run {
                        val at = est.reportAt; val eta = est.nextEta
                        if (at != null && eta != null && eta.isAfter(at)) {
                            (Duration.between(at, TimeUtil.nowIst()).seconds.toFloat() / Duration.between(at, eta).seconds).coerceIn(0f, 0.97f)
                        } else if (reported == null) p.fraction else 0.1f
                    }
                    (from.first + (n.first - from.first) * f) to (from.second + (n.second - from.second) * f)
                }
                reported != null -> reported
                a != null -> a
                else -> return null
            }
            val route = s.stops.mapNotNull { StationDb.latLon(it.code) }
            return MapTrain(
                trainNo = s.trainNo, name = StationDb.titleCase(s.trainName), startDate = s.startDate,
                lat = lat, lon = lon, delayMin = s.delayMin.toIntOrNull(),
                headline = when {
                    p.atStation && p.estimated -> "Probably at ${StationDb.titleCase(anchor.name)}"
                    p.atStation -> "At ${StationDb.titleCase(anchor.name)}"
                    else -> "Departed ${StationDb.name(s.lastStation) ?: StationDb.titleCase(s.lastStationName.ifEmpty { s.lastStation })}"
                },
                nextName = next?.name?.let { StationDb.titleCase(it) },
                nextEta = est.nextEta?.let { TimeUtil.hhmmTo12h(it.toLocalTime().toString().take(5)) },
                reportAgeMin = est.reportAgeMin, estimated = p.estimated, atStation = p.atStation,
                route = route, passedCount = s.stops.take(p.anchorIdx + 1).count { StationDb.latLon(it.code) != null },
            )
        }
    }
}
