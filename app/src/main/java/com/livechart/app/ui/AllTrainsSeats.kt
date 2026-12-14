package com.livechart.app.ui

import android.app.Application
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livechart.app.data.BetweenTrain
import com.livechart.app.data.IrctcClient
import com.livechart.app.data.IrctcException
import com.livechart.app.data.NtesStation
import com.livechart.app.data.RecentSearch
import com.livechart.app.data.StationDb
import com.livechart.app.data.TrainAlerts
import com.livechart.app.domain.Journey
import com.livechart.app.domain.classRank
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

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
    val window: com.livechart.app.data.ChartWindow.Window? = null,
    /** Whether the train runs at the boarding station on the chosen date (null = unknown). */
    val runs: Boolean? = null,
    val runsText: String = "",
) {
    val chartState get() = window?.state ?: com.livechart.app.data.ChartWindow.State.Unknown
    val notRunning get() = runs == false
}

class AllSeatsViewModel(app: Application) : AndroidViewModel(app) {
    private val irctc = IrctcClient(app)
    var from by mutableStateOf<Pair<String, String>?>(null)
    var to by mutableStateOf<Pair<String, String>?>(null)
    var date by mutableStateOf(LocalDate.now())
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
        val lt = LocalTime.parse(com.livechart.app.data.TimeUtil.hhmm(t.dep), DateTimeFormatter.ofPattern("H:mm"))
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
                val list = Ntes.client.trainsBetween(f.first, tt.first).sortedBy { com.livechart.app.data.TimeUtil.hhmm(it.dep) }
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

