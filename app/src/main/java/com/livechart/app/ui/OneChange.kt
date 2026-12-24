package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.app.Application
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AirlineSeatReclineNormal
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livechart.app.data.BetweenTrain
import com.livechart.app.data.IrctcClient
import com.livechart.app.data.StationDb
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One train of a two-train journey, with its times at the two stations. */
data class Leg(val train: BetweenTrain, val from: String, val to: String, val dep: LocalDateTime, val arr: LocalDateTime)

data class Connection(val a: Leg, val b: Leg) {
    val hub get() = a.to
    val wait: Duration get() = Duration.between(a.arr, b.dep)
    val total: Duration get() = Duration.between(a.dep, b.arr)
}

/** Pure planning steps, kept apart for testing. */
internal object OneChangePlan {
    const val MIN_CHANGE_MIN = 30L
    const val MAX_WAIT_MIN = 8 * 60L

    private fun time(s: String): LocalTime? = Regex("""(\d{1,2}):(\d{2})""").find(s)?.let { safely { LocalTime.of(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }.getOrNull() }

    /** A first-leg train leaving `from` on `date`. */
    fun firstLeg(t: BetweenTrain, from: String, hub: String, date: LocalDate): Leg? {
        val dep = time(t.dep)?.let { LocalDateTime.of(date, it) } ?: return null
        val dur = TrainSearchLogic.travelMinutes(t.duration) ?: return null
        return Leg(t, from, hub, dep, dep.plusMinutes(dur.toLong()))
    }

    /** The second-leg train's first departure from the hub at least 30 minutes after arriving, within 8 hours. */
    fun secondLeg(t: BetweenTrain, hub: String, to: String, after: LocalDateTime): Leg? {
        val tm = time(t.dep) ?: return null
        val dur = TrainSearchLogic.travelMinutes(t.duration) ?: return null
        val earliest = after.plusMinutes(MIN_CHANGE_MIN)
        val dep = listOf(0L, 1L).map { LocalDateTime.of(after.toLocalDate().plusDays(it), tm) }.firstOrNull { !it.isBefore(earliest) } ?: return null
        if (Duration.between(after, dep).toMinutes() > MAX_WAIT_MIN) return null
        return Leg(t, hub, to, dep, dep.plusMinutes(dur.toLong()))
    }

    fun connections(from: String, to: String, hub: String, date: LocalDate, first: List<BetweenTrain>, second: List<BetweenTrain>): List<Connection> =
        first.mapNotNull { firstLeg(it, from, hub, date) }.flatMap { a ->
            second.filter { it.number != a.train.number }.mapNotNull { secondLeg(it, hub, to, a.arr) }.map { b -> Connection(a, b) }
        }

    /**
     * Junctions worth changing at: big stations that the direct trains pass (most first), then big stations close
     * to the straight line between the two ends (at most 30% longer, and not right next to either end).
     */
    fun hubs(from: String, to: String, onRoutes: Map<String, Int>, max: Int = 5): List<String> {
        val a = StationDb.latLon(from)
        val b = StationDb.latLon(to)
        val byRoute = onRoutes.entries.filter { it.key in StationDb.MAJOR && it.key != from && it.key != to }.sortedByDescending { it.value }.map { it.key }
        val byMap = if (a == null || b == null) emptyList() else {
            val direct = StationDb.km(a, b).coerceAtLeast(1.0)
            StationDb.MAJOR.filter { it != from && it != to }.mapNotNull { x ->
                val p = StationDb.latLon(x) ?: return@mapNotNull null
                val d1 = StationDb.km(a, p); val d2 = StationDb.km(p, b)
                if (d1 < 60 || d2 < 60) null else x to (d1 + d2) / direct
            }.filter { it.second <= 1.3 }.sortedBy { it.second }.map { it.first }
        }
        // Several codes can be one city (NDLS/DLI/NZM); keep the first of each city by name.
        val seen = HashSet<String>()
        return (byRoute + byMap).distinct().filter { code ->
            val city = (StationDb.name(code) ?: code).substringBefore(" ").uppercase()
            seen.add(city)
        }.take(max)
    }
}

class OneChangeViewModel(app: Application) : AndroidViewModel(app) {
    private val irctc = IrctcClient(app)
    var results by mutableStateOf<List<Connection>?>(null)
        private set
    var hubs by mutableStateOf<List<String>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var step by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var key = ""

