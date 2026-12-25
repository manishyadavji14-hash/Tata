package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livechart.app.data.LivePosition
import com.livechart.app.data.LiveStatus
import com.livechart.app.data.StationDb
import com.livechart.app.data.TimeUtil
import com.livechart.app.data.fullRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/** A halt of the train, for drawing stops on the map. */
data class MapStop(val code: String, val name: String, val lat: Double, val lon: Double, val wtt: Int, val eta: String?, val passed: Boolean, val isDest: Boolean, val platform: String)

/** Kind of train, for the marker colour and the label under its number. */
enum class TrainKind(val short: String, val label: String, val emoji: String) {
    VandeBharat("VB", "Vande Bharat", "🚄"),
    Superfast("SF", "Superfast", "🚅"),
    Express("EXP", "Express", "🚆"),
    Passenger("PASS", "Passenger", "🚃");

    companion object {
        private val sfNames = listOf(" SF", "SUPERFAST", "RAJDHANI", "SHATABDI", "DURONTO", "TEJAS", "HUMSAFAR", "GARIB RATH", "GATIMAAN", "AMRIT BHARAT", "ANTYODAYA")
        private val localNames = listOf("PASS", "MEMU", "DEMU", "EMU ", " EMU", "SUBURBAN", "LOCAL", "SHUTTLE")
        private val localTypes = setOf("PAS", "PASS", "PSGR", "MEMU", "DEMU", "DMU", "EMU", "SUB", "SUBURBAN", "MMTS", "MTRO")
        private val sfTypes = setOf("SUF", "SF", "RAJ", "SHT", "JSH", "DRNT", "DRN", "GBR", "HMS", "TEJ", "VB", "VBT")

        /** From the NTES board's train type when known, else from the name and the number's first digits. */
        fun of(no: String, name: String, type: String?): TrainKind {
            val n = " ${name.uppercase()} "
            val ty = type.orEmpty().trim().uppercase()
            return when {
                "VANDE" in n || ty.startsWith("VB") || "VANDE" in ty -> VandeBharat
                ty in localTypes || localNames.any { it in n } -> Passenger
                ty in sfTypes || "SUPERFAST" in ty || sfNames.any { it in n } -> Superfast
                ty.isNotEmpty() && ty != "XXX" -> Express
                no.length == 5 && no[0] in "34569" -> Passenger
                no.length == 5 && no[0] == '7' -> Passenger
                no.startsWith("12") || no.startsWith("20") || no.startsWith("22") -> Superfast
                else -> Express
            }
        }
    }
}

/** Groups for the map key, where each group can be hidden. The marker colour comes from [kind]. */
enum class MapCategory(val label: String, val kind: TrainKind) {
    VandeBharat("Vande Bharat", TrainKind.VandeBharat),
    Premium("Rajdhani / Shatabdi / Duronto", TrainKind.Superfast),
    Superfast("Superfast", TrainKind.Superfast),
    Express("Express / Mail", TrainKind.Express),
    Budget("Garib Rath / Humsafar / Jan Shatabdi", TrainKind.Superfast),
    Suburban("Suburban / EMU / MEMU", TrainKind.Passenger),
    Passenger("Passenger", TrainKind.Passenger),
    Special("Special trains", TrainKind.Express);

    companion object {
        fun of(t: MapTrain): MapCategory {
            val n = " ${t.name.uppercase()} "
            return when {
                t.kind == TrainKind.VandeBharat -> VandeBharat
                com.livechart.app.data.TrainAlerts.isSpecial(com.livechart.app.data.TrainListItem(t.trainNo, t.name)) -> Special
                listOf("JAN SHATABDI", "JANSHATABDI", "GARIB", "HUMSAFAR", "ANTYODAYA", "AMRIT BHARAT").any { it in n } -> Budget
                listOf("RAJDHANI", "SHATABDI", "DURONTO", "TEJAS", "GATIMAAN").any { it in n } -> Premium
                listOf("EMU", "MEMU", "DEMU", "LOCAL", "SUBURBAN", "MMTS").any { it in n } -> Suburban
                t.kind == TrainKind.Passenger -> Passenger
                t.kind == TrainKind.Superfast -> Superfast
                else -> Express
            }
        }
    }
}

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
    val fetchedAt: Long,
    val stops: List<MapStop> = emptyList(),
    /** Timetable serial of the last reported station; route points up to here are travelled. */
    val lastWtt: Int = 0,
    val destName: String = "",
    val destEta: String? = null,
    val kmLeft: Int? = null,
    val kind: TrainKind = TrainKind.Express,
    /** Placed from a station board only (no live status read yet): about right, not exact. */
    val approx: Boolean = false,
)

