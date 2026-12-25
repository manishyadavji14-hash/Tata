package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AirlineSeatReclineNormal
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShareLocation
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Train
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livechart.app.data.ChartWindow
import com.livechart.app.data.NtesStation
import com.livechart.app.data.RecentJourney
import com.livechart.app.data.RecentSearch
import com.livechart.app.data.StationDb
import com.livechart.app.data.TimeUtil
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "CNB|Kanpur Central" -> ("CNB", "Kanpur Central"). */
internal fun stationOf(s: String): Pair<String, String> {
    val p = s.split("|", limit = 2)
    return p[0] to p.getOrElse(1) { p[0] }.ifBlank { p[0] }
}

@Composable
fun HomeScreen(nav: MainViewModel, chart: AppViewModel) {
    val from = nav.journeyFrom
    val to = nav.journeyTo
    var pick by remember { mutableStateOf<String?>(null) } // "from", "to", "station", "all"
    val today = todayIst()
    // A day chosen long ago is not useful any more.
    val day = nav.planDate.takeIf { !it.isBefore(today.minusDays(10)) } ?: today
    val recentStations = nav.searches.filter { it.kind == "station" }.map { NtesStation(it.a, it.title) }
    val recentRoutes = nav.searches.filter { it.kind == "between" }
    val recentTrains = nav.searches.filter { it.kind == "train" }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState())) {
        GradientHeader {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Livechart 🚆", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(t("Vacant berths after the chart, live trains, PNR"), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.88f))
                }
                GlassPill(t("Ask AI"), "✨") { nav.open(Route.Assistant) }
                IconButton(onClick = { nav.open(Route.Settings) }) { Icon(Icons.Default.Settings, t("Settings"), tint = Color.White) }
            }
            Spacer(Modifier.height(14.dp))
            Surface(onClick = { pick = "all" }, shape = RoundedCornerShape(50), color = Color.White, shadowElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("🔍", fontSize = 18.sp)
                    Spacer(Modifier.size(10.dp))
                    Text(t("Train, route, station or PNR"), color = Color(0xFF6B7385), modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color(0xFF6B7385))
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            // Journey planner: the main job of the app. The stations stay as the user left them.
            SectionCard {
                Text(t("Plan your journey"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(t("Trains, live status and vacant seats between two stations"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        InlineStationField(true, from, t("From station"), recentStations) { s ->
                            val name = (StationDb.name(s.code) ?: s.name).toTitleCase()
                            nav.addSearch(RecentSearch("station", name, "", s.code, ""))
                            nav.setJourney(s.code to name, if (to?.first == s.code) from else to)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.padding(start = 10.dp).width(2.dp).height(14.dp).background(MaterialTheme.colorScheme.outlineVariant))
                            HorizontalDivider(Modifier.padding(start = 22.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                        }
                        InlineStationField(false, to, t("To station"), recentStations) { s ->
                            val name = (StationDb.name(s.code) ?: s.name).toTitleCase()
                            nav.addSearch(RecentSearch("station", name, "", s.code, ""))
                            nav.setJourney(if (from?.first == s.code) to else from, s.code to name)
                        }
                    }
                    Box(
                        Modifier.padding(start = 8.dp).size(46.dp).shadow(5.dp, CircleShape).clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Color(0xFF4C7DFF), Brand.blue))).clickable { nav.setJourney(to, from) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Default.SwapVert, t("Swap"), tint = Color.White) }
                }
                Spacer(Modifier.height(12.dp))
                DayChips(day, { nav.planDate = it })
                if (recentRoutes.isNotEmpty()) {
                    Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        recentRoutes.take(8).forEach { r ->
                            val a = stationOf(r.a)
                            val b = stationOf(r.b)
                            val current = a.first == from?.first && b.first == to?.first
                            Surface(
                                onClick = { nav.setJourney(a, b) }, shape = RoundedCornerShape(50), color = if (current) soft(Brand.blue, 0.08f) else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, if (current) Brand.blue.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Route, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.width(6.dp))
                                    Text("${a.first} → ${b.first}", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                PrimaryCta(t("Find vacant seats"), Icons.Default.AirlineSeatReclineNormal, enabled = from != null && to != null, onClick = {
                    val f = from ?: return@PrimaryCta; val tt = to ?: return@PrimaryCta
                    nav.rememberRoute(f, tt)
                    // The list opens with chart times and saved charts; the user checks the train they want (or all ready ones).
                    nav.open(Route.SeatsAll(f.first, f.second, tt.first, tt.second, autoCheck = false, date = day.toString()))
                })
                Spacer(Modifier.height(10.dp))
                SecondaryCta(t("Find trains"), Icons.Default.Train, enabled = from != null && to != null, onClick = {
                    val f = from ?: return@SecondaryCta; val tt = to ?: return@SecondaryCta
                    nav.rememberRoute(f, tt)
                    // Today shows all dates, like other train apps; any other day is carried over.
                    nav.open(Route.Between(f.first, f.second, tt.first, tt.second, date = if (day != today) day.toString() else null))
                })
            }

            // The 4 trains looked at last, one tap away (live status, or seats for a journey).
            RecentTrainShortcuts(nav, chart)

            // Services
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle(t("Services"))
                val services: List<Pair<Triple<String, String, Color>, () -> Unit>> = listOf(
                    Triple("💺", t("One train's seats"), Brand.lavender) to { nav.goTab(Tab.Seats) },
                    Triple("🚆", t("Live status"), Brand.blue) to { nav.goTab(Tab.Live) },
                    Triple("🎫", t("PNR status"), Brand.teal) to { nav.goTab(Tab.Pnr) },
                    Triple("🚉", t("Live station"), Color(0xFFE08A00)) to { pick = "station" },
                    Triple("🗺️", t("Train map"), Color(0xFF1E88E5)) to { nav.open(Route.Map()) },
                    Triple("⏰", t("Alarms"), Brand.red) to { nav.open(Route.Alarms) },
                    Triple("🚂", t("Special trains"), Color(0xFF8E44AD)) to { nav.open(Route.Specials) },
                    Triple("⏱️", t("Speedometer"), Color(0xFFD4A000)) to { nav.open(Route.Speedometer) },
                    Triple("🧭", t("Station layout"), Brand.teal) to { pick = "layout" },
                )
                services.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { (s, action) -> ServiceTile(s.first, s.second, s.third, Modifier.weight(1f), action) }
                    }
                }
            }

            // A newer Livechart is out: the link is right here.
            UpdateBanner()

            // The next trip: live position, platform, chart and seats in one card.
            NextJourneyCard(nav, chart)

            // Chart coming up, saved charts and recent stations fold into one "More" block, so Home stays short.
            val upcoming = nav.journeys.filter { it.srcDepartureMs == 0L || System.currentTimeMillis() < it.srcDepartureMs + 30 * 3600_000L }
            var more by rememberFold("homeMore", default = false)
            val ctxH = androidx.compose.ui.platform.LocalContext.current
            // Finished journeys are cleared first, so the count only has charts that are still of use.
            val savedN by androidx.compose.runtime.produceState(0, nav.journeys) {
                val st = com.livechart.app.data.LocalStore(ctxH)
                safely { ChartCache.pruneFinished(ctxH) { destFor(st, it) } }
                value = safely { ChartCache.count(ctxH) }.getOrDefault(0)
            }
            val parts = listOfNotNull(
                upcoming.size.takeIf { it > 0 }?.let { t("{0} charts coming up").withArgs("$it") },
                savedN.takeIf { it > 0 }?.let { t("{0} saved charts").withArgs("$it") },
                recentStations.size.takeIf { it > 0 }?.let { t("{0} recent stations").withArgs("$it") },
            )
            if (parts.isNotEmpty()) FoldCard("🗂️", t("More"), parts.joinToString(" · "), more, { more = !more }) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (upcoming.isNotEmpty()) ChartComingCard(upcoming.take(5), nav, chart)
                    // Charts kept on the phone open without internet.
                    SavedChartsEntry(nav)
                    if (recentStations.isNotEmpty()) RecentStationsRow(nav, recentStations)
                }
            }

            Text(
                t("Livechart shows public Indian Railways data for information only. Not affiliated with IRCTC or Indian Railways."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
        }
    }

    if (pick == "all") UniversalSearchDialog(nav, chart) { pick = null }
    when (pick) {
        "from", "to", "station", "layout" -> StationSearchDialog(recentStations, onPick = { s ->
            val which = pick
            pick = null
            val name = (StationDb.name(s.code) ?: s.name).toTitleCase()
            nav.addSearch(RecentSearch("station", name, "", s.code, ""))
            val picked = s.code to name
            when (which) {
                // Picking the station already at the other end swaps them instead of making a zero-length trip.
                "from" -> nav.setJourney(picked, if (to?.first == s.code) from else to)
                "to" -> nav.setJourney(if (from?.first == s.code) to else from, picked)
                "layout" -> nav.open(Route.StationLayout(s.code, name))
                else -> nav.open(Route.Board(s.code, name, nav.boardHours))
            }
        }, onDismiss = { pick = null })
    }
}

