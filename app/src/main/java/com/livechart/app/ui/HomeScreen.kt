package com.livechart.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AirlineSeatReclineNormal
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.EventSeat
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShareLocation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.TripOrigin
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.livechart.app.data.ChartWindow
import com.livechart.app.data.NtesStation
import com.livechart.app.data.RecentJourney
import com.livechart.app.data.RecentSearch
import com.livechart.app.data.StationDb
import com.livechart.app.data.TimeUtil
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "CNB|Kanpur Central" -> ("CNB", "Kanpur Central"). */
internal fun stationOf(s: String): Pair<String, String> {
    val p = s.split("|", limit = 2)
    return p[0] to p.getOrElse(1) { p[0] }.ifBlank { p[0] }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(nav: MainViewModel, chart: AppViewModel) {
    val from = nav.journeyFrom
    val to = nav.journeyTo
    var pick by remember { mutableStateOf<String?>(null) } // "from", "to", "station", "all"
    val today = todayIst()
    // A day chosen yesterday (or earlier) is not "today" any more after midnight.
    val day = nav.planDate.takeIf { !it.isBefore(today.minusDays(10)) } ?: today
    val recentStations = nav.searches.filter { it.kind == "station" }.map { NtesStation(it.a, it.title) }
    val recentRoutes = nav.searches.filter { it.kind == "between" }
    val recentTrains = nav.searches.filter { it.kind == "train" }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // Header with one search box for everything
        Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF1A237E), Color(0xFF4527A0), Color(0xFF6A1B9A)))).padding(16.dp)) {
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

        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // Journey planner: the main job of the app. The stations stay as the user left them.
            SectionCard {
                Text(t("Plan your journey"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(t("Trains, live status and vacant seats between two stations"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        StationRow(Icons.Default.TripOrigin, VacantGreen, from, t("From station")) { pick = "from" }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        StationRow(Icons.Default.Flag, LateRed, to, t("To station")) { pick = "to" }
                    }
                    Surface(onClick = { nav.setJourney(to, from) }, shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.padding(start = 6.dp)) {
                        Icon(Icons.Default.SwapVert, t("Swap"), Modifier.padding(10.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                Spacer(Modifier.height(10.dp))
                DayChips(day, { nav.planDate = it })
                if (recentRoutes.isNotEmpty()) {
                    Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        recentRoutes.take(8).forEach { r ->
                            val a = stationOf(r.a)
                            val b = stationOf(r.b)
                            val current = a.first == from?.first && b.first == to?.first
                            AssistChip(
                                onClick = { nav.setJourney(a, b) },
                                label = { Text("${a.first} → ${b.first}") },
                                leadingIcon = { Icon(Icons.Default.History, null, Modifier.size(16.dp)) },
                                colors = if (current) AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else AssistChipDefaults.assistChipColors(),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        val f = from ?: return@Button; val tt = to ?: return@Button
                        nav.rememberRoute(f, tt)
                        nav.open(Route.SeatsAll(f.first, f.second, tt.first, tt.second, autoCheck = true, date = day.toString()))
                    },
                    enabled = from != null && to != null,
                    colors = solidButton(Color(0xFF1B873F)),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) { Icon(Icons.Default.AirlineSeatReclineNormal, null); Spacer(Modifier.size(8.dp)); Text(t("Find vacant seats"), fontWeight = FontWeight.SemiBold) }
                OutlinedButton(
                    onClick = {
                        val f = from ?: return@OutlinedButton; val tt = to ?: return@OutlinedButton
                        nav.rememberRoute(f, tt)
                        // Today shows all dates, like other train apps; any other day is carried over.
                        nav.open(Route.Between(f.first, f.second, tt.first, tt.second, date = if (day != today) day.toString() else null))
                    },
                    enabled = from != null && to != null,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(48.dp),
                ) { Icon(Icons.Default.Train, null); Spacer(Modifier.size(8.dp)); Text(t("Find trains"), fontWeight = FontWeight.SemiBold) }
            }

            // Recently viewed trains, one tap back to their live status (like Where is my Train)
            if (recentTrains.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("Recently viewed trains"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { nav.clearSearches("train") }) { Text(t("Clear")) }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(end = 4.dp)) {
                        items(recentTrains, key = { it.a }) { r ->
                            RecentTrainCard(r, onOpen = { nav.open(Route.Live(r.a)) }, onRemove = { nav.removeSearch(r) })
                        }
                    }
                }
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
                SectionCard {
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
                    Text(t("Charts come out about 10 hours before the train leaves its first station; for trains leaving between 5 AM and 2 PM, around 8 PM the night before."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Recent stations: one tap opens the live station board
            if (recentStations.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("Recent stations"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { nav.clearSearches("station") }) { Text(t("Clear")) }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        recentStations.take(12).forEach { s ->
                            AssistChip(
                                onClick = { nav.open(Route.Board(s.code, s.name, nav.boardHours)) },
                                label = { Text("${s.code} · ${(StationDb.name(s.code) ?: s.name).toTitleCase()}", maxLines = 1) },
                                leadingIcon = { Icon(Icons.Default.LocationOn, null, Modifier.size(16.dp)) },
                            )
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
        "from", "to", "station" -> StationSearchDialog(recentStations, onPick = { s ->
            val which = pick
            pick = null
            val name = (StationDb.name(s.code) ?: s.name).toTitleCase()
            nav.addSearch(RecentSearch("station", name, "", s.code, ""))
            val picked = s.code to name
            when (which) {
                // Picking the station already at the other end swaps them instead of making a zero-length trip.
                "from" -> nav.setJourney(picked, if (to?.first == s.code) from else to)
                "to" -> nav.setJourney(if (from?.first == s.code) to else from, picked)
                else -> nav.open(Route.Board(s.code, name, nav.boardHours))
            }
        }, onDismiss = { pick = null })
    }
}

@Composable
private fun StationRow(icon: ImageVector, tint: Color, value: Pair<String, String>?, hint: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(10.dp))
        if (value != null) {
            CodeBadge(value.first, 48)
            Spacer(Modifier.size(10.dp))
            Text((StationDb.name(value.first) ?: value.second).toTitleCase(), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun RecentTrainCard(r: RecentSearch, onOpen: () -> Unit, onRemove: () -> Unit) {
    Surface(
        onClick = onOpen, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Column(Modifier.width(190.dp).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CodeBadge(r.a, 52)
                Spacer(Modifier.weight(1f))
                Icon(
                    Icons.Default.Close, t("Remove"),
                    Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onRemove).padding(7.dp),
                    tint = MaterialTheme.colorScheme.outline,
                )
            }
            Text(r.title.toTitleCase(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, end = 8.dp))
            Text(r.subtitle.ifEmpty { " " }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ShareLocation, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(4.dp))
                Text(t("Live status"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Service(icon: ImageVector, label: String, bg: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).background(bg, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color(0xFF1A237E))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** A recent seat search whose chart is not out yet: when it is expected, with an alert switch. */
@Composable
private fun ChartComingRow(j: RecentJourney, nav: MainViewModel, chart: AppViewModel) {
    val now = TimeUtil.nowIst()
    val srcDep = if (j.srcDepartureMs > 0) LocalDateTime.ofInstant(Instant.ofEpochMilli(j.srcDepartureMs), TimeUtil.IST) else null
    val chartAt = srcDep?.let { ChartWindow.chartTime(it) }
    val open = chartAt == null || !now.isBefore(chartAt)
    val tf = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${j.trainNo}  ${j.from} → ${j.to}", fontWeight = FontWeight.Bold)
            Text("${t("Leaves")} ${j.date} ${t("at")} ${j.departure}", style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(if (open) VacantGreen else Color(0xFFE0A100), CircleShape))
                Spacer(Modifier.size(6.dp))
                val txt = if (open || chartAt == null) t("Chart may be out now") else {
                    val mins = Duration.between(now, chartAt).toMinutes().coerceAtLeast(0)
                    "${t("Chart expected")} ${chartAt.format(tf)} · ${t("in")} ${mins / 60}h ${mins % 60}m"
                }
                Text(txt, style = MaterialTheme.typography.bodySmall, color = if (open) VacantGreen else Color(0xFFB07800))
            }
        }
        if (open) {
            Button(onClick = {
                chart.prefill(j.trainNo, j.from, j.to, runCatching { java.time.LocalDate.parse(j.date) }.getOrNull(), null, autoSearch = true)
                nav.goTab(Tab.Seats)
            }, colors = solidButton(Color(0xFF1B873F))) { Text(t("Seats")) }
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
