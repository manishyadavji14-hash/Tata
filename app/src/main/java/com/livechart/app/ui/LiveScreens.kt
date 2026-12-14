package com.livechart.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AirlineSeatReclineNormal
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livechart.app.data.LivePosition
import com.livechart.app.data.LiveStatus
import com.livechart.app.data.LiveStop
import com.livechart.app.data.NtesClient
import com.livechart.app.data.NtesStation
import com.livechart.app.data.RecentSearch
import com.livechart.app.data.StationAlarm
import com.livechart.app.data.TimeUtil
import com.livechart.app.data.TrainPosition
import java.time.LocalDate

val LateRed = Color(0xFFD32F2F)
private val RailBlue = Color(0xFF2962FF)
private val RailGrey = Color(0xFFBDBDBD)

fun shareText(ctx: Context, text: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(i, null))
}

fun openDirections(ctx: Context, stationName: String) {
    val uri = Uri.parse("geo:0,0?q=" + Uri.encode("$stationName railway station"))
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
}

// ------------------------------------------------------------------ Live tab (Train | Station)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveTab(nav: MainViewModel, chart: AppViewModel) {
    // Choices live in MainViewModel (and on the phone), so they are still there after switching tabs.
    val mode = nav.liveMode
    var pickTrain by remember { mutableStateOf(false) }
    var pickStation by remember { mutableStateOf<String?>(null) } // "at" or "to"
    val station = nav.boardAt
    val toStation = nav.boardTo
    val hours = nav.boardHours
    val recentStations = nav.searches.filter { it.kind == "station" }.map { NtesStation(it.a, it.title) }

    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = mode) {
            Tab(selected = mode == 0, onClick = { nav.liveMode = 0 }, text = { Text(t("Train")) }, icon = { Icon(Icons.Default.Train, null) })
            Tab(selected = mode == 1, onClick = { nav.liveMode = 1 }, text = { Text(t("Station")) }, icon = { Icon(Icons.Default.LocationOn, null) })
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (mode == 0) {
                Text(t("Live train status"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Card(onClick = { pickTrain = true }) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Search, null)
                        Spacer(Modifier.size(10.dp))
                        Text(t("Train No. / Train Name"))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { nav.open(Route.Alarms) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Alarm, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text(t("Alarms")) }
                    OutlinedButton(onClick = { nav.open(Route.Map()) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Map, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text(t("Train map")) }
                }
                if (nav.alarms.any { it.active }) {
                    Text(t("Station alarms"), style = MaterialTheme.typography.titleMedium)
                    nav.alarms.filter { it.active }.forEach { a ->
                        Card(onClick = { nav.open(Route.Alarms) }) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Alarm, null, tint = if (a.fired) MaterialTheme.colorScheme.outline else LateRed)
                                Spacer(Modifier.size(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("${a.trainNo} → ${a.stationName}", fontWeight = FontWeight.SemiBold)
                                    Text(if (a.fired) t("Alarm done") else "${a.minutesBefore} ${t("min before arrival")} · ${a.startDate}", style = MaterialTheme.typography.bodySmall)
                                }
                                IconButton(onClick = { nav.removeAlarm(a) }) { Icon(Icons.Default.Close, t("Remove")) }
                            }
                        }
                    }
                }
                val recent = nav.searches.filter { it.kind == "train" }
                if (recent.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("Recently viewed trains"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { nav.clearSearches("train") }) { Text(t("Clear")) }
                    }
                    SectionCard {
                        recent.forEachIndexed { i, r ->
                            if (i > 0) HorizontalDivider(Modifier.padding(vertical = 2.dp))
                            Row(Modifier.fillMaxWidth().clickable { nav.open(Route.Live(r.a)) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                CodeBadge(r.a)
                                Spacer(Modifier.size(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(r.title.toTitleCase(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (r.subtitle.isNotEmpty()) Text(r.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                                IconButton(onClick = { nav.removeSearch(r) }) { Icon(Icons.Default.Close, t("Remove"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline) }
                            }
                        }
                    }
                }
            } else {
                Text(t("Upcoming trains at a station"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Card(onClick = { pickStation = "at" }) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.LocationOn, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.size(10.dp))
                        if (station != null) { CodeBadge(station.first); Spacer(Modifier.size(10.dp)); Text(station.second.toTitleCase()) }
                        else Text(t("Station name or code"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Card(onClick = { pickStation = "to" }) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Flag, null, tint = LateRed)
                        Spacer(Modifier.size(10.dp))
                        if (toStation != null) {
                            CodeBadge(toStation.first); Spacer(Modifier.size(10.dp)); Text(toStation.second.toTitleCase(), Modifier.weight(1f))
                            IconButton(onClick = { nav.setBoard(station, null, hours) }) { Icon(Icons.Default.Close, t("Clear")) }
                        } else Text(t("To Station (Optional)"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(t("Trains in the next"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 4, 8).forEach { h -> FilterChip(selected = hours == h, onClick = { nav.setBoard(station, toStation, h) }, label = { Text("$h ${t("hours")}") }) }
                }
                Button(
                    onClick = {
                        val s = station ?: return@Button
                        nav.open(Route.Board(s.first, s.second, hours, toStation?.first, toStation?.second))
                    },
                    enabled = station != null,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) { Text(t("Show trains")) }
                if (recentStations.isNotEmpty()) {
                    Text(t("Recent stations"), style = MaterialTheme.typography.titleMedium)
                    recentStations.forEach { s ->
                        Card(onClick = { nav.open(Route.Board(s.code, s.name, hours)) }) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                CodeBadge(s.code, 64); Spacer(Modifier.size(10.dp)); Text(s.name, Modifier.weight(1f))
                                Text("$hours ${t("hours")}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
    if (pickTrain) TrainSearchDialog(nav.searches, chart.trainList, onPick = { tr ->
        pickTrain = false
        nav.addSearch(RecentSearch("train", tr.name, if (tr.src.isNotEmpty()) "${tr.src} - ${tr.dst}" else "", tr.number, ""))
        nav.open(Route.Live(tr.number))
    }, onDismiss = { pickTrain = false })
    pickStation?.let { which ->
        StationSearchDialog(recentStations, onPick = { s ->
            pickStation = null
            nav.addSearch(RecentSearch("station", s.name, "", s.code, ""))
            val picked = s.code to (com.livechart.app.data.StationDb.name(s.code) ?: s.name).toTitleCase()
            if (which == "at") nav.setBoard(picked, toStation, hours) else nav.setBoard(station, picked, hours)
        }, onDismiss = { pickStation = null })
    }
}

// ------------------------------------------------------------------ Live status screen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveStatusScreen(nav: MainViewModel, chart: AppViewModel, route: Route.Live) {
    val vm: LiveViewModel = viewModel(key = "live-${route.trainNo}")
    LaunchedEffect(route) { vm.open(route.trainNo, route.startDate) }
    val ctx = LocalContext.current
    val s = vm.status
    // Every train opened here goes to "Recently viewed trains", whichever screen opened it.
    LaunchedEffect(route.trainNo, vm.trainName, s?.stops?.size) {
        val name = vm.trainName.ifBlank { s?.trainName.orEmpty() }
        val route2 = s?.stops?.takeIf { it.size > 1 }?.let { "${it.first().code} → ${it.last().code}" }.orEmpty()
        if (vm.trainNo == route.trainNo) nav.recordTrain(route.trainNo, name, route2)
    }
    // Re-estimate every 30 s so the train keeps moving between NTES reports.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); tick++ } }
    val baseEst = remember(s, tick) { s?.let { LivePosition.estimate(it) } }
    var speedOn by rememberSaveable { mutableStateOf(false) }
    var useGps by rememberSaveable { mutableStateOf(false) }
    val gps = rememberGpsSpeed(speedOn)
    // When the user is on this train, place it from the phone's GPS instead of the NTES report.
    val gpsFix = remember(s, vm.route, gps.lat, gps.lon, useGps, speedOn) {
        val la = gps.lat; val lo = gps.lon
        if (useGps && speedOn && s != null && la != null && lo != null) com.livechart.app.data.GpsTrack.locate(s, vm.route, la, lo) else null
    }
    val est = remember(baseEst, gpsFix, gps.speed) {
        val f = gpsFix
        if (baseEst != null && f != null && f.offRouteKm < 5.0) {
            val km = f.kmToNext
            val eta = if (km != null && gps.speed > 8f) TimeUtil.nowIst().plusMinutes((km / gps.speed * 60).toLong()) else baseEst.nextEta
            baseEst.copy(
                position = f.position, kmToNextNow = km?.let { kotlin.math.round(it).toInt() }, nextEta = eta, nextEtaEstimated = true,
                gps = true, gpsAccuracyM = gps.accuracy.toInt(), gpsSpeedKmh = gps.speed.toInt(),
            )
        } else baseEst
    }
    val pos = est?.position
    var dateMenu by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showRaw by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var coachAt by remember { mutableStateOf<LiveStop?>(null) }
    var stopAction by remember { mutableStateOf<LiveStop?>(null) }
    val locate = rememberLocationEnabler()
    val alarmCodes = nav.alarms.filter { it.active && it.trainNo == route.trainNo }.map { it.station }.toSet()
    val hi = LocalHindi.current
    val name = if (hi && (s?.trainNameHi?.length ?: 0) > 2) s!!.trainNameHi else vm.trainName

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
                title = {
                    Column {
                        Text(name.ifEmpty { route.trainNo }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(4.dp)) {
                                Text(route.trainNo, Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.labelMedium)
                            }
                            Spacer(Modifier.size(6.dp))
                            Text(t("Live Running Status"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                actions = {
                    Box {
                        Surface(onClick = { dateMenu = true }, shape = RoundedCornerShape(8.dp), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CalendarMonth, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.size(4.dp))
                                val running = vm.instances.firstOrNull { it.startDate == vm.startDate }?.status == 1
                                Text(if (running) t("Running now") else dateLabel(vm.startDate), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(if (vm.tracking) t("Stop notification tracking") else t("Track in notification bar")) }, onClick = { menu = false; vm.toggleTracking() })
                        DropdownMenuItem(text = { Text(t("Add to home screen")) }, onClick = { menu = false; com.livechart.app.work.LiveWidget.requestPin(ctx, route.trainNo) })
                        DropdownMenuItem(text = { Text(t("Run history (past days)")) }, onClick = { menu = false; showHistory = true })
                        DropdownMenuItem(text = { Text(t("Show raw data")) }, onClick = { menu = false; showRaw = true })
                    }
                },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillChip(t("Vacant seats"), Icons.Default.AirlineSeatReclineNormal) {
                        // Opened from a journey search: search that journey straight away.
                        val day = route.date?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                        chart.prefill(route.trainNo, route.from, route.to, day, null, autoSearch = route.from != null && route.to != null)
                        nav.goTab(Tab.Seats)
                    }
                    PillChip(t("Train speed"), Icons.Default.Speed, selected = speedOn) {
                        if (speedOn) speedOn = false
                        else locate.request { ok -> speedOn = ok }
                    }
                    PillChip(t("Alarm"), Icons.Default.Alarm) {
                        nav.alarmDraft = StationAlarm(route.trainNo, vm.trainName, vm.startDate, "", "", 15)
                        nav.open(Route.Alarms)
                    }
                    PillChip(t("Map"), Icons.Default.Map) { nav.open(Route.Map(focusTrain = route.trainNo)) }
                    PillChip(t("Coach"), Icons.Default.ViewWeek) {
                        coachAt = s?.let { st -> st.stops.getOrNull(pos?.anchorIdx ?: 0)?.takeIf { it.coachPosition.isNotEmpty() } ?: st.stops.firstOrNull { it.coachPosition.isNotEmpty() } }
                    }
                    PillChip(t("Share"), Icons.Default.Share) { shareText(ctx, shareStatus(route.trainNo, vm.trainName, s, pos)) }
                    if (vm.tracking) PillChip(t("Tracking"), Icons.Default.NotificationsActive, selected = true) { vm.toggleTracking() }
                }
                TrainAlertBanner(route.trainNo, Modifier.padding(horizontal = 10.dp, vertical = 2.dp), runStart = TimeUtil.parseNtesDate(vm.startDate))
                if (s != null && est != null) NowCard(s, est, probably = remember(s, est, vm.route, tick) { com.livechart.app.data.PassingTimes.probablyPassed(s, est, vm.route) })
                if (speedOn) TrainSpeedCard(gps, useGps, gpsFix?.offRouteKm, onGps = { useGps = it }) { speedOn = false; useGps = false }
                if (vm.loading && s == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                vm.error?.let { Text(t(it), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
                val named = remember(vm.route, vm.extraNames) { vm.route.mapValues { (_, v) -> vm.extraNames[v.first]?.let { n -> v.first to n } ?: v } }
                val probably = remember(s, est, named, tick) { if (s != null && est != null) com.livechart.app.data.PassingTimes.probablyPassed(s, est, named) else null }
                if (s != null && est != null) Timeline(s, est, named, alarmCodes, probably, Modifier.weight(1f), onStop = { stopAction = it })
                if (s != null) HomeWidgetBanner(route.trainNo)
                if (s != null && est != null) SummaryPanel(s, est, probably, vm.updatedAt, vm.loading) { vm.refresh() }
            }
        }
    }

    if (showRaw) RawDialog(vm.raw()) { showRaw = false }
    if (dateMenu) RunDateDialog(vm, s?.stops?.firstOrNull()?.name?.toTitle()) { dateMenu = false }
    if (showHistory) RunHistoryDialog(vm, route.trainNo) { showHistory = false }
    coachAt?.let { st ->
        CoachLayoutDialog(
            "${route.trainNo} - ${vm.trainName} · ${st.code}",
            rakeFrom(st.coachPosition, st.coachClasses), 0, emptyMap(),
        ) { coachAt = null }
    }
    stopAction?.let { stop ->
        AlertDialog(
            onDismissRequest = { stopAction = null },
            title = { Text("${stop.name} (${stop.code})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        stopAction = null
                        nav.alarmDraft = StationAlarm(route.trainNo, vm.trainName, vm.startDate, stop.code, stop.name, 15)
                        nav.open(Route.Alarms)
                    }) { Icon(Icons.Default.Alarm, null); Spacer(Modifier.size(8.dp)); Text(t("Wake me before this station")) }
                    TextButton(onClick = { stopAction = null; nav.open(Route.Board(stop.code, stop.name, 8)) }) { Icon(Icons.Default.Train, null); Spacer(Modifier.size(8.dp)); Text(t("Live station")) }
                    TextButton(onClick = { stopAction = null; openDirections(ctx, stop.name) }) { Icon(Icons.Default.Directions, null); Spacer(Modifier.size(8.dp)); Text(t("Get directions")) }
                    if (stop.coachPosition.isNotEmpty()) TextButton(onClick = { stopAction = null; coachAt = stop }) { Icon(Icons.Default.ViewWeek, null); Spacer(Modifier.size(8.dp)); Text(t("Coach position here")) }
                }
            },
            confirmButton = { TextButton(onClick = { stopAction = null }) { Text(t("Close")) } },
        )
    }


}

/** Top card: where the train is now, delay, and progress from source to destination. */
@Composable
private fun NowCard(s: LiveStatus, est: com.livechart.app.data.LiveEstimate, probably: Triple<Int, String, String>?) {
    val pos = est.position
    val d = s.delayMin.toIntOrNull()
    val head = when {
        s.reachedDestination -> t("Reached destination")
        pos == null || pos.notStarted -> t("Yet to start from source")
        est.gps -> "📍 " + t("You are here (GPS)")
        pos.atStation -> (if (pos.estimated) t("Probably at") else t("Currently at")) + " " + s.stops[pos.anchorIdx].name.toTitle()
        probably != null -> "≈ ${t("Probably passed")} ${probably.third.toTitle()}"
        else -> "${t("Departed from")} " + (com.livechart.app.data.StationDb.name(s.lastStation) ?: s.lastStationName.ifEmpty { s.lastStation }).toTitle()
    }
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(if ((d ?: 0) > 15) LateRed else VacantGreen, CircleShape))
                Spacer(Modifier.size(8.dp))
                Text(head, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 2)
                if (d != null) Surface(color = (if (d > 0) LateRed else VacantGreen).copy(alpha = 0.12f), shape = RoundedCornerShape(10.dp)) {
                    Text(if (d > 0) "${t("Late by")} $d ${t("min")}" else t("On time"), Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        color = if (d > 0) LateRed else VacantGreen, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
            }
            val next = pos?.nextIdx?.let { s.stops[it] }
            if (next != null) Text("${t("Next")}: ${next.name.toTitle()}" + (est.nextEta?.let { " · ${t("ETA")} " + TimeUtil.hhmmTo12h(it.toLocalTime().toString().take(5)) } ?: "") +
                (est.kmToNextNow?.let { " · $it km" } ?: ""), style = MaterialTheme.typography.bodySmall)
            val frac = if (s.totalKm > 0) (s.coveredKm.toFloat() / s.totalKm).coerceIn(0f, 1f) else 0f
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.stops.first().code, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                LinearProgressIndicator(progress = { frac }, modifier = Modifier.weight(1f).padding(horizontal = 8.dp).height(6.dp), color = VacantGreen)
                Text(s.stops.last().code, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            if (s.totalKm > 0) Row {
                Text("${s.coveredKm} km ${t("covered")}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                Text("${(s.totalKm - s.coveredKm).coerceAtLeast(0)} km ${t("left")}", style = MaterialTheme.typography.labelSmall)
            }
            ReportAge(est, MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** "Track on Home Screen" card that adds a live widget for this train. */
@Composable
private fun HomeWidgetBanner(trainNo: String) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("widgets", android.content.Context.MODE_PRIVATE) }
    var hidden by remember { mutableStateOf(prefs.getBoolean("hideBanner", false) || trainNo in com.livechart.app.work.LiveWidget.pinnedTrains(ctx)) }
    if (hidden) return
    val noPin = t("Your launcher cannot add widgets from apps. Long-press the home screen → Widgets → Livechart.")
    Surface(shape = RoundedCornerShape(16.dp), shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Widgets, null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Text(t("Track on Home Screen"), fontWeight = FontWeight.Bold)
                Text(t("Widget auto-updates the live location"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = {
                if (!com.livechart.app.work.LiveWidget.requestPin(ctx, trainNo)) android.widget.Toast.makeText(ctx, noPin, android.widget.Toast.LENGTH_LONG).show()
                hidden = true
            }) { Text(t("Add")) }
            IconButton(onClick = { prefs.edit().putBoolean("hideBanner", true).apply(); hidden = true }) { Icon(Icons.Default.Close, t("Close")) }
        }
    }
}

private fun shareStatus(no: String, name: String, s: LiveStatus?, p: TrainPosition?): String {
    if (s == null) return "$no $name"
    val next = p?.nextIdx?.let { s.stops[it] }
    return buildString {
        append("$no $name\n")
        append(s.position.ifEmpty { s.lastUpdate }).append('\n')
        if (next != null) append("Next: ${next.name}" + (p.kmToNext?.let { " ($it km)" } ?: "") + " ETA ${TimeUtil.hhmmTo12h(next.eta)}\n")
        TimeUtil.delayText(s.delayMin.toIntOrNull()).takeIf { it.isNotEmpty() }?.let { append(it).append('\n') }
        append("— Livechart")
    }
}

private fun setAlarm(nav: MainViewModel, vm: LiveViewModel, s: LiveStatus?, stop: LiveStop) {
    nav.setAlarm(StationAlarm(vm.trainNo, vm.trainName.ifEmpty { s?.trainName.orEmpty() }, vm.startDate, stop.code, stop.name, 30))
}

@Composable
private fun dateLabel(ntesDate: String): String {
    val d = TimeUtil.parseNtesDate(ntesDate) ?: return ntesDate
    val today = LocalDate.now()
    return when (d) {
        today -> t("Today")
        today.minusDays(1) -> t("Yesterday")
        today.plusDays(1) -> t("Tomorrow")
        else -> d.format(java.time.format.DateTimeFormatter.ofPattern("dd MMM", java.util.Locale.ENGLISH))
    }
}

@Composable
private fun PillChip(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.inverseSurface else MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val c = if (selected) MaterialTheme.colorScheme.inverseOnSurface else MaterialTheme.colorScheme.onSurface
            Icon(icon, null, Modifier.size(18.dp), tint = c)
            Spacer(Modifier.size(6.dp))
            Text(text, color = c, style = MaterialTheme.typography.labelLarge)
        }
    }
}

// ------------------------------------------------------------------ Train speed card

@Composable
private fun TrainSpeedCard(gps: GpsSpeedState, useGps: Boolean, offRouteKm: Double?, onGps: (Boolean) -> Unit, onClose: () -> Unit) {
    Surface(color = Color(0xFF151A2B), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t("Train speed"), color = Color.White, fontWeight = FontWeight.Bold)
                    Text(
                        t("From your phone's GPS") + if (gps.accuracy > 0) " · ±${gps.accuracy.toInt()} m" else " · " + t("waiting for GPS…"),
                        color = Color(0xFFB0B4BE), style = MaterialTheme.typography.bodySmall,
                    )
                    Text("${t("Max Speed")} ${gps.max.toInt()} km/h", color = Color(0xFFB0B4BE), style = MaterialTheme.typography.bodySmall)
                }
                Box(Modifier.size(width = 110.dp, height = 70.dp), contentAlignment = Alignment.BottomCenter) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 9.dp.toPx()
                        val arc = Size(size.width - stroke, (size.width - stroke))
                        val topLeft = Offset(stroke / 2, stroke / 2)
                        drawArc(Color(0xFF3A3F55), 180f, 180f, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
                        drawArc(Color(0xFFFFC107), 180f, 180f * (gps.speed / 160f).coerceIn(0f, 1f), false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${gps.speed.toInt()}", color = Color(0xFFFFC107), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text("km/h", color = Color(0xFFB0B4BE), fontSize = 10.sp)
                    }
                }
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, t("Close"), tint = Color.White) }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Color(0xFF2C3248))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.MyLocation, null, tint = if (useGps) Color(0xFF64B5F6) else Color(0xFF8A8F98), modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(t("I'm on this train: use my GPS"), color = Color.White, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        when {
                            !useGps -> t("Shows the train at your real location instead of the last NTES report.")
                            offRouteKm == null -> t("Waiting for a GPS fix…")
                            offRouteKm >= 5.0 -> "${t("You are")} ${offRouteKm.toInt()} km ${t("away from this train's route, so NTES data is used.")}"
                            else -> t("Train position now follows your GPS.")
                        },
                        color = if (useGps && (offRouteKm ?: 0.0) >= 5.0) Color(0xFFFFB74D) else Color(0xFFB0B4BE),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Switch(checked = useGps, onCheckedChange = onGps)
            }
        }
    }
}

// ------------------------------------------------------------------ Timeline

private sealed interface Row_ {
    data class Halt(val idx: Int) : Row_
    data class Passing(val idx: Int, val stations: List<Triple<Int, String, String>>, val count: Int) : Row_
    data class Marker(val idx: Int) : Row_
}

@Composable
private fun Timeline(s: LiveStatus, est: com.livechart.app.data.LiveEstimate, route: Map<Int, Pair<String, String>>, alarmCodes: Set<String>, probably: Triple<Int, String, String>?, modifier: Modifier, onStop: (LiveStop) -> Unit) {
    val pos = est.position
    val expanded = remember { mutableStateOf(setOf<Int>()) }
    val rows = remember(s, route, expanded.value, pos) {
        buildList {
            s.stops.forEachIndexed { i, st ->
                add(Row_.Halt(i))
                val next = s.stops.getOrNull(i + 1)
                if (next != null) {
                    val between = route.filterKeys { it > st.wttSr && it < next.wttSr }.toSortedMap().map { (sr, v) ->
                        // NTES sends only codes for passing stations; use the offline station list for full names.
                        val full = com.livechart.app.data.StationDb.name(v.first) ?: v.second.takeIf { it != v.first }
                        Triple(sr, v.first, full ?: v.first)
                    }
                    val count = if (between.isNotEmpty()) between.size else (next.wttSr - st.wttSr - 1).coerceAtLeast(0)
                    if (count > 0) add(Row_.Passing(i, between, count))
                }
                if (pos != null && !pos.atStation && pos.anchorIdx == i) add(Row_.Marker(i))
            }
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(pos?.anchorIdx) {
        val target = rows.indexOfFirst { it is Row_.Halt && it.idx == (pos?.anchorIdx ?: 0) }
        if (target > 1) listState.scrollToItem(target - 1)
    }
    LazyColumn(modifier, state = listState) {
        items(rows.size) { k ->
            when (val r = rows[k]) {
                is Row_.Halt -> HaltRow(s, r.idx, pos, s.stops[r.idx].code in alarmCodes, est.gps, onStop)
                is Row_.Passing -> PassingRow(s, r, pos, probably, r.idx in expanded.value) {
                    expanded.value = if (r.idx in expanded.value) expanded.value - r.idx else expanded.value + r.idx
                }
                is Row_.Marker -> MarkerRow(s, est, probably)
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

/** Vertical rail: solid blue where the train has been, dashed grey ahead. */
@Composable
private fun Rail(topPassed: Boolean, bottomPassed: Boolean, showTop: Boolean, showBottom: Boolean, dot: @Composable () -> Unit) {
    Box(Modifier.width(40.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
        Canvas(Modifier.fillMaxSize()) {
            val x = size.width / 2
            val w = 4.dp.toPx()
            val mid = 22.dp.toPx()
            val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
            if (showTop) drawLine(if (topPassed) RailBlue else RailGrey, Offset(x, 0f), Offset(x, mid), w, pathEffect = if (topPassed) null else dash)
            if (showBottom) drawLine(if (bottomPassed) RailBlue else RailGrey, Offset(x, mid), Offset(x, size.height), w, pathEffect = if (bottomPassed) null else dash)
        }
        Box(Modifier.padding(top = 10.dp)) { dot() }
    }
}

@Composable
private fun TrainDot() {
    Box(Modifier.size(28.dp).background(RailBlue.copy(alpha = 0.25f), CircleShape), contentAlignment = Alignment.Center) {
        Box(Modifier.size(22.dp).background(RailBlue, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Train, null, tint = Color.White, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun HaltRow(s: LiveStatus, i: Int, pos: TrainPosition?, hasAlarm: Boolean, fromGps: Boolean, onStop: (LiveStop) -> Unit) {
    val st = s.stops[i]
    val hi = LocalHindi.current
    val passed = LivePosition.isPassed(i, pos)
    val here = pos != null && pos.anchorIdx == i && pos.atStation
    val isAnchor = pos != null && pos.anchorIdx == i
    // The line below a halt is travelled once the train has left it.
    val bottomPassed = pos != null && !pos.notStarted && (i < pos.anchorIdx || (i == pos.anchorIdx && !pos.atStation))
    val delay = TimeUtil.delayMinutes(st.delayArr.ifEmpty { st.delayDep })
        ?.takeIf { st.delayArr.isNotEmpty() } ?: TimeUtil.delayMinutes(st.delayDep)
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .background(if (isAnchor) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent)
            .clickable { onStop(st) }.padding(start = 10.dp, end = 10.dp),
    ) {
        Column(Modifier.width(70.dp).padding(vertical = 10.dp), horizontalAlignment = Alignment.End) { TimePair(st.sta, st.eta, st.delayArr, s.delayMin, !passed) }
        Rail(topPassed = passed, bottomPassed = bottomPassed, showTop = i > 0, showBottom = i < s.stops.lastIndex) {
            if (here) TrainDot()
            else if (hasAlarm) Box(Modifier.size(26.dp).background(RailBlue, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.NotificationsActive, null, tint = Color.White, modifier = Modifier.size(15.dp))
            }
            else Box(
                Modifier.size(14.dp).background(if (passed) RailBlue else MaterialTheme.colorScheme.surface, CircleShape)
                    .border(2.dp, if (passed) RailBlue else RailGrey, CircleShape),
            )
        }
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text(
                if (hi && st.nameHi.length > 1) st.nameHi else st.name.toTitle(),
                fontWeight = FontWeight.SemiBold,
                color = if (isAnchor) RailBlue else if (passed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "${st.distanceKm} km" + if (st.platform.isNotEmpty() && st.platform != "0") " · PF ${st.platform}" else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (here) Text(
                when {
                    fromGps -> t("You are here (GPS)")
                    pos!!.estimated -> t("Probably here (estimated, not yet reported)")
                    s.lastEvent.equals("AR", true) -> t("Train is here")
                    else -> t("At this station")
                },
                color = RailBlue, style = MaterialTheme.typography.labelMedium,
            )
        }
        Column(Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                    Text(st.code, style = MaterialTheme.typography.labelSmall)
                }
                if (delay != null && delay > 0) {
                    Spacer(Modifier.size(4.dp))
                    Surface(color = LateRed.copy(alpha = 0.12f), shape = RoundedCornerShape(4.dp)) {
                        Text("+${delay}m", color = LateRed, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            TimePair(st.std, st.etd, st.delayDep, s.delayMin, !passed)
        }
    }
}

@Composable
private fun PassingRow(s: LiveStatus, r: Row_.Passing, pos: TrainPosition?, probably: Triple<Int, String, String>?, open: Boolean, onToggle: () -> Unit) {
    val passedSeg = pos != null && !pos.notStarted && (r.idx < pos.anchorIdx || (r.idx == pos.anchorIdx && !pos.atStation))
    Column {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(start = 10.dp, end = 10.dp)) {
            Spacer(Modifier.width(70.dp))
            Rail(passedSeg, passedSeg, showTop = true, showBottom = true) {}
            Surface(
                onClick = onToggle,
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                color = if (open) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.LocationOn, null, Modifier.size(14.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("${r.count} ${t("passing stations")}", style = MaterialTheme.typography.labelMedium)
                    Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.size(16.dp))
                }
            }
        }
        AnimatedVisibility(open) {
            Column(Modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))) {
                if (r.stations.isEmpty()) {
                    Text(t("Names of passing stations are not available for this train."), Modifier.padding(start = 120.dp, top = 8.dp, bottom = 8.dp, end = 10.dp), style = MaterialTheme.typography.bodySmall)
                }
                val times = remember(s, r) { com.livechart.app.data.PassingTimes.times(s, r.idx, r.stations) }
                val onSeg = pos != null && !pos.notStarted && pos.anchorIdx == r.idx && !pos.atStation
                r.stations.forEachIndexed { k, (sr, code, nm) ->
                    val tm = times.getOrNull(k)
                    val reportedPassed = pos != null && !pos.notStarted && (sr <= s.lastStationSr || r.idx < pos.anchorIdx)
                    val timePassed = onSeg && probably != null && sr <= probably.first
                    val passedHere = reportedPassed || timePassed
                    val trainHere = if (probably != null) code == probably.second else code.equals(s.lastStation, true)
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(start = 10.dp, end = 10.dp)) {
                        Column(Modifier.width(70.dp).padding(vertical = 8.dp), horizontalAlignment = Alignment.End) {
                            tm?.scheduled?.let { Text("~" + fmtT(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            val late = tm?.scheduled != null && tm.expected != null && java.time.Duration.between(tm.scheduled, tm.expected).toMinutes() > 2
                            tm?.expected?.takeIf { e -> tm.scheduled == null || e != tm.scheduled }?.let {
                                Text("~" + fmtT(it), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = if (late) LateRed else VacantGreen)
                            }
                        }
                        Rail(passedHere, passedHere && !trainHere, showTop = true, showBottom = true) {
                            if (trainHere && (onSeg || r.idx == pos?.anchorIdx)) TrainDot() else Box(Modifier.size(8.dp).background(if (passedHere) RailBlue else RailGrey, CircleShape))
                        }
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(if (nm == code) "${t("Station")} $code" else nm.toTitle(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (trainHere && timePassed) Text(t("Probably passed (estimated)"), style = MaterialTheme.typography.labelSmall, color = RailBlue)
                        }
                        Box(Modifier.padding(top = 10.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                            Text(code, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

private fun fmtT(d: java.time.LocalDateTime) = d.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH))

@Composable
private fun MarkerRow(s: LiveStatus, est: com.livechart.app.data.LiveEstimate, probably: Triple<Int, String, String>?) {
    val pos = est.position ?: return
    val next = pos.nextIdx?.let { s.stops[it] }
    val lastName = (com.livechart.app.data.StationDb.name(s.lastStation) ?: s.lastStationName.ifEmpty { s.stops[pos.anchorIdx].name }).toTitle()
    val reported = est.reportAt?.let { " ${t("at")} " + it.toLocalTime().toString().take(5) } ?: ""
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(start = 10.dp, end = 10.dp)) {
        Spacer(Modifier.width(70.dp))
        Rail(topPassed = true, bottomPassed = false, showTop = true, showBottom = true) { TrainDot() }
        Surface(color = Color(0xFF1F2433), shape = RoundedCornerShape(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (est.gps) {
                    Text("📍 " + t("You are here (GPS)"), color = Color.White, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                } else {
                    val verb = if (s.lastEvent.equals("AR", true) && !pos.estimated) t("Arrived at") else t("Departed from")
                    Text("$verb $lastName$reported", color = Color.White, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                    if (probably != null) Text("≈ ${t("Probably passed")} ${probably.third.toTitle()}", color = Color(0xFF90CAF9), style = MaterialTheme.typography.bodySmall)
                }
                if (next != null) {
                    val eta = est.nextEta?.let { " · ETA " + (if (est.nextEtaEstimated) "~" else "") + TimeUtil.hhmmTo12h(it.toLocalTime().toString().take(5)) } ?: ""
                    Text(
                        (est.kmToNextNow?.let { (if (pos.estimated) "~" else "") + "$it km ${t("to")} " } ?: "${t("Next")}: ") + next.name.toTitle() + eta,
                        color = Color(0xFFDADDE3), style = MaterialTheme.typography.bodySmall,
                    )
                }
                ReportAge(est, Color(0xFF9EA3AE))
            }
        }
    }
}

/** "NTES report 10 min old" — shown so stale data is never presented as live. */
@Composable
private fun ReportAge(est: com.livechart.app.data.LiveEstimate, color: Color) {
    if (est.gps) {
        Text(
            t("Position from your phone's GPS") + (est.gpsAccuracyM?.let { " · ±$it m" } ?: "") + (est.gpsSpeedKmh?.let { " · $it km/h" } ?: ""),
            color = Color(0xFF64B5F6), style = MaterialTheme.typography.labelSmall,
        )
        return
    }
    val age = est.reportAgeMin ?: return
    val txt = when {
        age < 1 -> t("NTES report just now")
        else -> "${t("NTES report")} $age ${t("min old")}" + if (est.position?.estimated == true) " · " + t("position estimated") else ""
    }
    Text(txt, color = if (age >= 10) SwitchAmber else color, style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun ago(ms: Long): String {
    if (ms == 0L) return ""
    val m = (System.currentTimeMillis() - ms) / 60000
    return if (m < 1) t("just now") else "$m ${t("min ago")}"
}

@Composable
private fun TimePair(scheduled: String, expected: String, delay: String, trainDelay: String = "", upcoming: Boolean = false) {
    val sch = TimeUtil.hhmm(scheduled)
    val exp = TimeUtil.hhmm(expected)
    val d = TimeUtil.delayMinutes(delay) ?: if (upcoming) trainDelay.toIntOrNull() else null
    val late = (d ?: 0) > 0
    if (!sch.contains(":")) {
        Text(t(sch.ifEmpty { "--" }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    // NTES sends "**UA**" when it has no expected time; estimate it as scheduled + delay.
    val shown = when {
        exp.contains(":") -> TimeUtil.hhmmTo12h(exp)
        d != null && d > 0 -> runCatching {
            "~" + TimeUtil.hhmmTo12h(java.time.LocalTime.parse(sch, java.time.format.DateTimeFormatter.ofPattern("H:mm")).plusMinutes(d.toLong()).toString())
        }.getOrNull()
        else -> null
    }
    val differs = shown != null && shown.removePrefix("~") != TimeUtil.hhmmTo12h(sch)
    Text(
        TimeUtil.hhmmTo12h(sch), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textDecoration = if (differs) TextDecoration.LineThrough else null,
    )
    if (shown != null) {
        Text(shown, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = if (late) LateRed else VacantGreen)
    }
}

private fun String.toTitle(): String =
    if (any { it.isLowerCase() }) this else lowercase().split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

// ------------------------------------------------------------------ Bottom summary panel

@Composable
private fun SummaryPanel(s: LiveStatus, est: com.livechart.app.data.LiveEstimate, probably: Triple<Int, String, String>?, updatedAt: Long, loading: Boolean, onRefresh: () -> Unit) {
    val pos = est.position
    var open by rememberSaveable { mutableStateOf(false) }
    val next = pos?.nextIdx?.let { s.stops[it] }
    val dest = s.stops.last()
    val delayMin = s.delayMin.toIntOrNull()
    val headline = when {
        s.reachedDestination -> t("Reached destination")
        pos?.notStarted == true -> t("Yet to start from source")
        est.gps && pos?.atStation == true -> "📍 ${t("At")} ${s.stops[pos.anchorIdx].name.toTitle()} (GPS)"
        est.gps -> "📍 " + (est.kmToNextNow?.let { k -> next?.let { "$k km ${t("to")} ${it.name.toTitle()}" } } ?: t("You are here (GPS)"))
        pos?.atStation == true && pos.estimated -> "${t("Probably at")} ${s.stops[pos.anchorIdx].name.toTitle()}"
        probably != null -> "≈ ${t("Probably passed")} ${probably.third.toTitle()}" +
            (est.kmToNextNow?.let { k -> next?.let { " · ~$k km ${t("to")} ${it.name.toTitle()}" } } ?: "")
        pos?.atStation == true -> "${t("Arrived at")} ${s.lastStationName.ifEmpty { s.stops[pos.anchorIdx].name }.toTitle()}"
        else -> "${t("Departed from")} ${s.lastStationName.ifEmpty { s.lastStation }.toTitle()}" +
            (est.kmToNextNow?.let { k -> next?.let { " · " + (if (pos?.estimated == true) "~" else "") + "$k km ${t("to")} ${it.name.toTitle()}" } } ?: "")
    }
    Surface(shadowElevation = 12.dp, shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(width = 40.dp, height = 4.dp).background(RailGrey, RoundedCornerShape(2.dp)))
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(headline, fontWeight = FontWeight.SemiBold, color = if ((delayMin ?: 0) > 0) LateRed else MaterialTheme.colorScheme.onSurface, maxLines = 2)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (delayMin != null) {
                            Surface(color = if (delayMin > 0) LateRed.copy(alpha = 0.12f) else VacantGreen.copy(alpha = 0.12f), shape = RoundedCornerShape(10.dp)) {
                                Text(
                                    if (delayMin > 0) "● ${t("Late by")} $delayMin ${t("min")}" else "● " + t("On time"),
                                    color = if (delayMin > 0) LateRed else VacantGreen, style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                            Spacer(Modifier.size(6.dp))
                        }
                        val pf = s.stops.getOrNull(pos?.anchorIdx ?: -1)?.platform
                        if (!pf.isNullOrEmpty() && pf != "0") {
                            Box(Modifier.border(1.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp)) { Text("PF $pf", style = MaterialTheme.typography.labelSmall) }
                            Spacer(Modifier.size(6.dp))
                        }
                        Text("${t("Checked")} ${ago(updatedAt)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                SmallFloatingActionButton(onClick = onRefresh) {
                    if (loading) androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Refresh, t("Refresh"))
                }
            }
            AnimatedVisibility(open) {
                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (s.position.isNotEmpty()) Text("${t("Last NTES report")}: ${s.position}", style = MaterialTheme.typography.bodySmall)
                    ReportAge(est, MaterialTheme.colorScheme.onSurfaceVariant)
                    Row {
                        Text(s.stops.first().name.toTitle(), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                        Text(dest.name.toTitle(), style = MaterialTheme.typography.labelMedium)
                    }
                    val frac = if (s.totalKm > 0) (s.coveredKm.toFloat() / s.totalKm).coerceIn(0f, 1f) else 0f
                    Box(Modifier.fillMaxWidth().height(14.dp), contentAlignment = Alignment.CenterStart) {
                        Canvas(Modifier.fillMaxSize()) {
                            val y = size.height / 2
                            drawLine(RailGrey, Offset(0f, y), Offset(size.width, y), 4.dp.toPx(), cap = StrokeCap.Round)
                            drawLine(VacantGreen, Offset(0f, y), Offset(size.width * frac, y), 4.dp.toPx(), cap = StrokeCap.Round)
                            drawCircle(VacantGreen, 6.dp.toPx(), Offset(0f + 6.dp.toPx(), y))
                            drawCircle(VacantGreen, 7.dp.toPx(), Offset((size.width * frac).coerceIn(7.dp.toPx(), size.width - 7.dp.toPx()), y))
                            drawCircle(RailGrey, 6.dp.toPx(), Offset(size.width - 6.dp.toPx(), y))
                        }
                    }
                    Row(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)).padding(10.dp)) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(t("Next Stop"), style = MaterialTheme.typography.labelMedium)
                            Text(next?.name?.toTitle() ?: "-", fontWeight = FontWeight.SemiBold)
                            if (next != null) Text(
                                (est.kmToNextNow?.let { "${it}km - " } ?: "") +
                                    (est.nextEta?.let { (if (est.nextEtaEstimated) "~" else "") + TimeUtil.hhmmTo12h(it.toLocalTime().toString().take(5)) } ?: "--"),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Box(Modifier.width(1.dp).height(52.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(t("To Reach"), style = MaterialTheme.typography.labelMedium)
                            Text(dest.name.toTitle(), fontWeight = FontWeight.SemiBold)
                            val left = if (s.totalKm > 0 && s.coveredKm > 0) "${(s.totalKm - s.coveredKm).coerceAtLeast(0)}km - " else ""
                            val (destEta, destEst) = LivePosition.expectedArrival(s, dest)
                            Text(left + (destEta?.let { (if (destEst) "~" else "") + TimeUtil.hhmmTo12h(it.toLocalTime().toString().take(5)) } ?: "--"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (delayMin != null && delayMin > 0) {
                        Surface(color = LateRed, shape = RoundedCornerShape(6.dp)) {
                            Text("${t("Delayed by")} ${TimeUtil.delayText(delayMin).removeSuffix(" late")}", color = Color.White, modifier = Modifier.fillMaxWidth().padding(10.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Raw data

@Composable
fun RawDialog(raw: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Raw data")) },
        text = {
            Column(Modifier.height(420.dp).verticalScroll(rememberScrollState())) {
                SelectionContainer { Text(raw.take(20000).ifEmpty { "-" }, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = { shareText(ctx, raw.take(60000)) }) { Text(t("Share")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Close")) } },
    )
}