    /** Reads each train's route to work out when its chart is out and when it leaves the boarding station. */
    private suspend fun loadWindows(fromCode: String) {
        windowsLoading = true
        val gate = Semaphore(4)
        kotlinx.coroutines.coroutineScope {
            trains.forEach { ts ->
                launch {
                    gate.withPermit {
                        val no = ts.train.number
                        val sch = schedules[no] ?: runCatching { irctc.schedule(no) }.getOrNull()?.also { schedules[no] = it }
                        val bi = sch?.stations?.indexOfFirst { it.code == fromCode } ?: -1
                        val w = if (sch != null && bi >= 0) com.livechart.app.data.ChartWindow.of(sch, bi, date) else null
                        val runs = if (sch != null && bi >= 0) sch.runsOnDate(bi, date) else null
                        update(no) { it.copy(window = w, runs = runs, runsText = sch?.runsText().orEmpty()) }
                    }
                }
            }
        }
        windowsLoading = false
        // Pre-select only trains whose chart is out and which have not left yet.
        selected = trains.filter { inWindow(it.train) && !it.notRunning && it.chartState == com.livechart.app.data.ChartWindow.State.Ready }.map { it.train.number }.toSet()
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
            todo.filter { it.chartState == com.livechart.app.data.ChartWindow.State.NotYet && only.size > 1 }.forEach {
                update(it.train.number) { s -> s.copy(state = CheckState.NoChart, message = s.window?.label()) }
            }
            todo.filter { it.notRunning && only.size > 1 }.forEach {
                update(it.train.number) { s -> s.copy(state = CheckState.Failed, message = "Does not run on this date (${s.runsText})") }
            }
            todo.forEach { update(it.train.number) { s -> s.copy(state = CheckState.Waiting, message = null) } }
            kotlinx.coroutines.coroutineScope {
                todo.forEach { ts ->
                    if (!((ts.chartState == com.livechart.app.data.ChartWindow.State.NotYet || ts.notRunning) && only.size > 1))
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
        val excp = TrainAlerts.get(getApplication(), Ntes.client, no)
        if (excp?.kind == com.livechart.app.data.ExcpKind.Cancelled) {
            update(no) { it.copy(state = CheckState.Cancelled, message = excp.lines.firstOrNull() ?: "Cancelled") }
            return
        }
        try {
            val s = schedules[no] ?: irctc.schedule(no).also { schedules[no] = it }
            val b = s.stations.indexOfFirst { it.code == fromCode }
            val d = s.stations.indexOfFirst { it.code == toCode }
            if (b < 0 || d <= b) { update(no) { it.copy(state = CheckState.Failed, message = "Stations not on this train's route") }; return }
            val read = ChartEngine.read(irctc, no, date, fromCode, 0, stretch = Triple(ChartEngine.stationIndex(s), b, d)) { p ->
                update(no) { it.copy(percent = p.percent, message = p.retry ?: p.message) }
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AllTrainsSeatsScreen(nav: MainViewModel, chart: AppViewModel, route: Route.SeatsAll) {
    val vm: AllSeatsViewModel = viewModel()
    LaunchedEffect(route) {
        if (route.from != null && vm.from == null) vm.from = route.from to (route.fromName ?: route.from)
        if (route.to != null && vm.to == null) vm.to = route.to to (route.toName ?: route.to)
        route.date?.let { d -> runCatching { java.time.LocalDate.parse(d) }.getOrNull()?.let { vm.date = it } }
        if (route.autoCheck && route.from != null && route.to != null) {
            vm.from = route.from to (route.fromName ?: route.from); vm.to = route.to to (route.toName ?: route.to)
            vm.findTrains(autoCheck = true)
        }
    }
    var pick by remember { mutableStateOf<String?>(null) }
    var pickDate by remember { mutableStateOf(false) }
    val recentStations = nav.searches.filter { it.kind == "station" }.map { NtesStation(it.a, it.title) }
    val windows = listOf("Any time" to 0f..24f, "Early (0–6)" to 0f..6f, "Morning (6–12)" to 6f..12f, "Afternoon (12–17)" to 12f..17f, "Evening (17–21)" to 17f..21f, "Night (21–24)" to 21f..24f)

    val lblReady = t("Chart ready · can be checked now"); val lblNotYet = t("Chart not prepared yet")
    val lblUnknown = t("Chart time unknown"); val lblLeft = t("Already left your station")
    val lblNotRun = t("Does not run on this date")
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
            title = { Column { Text(t("Vacant seats on all trains"), fontWeight = FontWeight.Bold); Text(t("Between two stations, after chart preparation"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) } },
        )
    }) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
            contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            StationPickRow(Icons.Default.TripOrigin, vm.from, t("From station"), Color(0xFF2E9E5B)) { pick = "from" }
                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                            StationPickRow(Icons.Default.Flag, vm.to, t("To station"), Color(0xFFD32F2F)) { pick = "to" }
                        }
                        IconButton(onClick = { val f = vm.from; vm.from = vm.to; vm.to = f }) { Icon(Icons.Default.SwapVert, t("Swap")) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val today = LocalDate.now()
                        listOf(t("Today") to today, t("Tomorrow") to today.plusDays(1)).forEach { (l, d) -> FilterChip(selected = vm.date == d, onClick = { vm.date = d; vm.recompute() }, label = { Text(l) }) }
                        AssistChip(onClick = { pickDate = true }, label = { Text(vm.date.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))) }, leadingIcon = { Icon(Icons.Default.CalendarMonth, null, Modifier.size(16.dp)) })
                    }
                    Text(t("Departure from your boarding station"), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        windows.forEach { (l, w) -> FilterChip(selected = vm.window == w, onClick = { vm.window = w; vm.selected = vm.trains.filter { vm.inWindow(it.train) }.map { it.train.number }.toSet() }, label = { Text(t(l)) }) }
                    }
                    Text(t("Class"), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = vm.cls == null, onClick = { vm.cls = null }, label = { Text(t("Any")) })
                        listOf("SL", "3E", "3A", "2A", "1A", "CC", "EC", "2S").forEach { c -> FilterChip(selected = vm.cls == c, onClick = { vm.cls = c }, label = { Text(c) }) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            vm.from?.let { nav.addSearch(RecentSearch("station", it.second, "", it.first, "")) }
                            vm.findTrains()
                        },
                        enabled = vm.from != null && vm.to != null && !vm.listing,
                        modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = Indigo),
                    ) {
                        if (vm.listing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White) else { Icon(Icons.Default.Search, null); Spacer(Modifier.width(8.dp)); Text(t("Find trains")) }
                    }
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
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            val ready = visible.filter { it.chartState == com.livechart.app.data.ChartWindow.State.Ready }.map { it.train.number }.toSet()
                            TextButton(onClick = { vm.selected = if (vm.selected.isNotEmpty()) emptySet() else ready }) {
                                Text(if (vm.selected.isNotEmpty()) t("None") else t("All ready"))
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        if (vm.checking) OutlinedButton(onClick = { vm.stop() }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Stop, null); Spacer(Modifier.width(6.dp)); Text(t("Stop")) }
                        else Button(
                            onClick = { vm.checkSelected() }, enabled = vm.selected.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().height(48.dp), colors = ButtonDefaults.buttonColors(containerColor = FreeTint),
                        ) { Icon(Icons.Default.AirlineSeatReclineNormal, null); Spacer(Modifier.width(8.dp)); Text("${t("Check vacant seats")} (${vm.selected.size})") }
                        val done = vm.trains.filter { it.state == CheckState.Done }
                        if (done.isNotEmpty()) {
                            val best = done.maxByOrNull { it.whole }
                            Text(
                                "${t("Best")}: ${best?.train?.number} ${best?.train?.name?.toTitleCase()} · ${best?.whole} ${t("berths free the whole way")}",
                                style = MaterialTheme.typography.labelMedium, color = FreeTint, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
                val running = visible.filterNot { it.notRunning }
                val groups = listOf(
                    Triple(lblReady, FreeTint, running.filter { it.chartState == com.livechart.app.data.ChartWindow.State.Ready }),
                    Triple(lblNotYet, PartTint, running.filter { it.chartState == com.livechart.app.data.ChartWindow.State.NotYet }),
                    Triple(lblUnknown, UnknownTint, running.filter { it.chartState == com.livechart.app.data.ChartWindow.State.Unknown }),
                    Triple(lblLeft, BookedTint, running.filter { it.chartState == com.livechart.app.data.ChartWindow.State.Departed }),
                    Triple(lblNotRun, UnknownTint, visible.filter { it.notRunning }),
                )
                groups.forEach { (title, col, list) ->
                    if (list.isEmpty()) return@forEach
                    item(key = "h-$title") {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                            Box(Modifier.size(10.dp).background(col, CircleShape)); Spacer(Modifier.width(8.dp))
                            Text("$title (${list.size})", fontWeight = FontWeight.Bold, color = col)
                        }
                    }
                    val ranked = list.sortedWith(compareBy({ if (it.state == CheckState.Done && it.whole > 0) 0 else if (it.state == CheckState.Done) 1 else 2 }, { -it.whole }, { com.livechart.app.data.TimeUtil.hhmm(it.train.dep) }))
                    items(ranked, key = { it.train.number }) { ts ->
                        TrainSeatsCard(vm, ts, onOpen = {
                            val f = vm.from ?: return@TrainSeatsCard; val tt = vm.to ?: return@TrainSeatsCard
                            chart.prefill(ts.train.number, f.first, tt.first, vm.date, vm.cls, autoSearch = true)
                            nav.goTab(Tab.Seats)
                        })
                    }
                }
            }
        }
    }
    pick?.let { which ->
        StationSearchDialog(recentStations, onPick = { s ->
            pick = null
            nav.addSearch(RecentSearch("station", s.name, "", s.code, ""))
            if (which == "from") vm.from = s.code to s.name else vm.to = s.code to s.name
        }, onDismiss = { pick = null })
    }
    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = vm.date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = { TextButton(onClick = { state.selectedDateMillis?.let { vm.date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate(); vm.recompute() }; pickDate = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text(t("Cancel")) } },
        ) { DatePicker(state) }
    }
}

