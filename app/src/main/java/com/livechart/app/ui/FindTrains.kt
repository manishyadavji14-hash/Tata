package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.app.Application
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livechart.app.data.BetweenTrain
import com.livechart.app.data.BoardItem
import com.livechart.app.data.BoardState
import com.livechart.app.data.BoardTiming
import com.livechart.app.data.ChartWindow
import com.livechart.app.data.FareInfo
import com.livechart.app.data.IrcTrain
import com.livechart.app.data.IrctcClient
import com.livechart.app.data.NtesClient
import com.livechart.app.data.RecentSearch
import com.livechart.app.data.Schedule
import com.livechart.app.data.StationDb
import com.livechart.app.data.TimeUtil
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One train in the search results. */
data class FoundTrain(
    val number: String,
    val name: String,
    /** This train's boarding and destination codes (normally the searched pair). */
    val from: String,
    val to: String,
    val dep: String,
    val arr: String,
    val durationMin: Int?,
    /** Monday..Sunday from IRCTC's search or NTES; used until the train's route has loaded. */
    val runsHint: List<Boolean>?,
    val classes: List<String>,
)

/** Trains from one boarding station: the searched one, or a station nearby in the same city. */
data class TrainGroup(val from: String, val fromName: String, val to: String, val toName: String, val trains: List<FoundTrain>, val km: Double? = null)

enum class TrainSort(val label: String, val short: String) {
    Departure("Departure time", "Departure"), Duration("Duration", "Duration"), Arrival("Arrival time", "Arrival"),
}

enum class FindError { Offline, NoDirect }

/** IRCTC class codes. Unreserved (GN) is left out because its fare is not sold online. */
val CLASS_OPTIONS = listOf(
    "SL" to "Sleeper", "3A" to "AC 3-Tier", "3E" to "AC 3-Tier Economy", "2A" to "AC 2-Tier", "1A" to "First Class AC",
    "CC" to "AC Chair Car", "EC" to "Executive Chair Car", "EA" to "Executive Anubhuti", "VS" to "Vistadome (Non-AC)", "EV" to "Vistadome",
    "2S" to "Second Sitting", "FC" to "First Class",
)

/** Fills "{0}", "{1}"… in a translated text, so Hindi can put the words in its own order. */
internal fun String.withArgs(vararg a: String): String = a.foldIndexed(this) { i, s, v -> s.replace("{$i}", v) }

private fun today(): LocalDate = TimeUtil.nowIst().toLocalDate()

/** "22:45" -> minutes after midnight. */
private fun tod(s: String?): Int? = Regex("""(\d{1,2}):(\d{2})""").find(s.orEmpty())?.let { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }

/** Pure helpers for the train search (kept apart so they can be unit-tested). */
internal object TrainSearchLogic {
    /** "03:55", "3:55 hrs" or "03H 55M" -> minutes. */
    fun travelMinutes(d: String?): Int? {
        val s = d?.trim().orEmpty()
        Regex("""^(\d{1,3}):(\d{2})""").find(s)?.let { return it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }
        Regex("""(\d+)\s*[Hh]\D*?(\d+)\s*[Mm]""").find(s)?.let { return it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }
        return null
    }

    /** NTES "Daily" or "Mon,Wed,Fri" -> Monday..Sunday. */
    fun daysOf(s: String?): List<Boolean>? {
        val t = s?.trim()?.uppercase().orEmpty()
        if (t.isEmpty()) return null
        if ("DAILY" in t) return List(7) { true }
        return listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN").map { it in t }.takeIf { r -> r.any { it } }
    }

    /**
     * Routes list running days at the first station (Monday..Sunday). A train that reaches the boarding
     * station on day 2 calls there one weekday later, so the days are shifted by (day - 1).
     */
    fun shiftRuns(src: List<Boolean>, boardDay: Int): List<Boolean>? {
        if (src.size != 7 || src.none { it }) return null
        val shift = (boardDay - 1).coerceAtLeast(0) % 7
        return List(7) { d -> src[(d - shift + 7) % 7] }
    }

    private val junk = Regex("""\b(goods|cabin|cab|panel|outer|holding|yard|siding|halt|coaching|marshal|sorting|block|link)\b""", RegexOption.IGNORE_CASE)
    private val bigName = Regex("""\b(jn|junction|central|cantt|terminal|terminus|city)\b""", RegexOption.IGNORE_CASE)