data class Viewport(val south: Double, val north: Double, val west: Double, val east: Double, val zoom: Double) {
    fun contains(lat: Double, lon: Double) = lat in south..north && lon in west..east
    /** Slightly larger area so trains just outside the edge are ready when you pan. */
    fun grown(f: Double = 0.25): Viewport {
        val dl = (north - south) * f; val dg = (east - west) * f
        return copy(south = south - dl, north = north + dl, west = west - dg, east = east + dg)
    }
}

/**
 * Finds trains anywhere on the map, without a central "all trains" feed:
 *  1. For the visible area, pick a handful of well-spread stations (major junctions
 *     first) and read their NTES boards to discover which trains are around.
 *  2. Fetch each discovered train's live status (cached 2 minutes).
 *  3. Every 20 s, move trains along from their last report (no network).
 *  4. Every 2 minutes, refresh trains in view and favourites.
 * Everything is cached on the phone, so panning back is instant.
 */
class MapViewModel : ViewModel() {

    private data class Cached(val status: LiveStatus, val at: Long)

    private val statusCache = ConcurrentHashMap<String, Cached>()
    private val boardCache = ConcurrentHashMap<String, Pair<Long, List<Pair<String, String>>>>()
    /** Each train last seen on a station board: the board row, the station and when it was read. */
    private data class Sighting(val bt: com.livechart.app.data.BoardTrain, val station: String, val at: Long)
    private val sightings = ConcurrentHashMap<String, Sighting>()
    private val failed = ConcurrentHashMap<String, Long>()
    /** Train type codes seen on station boards ("SUF", "MEX", "MEMU"…). */
    private val types = ConcurrentHashMap<String, String>()
    private val gate = Semaphore(5)

    var trains by mutableStateOf<List<MapTrain>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var progress by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var viewport by mutableStateOf<Viewport?>(null)
        private set
    var scanned by mutableIntStateOf(0)
        private set
    /** "all", "fav" or "mine". */
    var filter by mutableStateOf("all")
    /** Train groups switched off in the map key. */
    var hidden by mutableStateOf<Set<MapCategory>>(emptySet())
        private set
    /** How many trains of each group are on the map (before hiding), for the map key. */
    var counts by mutableStateOf<Map<MapCategory, Int>>(emptyMap())
        private set
    /** Trains found with the map search: always shown, whatever the filter. */
    private val searched = LinkedHashSet<String>()
    var searching by mutableStateOf<String?>(null)
        private set

    fun toggleCategory(c: MapCategory) { hidden = if (c in hidden) hidden - c else hidden + c; publish() }
    fun showAllCategories(show: Boolean) { hidden = if (show) emptySet() else MapCategory.entries.toSet(); publish() }

    /**
     * Finds a train by number for the map search: from the cache, else its running instance from NTES.
     * Returns it once placed (null if it is not running now).
     */
    suspend fun track(no: String): MapTrain? {
        searching = no
        try {
            searched += no
            fetchAll(listOf(no to null), force = statusCache[no] == null)
            val c = statusCache[no] ?: return null
            publish()
            return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { place(c.status, c.at) }
        } finally {
            searching = null
        }
    }

    /** Detailed route (halts + passing stations) per train, loaded when a train is selected. */
    var routes by mutableStateOf<Map<String, List<com.livechart.app.data.GpsTrack.Point>>>(emptyMap())
        private set

    fun loadRoute(trainNo: String) {
        if (trainNo in routes) return
        val c = statusCache[trainNo] ?: return
        viewModelScope.launch {
            val full = safely { gate.withPermit { Ntes.client.fullRoute(trainNo, c.status.startDate) } }.getOrDefault(emptyMap())
            routes = routes + (trainNo to com.livechart.app.data.GpsTrack.points(c.status, full))
        }
    }

    private var favourites: Set<String> = emptySet()
    private var mine: List<String> = emptyList()
    private var scanJob: Job? = null
    private var ticker: Job? = null

    fun setLists(fav: Set<String>, myTrains: List<String>) {
        val newFav = fav - favourites
        favourites = fav
        mine = myTrains
        if (newFav.isNotEmpty()) viewModelScope.launch { fetchAll(newFav.map { it to null }, force = false) ; publish() }
        publish()
    }