/** "📍 CNB • Kanpur Central" (from, green) or "🚩 PRYJ • Prayagraj Jn" (to, red). */
@Composable
private fun PlannerStation(isFrom: Boolean, value: Pair<String, String>?, hint: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (isFrom) Icons.Default.LocationOn else Icons.Default.Flag, null, tint = if (isFrom) Brand.green else Brand.red, modifier = Modifier.size(22.dp))
        Spacer(Modifier.size(10.dp))
        if (value != null) {
            CodeBadge(value.first, 48, color = if (isFrom) Brand.green else null)
            Text(
                "  •  " + (StationDb.name(value.first) ?: value.second).toTitleCase(),
                style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun RecentTrainCard(r: RecentSearch, onOpen: () -> Unit, onRemove: () -> Unit) {
    Surface(
        onClick = onOpen, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = if (isDarkUi()) 0.dp else 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(Modifier.width(196.dp).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 10.dp)) {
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
                Icon(Icons.Default.ShareLocation, null, Modifier.size(15.dp), tint = Brand.blue)
                Spacer(Modifier.size(4.dp))
                Text(t("Live status"), style = MaterialTheme.typography.labelMedium, color = Brand.blue, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** "Chart coming up" with an amber header; tapping a train opens its live status. */
@Composable
private fun ChartComingCard(list: List<RecentJourney>, nav: MainViewModel, chart: AppViewModel) {
    val dark = isDarkUi()
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = if (dark) 0.dp else 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (dark) 0.6f else 0.35f))) {
        Column {
            Row(
                Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(soft(Color(0xFFFFB020), 0.30f), soft(Color(0xFFFFB020), 0.12f)))).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("⏳", fontSize = 26.sp)
                Spacer(Modifier.size(10.dp))
                Column {
                    Text(t("Chart coming up"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text(t("For trains you searched recently"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                list.forEachIndexed { i, j ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    ChartComingRow(j, nav, chart)
                }
                NoteBox(
                    t("Charts come out about 10 hours before the train leaves its first station; for trains leaving between 5 AM and 2 PM, around 8 PM the night before."),
                    Color(0xFFE0A100), modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
                )
            }
        }
    }
}

/** One recent seat search: when its chart is expected, a Seats button and an alert switch. */
@Composable
private fun ChartComingRow(j: RecentJourney, nav: MainViewModel, chart: AppViewModel) {
    val now = TimeUtil.nowIst()
    val srcDep = if (j.srcDepartureMs > 0) LocalDateTime.ofInstant(Instant.ofEpochMilli(j.srcDepartureMs), TimeUtil.IST) else null
    val chartAt = srcDep?.let { ChartWindow.chartTime(it) }
    val open = chartAt == null || !now.isBefore(chartAt)
    val tf = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    val leaves = safely { LocalDate.parse(j.date).format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)) }.getOrDefault(j.date) +
        (j.departure.takeIf { it.isNotBlank() }?.let { " ${t("at")} " + TimeUtil.hhmmTo12h(it) } ?: "")
    Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        // The train itself opens its live status, with the journey so "Vacant seats" there searches it.
        Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { nav.open(Route.Live(j.trainNo, null, j.from, j.to, j.date)) }.padding(vertical = 2.dp)) {
            Text("${j.trainNo} · ${j.from} → ${j.to}", fontWeight = FontWeight.Bold)
            Text("${t("Leaves")} $leaves" + (j.trainName.takeIf { it.isNotBlank() }?.let { " · " + it.toTitleCase() } ?: ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(if (open) Brand.green else Color(0xFFE0A100), CircleShape))
                Spacer(Modifier.size(6.dp))
                val txt = if (open || chartAt == null) t("Chart may be out now") else {
                    val mins = Duration.between(now, chartAt).toMinutes().coerceAtLeast(0)
                    "${t("Chart expected")} ${chartAt.format(tf)} · ${t("in")} ${mins / 60}h ${mins % 60}m"
                }
                Text(txt, style = MaterialTheme.typography.labelMedium, color = if (open) Brand.green else Brand.amber, fontWeight = FontWeight.SemiBold)
            }
        }
        if (open) {
            Surface(onClick = {
                chart.prefill(j.trainNo, j.from, j.to, safely { LocalDate.parse(j.date) }.getOrNull(), null, autoSearch = true)
                nav.goTab(Tab.Seats)
            }, shape = RoundedCornerShape(50), color = Brand.green, shadowElevation = 2.dp) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AirlineSeatReclineNormal, null, Modifier.size(16.dp), tint = Color.White)
                    Spacer(Modifier.width(5.dp))
                    Text(t("Seats"), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                }
            }
        } else {
            Surface(onClick = { nav.toggleAlert(j) }, shape = RoundedCornerShape(50), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), color = MaterialTheme.colorScheme.surface) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (j.alert) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (j.alert) t("Alert on") else t("Alert me"), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        IconButton(onClick = { nav.removeJourney(j) }) { Icon(Icons.Default.Close, t("Remove"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}


/** Recent stations: one tap opens the live station board. */
@Composable
private fun RecentStationsRow(nav: MainViewModel, recentStations: List<NtesStation>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(t("Recent stations"), t("Clear")) { nav.clearSearches("station") }
        val tints = listOf(Brand.lavender, Brand.teal, Brand.blue, Brand.peach)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            recentStations.take(12).forEachIndexed { i, s ->
                val c = tints[i % tints.size]
                Surface(
                    onClick = { nav.open(Route.Board(s.code, s.name, nav.boardHours)) }, shape = RoundedCornerShape(12.dp),
                    color = soft(c, 0.10f), border = BorderStroke(1.dp, c.copy(alpha = 0.3f)),
                ) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.LocationOn, null, Modifier.size(16.dp), tint = c)
                        Spacer(Modifier.width(5.dp))
                        Text("${s.code} · ${(StationDb.name(s.code) ?: s.name).toTitleCase()}", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}


/** A recent train for the Home shortcuts; `from`/`to`/`date` when it was a seat search. */
private data class RecentTile(val no: String, val name: String, val from: String?, val to: String?, val date: String?, val search: RecentSearch?)

/** Trains viewed or searched last (most recent first, at most 4), with the journey when it was a seat search. */
private fun recentTiles(nav: MainViewModel): List<RecentTile> {
    val out = LinkedHashMap<String, RecentTile>()
    val today = todayIst().toString()
    fun journey(no: String) = nav.journeys.firstOrNull { it.trainNo == no && it.date >= today } ?: nav.journeys.firstOrNull { it.trainNo == no }
    nav.searches.filter { it.kind == "train" }.forEach { r ->
        val j = journey(r.a)
        out.putIfAbsent(r.a, RecentTile(r.a, r.title.ifBlank { j?.trainName.orEmpty() }, j?.from, j?.to, j?.date, r))
    }
    nav.journeys.forEach { j -> out.putIfAbsent(j.trainNo, RecentTile(j.trainNo, j.trainName, j.from, j.to, j.date, null)) }
    return out.values.take(4)
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun RecentTrainShortcuts(nav: MainViewModel, chart: AppViewModel) {
    val tiles = remember(nav.searches, nav.journeys) { recentTiles(nav) }
    if (tiles.isEmpty()) return
    val live: RecentLiveViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    androidx.compose.runtime.LaunchedEffect(tiles.map { it.no }) { live.load(tiles.map { it.no }) }
    val today = todayIst()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(t("Recent trains"), t("See all")) { nav.goTab(Tab.Live) }
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { tile ->
                    val x = live.info[tile.no]
                    val seatsDay = tile.date?.let { safely { LocalDate.parse(it) }.getOrNull() }?.takeIf { !it.isBefore(today) }
                    Surface(
                        shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = if (isDarkUi()) 0.dp else 2.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).combinedClickable(
                            onClick = { nav.open(Route.Live(tile.no, null, tile.from, tile.to, tile.date)) },
                            onLongClick = { tile.search?.let { nav.removeSearch(it) } },
                        ),
                    ) {
                        Column(Modifier.padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CodeBadge(tile.no, 52)
                                Spacer(Modifier.weight(1f))
                                if (seatsDay != null && tile.from != null && tile.to != null) Icon(
                                    Icons.Default.AirlineSeatReclineNormal, t("Seats"),
                                    Modifier.size(32.dp).clip(CircleShape).clickable {
                                        chart.prefill(tile.no, tile.from, tile.to, seatsDay, null, autoSearch = true)
                                        nav.open(Route.Chart)
                                    }.padding(6.dp),
                                    tint = Brand.green,
                                )
                            }
                            Text(tile.name.toTitleCase().ifBlank { t("Train") }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp, end = 6.dp))
                            Text(
                                if (tile.from != null && tile.to != null) "${tile.from} → ${tile.to}" else (x?.routeText ?: " "),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            val d = x?.delayMin
                            val (txt, col) = when {
                                x == null -> t("Live status") to Brand.blue
                                !x.running -> t("Not running now") to UnknownTint
                                d == null || d <= 5 -> t("On time") to Brand.green
                                else -> t("{0} min late").withArgs("$d") to (if (d <= 30) Color(0xFFE08A00) else Brand.red)
                            }
                            Text(txt, style = MaterialTheme.typography.labelMedium, color = col, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}


/**
 * A From / To row you type into right on Home: the top 5 stations by code or name appear under it as you type
 * (offline list), with recent stations when it is empty. Picking one fills the row and closes the list.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun InlineStationField(isFrom: Boolean, picked: Pair<String, String>?, hint: String, recent: List<NtesStation>, onPick: (NtesStation) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    remember { StationDb.init(ctx) }
    val tint = if (isFrom) Brand.green else Brand.red
    fun done(s: NtesStation) { onPick(s); editing = false; q = ""; keyboard?.hide() }
    // While typing, the field and its list are scrolled up above the keyboard (again whenever the list changes size).
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val imeBottom = androidx.compose.foundation.layout.WindowInsets.Companion.ime.getBottom(density)
    if (!editing) {
        PlannerStation(isFrom, picked, hint) { editing = true }
        return
    }
    val offline = remember(q) {
        if (q.isBlank()) recent.take(5) else StationDb.search(q, 5).map { NtesStation(it.code, it.name) }
    }
    // The offline list is from 2016: new stations and codes are looked up on NTES when it has fewer than 5.
    val online by androidx.compose.runtime.produceState(emptyList<NtesStation>(), q) {
        value = emptyList()
        if (q.trim().length < 2 || offline.size >= 5) return@produceState
        kotlinx.coroutines.delay(350)
        value = safely { Ntes.client.findStations(q.trim()) }.getOrDefault(emptyList())
    }
    val results = (offline + online.filter { o -> offline.none { it.code.equals(o.code, true) } }).take(5)
    androidx.compose.runtime.LaunchedEffect(Unit) { safely { focus.requestFocus() } }
    androidx.compose.runtime.LaunchedEffect(imeBottom, results.size) {
        kotlinx.coroutines.delay(120)
        safely { bring.bringIntoView() }
    }
    Column(Modifier.bringIntoViewRequester(bring)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (isFrom) Icons.Default.LocationOn else Icons.Default.Flag, null, tint = tint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.size(10.dp))
            androidx.compose.foundation.text.BasicTextField(
                q, { q = it }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Brand.blue),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                    capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { results.firstOrNull()?.let { done(it) } }),
                modifier = Modifier.weight(1f).focusRequester(focus).padding(vertical = 6.dp),
                decorationBox = { inner -> Box { if (q.isEmpty()) Text(t("Station code or name"), color = MaterialTheme.colorScheme.onSurfaceVariant); inner() } },
            )
            IconButton(onClick = { editing = false; q = ""; keyboard?.hide() }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Close, t("Close"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 4.dp)) {
                if (q.isBlank() && results.isNotEmpty()) Text(t("Recent stations"), Modifier.padding(start = 12.dp, top = 4.dp),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (q.isNotBlank() && results.isEmpty()) Text(t("No station found"), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                results.forEach { s ->
                    Row(Modifier.fillMaxWidth().clickable { done(s) }.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        CodeBadge(s.code, 56)
                        Spacer(Modifier.size(10.dp))
                        Text((StationDb.name(s.code) ?: s.name).toTitleCase(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