    /** Up to five passenger stations within 10 km of `code`: big ones first, then the nearest. */
    fun nearby(code: String): List<Pair<StationDb.Info, Double>> {
        val here = StationDb.latLon(code) ?: return emptyList()
        val selfName = StationDb.name(code)?.lowercase()
        return StationDb.inBox(here.first - 0.1, here.first + 0.1, here.second - 0.12, here.second + 0.12)
            .asSequence()
            .filter { it.code != code && !StationDb.isCabin(it) && !junk.containsMatchIn(it.name) && it.name.lowercase() != selfName }
            .mapNotNull { i -> StationDb.latLon(i.code)?.let { ll -> i to StationDb.km(here, ll) } }
            .filter { it.second <= 10.0 }
            .sortedWith(compareBy({ if (it.first.code in MapViewModel.MAJOR || bigName.containsMatchIn(it.first.name)) 0 else 1 }, { it.second }))
            .distinctBy { it.first.name.lowercase() }
            .take(5)
            .toList()
    }
}

class FindTrainsViewModel(app: Application) : AndroidViewModel(app) {
    private val irctc = IrctcClient(app)

    var groups by mutableStateOf<List<TrainGroup>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<FindError?>(null)
        private set
    /** Boarding date; null = all dates. */
    var date by mutableStateOf<LocalDate?>(null)
        private set
    /** Class whose fare is shown; null = fares hidden. */
    var cls by mutableStateOf<String?>(null)
        private set
    var sort by mutableStateOf(TrainSort.Departure)
    /** "station|train" -> what that station's live board says now. */
    var live by mutableStateOf<Map<String, BoardItem>>(emptyMap())
        private set
    var schedules by mutableStateOf<Map<String, Schedule>>(emptyMap())
        private set
    /** Fare per train/class/date; a null value means it is still loading. */
    var fares by mutableStateOf<Map<String, FareInfo?>>(emptyMap())
        private set
    /** Kept here so the list stays where it was after looking at a train's live status. */
    var listState by mutableStateOf(LazyListState())
        private set

    var queryFrom = ""
        private set
    var queryTo = ""
        private set
    private var fromName = ""
    private var toName = ""
    private var key = ""
    private var job: Job? = null
    private var generation = 0
    private val scheduleAsked = HashSet<String>()
    private val liveAsked = HashSet<String>()
    private val scheduleGate = Semaphore(4)
    private val fareGate = Semaphore(2)
    private var scheduleFailures = 0
    private var fareFailures = 0
    /** Answers per boarding station, in display order (searched station first). */
    private var raw = LinkedHashMap<String, Raw>()
    /** Date IRCTC's search was last asked for. */
    private var ircDate: LocalDate? = null

    fun open(from: String, fromName: String, to: String, toName: String, startDate: LocalDate?) {
        val k = "$from|$to|$startDate"
        if (k == key && (loading || groups.isNotEmpty())) return
        if (k != key) listState = LazyListState()
        key = k
        queryFrom = from; this.fromName = fromName; queryTo = to; this.toName = toName
        date = startDate
        reload()
    }

    fun reload() {
        job?.cancel()
        val gen = ++generation
        live = emptyMap(); liveAsked.clear()
        fares = emptyMap(); fareFailures = 0; scheduleFailures = 0
        job = viewModelScope.launch {
            loading = true
            error = null
            try { load(gen) } finally { if (gen == generation) loading = false }
        }
    }

    fun pickDate(d: LocalDate?) {
        date = d
        ensureLive()
        // IRCTC's search may list only the trains that run on the asked date: ask for the new date and add what is new.
        val day = d ?: today()
        if (day == ircDate || raw.isEmpty()) return
        ircDate = day
        val gen = generation
        raw.forEach { (code, r) ->
            viewModelScope.launch {
                safely { irctc.trainsBetween(code, queryTo, day) }.onSuccess { list ->
                    if (gen != generation) return@onSuccess
                    r.irc = (r.irc.orEmpty().associateBy { it.number } + list.associateBy { it.number }).values.toList()
                    publish(gen)
                }
            }
        }
    }

    fun pickClass(c: String?) {
        cls = c
        fareFailures = 0
    }

    /** What one boarding station's sources have said so far. */
    private class Raw(val name: String, val km: Double?) {
        var ntes: List<BetweenTrain>? = null
        var irc: List<IrcTrain>? = null
        fun numbers(): Set<String> = (ntes.orEmpty().map { it.number } + irc.orEmpty().map { it.number }).toSet()
    }

    private fun publish(gen: Int) {
        if (gen != generation) return
        groups = build(raw)
        ensureSchedules()
        ensureLive()
    }