    fun start() {
        if (ticker != null) return
        ticker = viewModelScope.launch {
            var n = 0
            while (isActive) {
                delay(20_000)
                n++
                publish() // move trains by time
                // Every 2 minutes, in the scan job: a refresh and a scan for a new view never run at the same time.
                if (n % 6 == 0 && !touching && scanJob?.isActive != true) { scanJob = viewModelScope.launch { refreshVisible() } }
            }
        }
        // Favourites and my trains are always tracked.
        viewModelScope.launch { fetchAll((favourites + mine + searched).map { it to null }, force = false); publish() }
    }

    fun stop() { ticker?.cancel(); ticker = null }

    /**
     * True while a finger is on the map. Nothing is loaded or redrawn then, so pinch-zoom and panning stay smooth;
     * trains load 2 seconds after the fingers lift and the map stops moving.
     */
    var touching = false
        private set
    private var pendingPublish = false
    private var lastScanned: Viewport? = null
    private var publishJob: Job? = null

    fun onTouch(down: Boolean) {
        if (touching == down) return
        touching = down
        if (down) {
            scanJob?.cancel()
            return
        }
        if (pendingPublish) publish()
        val v = viewport ?: return
        if (v != lastScanned) scheduleScan(SETTLE_MS)
    }

    /** Called whenever the map moves or zooms (many times per second while it moves). Cheap on purpose. */
    fun onViewport(v: Viewport, first: Boolean = false) {
        viewport = v
        scanJob?.cancel()
        if (touching) return
        // A fling keeps moving the map after the fingers lift: wait until it has been still for a while.
        scheduleScan(if (first) 300L else SETTLE_MS)
    }