@Composable
private fun StationPickRow(icon: androidx.compose.ui.graphics.vector.ImageVector, v: Pair<String, String>?, hint: String, tint: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        if (v != null) { CodeBadge(v.first, 48); Spacer(Modifier.width(10.dp)); Text((StationDb.name(v.first) ?: v.second).toTitleCase(), maxLines = 1) }
        else Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrainSeatsCard(vm: AllSeatsViewModel, ts: TrainSeats, onOpen: () -> Unit) {
    val tr = ts.train
    val sel = tr.number in vm.selected
    val (label, col) = when (ts.state) {
        CheckState.Waiting -> t("Not checked") to UnknownTint
        CheckState.Loading -> "${ts.percent}%" to Indigo
        CheckState.Done -> (if (ts.whole > 0) "${ts.whole} ${t("free")}" else t("No full-route berth")) to (if (ts.whole > 0) FreeTint else PartTint)
        CheckState.NoChart -> t("Chart not prepared") to PartTint
        CheckState.Failed -> t("Failed") to BookedTint
        CheckState.Cancelled -> t("Cancelled") to BookedTint
    }
    SectionCard(onClick = if (ts.state == CheckState.Done) onOpen else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = sel, onCheckedChange = { vm.selected = if (it) vm.selected + tr.number else vm.selected - tr.number })
            CodeBadge(tr.number)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(tr.name.toTitleCase(), fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("${com.livechart.app.data.TimeUtil.hhmmTo12h(tr.dep)} → ${com.livechart.app.data.TimeUtil.hhmmTo12h(tr.arr)} · ${tr.duration}" + if (tr.days.isNotBlank()) " · ${tr.days}" else "",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Pill(label, col, filled = ts.state == CheckState.Done && ts.whole > 0)
        }
        if (ts.runsText.isNotEmpty()) Text(
            "${t("Runs")}: ${ts.runsText}" + if (ts.notRunning) " · " + t("not on this date") else "",
            style = MaterialTheme.typography.labelSmall, color = if (ts.notRunning) BookedTint else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!ts.notRunning) ts.window?.let { w ->
            Text(t(w.label()), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                color = when (w.state) { com.livechart.app.data.ChartWindow.State.Ready -> FreeTint; com.livechart.app.data.ChartWindow.State.NotYet -> PartTint; com.livechart.app.data.ChartWindow.State.Departed -> BookedTint; else -> UnknownTint },
                modifier = Modifier.padding(top = 4.dp))
        }
        if (ts.state == CheckState.Loading) LinearProgressIndicator(progress = { ts.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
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
        ts.message?.takeIf { ts.state != CheckState.Done || ts.failedClasses.isNotEmpty() }?.let {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Text(t(it), style = MaterialTheme.typography.labelSmall, color = if (ts.state == CheckState.Failed) BookedTint else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (ts.state == CheckState.Failed || ts.state == CheckState.NoChart || ts.failedClasses.isNotEmpty()) TextButton(onClick = { vm.checkSelected(setOf(tr.number)) }) { Text(t("Retry")) }
            }
        }
    }
}