    /**
     * NTES gives the complete list and IRCTC's search adds classes and running days. Both are asked at once
     * and the list is shown as soon as either answers, so a slow IRCTC never holds the screen back.
     */
    private suspend fun load(gen: Int) = coroutineScope {
        val from = queryFrom
        val to = queryTo
        val day = date ?: today()
        ircDate = day
        val main = Raw(fromName, null)
        raw = LinkedHashMap<String, Raw>().also { it[from] = main }
        val ntesJob = async { safely { Ntes.client.trainsBetween(from, to) }.onSuccess { main.ntes = it; publish(gen) } }
        val ircJob = async { safely { irctc.trainsBetween(from, to, day) }.onSuccess { main.irc = it; publish(gen) } }
        launch {
            val n = ntesJob.await()
            val i = ircJob.await()
            if (gen != generation) return@launch
            error = when {
                n.isFailure && i.isFailure -> FindError.Offline
                main.numbers().isEmpty() -> FindError.NoDirect
                else -> null
            }
        }
        // Stations nearby in the same city (Govindpuri for Kanpur). NTES says which of them add trains;
        // IRCTC is asked only for those.
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { StationDb.init(getApplication()) }
        val answers = TrainSearchLogic.nearby(from).map { (info, km) -> Triple(info, km, async { safely { Ntes.client.trainsBetween(info.code, to) }.getOrNull() }) }
        ntesJob.await()
        var added = 0
        for ((info, km, answer) in answers) {
            if (added >= 3) { answer.cancel(); continue }
            val list = answer.await() ?: continue
            val claimed = raw.values.flatMap { it.numbers() }.toSet()
            if (list.none { it.number !in claimed }) continue
            val r = Raw(info.name, km).also { it.ntes = list }
            raw[info.code] = r
            added++
            publish(gen)
            launch { safely { irctc.trainsBetween(info.code, to, day) }.onSuccess { r.irc = it; publish(gen) } }
        }
    }

    /** Groups in order, each train listed once (under the first station that has it). */
    private fun build(raw: Map<String, Raw>): List<TrainGroup> {
        val seen = HashSet<String>()
        return raw.mapNotNull { (code, r) ->
            val irc = r.irc.orEmpty().associateBy { it.number }
            val ntes = r.ntes.orEmpty().associateBy { it.number }
            val trains = (irc.keys + ntes.keys).filter { seen.add(it) }.map { merge(it, irc[it], ntes[it], code) }
            if (trains.isEmpty()) null else TrainGroup(code, r.name, queryTo, toName, trains, r.km)
        }
    }

    private fun code(s: String?): String? = s?.trim()?.uppercase()?.takeIf { it.matches(Regex("[A-Z]{1,6}")) }

    private fun merge(no: String, i: IrcTrain?, n: BetweenTrain?, from: String) = FoundTrain(
        number = no,
        name = (i?.name?.ifBlank { null } ?: n?.name?.ifBlank { null } ?: no).toTitleCase(),
        from = code(i?.from) ?: code(n?.from) ?: from,
        to = code(i?.to) ?: code(n?.to) ?: queryTo,
        dep = TimeUtil.hhmm(i?.dep?.ifBlank { null } ?: n?.dep.orEmpty()),
        arr = TimeUtil.hhmm(i?.arr?.ifBlank { null } ?: n?.arr.orEmpty()),
        durationMin = TrainSearchLogic.travelMinutes(i?.duration) ?: TrainSearchLogic.travelMinutes(n?.duration),
        runsHint = i?.runs?.takeIf { r -> r.size == 7 && r.any { it } } ?: TrainSearchLogic.daysOf(n?.days),
        classes = i?.classes?.takeIf { it.isNotEmpty() }
            ?: n?.classes.orEmpty().split(',', ' ', '/').map { it.trim().uppercase() }.filter { it.isNotEmpty() },
    )

    /** Routes (cached on the phone for 3 days) give exact running days at the boarding station, the day count and chart times. */
    private fun ensureSchedules() {
        if (scheduleFailures >= 3) return
        groups.forEach { g ->
            g.trains.forEach { tr ->
                if (tr.number in schedules || !scheduleAsked.add(tr.number)) return@forEach
                viewModelScope.launch {
                    val sc = scheduleGate.withPermit { if (scheduleFailures >= 3) null else safely { irctc.schedule(tr.number) }.getOrNull() }
                    if (sc != null) {
                        scheduleFailures = 0
                        schedules = schedules + (tr.number to sc)
                    } else {
                        scheduleAsked.remove(tr.number)
                        scheduleFailures++
                    }
                }
            }
        }
    }