    private fun scheduleScan(waitMs: Long) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            delay(waitMs)
            val v = viewport ?: return@launch
            if (!touching) scan(v)
        }
    }

    fun refreshNow() {
        viewport?.let { v ->
            boardCache.clear()
            scanJob?.cancel()
            scanJob = viewModelScope.launch { scan(v, force = true) }
        }
    }

    private suspend fun refreshVisible() {
        val v = viewport?.grown() ?: return
        val visible = statusCache.values.mapNotNull { c -> place(c.status, c.at)?.takeIf { v.contains(it.lat, it.lon) }?.let { c.status.trainNo to c.status.startDate } }
        fetchAll(visible + (favourites + mine + searched).map { it to null }, force = true)
        publish()
        scan(viewport ?: return)
    }

    private suspend fun scan(v: Viewport, force: Boolean = false) {
        loading = true
        error = null
        try {
            val stations = pickStations(v)
            progress = "Checking ${stations.size} stations in view…"
            val found = LinkedHashMap<String, String>()
            var i = 0
            for (st in stations) {
                val list = board(st.code)
                list.forEach { (no, sd) -> found.putIfAbsent(no, sd) }
                i++
                progress = "Checked $i/${stations.size} stations · ${found.size} trains found"
            }
            // Fetch trains not yet cached (or stale), favourites first; cap per scan.
            val cap = if (v.zoom >= 9) 70 else 45
            val todo = found.entries.map { it.key to it.value }
                .sortedBy { if (it.first in favourites) 0 else 1 }
                .take(cap)
            fetchAll(todo, force)
            scanned = found.size
            // Marked only when finished: a scan cut short by a new touch is redone when the fingers lift.
            lastScanned = v
            publish()
            if (statusCache.isEmpty() && sightings.isEmpty()) error = if (v.zoom < 6) "Zoom in on a region to load the trains there." else "No running trains found here yet. Try zooming or Refresh."
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { e.rethrowIfCancelled();
            error = e.message
        } finally {
            loading = false
            progress = ""
        }
    }

    /** Spread stations over a 3x3 grid of the view; junctions and big stations win. */
    internal fun pickStations(v: Viewport): List<StationDb.Info> {
        val inView = StationDb.inBox(v.south, v.north, v.west, v.east).filterNot { StationDb.isCabin(it) }
        if (inView.isEmpty()) return emptyList()
        fun score(s: StationDb.Info): Int {
            val n = s.name.lowercase()
            var sc = 0
            if (s.code in MAJOR) sc += 100
            if (n.endsWith(" jn") || n.contains("junction") || n.contains(" jn ")) sc += 30
            if (n.contains("central") || n.contains("terminal") || n.contains("cantt")) sc += 15
            if (s.code.length <= 3) sc += 5
            return sc
        }
        val grid = when { v.zoom >= 10 -> 4; v.zoom >= 7 -> 5; else -> 8 }
        val perCell = if (v.zoom >= 9) 2 else 1
        val dLat = (v.north - v.south) / grid
        val dLon = (v.east - v.west) / grid
        val picked = ArrayList<StationDb.Info>()
        for (r in 0 until grid) for (c in 0 until grid) {
            val cell = inView.filter {
                it.lat!! >= v.south + r * dLat && it.lat < v.south + (r + 1) * dLat &&
                    it.lon!! >= v.west + c * dLon && it.lon < v.west + (c + 1) * dLon
            }
            picked += cell.sortedByDescending { score(it) }.take(perCell)
        }
        // At country/state zoom only real hubs are worth asking.
        val filtered = if (v.zoom < 7) picked.filter { score(it) >= 30 } else picked
        // Each board lists every train due in the next 2 hours, so more boards = many more trains on the map.
        return filtered.sortedByDescending { score(it) }.take(if (v.zoom >= 9) 14 else if (v.zoom >= 7) 20 else 30)
    }

    private suspend fun board(code: String): List<Pair<String, String>> {
        boardCache[code]?.let { (t, l) -> if (System.currentTimeMillis() - t < 5 * 60_000) return l }
        val now = System.currentTimeMillis()
        val list = safely {
            gate.withPermit { Ntes.client.trainsAtStation(code, 2, null).second }
                .onEach { bt -> (bt.type.ifBlank { bt.typeDesc }).takeIf { it.isNotBlank() }?.let { types[bt.number] = it } }
                .filterNot { it.cancelled }
                .onEach { bt ->
                    // The board closest in time to the train's passing places it best.
                    val old = sightings[bt.number]
                    if (old == null || now - old.at > 10 * 60_000 || boardGap(bt) < boardGap(old.bt)) sightings[bt.number] = Sighting(bt, code, now)
                }
                .filter { it.startDate.isNotEmpty() }
                .map { it.number to it.startDate }
        }.getOrDefault(emptyList())
        boardCache[code] = System.currentTimeMillis() to list
        return list
    }

    private suspend fun fetchAll(items: List<Pair<String, String?>>, force: Boolean) {
        val now = System.currentTimeMillis()
        val todo = items.distinctBy { it.first }.filter { (no, _) ->
            val c = statusCache[no]
            val f = failed[no]
            (force || c == null || now - c.at > 2 * 60_000) && (f == null || now - f > 10 * 60_000)
        }
        if (todo.isEmpty()) return
        var done = 0
        kotlinx.coroutines.coroutineScope {
            todo.map { (no, sd) ->
                launch {
                    gate.withPermit {
                        val ok = safely {
                            val start = sd ?: Ntes.client.instances(no).second.firstOrNull { it.status == 1 }?.startDate
                            if (start == null) null else Ntes.client.liveStatus(no, start)
                        }.getOrNull()
                        if (ok != null) statusCache[no] = Cached(ok, System.currentTimeMillis()) else failed[no] = System.currentTimeMillis()
                        done++
                        if (todo.size > 3) progress = "Locating trains $done/${todo.size}"
                        if (done % 8 == 0) publish()
                    }
                }
            }
        }
    }

    /** Rebuild markers from the cache (also moves trains along by time). Waits while the map is being touched. */
    private fun publish() {
        if (touching) { pendingPublish = true; return }
        pendingPublish = false
        val f = filter
        val fav = favourites
        val my = mine
        val sr = sameRoute
        val dir = routeDir
        publishJob?.cancel()
        publishJob = viewModelScope.launch {
            // Placing every train is real work; keep it off the main thread.
            val all = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val exact = statusCache.values.mapNotNull { c -> place(c.status, c.at)?.let { m -> m.copy(kind = TrainKind.of(m.trainNo, m.name, types[m.trainNo])) } }
                val have = exact.map { it.trainNo }.toSet()
                val now = System.currentTimeMillis()
                exact + sightings.values.filter { it.bt.number !in have && now - it.at < 20 * 60_000 }.mapNotNull { placeFromBoard(it.bt, it.station, it.at) }
            }
            if (touching) { pendingPublish = true; return@launch }
            val cats = all.associateWith { MapCategory.of(it) }
            counts = cats.values.groupingBy { it }.eachCount()
            val hide = hidden
            val chosen = when (f) {
                "fav" -> all.filter { it.trainNo in fav }
                "mine" -> all.filter { it.trainNo in my || it.trainNo in fav }
                "route" -> if (sr == null) all else all.filter { tr ->
                    when (dir) {
                        "onward" -> tr.trainNo in sr.onward
                        "backward" -> tr.trainNo in sr.backward
                        else -> tr.trainNo in sr.onward || tr.trainNo in sr.backward
                    }
                }
                else -> all
            }
            // Hidden groups go away; a train found with the search always stays.
            trains = chosen.filter { cats[it] !in hide || it.trainNo in searched } +
                all.filter { it.trainNo in searched && it !in chosen }
        }
    }

    fun applyFilter(f: String) {
        if (f != "route") { routeJob?.cancel(); sameRoute = null }
        filter = f
        publish()
    }

    // ---------------------------------------------------------------- trains on the same route

    /** Trains sharing a train's route: onward = same direction, backward = the other way. */
    data class SameRoute(val trainNo: String, val name: String, val onward: Set<String>, val backward: Set<String>, val loading: Boolean)

    var sameRoute by mutableStateOf<SameRoute?>(null)
        private set
    /** "both", "onward" or "backward". */
    var routeDir by mutableStateOf("both")
        private set
    private var routeJob: Job? = null

    /**
     * Finds trains running on the selected train's route. Its big stations (first, last and up to three
     * junctions in between) are paired up; NTES "trains between" for each pair, both ways, gives the
     * onward and backward trains, and their live positions are then loaded.
     */
    fun showSameRoute(trainNo: String) {
        val c = statusCache[trainNo] ?: return
        val codes = c.status.stops.map { it.code }
        if (codes.size < 2) return
        val keys = routeStations(codes)
        val name = StationDb.titleCase(c.status.trainName)
        sameRoute = SameRoute(trainNo, name, setOf(trainNo), emptySet(), loading = true)
        routeDir = "both"
        filter = "route"
        publish()
        routeJob?.cancel()
        routeJob = viewModelScope.launch {
            val onward = LinkedHashSet<String>().apply { add(trainNo) }
            val backward = LinkedHashSet<String>()
            kotlinx.coroutines.coroutineScope {
                keys.zipWithNext().forEach { (a, b) ->
                    launch { safely { gate.withPermit { Ntes.client.trainsBetween(a, b) } }.getOrNull()?.forEach { onward += it.number } }
                    launch { safely { gate.withPermit { Ntes.client.trainsBetween(b, a) } }.getOrNull()?.forEach { backward += it.number } }
                }
            }
            backward.removeAll(onward)
            sameRoute = SameRoute(trainNo, name, onward.toSet(), backward.toSet(), loading = true)
            publish()
            fetchAll((onward + backward).take(70).map { it to null }, force = false)
            sameRoute = sameRoute?.copy(loading = false)
            publish()
        }
    }

    fun setRouteDirection(d: String) { routeDir = d; publish() }

    fun clearSameRoute() = applyFilter("all")

    companion object {
        /** How long the map must be still (fingers up) before trains in the new area are loaded. */
        const val SETTLE_MS = 2000L

        /** First and last station plus up to three well-spread junctions in between, in route order. */
        fun routeStations(codes: List<String>): List<String> {
            if (codes.size <= 2) return codes
            val inner = (1 until codes.lastIndex).filter { i ->
                codes[i] in StationDb.MAJOR || StationDb.get(codes[i])?.name?.let { n -> n.endsWith(" Jn", true) || n.contains(" Jn ", true) } == true
            }
            val chosen = if (inner.size <= 3) inner else (1..3).map { k -> inner[(inner.size * k / 4).coerceIn(0, inner.lastIndex)] }
            return (listOf(0) + chosen + codes.lastIndex).distinct().sorted().map { codes[it] }.distinct()
        }

        /** Big junctions and terminals used when the map is zoomed out. */
        val MAJOR get() = StationDb.MAJOR

        /** Latitude/longitude of a train from its last NTES report, moved along by time. */
        /** Minutes between now and the train's time at the board's station (smaller = better placed). */
        private fun boardGap(bt: com.livechart.app.data.BoardTrain): Long {
            val it = com.livechart.app.data.BoardTiming.item(bt, TimeUtil.nowIst())
            val t = (if (bt.arrived) it.expectedDepartureAt else it.expectedAt) ?: it.scheduledAt ?: return 999
            return kotlin.math.abs(java.time.Duration.between(TimeUtil.nowIst(), t).toMinutes())
        }

        /**
         * Where a train seen on a station board is now, roughly: at the station while it stands there; before it, on the
         * way from its source, by the minutes still to go; after it, towards its destination, by the minutes since it
         * left (at about 55 km/h, at most 120 km). Straight-line, so it is marked as approximate.
         */
        internal fun placeFromBoard(bt: com.livechart.app.data.BoardTrain, station: String, seenAt: Long): MapTrain? {
            val here = StationDb.latLon(station) ?: return null
            val now = TimeUtil.nowIst()
            val item = com.livechart.app.data.BoardTiming.item(bt, now)
            val arr = item.expectedAt ?: item.scheduledAt
            val dep = item.expectedDepartureAt ?: arr
            fun towards(target: String, km: Double): Pair<Double, Double> {
                val t = StationDb.latLon(target) ?: return here
                val total = StationDb.km(here, t).coerceAtLeast(1.0)
                val f = (km / total).coerceIn(0.0, 1.0)
                return (here.first + (t.first - here.first) * f) to (here.second + (t.second - here.second) * f)
            }
            val minsToArr = arr?.let { java.time.Duration.between(now, it).toMinutes() }
            val minsSinceDep = dep?.let { java.time.Duration.between(it, now).toMinutes() }
            val name = StationDb.name(station)?.let { StationDb.titleCase(it) } ?: station
            val (pos, headline, atStation) = when {
                bt.departed || (minsSinceDep != null && minsSinceDep > 2 && bt.arrived) ->
                    Triple(towards(bt.destination, ((minsSinceDep ?: 0) * 55.0 / 60).coerceIn(0.0, 120.0)), "Left $name", false)
                bt.arrived || (minsToArr != null && minsToArr <= 0 && (minsSinceDep ?: 0) <= 2) -> Triple(here, "At $name", true)
                minsToArr != null -> Triple(towards(bt.source, (minsToArr * 55.0 / 60).coerceIn(0.0, 120.0)), "Arriving $name in $minsToArr min", false)
                else -> return null
            }
            if (bt.source == station && !bt.departed && (minsToArr ?: 0) > 0) return null // not started yet
            return MapTrain(
                trainNo = bt.number, name = bt.name, startDate = bt.startDate, lat = pos.first, lon = pos.second, delayMin = item.delayMin,
                headline = headline, nextName = if (!bt.arrived) "$name ($station)" else null,
                nextEta = arr?.takeIf { !bt.arrived }?.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH)),
                reportAgeMin = (System.currentTimeMillis() - seenAt) / 60_000, estimated = true, atStation = atStation,
                route = emptyList(), passedCount = 0, fetchedAt = seenAt,
                destName = StationDb.name(bt.destination)?.let { StationDb.titleCase(it) } ?: bt.destinationName,
                kind = TrainKind.of(bt.number, bt.name, bt.type.ifBlank { bt.typeDesc }), approx = true,
            )
        }

        fun place(s: LiveStatus, fetchedAt: Long = System.currentTimeMillis()): MapTrain? {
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
                    val f = run {
                        val at = est.reportAt; val eta = est.nextEta
                        val total = if (at != null && eta != null) Duration.between(at, eta).seconds else 0L
                        // Less than a second apart would divide by zero and put the train at NaN (off the map).
                        if (at != null && total > 0) {
                            (Duration.between(at, TimeUtil.nowIst()).seconds.toFloat() / total).takeIf { !it.isNaN() }?.coerceIn(0f, 0.97f) ?: 0.1f
                        } else if (reported == null) p.fraction.takeIf { !it.isNaN() } ?: 0f else 0.1f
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
                fetchedAt = fetchedAt,
                stops = s.stops.mapIndexedNotNull { i, st ->
                    StationDb.latLon(st.code)?.let { ll ->
                        val eta = if (i == 0) null else LivePosition.expectedArrival(s, st).first?.let { TimeUtil.hhmmTo12h(it.toLocalTime().toString().take(5)) }
                        MapStop(st.code, StationDb.name(st.code) ?: StationDb.titleCase(st.name), ll.first, ll.second, st.wttSr, eta, i <= p.anchorIdx, i == s.stops.lastIndex, st.platform)
                    }
                },
                lastWtt = if (p.atStation) s.stops[p.anchorIdx].wttSr else maxOf(s.lastStationSr, s.stops[p.anchorIdx].wttSr),
                destName = StationDb.name(s.stops.last().code) ?: StationDb.titleCase(s.stops.last().name),
                destEta = LivePosition.expectedArrival(s, s.stops.last()).first?.let { TimeUtil.hhmmTo12h(it.toLocalTime().toString().take(5)) },
                kmLeft = if (s.totalKm > 0 && s.coveredKm > 0) (s.totalKm - s.coveredKm).coerceAtLeast(0) else null,
            )
        }
    }
}
