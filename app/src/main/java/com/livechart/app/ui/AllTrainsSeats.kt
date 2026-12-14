package com.livechart.app.ui

import android.app.Application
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livechart.app.data.BetweenTrain
import com.livechart.app.data.ChartWindow
import com.livechart.app.data.ExcpKind
import com.livechart.app.data.IrctcClient
import com.livechart.app.data.IrctcException
import com.livechart.app.data.NtesStation
import com.livechart.app.data.RecentSearch
import com.livechart.app.data.StationDb
import com.livechart.app.data.TimeUtil
import com.livechart.app.data.TrainAlerts
import com.livechart.app.domain.Journey
import com.livechart.app.domain.classRank
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

enum class CheckState { Waiting, Loading, Done, NoChart, Failed, Cancelled }

data class TrainSeats(
    val train: BetweenTrain,
    val state: CheckState = CheckState.Waiting,
    val whole: Int = 0,
    val part: Int = 0,
    val byClass: List<Triple<String, Int, Int>> = emptyList(),
    val bestSeat: String? = null,
    val message: String? = null,
    val failedClasses: List<String> = emptyList(),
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
) {
    val chartState get() = window?.state ?: ChartWindow.State.Unknown
    val notRunning get() = runs == false
}

/** "Daily" or "Mon, Wed, Fri" for Monday..Sunday flags. */
fun daysText(runs: List<Boolean>?): String {
    val r = runs?.takeIf { it.size == 7 && it.any { b -> b } } ?: return ""
    if (r.all { it }) return "Daily"
    return listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").filterIndexed { i, _ -> r[i] }.joinToString(", ")
}