    fun showsLive(): Boolean = date == null || date == today()

    /** One NTES station-board call per boarding station gives "Left CNB at…" and platform hints. */
    private fun ensureLive() {
        if (!showsLive()) return
        groups.forEach { g ->
            if (!liveAsked.add(g.from)) return@forEach
            val gen = generation
            viewModelScope.launch {
                val board = safely { Ntes.client.trainsAtStation(g.from, 8, null).second }.getOrNull()
                if (gen != generation) return@launch
                if (board == null) { liveAsked.remove(g.from); return@launch }
                val now = TimeUtil.nowIst()
                val rank = mapOf(BoardState.AtPlatform to 0, BoardState.Upcoming to 1, BoardState.Departed to 2, BoardState.Cancelled to 3)
                // A late train can be on the board twice (yesterday's and today's run): keep the one that matters now.
                val best = board.map { BoardTiming.item(it, now) }.groupBy { it.train.number }
                    .mapValues { (_, items) -> items.minBy { rank[it.state] ?: 9 } }
                live = live + best.entries.associate { (no, item) -> "${g.from}|$no" to item }
            }
        }
    }

    private fun boardStop(t: FoundTrain) = schedules[t.number]?.stations?.firstOrNull { it.code == t.from }

    /** Monday..Sunday at the train's boarding station. */
    fun runs(t: FoundTrain): List<Boolean>? {
        val sc = schedules[t.number]
        val src = sc?.runsOn
        val stop = boardStop(t)
        if (src != null && stop != null) TrainSearchLogic.shiftRuns(src, stop.day)?.let { return it }
        return t.runsHint
    }

    fun runsOn(t: FoundTrain, d: LocalDate): Boolean? = runs(t)?.getOrNull(d.dayOfWeek.value - 1)

    fun duration(t: FoundTrain): Int? {
        t.durationMin?.let { return it }
        val sc = schedules[t.number] ?: return null
        val a = sc.stations.firstOrNull { it.code == t.from } ?: return null
        val b = sc.stations.firstOrNull { it.code == t.to } ?: return null
        val dep = tod(a.departure) ?: return null
        val arr = tod(b.arrival) ?: return null
        return ((b.day - a.day) * 1440 + arr - dep).takeIf { it > 0 }
    }

    /** Days between departure and arrival (0 = same day). */
    fun arrivalDayOffset(t: FoundTrain): Int {
        val dep = tod(t.dep) ?: return 0
        val dur = duration(t) ?: return 0
        return (dep + dur) / 1440
    }

    /** Chart state for the chosen day (today for all dates); null when unknown or not useful. */
    fun chart(t: FoundTrain): ChartWindow.Window? {
        val sc = schedules[t.number] ?: return null
        val idx = sc.stations.indexOfFirst { it.code == t.from }.takeIf { it >= 0 } ?: return null
        val d = date ?: today()
        if (runsOn(t, d) == false) return null
        return ChartWindow.of(sc, idx, d)
    }

    fun liveFor(g: TrainGroup, t: FoundTrain): BoardItem? = if (showsLive()) live["${g.from}|${t.number}"] else null

    /** NTES start date (dd-MMM-yyyy) of the run the user is looking at, or null to let the live screen choose. */
    fun liveStart(g: TrainGroup, t: FoundTrain): String? {
        liveFor(g, t)?.train?.startDate?.takeIf { it.isNotBlank() }?.let { return it }
        val d = date ?: return null
        val day = boardStop(t)?.day ?: return null
        return NtesClient.date(d.minusDays((day - 1).toLong().coerceAtLeast(0)))
    }

    fun sorted(list: List<FoundTrain>): List<FoundTrain> = when (sort) {
        TrainSort.Departure -> list.sortedBy { tod(it.dep) ?: Int.MAX_VALUE }
        TrainSort.Duration -> list.sortedBy { duration(it) ?: Int.MAX_VALUE }
        TrainSort.Arrival -> list.sortedBy { tod(it.arr) ?: Int.MAX_VALUE }
    }

    fun fareKey(t: FoundTrain): String? = cls?.let { "${t.number}|${t.from}|${t.to}|$it|${date ?: today()}" }

