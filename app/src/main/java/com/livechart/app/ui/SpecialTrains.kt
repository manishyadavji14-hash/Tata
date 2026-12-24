package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livechart.app.data.BetweenTrain
import com.livechart.app.data.IrctcClient
import com.livechart.app.data.NtesStation
import com.livechart.app.data.RecentSearch
import com.livechart.app.data.StationDb
import com.livechart.app.data.TimeUtil
import com.livechart.app.data.TrainAlerts
import com.livechart.app.data.TrainInstance
import com.livechart.app.data.TrainListItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Whether a train has a run on the move, just finished, or about to start (from NTES's list of runs). */
enum class RunKind { Running, Recent, Soon, Idle }

data class RunState(val kind: RunKind, val text: String) {
    /** "Currently running": on the move, finished in the last 2 days or starting by tomorrow. */
    val active get() = kind != RunKind.Idle
}

/** Reads NTES's runs of a train (start dates with a status: 0 not started, 1 running, others finished). */
internal fun runStateOf(list: List<TrainInstance>, today: LocalDate): RunState {
    val f = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    val dated = list.mapNotNull { i -> TimeUtil.parseNtesDate(i.startDate)?.let { it to i } }
    dated.firstOrNull { it.second.status == 1 }?.let { (d, _) -> return RunState(RunKind.Running, "Running now · started ${d.format(f)}") }
    val soon = dated.filter { it.second.status == 0 && !it.first.isBefore(today) && !it.first.isAfter(today.plusDays(1)) }.minByOrNull { it.first }
    if (soon != null) return RunState(RunKind.Soon, if (soon.first == today) "Starts today" else "Starts tomorrow")
    val recent = dated.filter { it.second.status != 0 && !it.first.isBefore(today.minusDays(2)) && !it.first.isAfter(today) }.maxByOrNull { it.first }
    if (recent != null) return RunState(RunKind.Recent, "Last ran ${recent.first.format(f)}")
    return RunState(RunKind.Idle, "No run in the last 3 days")
}

class SpecialsViewModel(app: Application) : AndroidViewModel(app) {
    private val irctc = IrctcClient(app)
    var from by mutableStateOf<Pair<String, String>?>(null)
    var to by mutableStateOf<Pair<String, String>?>(null)
    var date by mutableStateOf(todayIst())
        private set
    /** Specials between the two stations (NTES), with times at those stations. Null = no route searched. */
    var route by mutableStateOf<List<BetweenTrain>?>(null)
        private set
    var routeLoading by mutableStateOf(false)
        private set
    var routeError by mutableStateOf<String?>(null)
        private set
    var runs by mutableStateOf<Map<String, RunState>>(emptyMap())
        private set
    var checking by mutableStateOf<Set<String>>(emptySet())
        private set
    /** Train -> runs on the chosen date at the boarding station. `byWeekday` = only the weekly days were known. */
    var onDate by mutableStateOf<Map<String, Boolean>>(emptyMap())
        private set
    var byWeekday by mutableStateOf(false)
        private set
    private var routeJob: Job? = null
    private val gate = Semaphore(4)
    private val runsAt = HashMap<String, Long>()

    fun loadRoute() {
        val f = from ?: return; val t = to ?: return
        routeJob?.cancel()
        routeJob = viewModelScope.launch {
            routeLoading = true; routeError = null; route = null; onDate = emptyMap()
            try {
                val list = Ntes.client.trainsBetween(f.first, t.first).filter { TrainAlerts.isSpecial(TrainListItem(it.number, it.name)) }
                route = list
                if (list.isEmpty()) routeError = "No special trains between {0} and {1}."
                checkRuns(list.map { it.number })
                checkDate()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { e.rethrowIfCancelled();
                routeError = e.message ?: "Could not reach NTES."
            } finally {
                routeLoading = false
            }
        }
    }

    fun changeDate(d: LocalDate) {
        date = d
        if (route != null) viewModelScope.launch { checkDate() }
    }

    /**
     * Which route specials run on the chosen date. IRCTC's booking search for that date is asked first (it knows
     * each special's run period). When it cannot be reached, the weekly running days from each train's route are
     * used instead, which cannot tell that a special has stopped running.
     */
    private suspend fun checkDate() {
        val f = from ?: return; val t = to ?: return
        val list = route ?: return
        val day = date
        val booked = safely { irctc.trainsBetween(f.first, t.first, day).map { it.number }.toSet() }.getOrNull()
        if (booked != null && booked.isNotEmpty()) {
            byWeekday = false
            onDate = list.associate { it.number to (it.number in booked) }
            return
        }
        byWeekday = true
        val out = HashMap<String, Boolean>()
        list.forEach { tr ->
            gate.withPermit {
                val s = safely { irctc.schedule(tr.number) }.getOrNull() ?: return@withPermit
                val i = s.stations.indexOfFirst { it.code == f.first }
                s.runsOnDate(i, day)?.let { out[tr.number] = it }
            }
        }
        if (day == date) onDate = out
    }

    /** NTES's runs of each train (at most every 10 minutes per train). */
    fun checkRuns(numbers: List<String>) {
        val today = todayIst()
        numbers.distinct().forEach { no ->
            if (no in checking || (runsAt[no]?.let { System.currentTimeMillis() - it < 600_000 } == true)) return@forEach
            runsAt[no] = System.currentTimeMillis()
            checking = checking + no
            viewModelScope.launch {
                val st = gate.withPermit { safely { runStateOf(Ntes.client.instances(no).second, today) }.getOrNull() }
                if (st != null) runs = runs + (no to st) else runsAt.remove(no)
                checking = checking - no
            }
        }
    }

    fun clearRoute() {
        routeJob?.cancel()
        route = null; routeError = null; onDate = emptyMap(); routeLoading = false
    }
}

/** Special trains: on a route with times and running status, or the full list with search and types. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpecialTrainsScreen(nav: MainViewModel, chart: AppViewModel) {
    val ctx = LocalContext.current
    val vm: SpecialsViewModel = viewModel()
    LaunchedEffect(Unit) {
        chart.ensureTrainList()
        // Start from the user's journey: most people want the specials on their own route.
        if (vm.from == null && vm.to == null && nav.journeyFrom != null && nav.journeyTo != null) {
            vm.from = nav.journeyFrom; vm.to = nav.journeyTo; vm.loadRoute()
        }
    }
    var mode by rememberSaveable { mutableIntStateOf(0) } // 0 = on a route, 1 = all specials
    var kind by remember { mutableStateOf<TrainAlerts.SpecialKind?>(null) }
    var q by remember { mutableStateOf("") }
    var runningOnly by rememberSaveable { mutableStateOf(false) }
    var dateOnly by rememberSaveable { mutableStateOf(false) }
    var pick by remember { mutableStateOf<String?>(null) }
    val fresh = remember(chart.trainList) { TrainAlerts.newSpecials(ctx) }
    val specials = remember(chart.trainList) {
        chart.trainList.filter { TrainAlerts.isSpecial(it) }.map { it to TrainAlerts.specialKind(it.name) }
            .sortedWith(compareBy({ if (it.first.number in fresh) 0 else 1 }, { it.first.number }))
    }
    val recentStations = nav.searches.filter { it.kind == "station" }.map { NtesStation(it.a, it.title) }

    // The list in "All specials" after search and type; "Currently running" needs NTES per train, so only small lists.
    val allShown = specials.filter { (tr, k) -> (kind == null || k == kind) && (q.isBlank() || tr.number.startsWith(q) || tr.name.contains(q, true)) }
    val canCheckAll = allShown.size <= 60
    LaunchedEffect(mode, runningOnly, allShown.map { it.first.number }.take(61)) {
        if (mode == 1 && runningOnly && canCheckAll) vm.checkRuns(allShown.map { it.first.number })
    }

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
            title = { Column { Text(t("Special trains"), fontWeight = FontWeight.Bold); Text("${specials.size} ${t("running or announced")}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) } },
            actions = { IconButton(onClick = { chart.refreshTrainList(); if (mode == 0) vm.loadRoute() }) { Icon(Icons.Default.Refresh, t("Refresh")) } },
        )
    }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { SegmentedControl(listOf(t("On my route") to Icons.Default.Route, t("All specials") to Icons.Default.Train), mode, { mode = it }) }
            if (mode == 0) {
                item {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                PickLine(Icons.Default.TripOrigin, vm.from, t("From station"), Brand.green) { pick = "from" }
                                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                PickLine(Icons.Default.Flag, vm.to, t("To station"), Brand.red) { pick = "to" }
                            }
                            IconButton(onClick = { val f = vm.from; vm.from = vm.to; vm.to = f; vm.loadRoute() }) { Icon(Icons.Default.SwapVert, t("Swap"), tint = Brand.blue) }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(t("Journey date (at your boarding station)"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        DayChips(vm.date, { vm.changeDate(it) }, yesterday = false)
                        Spacer(Modifier.height(10.dp))
                        PrimaryCta(t("Show special trains"), Icons.Default.Search, enabled = vm.from != null && vm.to != null, loading = vm.routeLoading, onClick = { vm.loadRoute() })
                    }
                }
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = runningOnly, onClick = { runningOnly = !runningOnly }, label = { Text(t("Currently running")) },
                            leadingIcon = { if (runningOnly) Icon(Icons.Default.Check, null, Modifier.size(16.dp)) })
                        FilterChip(selected = dateOnly, onClick = { dateOnly = !dateOnly }, label = { Text(t("Runs on {0}").withArgs(dayLabelOf(vm.date.toString()))) },
                            leadingIcon = { if (dateOnly) Icon(Icons.Default.Check, null, Modifier.size(16.dp)) })
                    }
                }
                val list = vm.route
                if (vm.routeLoading) item { SkeletonCards(3) }
                vm.routeError?.let { e -> item { Text(t(e).withArgs(vm.from?.first.orEmpty(), vm.to?.first.orEmpty()), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)) } }
                if (list != null) {
                    val shown = list.filter { tr ->
                        (!runningOnly || vm.runs[tr.number]?.active != false) && (!dateOnly || vm.onDate[tr.number] != false)
                    }.sortedWith(compareBy({ runRank(vm.runs[it.number]) }, { it.dep }))
                    item {
                        Text(
                            t("{0} of {1} specials on this route").withArgs("${shown.size}", "${list.size}") +
                                if (dateOnly && vm.byWeekday) " · " + t("date checked by weekly running days only") else "",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(shown, key = { "r-" + it.number }) { tr ->
                        SpecialRow(
                            tr.number, tr.name, TrainAlerts.specialKind(tr.name), tr.number in fresh, vm.runs[tr.number], tr.number in vm.checking,
                            times = "${tr.from.ifBlank { vm.from?.first.orEmpty() }} ${tr.dep} → ${tr.to.ifBlank { vm.to?.first.orEmpty() }} ${tr.arr}" +
                                (TrainSearchLogic.travelMinutes(tr.duration)?.let { m -> " · ${m / 60}h ${m % 60}m" } ?: ""),
                            onDate = vm.onDate[tr.number], dateLabel = dayLabelOf(vm.date.toString()),
                            onSeats = {
                                val f = vm.from ?: return@SpecialRow; val tt = vm.to ?: return@SpecialRow
                                chart.prefill(tr.number, f.first, tt.first, vm.date, null, autoSearch = true); nav.open(Route.Chart)
                            },
                        ) { nav.open(Route.Live(tr.number, null, vm.from?.first, vm.to?.first, vm.date.toString())) }
                    }
                }
            } else {
                item {
                    OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text(t("Train No. / Train Name")) }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) })
                }
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = runningOnly, onClick = { runningOnly = !runningOnly }, label = { Text(t("Currently running")) },
                            leadingIcon = { if (runningOnly) Icon(Icons.Default.Check, null, Modifier.size(16.dp)) })
                        FilterChip(selected = kind == null, onClick = { kind = null }, label = { Text("${t("All")} ${specials.size}") })
                        TrainAlerts.SpecialKind.entries.forEach { k ->
                            val n = specials.count { it.second == k }
                            if (n > 0) FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text("${t(k.label)} $n") })
                        }
                    }
                }
                if (chart.trainList.isEmpty()) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (runningOnly && !canCheckAll) item {
                    NoteBox(t("{0} trains are too many to check one by one. Search a name or number, pick a type, or use On my route.").withArgs("${allShown.size}"), Brand.amber)
                }
                val shown = if (runningOnly && canCheckAll) allShown.filter { vm.runs[it.first.number]?.active != false } else allShown
                item {
                    Text(t("Train numbers starting with 0 and names with SPL are special trains. The list refreshes every day; new ones are marked NEW."),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(shown.take(400), key = { "a-" + it.first.number }) { (tr, k) ->
                    SpecialRow(tr.number, tr.name, k, tr.number in fresh, vm.runs[tr.number], tr.number in vm.checking) { nav.open(Route.Live(tr.number)) }
                }
                if (shown.size > 400) item { Text(t("Showing 400 of {0}. Search to narrow the list.").withArgs("${shown.size}"), style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
    pick?.let { which ->
        StationSearchDialog(recentStations, onPick = { s ->
            pick = null
            val picked = s.code to (StationDb.name(s.code) ?: s.name).toTitleCase()
            nav.addSearch(RecentSearch("station", picked.second, "", s.code, ""))
            if (which == "from") vm.from = picked else vm.to = picked
            if (vm.from != null && vm.to != null) vm.loadRoute()
        }, onDismiss = { pick = null })
    }
}

private fun runRank(r: RunState?) = when (r?.kind) { RunKind.Running -> 0; RunKind.Soon -> 1; RunKind.Recent -> 2; null -> 3; RunKind.Idle -> 4 }

private fun runColor(k: RunKind) = when (k) {
    RunKind.Running -> Color(0xFF1E9E66)
    RunKind.Soon -> Color(0xFFB7791F)
    RunKind.Recent -> Color(0xFF2F5BEA)
    RunKind.Idle -> Color(0xFF8A8F98)
}

@Composable
private fun PickLine(icon: androidx.compose.ui.graphics.vector.ImageVector, v: Pair<String, String>?, hint: String, tint: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        if (v != null) {
            CodeBadge(v.first, 48)
            Text("  " + (StationDb.name(v.first) ?: v.second).toTitleCase(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SpecialRow(
    number: String, name: String, k: TrainAlerts.SpecialKind, isNew: Boolean, run: RunState?, checking: Boolean,
    times: String? = null, onDate: Boolean? = null, dateLabel: String = "", onSeats: (() -> Unit)? = null, onOpen: () -> Unit,
) {
    SectionCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CodeBadge(number)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(name.toTitleCase(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t(k.label), style = MaterialTheme.typography.labelSmall, color = specialColor(k))
            }
            if (isNew) Pill(t("NEW"), Color(0xFFD81B60), filled = true)
        }
        if (times != null) Text(times, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                run != null -> {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(runColor(run.kind)))
                    Text(runLabel(run), style = MaterialTheme.typography.labelMedium, color = runColor(run.kind), fontWeight = FontWeight.SemiBold)
                }
                checking -> { CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp); Text(t("Checking runs…"), style = MaterialTheme.typography.labelMedium) }
            }
            if (onDate != null) Pill(if (onDate) "✓ $dateLabel" else t("Not on {0}").withArgs(dateLabel), if (onDate) Brand.green else UnknownTint)
            Spacer(Modifier.weight(1f))
            if (onSeats != null) Text(t("Seats"), color = Brand.blue, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onSeats).padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
}

/** "Running now", "Starts tomorrow", "Last ran Sun 14 Dec" in the user's language. */
@Composable
private fun runLabel(r: RunState): String = when (r.kind) {
    RunKind.Running -> t("Running now")
    RunKind.Soon -> if (r.text == "Starts today") t("Starts today") else t("Starts tomorrow")
    RunKind.Recent -> t("Last ran {0}").withArgs(r.text.removePrefix("Last ran "))
    RunKind.Idle -> t("No run in the last 3 days")
}