/** "07:45" -> "7h 45m". */
private fun durationText(s: String): String =
    TrainSearchLogic.travelMinutes(s)?.let { m -> if (m % 60 == 0) "${m / 60}h" else if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m" } ?: s

class AllSeatsViewModel(app: Application) : AndroidViewModel(app) {
    private val irctc = IrctcClient(app)
    var from by mutableStateOf<Pair<String, String>?>(null)
    var to by mutableStateOf<Pair<String, String>?>(null)
    var date by mutableStateOf(todayIst())
    /** Departure window at the boarding station, hours 0..24. */
    var window by mutableStateOf(0f..24f)
    var cls by mutableStateOf<String?>(null)
    var trains by mutableStateOf<List<TrainSeats>>(emptyList())
        private set
    var selected by mutableStateOf<Set<String>>(emptySet())
    var listing by mutableStateOf(false)
        private set
    var checking by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var job: Job? = null
    private val schedules = java.util.concurrent.ConcurrentHashMap<String, com.livechart.app.data.Schedule>()
    var windowsLoading by mutableStateOf(false)
        private set

    private fun depHour(t: BetweenTrain): Float? = runCatching {
        val lt = LocalTime.parse(TimeUtil.hhmm(t.dep), DateTimeFormatter.ofPattern("H:mm"))
        lt.hour + lt.minute / 60f
    }.getOrNull()

    fun inWindow(t: BetweenTrain): Boolean {
        val h = depHour(t) ?: return true
        return h >= window.start && h <= window.endInclusive
    }

    fun findTrains(autoCheck: Boolean = false) {
        val f = from ?: return; val tt = to ?: return
        job?.cancel()
        job = viewModelScope.launch {
            listing = true; error = null; trains = emptyList()
            try {
                val list = Ntes.client.trainsBetween(f.first, tt.first).sortedBy { TimeUtil.hhmm(it.dep) }
                trains = list.map { TrainSeats(it) }
                selected = emptySet()
                if (list.isEmpty()) error = "No direct trains found between ${f.first} and ${tt.first}."
                loadWindows(f.first)
                if (autoCheck && selected.isNotEmpty()) { listing = false; checkSelected() }
            } catch (e: Exception) {
                error = (e as? IrctcException)?.message ?: e.message
            } finally {
                listing = false
            }
        }
    }

    /**
     * Reads each train's route to work out when its chart is out and when it leaves the boarding station,
     * then asks NTES whether the trains that could be ticked are cancelled on this date.
     */
    private suspend fun loadWindows(fromCode: String) {
        windowsLoading = true
        val day = date
        val gate = Semaphore(4)
        kotlinx.coroutines.coroutineScope {
            trains.forEach { ts ->
                launch {
                    gate.withPermit {
                        val no = ts.train.number
                        val sch = schedules[no] ?: runCatching { irctc.schedule(no) }.getOrNull()?.also { schedules[no] = it }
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
                        // Only trains that would be ticked are worth an NTES call (answers are cached for 3 hours).
                        if (w?.state == ChartWindow.State.Ready && runs != false) applyNotices(no, sch, bi, day)
                    }
                }
            }
        }
        windowsLoading = false
        // Pre-select only trains whose chart is out, which have not left yet and are not cancelled.
        selected = trains.filter { inWindow(it.train) && !it.notRunning && it.state != CheckState.Cancelled && it.chartState == ChartWindow.State.Ready }
            .map { it.train.number }.toSet()
    }

    /** Marks the train cancelled for this run, or adds a note when NTES reports something else. Returns true if cancelled. */
    private suspend fun applyNotices(no: String, sch: com.livechart.app.data.Schedule?, bi: Int, day: LocalDate): Boolean {
        val e = TrainAlerts.get(getApplication(), Ntes.client, no) ?: return false
        if (!e.isProblem) return false
        val srcDate = sch?.stations?.getOrNull(bi)?.let { day.minusDays((it.day - 1).toLong().coerceAtLeast(0)) }
        val text = e.notices().joinToString("\n") { it.readable() }.ifBlank { excpLabel(e.kind) }
        return if (e.cancelledFor(srcDate ?: day)) {
            update(no) { it.copy(state = CheckState.Cancelled, message = text) }
            selected = selected - no
            true
        } else {
            if (e.kind == ExcpKind.Cancelled) update(no) { it.copy(cancelOther = e.dates()) } else update(no) { it.copy(note = text) }
            false
        }
    }

    fun recompute() {
        val f = from ?: return
        viewModelScope.launch { loadWindows(f.first) }
    }

    private fun update(no: String, f: (TrainSeats) -> TrainSeats) {
        trains = trains.map { if (it.train.number == no) f(it) else it }
    }

    fun stop() { job?.cancel(); checking = false; trains = trains.map { if (it.state == CheckState.Loading || it.state == CheckState.Waiting) it.copy(state = CheckState.Waiting) else it } }

    fun checkSelected(only: Set<String> = selected) {
        val f = from ?: return; val tt = to ?: return
        job?.cancel()
        job = viewModelScope.launch {
            checking = true
            val gate = Semaphore(2)
            val todo = trains.filter { it.train.number in only }
            // Trains whose chart is not out yet are skipped (no point asking IRCTC).
            todo.filter { it.chartState == ChartWindow.State.NotYet && only.size > 1 }.forEach {
                update(it.train.number) { s -> s.copy(state = CheckState.NoChart, message = s.window?.label()) }
            }
            todo.filter { it.notRunning && only.size > 1 }.forEach {
                update(it.train.number) { s -> s.copy(state = CheckState.Failed, message = "Does not run on this date (${s.runsText})") }
            }
            todo.forEach { update(it.train.number) { s -> s.copy(state = CheckState.Waiting, message = null) } }
            kotlinx.coroutines.coroutineScope {
                todo.forEach { ts ->
                    if (!((ts.chartState == ChartWindow.State.NotYet || ts.notRunning) && only.size > 1))
                        launch { gate.withPermit { checkOne(ts.train, f.first, tt.first) } }
                }
            }
            checking = false
            com.livechart.app.data.AiMemory.saveMulti(getApplication(), f, tt, date, trains)
        }
    }

    private suspend fun checkOne(t: BetweenTrain, fromCode: String, toCode: String) {
        val no = t.number
        update(no) { it.copy(state = CheckState.Loading, percent = 5, message = "Checking schedule") }
        try {
            val s = schedules[no] ?: irctc.schedule(no).also { schedules[no] = it }
            val b = s.stations.indexOfFirst { it.code == fromCode }
            val d = s.stations.indexOfFirst { it.code == toCode }
            if (b < 0 || d <= b) { update(no) { it.copy(state = CheckState.Failed, message = "Stations not on this train's route") }; return }
            // Cancelled on this date: no chart to read.
            if (applyNotices(no, s, b, date)) return
            update(no) { it.copy(state = CheckState.Loading) }
            val read = ChartEngine.read(irctc, no, date, fromCode, 0, stretch = Triple(ChartEngine.stationIndex(s), b, d)) { p ->
                update(no) { it.copy(percent = p.percent, message = p.retry ?: p.message, scanDone = p.coachesDone, scanTotal = p.coaches.size, freeSoFar = p.vacantSoFar) }
            }
            val (vac, _) = ChartEngine.vacancies(read, s)
            val touching = vac.filter { Journey.touches(it, b, d) && (cls == null || it.cls == cls) }
            val whole = touching.filter { Journey.covers(it, b, d) }
            val byClass = touching.groupBy { it.cls }.map { (c, l) -> Triple(c, l.count { Journey.covers(it, b, d) }, l.count { !Journey.covers(it, b, d) }) }
                .sortedBy { classRank(it.first) }
            val best = whole.minWithOrNull(compareBy({ classRank(it.cls) }, { it.coach }, { it.berthNo }))
            update(no) {
                it.copy(
                    state = CheckState.Done, whole = whole.size, part = touching.size - whole.size, byClass = byClass,
                    bestSeat = best?.let { v -> "${v.coach} ${v.berthNo} (${v.cls})" }, failedClasses = read.failedClasses, percent = 100,
                    message = if (read.failedClasses.isNotEmpty()) "Not loaded: ${read.failedClasses.joinToString()}" else null,
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IrctcException) {
            val m = e.message.orEmpty()
            update(no) { it.copy(state = if (m.contains("not prepared", true)) CheckState.NoChart else CheckState.Failed, message = m) }
        } catch (e: Exception) {
            update(no) { it.copy(state = CheckState.Failed, message = e.message) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllTrainsSeatsScreen(nav: MainViewModel, chart: AppViewModel, route: Route.SeatsAll) {
    val vm: AllSeatsViewModel = viewModel()
    LaunchedEffect(route) {
        fun named(code: String, name: String?) = code to (name ?: StationDb.name(code) ?: code)
        // Stations given by the screen that opened this one win; otherwise the user's last journey.
        val rf = route.from?.let { named(it, route.fromName) }
        val rt = route.to?.let { named(it, route.toName) }
        if (rf != null) vm.from = rf else if (vm.from == null) vm.from = nav.journeyFrom
        if (rt != null) vm.to = rt else if (vm.to == null) vm.to = nav.journeyTo
        route.date?.let { d -> runCatching { LocalDate.parse(d) }.getOrNull()?.let { vm.date = it } }
        if (route.autoCheck && rf != null && rt != null) vm.findTrains(autoCheck = true)
    }
    var pick by remember { mutableStateOf<String?>(null) }
    val recentStations = nav.searches.filter { it.kind == "station" }.map { NtesStation(it.a, it.title) }
    val windows = listOf("Any time" to 0f..24f, "Early (0–6)" to 0f..6f, "Morning (6–12)" to 6f..12f, "Afternoon (12–17)" to 12f..17f, "Evening (17–21)" to 17f..21f, "Night (21–24)" to 21f..24f)

    val lblReady = t("Chart ready · can be checked now"); val lblNotYet = t("Chart not prepared yet")
    val lblUnknown = t("Chart time unknown"); val lblLeft = t("Scheduled departure has passed")
    val lblNotRun = t("Does not run on this date"); val lblCancelled = t("Cancelled on this date")
    Scaffold(topBar = {
        GradientTopBar(t("Vacant seats on all trains"), t("Between two stations, after chart preparation"), onBack = { nav.back() })
    }) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            StationPickRow(Icons.Default.TripOrigin, vm.from, t("From station"), VacantGreen) { pick = "from" }
                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                            StationPickRow(Icons.Default.Flag, vm.to, t("To station"), LateRed) { pick = "to" }
                        }
                        Surface(onClick = { val f = vm.from; vm.from = vm.to; vm.to = f; nav.setJourney(vm.from, vm.to) }, shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                            Icon(Icons.Default.SwapVert, t("Swap"), Modifier.padding(10.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                    FilterLabel(t("Journey date (at your boarding station)"))
                    DayChips(vm.date, { vm.date = it; vm.recompute() })
                    FilterLabel(t("Departure from your boarding station"))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        windows.forEach { (l, w) ->
                            FilterChip(selected = vm.window == w, onClick = {
                                vm.window = w
                                vm.selected = vm.trains.filter { vm.inWindow(it.train) && it.state != CheckState.Cancelled && !it.notRunning && it.chartState == ChartWindow.State.Ready }.map { it.train.number }.toSet()
                            }, label = { Text(t(l)) })
                        }
                    }
                    FilterLabel(t("Class"))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = vm.cls == null, onClick = { vm.cls = null }, label = { Text(t("Any")) })
                        listOf("SL", "3E", "3A", "2A", "1A", "CC", "EC", "2S").forEach { c -> FilterChip(selected = vm.cls == c, onClick = { vm.cls = c }, label = { Text(c) }) }
                    }
                    Spacer(Modifier.height(12.dp))
                    PrimaryCta(t("Find trains"), Icons.Default.Search, enabled = vm.from != null && vm.to != null, loading = vm.listing, onClick = {
                        val f = vm.from; val tt = vm.to
                        if (f != null && tt != null) nav.rememberRoute(f, tt)
                        vm.findTrains()
                    })
                }
            }
            vm.error?.let { e -> item { SectionCard { Text(t(e), color = MaterialTheme.colorScheme.error) } } }
            if (vm.trains.isNotEmpty()) {
                val visible = vm.trains.filter { vm.inWindow(it.train) }
                item {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${visible.size} ${t("trains")} · ${vm.selected.size} ${t("selected")}", fontWeight = FontWeight.Bold)
                                Text(
                                    if (vm.windowsLoading) t("Working out chart times…") else t("Trains with a ready chart are ticked. Charts come out about 10 h before the train leaves its first station (morning trains: around 8 PM the night before)."),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            val ready = visible.filter { it.chartState == ChartWindow.State.Ready && it.state != CheckState.Cancelled && !it.notRunning }.map { it.train.number }.toSet()
                            TextButton(onClick = { vm.selected = if (vm.selected.isNotEmpty()) emptySet() else ready }) {
                                Text(if (vm.selected.isNotEmpty()) t("None") else t("All ready"))
                            }
                        }
                        if (vm.windowsLoading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                        Spacer(Modifier.height(8.dp))
                        if (vm.checking) {
                            OutlinedButton(onClick = { vm.stop() }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(50)) { Icon(Icons.Default.Stop, null); Spacer(Modifier.width(6.dp)); Text(t("Stop")) }
                            Text(t("Checking keeps going if you leave this screen; a banner shows its progress."), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                        }
                        else Button(
                            onClick = { vm.checkSelected() }, enabled = vm.selected.isNotEmpty(), shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth().height(50.dp), colors = solidButton(Brand.green),
                        ) { Icon(Icons.Default.AirlineSeatReclineNormal, null); Spacer(Modifier.width(8.dp)); Text("${t("Check vacant seats")} (${vm.selected.size})", fontWeight = FontWeight.SemiBold) }
                        val done = vm.trains.filter { it.state == CheckState.Done }
                        if (done.isNotEmpty()) {
                            val best = done.maxByOrNull { it.whole }
                            if (best != null && best.whole > 0) Text(
                                "${t("Best")}: ${best.train.number} ${best.train.name.toTitleCase()} · ${best.whole} ${t("berths free the whole way")}",
                                style = MaterialTheme.typography.labelMedium, color = FreeTint, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
                val cancelled = visible.filter { it.state == CheckState.Cancelled }
                val running = visible.filterNot { it.notRunning || it.state == CheckState.Cancelled }
                val groups = listOf(
                    Triple(lblReady, FreeTint, running.filter { it.chartState == ChartWindow.State.Ready }),
                    Triple(lblNotYet, PartTint, running.filter { it.chartState == ChartWindow.State.NotYet }),
                    Triple(lblUnknown, UnknownTint, running.filter { it.chartState == ChartWindow.State.Unknown }),
                    Triple(lblLeft, BookedTint, running.filter { it.chartState == ChartWindow.State.Departed }),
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
                    val ranked = list.sortedWith(compareBy({ if (it.state == CheckState.Done && it.whole > 0) 0 else if (it.state == CheckState.Done) 1 else 2 }, { -it.whole }, { TimeUtil.hhmm(it.train.dep) }))
                    items(ranked, key = { it.train.number }) { ts ->
                        TrainSeatsCard(vm, ts, onOpen = {
                            val f = vm.from ?: return@TrainSeatsCard; val tt = vm.to ?: return@TrainSeatsCard
                            chart.prefill(ts.train.number, f.first, tt.first, vm.date, vm.cls, autoSearch = true)
                            nav.goTab(Tab.Seats)
                        }, onLive = { nav.open(Route.Live(ts.train.number, null, vm.from?.first, vm.to?.first, vm.date.toString())) })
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
        }, onDismiss = { pick = null })
    }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrainSeatsCard(vm: AllSeatsViewModel, ts: TrainSeats, onOpen: () -> Unit, onLive: () -> Unit) {
    val tr = ts.train
    val sel = tr.number in vm.selected
    val cancelled = ts.state == CheckState.Cancelled
    val (label, col) = when (ts.state) {
        CheckState.Waiting -> t("Not checked") to UnknownTint
        CheckState.Loading -> "${ts.percent}%" to Indigo
        CheckState.Done -> (if (ts.whole > 0) "${ts.whole} ${t("free")}" else t("No full-route berth")) to (if (ts.whole > 0) FreeTint else PartTint)
        CheckState.NoChart -> t("Chart not prepared") to PartTint
        CheckState.Failed -> t("Failed") to BookedTint
        CheckState.Cancelled -> t("Cancelled") to BookedTint
    }
    SectionCard(onClick = if (ts.state == CheckState.Done) onOpen else onLive) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = sel, enabled = !cancelled, onCheckedChange = { vm.selected = if (it) vm.selected + tr.number else vm.selected - tr.number })
            CodeBadge(tr.number)
            Spacer(Modifier.width(8.dp))
            // The train name opens its live status, whatever the card itself does.
            Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(onClick = onLive)) {
                Text(tr.name.toTitleCase(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Brand.blue)
                Text(
                    "${TimeUtil.hhmmTo12h(tr.dep)} → ${TimeUtil.hhmmTo12h(tr.arr)}" + (durationText(tr.duration).takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Pill(label, col, filled = (ts.state == CheckState.Done && ts.whole > 0) || cancelled)
        }
        if (ts.runsText.isNotEmpty()) Text(
            "${t("Runs")}: ${t(ts.runsText)}" + if (ts.notRunning) " · " + t("not on this date") else "",
            style = MaterialTheme.typography.labelSmall, color = if (ts.notRunning) BookedTint else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (cancelled) {
            Surface(color = BookedTint.copy(alpha = 0.12f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Block, null, tint = BookedTint, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(ts.message ?: t("Cancelled"), style = MaterialTheme.typography.labelMedium, color = BookedTint, fontWeight = FontWeight.SemiBold)
                }
            }
        } else if (!ts.notRunning) ts.window?.let { w ->
            Text(t(w.label()), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                color = when (w.state) { ChartWindow.State.Ready -> FreeTint; ChartWindow.State.NotYet -> PartTint; ChartWindow.State.Departed -> BookedTint; else -> UnknownTint },
                modifier = Modifier.padding(top = 4.dp))
        }
        if (!cancelled && ts.cancelOther.isNotEmpty()) {
            val f = DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH)
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Info, null, tint = PartTint, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(t("Cancelled on {0}, not on your date").withArgs(ts.cancelOther.joinToString(", ") { it.format(f) }), style = MaterialTheme.typography.labelSmall, color = PartTint)
            }
        }
        ts.note?.let {
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Info, null, tint = PartTint, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(it, style = MaterialTheme.typography.labelSmall, color = PartTint)
            }
        }
        if (ts.state == CheckState.Loading) {
            LinearProgressIndicator(progress = { ts.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), color = Brand.green)
            if (ts.scanTotal > 0) Text(
                t("Coach {0} of {1} · {2} free so far").withArgs("${ts.scanDone}", "${ts.scanTotal}", "${ts.freeSoFar}"),
                style = MaterialTheme.typography.labelSmall, color = Brand.green, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (ts.state == CheckState.Done) {
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ts.byClass.forEach { (c, w, p) ->
                    Surface(shape = RoundedCornerShape(8.dp), color = (if (w > 0) FreeTint else PartTint).copy(alpha = 0.12f)) {
                        Text("$c  $w" + if (p > 0) " +$p" else "", Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium,
                            color = if (w > 0) FreeTint else PartTint, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            ts.bestSeat?.let { Text("${t("Try")}: $it", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp)) }
            Text(t("Tap to open the full chart and journey paths"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        ts.message?.takeIf { !cancelled && (ts.state != CheckState.Done || ts.failedClasses.isNotEmpty()) }?.let {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Text(t(it), style = MaterialTheme.typography.labelSmall, color = if (ts.state == CheckState.Failed) BookedTint else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (ts.state == CheckState.Failed || ts.state == CheckState.NoChart || ts.failedClasses.isNotEmpty()) TextButton(onClick = { vm.checkSelected(setOf(tr.number)) }) { Text(t("Retry")) }
            }
        }
    }
}