    /** Fetches the chosen class's fare when a row comes on screen. */
    fun needFare(t: FoundTrain) {
        val c = cls ?: return
        if (t.classes.isNotEmpty() && c !in t.classes) return
        val d = date ?: today()
        if (runsOn(t, d) == false) return
        val k = fareKey(t) ?: return
        if (k in fares) return
        if (fareFailures >= 3) { fares = fares + (k to FareInfo("", "", "")); return }
        fares = fares + (k to null)
        viewModelScope.launch {
            val f = fareGate.withPermit {
                if (fareFailures >= 3) null else safely { irctc.fare(t.number, d, t.from, t.to, c) }.getOrNull()
            }
            if (f == null) fareFailures++ else fareFailures = 0
            fares = fares + (k to (f ?: FareInfo("", "", "")))
        }
    }
}

// ------------------------------------------------------------------ screen

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FindTrainsScreen(nav: MainViewModel, route: Route.Between) {
    val vm: FindTrainsViewModel = viewModel(key = "find-${route.from}-${route.to}")
    LaunchedEffect(route) {
        vm.open(route.from, route.fromName, route.to, route.toName, route.date?.let { safely { LocalDate.parse(it) }.getOrNull() })
        // These two stations become the user's journey, so Home and the seat screens start with them.
        nav.setJourney(route.from to (StationDb.name(route.from) ?: route.fromName).toTitleCase(), route.to to (StationDb.name(route.to) ?: route.toName).toTitleCase())
    }
    val ctx = LocalContext.current
    var dateDialog by remember { mutableStateOf(false) }
    var classDialog by remember { mutableStateOf(false) }
    var sortDialog by remember { mutableStateOf(false) }
    var calendar by remember { mutableStateOf(false) }
    val showOff = remember { mutableStateMapOf<String, Boolean>() }
    val today = today()
    val dayFmt = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)
    val picked = vm.date
    val dateLabel = if (picked == null) t("All Dates") else dayLabel(picked)
    val classLabel = vm.cls?.let { c -> "$c · " + t(CLASS_OPTIONS.firstOrNull { it.first == c }?.second ?: c) } ?: t("Fare class")
    val shareHead = t("Trains")

    Scaffold(
        topBar = {
            BlueTopBar(t("Search results"), { nav.back() }) {
                IconButton(onClick = {
                    val lines = vm.groups.flatMap { g -> vm.sorted(g.trains) }.take(40).joinToString("\n") {
                        "${it.number} ${it.name} · ${TimeUtil.hhmmTo12h(it.dep)} → ${TimeUtil.hhmmTo12h(it.arr)}"
                    }
                    shareText(ctx, "$shareHead ${route.from} → ${route.to} ($dateLabel)\n$lines\n— Livechart")
                }) { Icon(Icons.Default.Share, t("Share")) }
                // The same search in the other direction, replacing this one.
                IconButton(onClick = { nav.replaceTop(Route.Between(route.to, route.toName, route.from, route.fromName, vm.date?.toString())) }) {
                    Icon(Icons.Default.SwapHoriz, t("Swap"))
                }
                IconButton(onClick = { vm.reload() }) { Icon(Icons.Default.Refresh, t("Refresh")) }
            }
        },
        bottomBar = {
            Surface(
                onClick = { nav.open(Route.SeatsAll(route.from, route.fromName, route.to, route.toName, autoCheck = true, date = (vm.date ?: today).toString())) },
                color = MaterialTheme.colorScheme.inverseSurface,
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AirlineSeatReclineNormal, null, tint = MaterialTheme.colorScheme.inverseOnSurface)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t("Find vacant seats on these trains"), color = MaterialTheme.colorScheme.inverseOnSurface, fontWeight = FontWeight.Bold)
                        Text(t("Only trains whose chart is out"), color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.inverseOnSurface)
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterDrop(Icons.Default.CalendarMonth, dateLabel, Modifier.weight(1f)) { dateDialog = true }
                FilterDrop(Icons.Default.CurrencyRupee, classLabel, Modifier.weight(1.25f)) { classDialog = true }
                FilterDrop(Icons.AutoMirrored.Filled.Sort, t(vm.sort.short), Modifier.weight(1f)) { sortDialog = true }
            }
            if (vm.loading && vm.groups.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (picked != null && vm.groups.isNotEmpty()) {
                val all = vm.groups.flatMap { it.trains }
                val running = all.count { vm.runsOn(it, picked) != false }
                Surface(color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.EventAvailable, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            t("{0} of {1} trains run on {2}").withArgs(running.toString(), all.size.toString(), picked.format(dayFmt)),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f),
                        )
                        Text(t("All Dates"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { vm.pickDate(null) }.padding(4.dp))
                    }
                }
            }
            when (vm.error) {
                FindError.Offline -> Text(t("Could not load trains. Check your internet connection and tap refresh."), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                FindError.NoDirect -> Text(t("No direct trains found between {0} and {1}.").withArgs(route.from, route.to), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                null -> {}
            }
            if (vm.loading && vm.groups.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(t("Finding trains…"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // Today (or all dates) sorted by departure: open at the next train that has not left yet, with one
            // already-left train above it so the list does not look cut off. Earlier trains are a scroll up.
            val firstGroup = vm.groups.firstOrNull()
            val upcoming = remember(firstGroup, vm.date, vm.sort) {
                val today = today()
                if (firstGroup == null || vm.sort != TrainSort.Departure || (vm.date != null && vm.date != today)) null else {
                    val now = TimeUtil.nowIst().toLocalTime()
                    val d = vm.date
                    val on = vm.sorted(firstGroup.trains).let { l -> if (d == null) l else l.filter { vm.runsOn(it, d) != false } }
                    val i = on.indexOfFirst { tr ->
                        safely { java.time.LocalTime.parse(TimeUtil.hhmm(tr.dep)) }.getOrNull()?.let { !it.isBefore(now.minusMinutes(10)) } == true
                    }
                    // Item 0 is the sticky header; each train is one item after it.
                    if (i > 1) i to on.size else null
                }
            }
            LaunchedEffect(upcoming) {
                val (i, _) = upcoming ?: return@LaunchedEffect
                if (vm.listState.firstVisibleItemIndex == 0 && vm.listState.firstVisibleItemScrollOffset == 0) vm.listState.animateScrollToItem(i)
            }
            if (upcoming != null) Surface(color = soft(Brand.blue, 0.10f), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Showing trains from now · {0} have left").withArgs("${upcoming.first}"), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    val sc = rememberCoroutineScope()
                    Text(t("Earlier"), color = Brand.blue, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clickable { sc.launch { vm.listState.animateScrollToItem(0) } }.padding(4.dp))
                }
            }
            LazyColumn(Modifier.fillMaxSize(), state = vm.listState) {
                vm.groups.forEachIndexed { gi, g ->
                    stickyHeader(key = "h-${g.from}") { GroupHeader(g, if (gi > 0) vm.queryFrom else null) }
                    val list = vm.sorted(g.trains)
                    val d = vm.date
                    val on = if (d == null) list else list.filter { vm.runsOn(it, d) != false }
                    val off = if (d == null) emptyList() else list.filter { vm.runsOn(it, d) == false }
                    if (d != null && on.isEmpty()) item(key = "none-${g.from}") {
                        Text(t("No train runs on {0}.").withArgs(d.format(dayFmt)), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(on, key = { "${g.from}-${it.number}" }) { tr -> TrainItem(vm, nav, g, tr) }
                    if (off.isNotEmpty() && d != null) {
                        val open = showOff[g.from] == true
                        item(key = "off-${g.from}") {
                            TextButton(onClick = { showOff[g.from] = !open }, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (open) t("Hide trains not running on {0}").withArgs(d.format(dayFmt))
                                    else t("Show {0} trains not running on {1}").withArgs(off.size.toString(), d.format(dayFmt)),
                                )
                            }
                        }
                        if (open) items(off, key = { "${g.from}-${it.number}" }) { tr -> TrainItem(vm, nav, g, tr) }
                    }
                }
                if (vm.groups.isNotEmpty()) item(key = "footer") {
                    Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(t("Cannot find the train you are looking for?"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { nav.goTab(Tab.Live) }) { Text(t("Search by train number or name")) }
                    }
                }
            }
        }
    }

    if (dateDialog) ChoiceDialog(
        t("Choose the date when the train starts from {0}").withArgs((StationDb.name(route.from) ?: route.fromName).toTitleCase()),
        listOf(t("All Dates"), t("Yesterday"), t("Today"), t("Tomorrow"), t("Choose from calendar")),
        when (vm.date) { null -> 0; today.minusDays(1) -> 1; today -> 2; today.plusDays(1) -> 3; else -> 4 },
        onPick = { i ->
            dateDialog = false
            when (i) {
                0 -> vm.pickDate(null)
                1 -> vm.pickDate(today.minusDays(1))
                2 -> vm.pickDate(today)
                3 -> vm.pickDate(today.plusDays(1))
                else -> calendar = true
            }
        },
        onDismiss = { dateDialog = false },
    )
    // Past days are allowed: long-distance trains are still running days after they start.
    if (calendar) PickDateDialog(vm.date ?: today, onPick = { calendar = false; vm.pickDate(it) }, onDismiss = { calendar = false })
    if (classDialog) ChoiceDialog(
        t("Choose fare class"),
        CLASS_OPTIONS.map { "${it.first} - ${t(it.second)}" } + t("Hide fares"),
        vm.cls?.let { c -> CLASS_OPTIONS.indexOfFirst { it.first == c } } ?: CLASS_OPTIONS.size,
        onPick = { i ->
            classDialog = false
            vm.pickClass(CLASS_OPTIONS.getOrNull(i)?.first)
        },
        onDismiss = { classDialog = false },
    )
    if (sortDialog) ChoiceDialog(
        t("Sort by"), TrainSort.entries.map { t(it.label) }, vm.sort.ordinal,
        onPick = { i -> sortDialog = false; vm.sort = TrainSort.entries[i] },
        onDismiss = { sortDialog = false },
    )
}

/** A result row; tapping it opens live status straight away (vacant seats are one tap away there). */
@Composable
private fun TrainItem(vm: FindTrainsViewModel, nav: MainViewModel, g: TrainGroup, tr: FoundTrain) {
    LaunchedEffect(tr.number, vm.cls, vm.date) { vm.needFare(tr) }
    TrainResultRow(vm, g, tr) {
        nav.addSearch(RecentSearch("train", tr.name, "${tr.from} - ${tr.to}", tr.number, ""))
        nav.open(Route.Live(tr.number, vm.liveStart(g, tr), tr.from, tr.to, (vm.date ?: today()).toString()))
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

@Composable
private fun FilterDrop(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = modifier) {
        Row(Modifier.padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(Icons.Default.ArrowDropDown, null)
        }
    }
}

@Composable
private fun ChoiceDialog(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                options.forEachIndexed { i, o ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(i) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = i == selected, onClick = { onPick(i) })
                        Spacer(Modifier.width(8.dp))
                        Text(o)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
    )
}

/** "CNB - Kanpur Central → MZP - Mirzapur"; nearby stations also say how far they are. */
@Composable
private fun GroupHeader(g: TrainGroup, mainFrom: String?) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${g.from} - ${(StationDb.name(g.from) ?: g.fromName).toTitleCase()}", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.padding(horizontal = 8.dp).size(18.dp))
                Text("${g.to} - ${(StationDb.name(g.to) ?: g.toName).toTitleCase()}", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
            }
            val count = t("{0} trains").withArgs(g.trains.size.toString())
            val sub = if (mainFrom != null) {
                t("Nearby station") + (g.km?.let { " · " + t("{0} km from {1}").withArgs(String.format(Locale.ENGLISH, "%.1f", it), mainFrom) } ?: "") + " · $count"
            } else count
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f))
        }
    }
}