    fun find(from: String, to: String, date: LocalDate, force: Boolean = false) {
        val k = "$from|$to|$date"
        if (!force && k == key && results != null) return
        key = k
        viewModelScope.launch {
            loading = true; error = null; results = null
            try {
                val gate = Semaphore(3)
                // 1) Junctions: from the routes of the direct trains, and from the map.
                step = "Finding junctions on the way…"
                val direct = safely { Ntes.client.trainsBetween(from, to) }.getOrDefault(emptyList())
                val counts = HashMap<String, Int>()
                coroutineScope {
                    direct.take(8).map { t ->
                        async {
                            gate.withPermit { safely { irctc.schedule(t.number) }.getOrNull() }?.let { s ->
                                val i = s.stations.indexOfFirst { it.code == from }
                                val j = s.stations.indexOfFirst { it.code == to }
                                if (i >= 0 && j > i) s.stations.subList(i + 1, j).forEach { st -> synchronized(counts) { counts[st.code] = (counts[st.code] ?: 0) + 1 } }
                            }
                        }
                    }.awaitAll()
                }
                hubs = OneChangePlan.hubs(from, to, counts)
                if (hubs.isEmpty()) { error = "No junction found between these stations."; return@launch }
                // 2) Trains to and from each junction.
                step = "Checking trains via {0}…"
                val all = coroutineScope {
                    hubs.map { h ->
                        async {
                            val first = gate.withPermit { safely { Ntes.client.trainsBetween(from, h) }.getOrDefault(emptyList()) }
                            val second = gate.withPermit { safely { Ntes.client.trainsBetween(h, to) }.getOrDefault(emptyList()) }
                            OneChangePlan.connections(from, to, h, date, first, second)
                        }
                    }.awaitAll().flatten()
                }
                // One connection per pair of trains (the quickest), quickest first.
                var best = all
                    .groupBy { it.a.train.number + "|" + it.b.train.number }.map { (_, l) -> l.minBy { it.total } }
                    .sortedBy { it.total }.take(40)
                // 3) Drop trains that do not run on those days (from each train's route, saved on the phone).
                step = "Checking running days…"
                val runs = HashMap<String, Boolean?>()
                coroutineScope {
                    best.flatMap { listOf(Triple(it.a.train.number, it.a.from, it.a.dep.toLocalDate()), Triple(it.b.train.number, it.b.from, it.b.dep.toLocalDate())) }.distinct().take(50).map { (no, at, d) ->
                        async {
                            val s = gate.withPermit { safely { irctc.schedule(no) }.getOrNull() }
                            val r = s?.let { sc -> sc.runsOnDate(sc.stations.indexOfFirst { it.code == at }, d) }
                            synchronized(runs) { runs["$no|$at|$d"] = r }
                        }
                    }.awaitAll()
                }
                best = best.filter { c ->
                    runs["${c.a.train.number}|${c.a.from}|${c.a.dep.toLocalDate()}"] != false && runs["${c.b.train.number}|${c.b.from}|${c.b.dep.toLocalDate()}"] != false
                }
                // Variety: at most 4 per junction, then the quickest overall.
                results = best.groupBy { it.hub }.flatMap { it.value.take(4) }.sortedBy { it.total }.take(15)
                if (results.isNullOrEmpty()) error = "No connection with a change of 30 minutes to 8 hours on this date."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { e.rethrowIfCancelled();
                error = e.message ?: "Could not reach NTES."
            } finally {
                loading = false
            }
        }
    }
}

private fun hm(d: Duration) = d.toMinutes().let { if (it >= 60) "${it / 60}h ${it % 60}m" else "${it}m" }

@Composable
fun OneChangeScreen(nav: MainViewModel, chart: AppViewModel, route: Route.OneChange) {
    val vm: OneChangeViewModel = viewModel()
    val date = remember(route.date) { safely { LocalDate.parse(route.date) }.getOrDefault(todayIst()) }
    LaunchedEffect(route) { vm.find(route.from, route.to, date) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        GradientTopBar(t("Journeys with one change"), "${route.from} → ${route.to} · ${dayLabelOf(route.date)}", onBack = { nav.back() })
        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                NoteBox(t("When direct trains have no free berth, two trains with a change at a junction on the way often do. Times are from the timetable; check each train's seats after its chart is out."), Brand.blue, "💡")
            }
            if (vm.loading) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(t(vm.step).withArgs(vm.hubs.joinToString(", ")), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (vm.hubs.isNotEmpty()) item {
                Text(t("Junctions checked: {0}").withArgs(vm.hubs.joinToString(", ") { "${it} (${(StationDb.name(it) ?: it).toTitleCase()})" }),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            vm.error?.let { e -> item { SectionCard { Text(t(e)) } } }
            vm.results?.let { list ->
                items(list, key = { it.a.train.number + it.b.train.number + it.hub }) { c -> ConnectionCard(c, onSeats = { leg ->
                    chart.prefill(leg.train.number, leg.from, leg.to, leg.dep.toLocalDate(), null, autoSearch = true)
                    nav.open(Route.Chart)
                }, onLive = { nav.open(Route.Live(it)) }) }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ConnectionCard(c: Connection, onSeats: (Leg) -> Unit, onLive: (String) -> Unit) {
    val tf = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    val df = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t("{0} total · change at {1}").withArgs(hm(c.total), c.hub), fontWeight = FontWeight.Bold)
                Text(t("Wait {0} at {1}").withArgs(hm(c.wait), (StationDb.name(c.hub) ?: c.hub).toTitleCase()), style = MaterialTheme.typography.labelMedium,
                    color = if (c.wait.toMinutes() < 60) Brand.amber else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Pill(c.a.dep.format(df), Brand.blue)
        }
        Spacer(Modifier.height(8.dp))
        LegRow(c.a, tf, onSeats, onLive)
        // How late the first train usually reaches the junction, against the time there is to change.
        val late = rememberDelayStat(c.a.train.number, c.hub)
        val wait = c.wait.toMinutes()
        val (riskText, riskColor) = when {
            late != null && late.avgMin >= wait - 15 -> t("{0} layover · Train 1 is usually {1}m late at {2}: risky").withArgs(hm(c.wait), "${late.avgMin}", c.hub) to Brand.red
            late != null && late.maxMin >= wait -> t("{0} layover · usually fine, but Train 1 was up to {1}m late at {2}").withArgs(hm(c.wait), "${late.maxMin}", c.hub) to Brand.amber
            late != null -> t("{0} layover · Train 1 is usually {1} at {2}: safe").withArgs(hm(c.wait), if (late.avgMin <= 5) t("on time") else "${late.avgMin}m " + t("late"), c.hub) to Brand.green
            wait < 60 -> t("Change trains at {0}").withArgs(c.hub) + " · " + t("short change, a late first train can make you miss it") to Brand.amber
            else -> t("Change trains at {0}").withArgs(c.hub) to MaterialTheme.colorScheme.onSurfaceVariant
        }
        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (riskColor == Brand.red) Icons.Default.Warning else Icons.Default.SwapHoriz, null, Modifier.size(16.dp), tint = riskColor)
            Spacer(Modifier.width(6.dp))
            Text(riskText, style = MaterialTheme.typography.labelSmall, color = riskColor, fontWeight = if (riskColor == Brand.red) FontWeight.Bold else FontWeight.Normal)
        }
        LegRow(c.b, tf, onSeats, onLive)
    }
}

@Composable
private fun LegRow(l: Leg, tf: DateTimeFormatter, onSeats: (Leg) -> Unit, onLive: (String) -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${l.train.number} · ${l.train.name.toTitleCase()}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 4.dp))
                Text("${l.from} ${l.dep.format(tf)} → ${l.to} ${l.arr.format(tf)}" + if (l.arr.toLocalDate() != l.dep.toLocalDate()) " (+1)" else "",
                    style = MaterialTheme.typography.bodySmall)
                DelayBadge(l.train.number, l.from, Modifier.padding(top = 2.dp))
                Text(t("Live status"), color = Brand.blue, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 2.dp).clip(RoundedCornerShape(6.dp)).clickable { onLive(l.train.number) })
            }
            FilledTonalButton(onClick = { onSeats(l) }, contentPadding = PaddingValues(horizontal = 10.dp)) {
                Icon(Icons.Default.AirlineSeatReclineNormal, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(t("Seats"))
            }
        }
    }
}
