package com.livechart.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AirlineSeatReclineNormal
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.EventSeat
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.TripOrigin
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.livechart.app.data.NtesStation
import com.livechart.app.data.RecentJourney
import com.livechart.app.data.RecentSearch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(nav: MainViewModel, chart: AppViewModel) {
    var from by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    var to by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    var pick by remember { mutableStateOf<String?>(null) } // "from", "to", "station", "train", "all"
    var dayOffset by rememberSaveable { mutableStateOf(0L) }
    val recentStations = nav.searches.filter { it.kind == "station" }.map { NtesStation(it.a, it.title) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // Header with one search box for everything
        Column(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF1A237E), Color(0xFF4527A0), Color(0xFF6A1B9A)))).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Livechart", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(t("Vacant berths after the chart, live trains, PNR"), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f))
                }
                FilledTonalButton(onClick = { nav.open(Route.Assistant) }, colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color.White.copy(alpha = 0.18f), contentColor = Color.White)) {
                    Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp)); Spacer(Modifier.size(4.dp)); Text(t("Ask AI"))
                }
                IconButton(onClick = { nav.open(Route.Settings) }) { Icon(Icons.Default.Settings, t("Settings"), tint = Color.White) }
            }
            Spacer(Modifier.height(12.dp))
            Surface(shape = RoundedCornerShape(28.dp), color = Color.White, modifier = Modifier.fillMaxWidth().clickable { pick = "all" }) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Search, null, tint = Color(0xFF4527A0))
                    Spacer(Modifier.size(10.dp))
                    Text(t("Train, route, station or PNR"), color = Color(0xFF555B73), modifier = Modifier.weight(1f))
                    Icon(Icons.Default.ArrowForward, null, tint = Color(0xFF4527A0))
                }
            }
        }

        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Journey planner: the main job of the app
            SectionCard {
                Text(t("Find a seat for your journey"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(t("Checks every train between two stations whose chart is out"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        StationRow(Icons.Default.TripOrigin, from, t("From station")) { pick = "from" }
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        StationRow(Icons.Default.Flag, to, t("To station")) { pick = "to" }
                    }
                    IconButton(onClick = { val f = from; from = to; to = f }) { Icon(Icons.Default.SwapVert, t("Swap")) }
                }
                Spacer(Modifier.height(8.dp))
                val today = java.time.LocalDate.now()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(t("Today") to 0L, t("Tomorrow") to 1L).forEach { (l, n) -> FilterChip(selected = dayOffset == n, onClick = { dayOffset = n }, label = { Text(l) }) }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        val f = from ?: return@Button; val tt = to ?: return@Button
                        nav.addSearch(RecentSearch("between", "${f.first} → ${tt.first}", "${f.second} → ${tt.second}", "${f.first}|${f.second}", "${tt.first}|${tt.second}"))
                        nav.open(Route.SeatsAll(f.first, f.second, tt.first, tt.second, autoCheck = true, date = today.plusDays(dayOffset).toString()))
                    },
                    enabled = from != null && to != null,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B873F)),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) { Icon(Icons.Default.AirlineSeatReclineNormal, null); Spacer(Modifier.size(8.dp)); Text(t("Find vacant seats")) }
                OutlinedButton(
                    onClick = {
                        val f = from ?: return@OutlinedButton; val tt = to ?: return@OutlinedButton
                        nav.addSearch(RecentSearch("between", "${f.first} → ${tt.first}", "${f.second} → ${tt.second}", "${f.first}|${f.second}", "${tt.first}|${tt.second}"))
                        // "Tomorrow" carries over; the default shows all dates, like other train apps.
                        nav.open(Route.Between(f.first, f.second, tt.first, tt.second, date = if (dayOffset != 0L) today.plusDays(dayOffset).toString() else null))
                    },
                    enabled = from != null && to != null,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                ) { Icon(Icons.Default.Train, null); Spacer(Modifier.size(8.dp)); Text(t("Find trains")) }
            }

            // Services
            Text(t("Services"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp), maxItemsInEachRow = 4) {
                Service(Icons.Default.EventSeat, t("One train's seats"), Color(0xFFE3ECFF), Modifier.weight(1f)) { nav.goTab(Tab.Seats) }
                Service(Icons.Default.Train, t("Live status"), Color(0xFFFFEBDD), Modifier.weight(1f)) { nav.goTab(Tab.Live) }
                Service(Icons.Default.ConfirmationNumber, t("PNR status"), Color(0xFFDDF0FF), Modifier.weight(1f)) { nav.goTab(Tab.Pnr) }
                Service(Icons.Default.LocationOn, t("Live station"), Color(0xFFFFF3CC), Modifier.weight(1f)) { pick = "station" }
                Service(Icons.Default.Map, t("Train map"), Color(0xFFD7F2F7), Modifier.weight(1f)) { nav.open(Route.Map()) }
                Service(Icons.Default.Alarm, t("Alarms"), Color(0xFFFFE8CC), Modifier.weight(1f)) { nav.open(Route.Alarms) }
                Service(Icons.Default.Star, t("Special trains"), Color(0xFFFCE4EC), Modifier.weight(1f)) { nav.open(Route.Specials) }
                Service(Icons.Default.Speed, t("Speedometer"), Color(0xFFFFE0E3), Modifier.weight(1f)) { nav.open(Route.Speedometer) }
            }

            // Chart coming up
            val upcoming = nav.journeys.filter { it.srcDepartureMs == 0L || System.currentTimeMillis() < it.srcDepartureMs + 30 * 3600_000L }
            if (upcoming.isNotEmpty()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(36.dp).background(Color(0xFFFFF3CC), RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.HourglassTop, null, tint = Color(0xFFB07800))
                            }
                            Spacer(Modifier.size(10.dp))
                            Column {
                                Text(t("Chart coming up"), fontWeight = FontWeight.SemiBold)
                                Text(t("For trains you searched recently"), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        upcoming.take(5).forEach { j ->
                            HorizontalDivider(Modifier.padding(vertical = 10.dp))
                            ChartComingRow(j, nav, chart)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(t("Charts come out 4–8 hours before the train leaves its first station."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // Search history
            if (nav.searches.isNotEmpty()) {
                Card {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(t("SEARCH HISTORY"), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                            TextButton(onClick = { nav.clearSearches() }) { Text(t("Clear")) }
                        }
                        nav.searches.take(8).forEach { s ->
                            Row(
                                Modifier.fillMaxWidth().clickable { openSearch(s, nav) }.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    when (s.kind) { "train" -> s.a; "station" -> s.a; else -> "" },
                                    fontWeight = FontWeight.Bold, modifier = Modifier.width(64.dp),
                                )
                                Text(s.title, modifier = Modifier.weight(1f), maxLines = 1)
                                Text(s.subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Color(0xFF2E9E5B))
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }

            Text(
                t("Livechart shows public Indian Railways data for information only. Not affiliated with IRCTC or Indian Railways."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (pick == "all") UniversalSearchDialog(nav, chart) { pick = null }
    when (pick) {
        "train" -> TrainSearchDialog(nav.searches, chart.trainList, onPick = { tr ->
            pick = null
            nav.addSearch(RecentSearch("train", tr.name, if (tr.src.isNotEmpty()) "${tr.src} - ${tr.dst}" else "", tr.number, ""))
            nav.open(Route.Live(tr.number))
        }, onDismiss = { pick = null })
        "from", "to", "station" -> StationSearchDialog(recentStations, onPick = { s ->
            val which = pick
            pick = null
            nav.addSearch(RecentSearch("station", s.name, "", s.code, ""))
            when (which) {
                "from" -> from = s.code to s.name
                "to" -> to = s.code to s.name
                else -> nav.open(Route.Board(s.code, s.name, 8))
            }
        }, onDismiss = { pick = null })
    }
}

private fun openSearch(s: RecentSearch, nav: MainViewModel) {
    when (s.kind) {
        "train" -> nav.open(Route.Live(s.a))
        "station" -> nav.open(Route.Board(s.a, s.title))
        "between" -> {
            val fp = s.a.split("|")
            val tp = s.b.split("|")
            val fc = fp[0]; val fn = fp.getOrElse(1) { fc }
            val tc = tp[0]; val tn = tp.getOrElse(1) { tc }
            nav.open(Route.Between(fc, fn, tc, tn))
        }
    }
}

@Composable
private fun StationRow(icon: ImageVector, value: Pair<String, String>?, hint: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(10.dp))
        if (value != null) {
            CodeBadge(value.first, 48)
            Spacer(Modifier.size(10.dp))
            Text(value.second, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        } else {
            Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Service(icon: ImageVector, label: String, bg: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).background(bg, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color(0xFF1A237E))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun ChartComingRow(j: RecentJourney, nav: MainViewModel, chart: AppViewModel) {
    val now = System.currentTimeMillis()
    val src = j.srcDepartureMs
    val open = src == 0L || now >= src - 8 * 3600_000L
    val tf = SimpleDateFormat("HH:mm", Locale.ENGLISH)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${j.trainNo}  ${j.from} → ${j.to}", fontWeight = FontWeight.Bold)
            Text("${t("Leaves")} ${j.date} ${t("at")} ${j.departure}", style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(if (open) Color(0xFF2E9E5B) else Color(0xFFE0A100), CircleShape))
                Spacer(Modifier.size(6.dp))
                val txt = if (open) t("Chart may be out now") else {
                    val mins = (src - 4 * 3600_000L - now) / 60000
                    "${t("Chart expected")} ${tf.format(Date(src - 8 * 3600_000L))} – ${tf.format(Date(src - 4 * 3600_000L))} · ${t("in")} ${mins / 60}h ${mins % 60}m"
                }
                Text(txt, style = MaterialTheme.typography.bodySmall, color = if (open) Color(0xFF2E9E5B) else Color(0xFFB07800))
            }
        }
        if (open) {
            Button(onClick = {
                chart.prefill(j.trainNo, j.from, j.to, runCatching { java.time.LocalDate.parse(j.date) }.getOrNull(), null, autoSearch = true)
                nav.goTab(Tab.Seats)
            }) { Text(t("Find vacant seats")) }
        } else {
            OutlinedButton(onClick = { nav.toggleAlert(j) }) {
                Icon(if (j.alert) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone, null, Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text(if (j.alert) t("Alert on") else t("Alert me"))
            }
        }
        IconButton(onClick = { nav.removeJourney(j) }) { Icon(Icons.Default.Close, t("Remove"), Modifier.size(18.dp)) }
    }
}