/** "3h 55m". */
private fun hm(minutes: Int?): String = when {
    minutes == null -> ""
    minutes < 60 -> "${minutes}m"
    minutes % 60 == 0 -> "${minutes / 60}h"
    else -> "${minutes / 60}h ${minutes % 60}m"
}

@Composable
private fun TrainResultRow(vm: FindTrainsViewModel, g: TrainGroup, tr: FoundTrain, onClick: () -> Unit) {
    val day = vm.date ?: today()
    val off = vm.runsOn(tr, day) == false
    val main = MaterialTheme.colorScheme.onSurface.copy(alpha = if (off) 0.5f else 1f)
    val dayFmt = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.background(if (off) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) { Text(tr.number, fontWeight = FontWeight.Bold, color = if (off) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary) }
            Spacer(Modifier.width(10.dp))
            Text(TimeUtil.hhmmTo12h(tr.dep), fontWeight = FontWeight.Bold, color = main)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text("— ${hm(vm.duration(tr))} —", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Text(TimeUtil.hhmmTo12h(tr.arr), fontWeight = FontWeight.Bold, color = main)
            vm.arrivalDayOffset(tr).takeIf { it > 0 }?.let { n ->
                Text(" +$n", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (vm.cls != null) {
                Spacer(Modifier.width(10.dp))
                FareBox(vm, tr, off)
            }
        }
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = main, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(8.dp))
            RunDays(vm.runs(tr), day)
        }
        if (!off) DelayBadge(tr.number, tr.from, Modifier.padding(top = 4.dp))
        if (tr.from != g.from || tr.to != g.to) {
            Text("${tr.from} → ${tr.to}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (off) {
            Text(
                if (vm.date == null) t("Not running today") else t("Not running on {0}").withArgs(day.format(dayFmt)),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        vm.liveFor(g, tr)?.let { LiveHint(g.from, it) }
        if (!off) ChartHint(vm.chart(tr))
    }
}

@Composable
private fun FareBox(vm: FindTrainsViewModel, tr: FoundTrain, off: Boolean) {
    val c = vm.cls ?: return
    val k = vm.fareKey(tr)
    val asked = k != null && k in vm.fares
    val f = k?.let { vm.fares[it] }
    Column(horizontalAlignment = Alignment.End) {
        when {
            off || (tr.classes.isNotEmpty() && c !in tr.classes) -> Text("NA", color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
            asked && f == null -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            f != null && f.totalFare.isNotEmpty() -> {
                val amount = f.totalFare.toDoubleOrNull()?.let { String.format(Locale.ENGLISH, "%,d", Math.round(it)) } ?: f.totalFare
                Text("₹$amount", fontWeight = FontWeight.Bold)
            }
            else -> Text("NA", color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
        }
        f?.status?.takeIf { it.isNotBlank() }?.let { st ->
            val s = st.replace(Regex("""AVAILABLE-0*(\d+)""", RegexOption.IGNORE_CASE), "AVL $1").trim()
            val col = when {
                s.startsWith("AVL", true) || s.startsWith("AVAILABLE", true) -> VacantGreen
                s.startsWith("RAC", true) -> Color(0xFFE0A100)
                else -> LateRed
            }
            Text(s.take(14), style = MaterialTheme.typography.labelSmall, color = col, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** "Runs Daily", or S M T W T F S with running days highlighted and the chosen day underlined. */
@Composable
private fun RunDays(runs: List<Boolean>?, day: LocalDate) {
    if (runs == null || runs.size != 7) return
    if (runs.all { it }) {
        Text(t("Runs Daily"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        return
    }
    val letters = listOf("S", "M", "T", "W", "T", "F", "S") // Sunday first, as on tickets and in other apps
    val sel = day.dayOfWeek.value % 7 // Sunday = 0
    val on = MaterialTheme.colorScheme.primary
    val offC = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    Text(buildAnnotatedString {
        letters.forEachIndexed { i, l ->
            val runsThat = runs[(i + 6) % 7] // runs is Monday..Sunday
            withStyle(
                SpanStyle(
                    color = if (runsThat) on else offC,
                    fontWeight = if (runsThat) FontWeight.Bold else FontWeight.Normal,
                    textDecoration = if (i == sel) TextDecoration.Underline else null,
                ),
            ) { append(l) }
            if (i < 6) append(" ")
        }
    }, style = MaterialTheme.typography.labelMedium)
}

/** WIMT-style live line: "Left CNB at 10:49 PM", "Leaving GOY at 12:00 AM • Platform - 3". */
@Composable
private fun LiveHint(code: String, b: BoardItem) {
    val f = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    val pf = b.train.platform.takeIf { it.isNotBlank() && it != "0" && it != "-" }?.let { " • ${t("Platform")} - $it" } ?: ""
    val late = (b.delayMin ?: 0).takeIf { it > 0 }?.let { " · " + t("+{0} min late").withArgs(it.toString()) } ?: ""
    val time = (b.expectedDepartureAt ?: b.sortAt)?.format(f) ?: ""
    val (text, col) = when (b.state) {
        BoardState.Departed -> t("Left {0} at {1}").withArgs(code, time) to LateRed
        BoardState.AtPlatform -> t("At {0} now").withArgs(code) + pf + (if (time.isNotEmpty()) " · " + t("leaves {0}").withArgs(time) else "") to VacantGreen
        BoardState.Cancelled -> t("Cancelled today") to LateRed
        BoardState.Upcoming -> t("Leaving {0} at {1}").withArgs(code, time) + pf + late to LateRed
    }
    Text(text, style = MaterialTheme.typography.labelMedium, color = col, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
}

/** Small chart line: ready now, or the expected time when it is within a day. */
@Composable
private fun ChartHint(w: ChartWindow.Window?) {
    w ?: return
    val f = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    when (w.state) {
        ChartWindow.State.Ready -> Text("● " + t("Chart ready"), style = MaterialTheme.typography.labelSmall, color = VacantGreen, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
        ChartWindow.State.NotYet -> {
            val at = w.chartExpected ?: return
            if (Duration.between(TimeUtil.nowIst(), at).toHours() >= 24) return
            Text(t("Chart about {0}").withArgs(at.format(f)), style = MaterialTheme.typography.labelSmall, color = Color(0xFFB07A00), modifier = Modifier.padding(top = 2.dp))
        }
        else -> {}
    }
}
