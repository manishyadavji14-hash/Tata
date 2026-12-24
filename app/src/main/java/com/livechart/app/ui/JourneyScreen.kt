package com.livechart.app.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livechart.app.data.Coach
import com.livechart.app.data.CoachBerth
import com.livechart.app.domain.CoachOrder
import com.livechart.app.domain.Journey
import com.livechart.app.domain.JourneyPath
import com.livechart.app.domain.Planner
import com.livechart.app.domain.Vacancy
import com.livechart.app.domain.classRank
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SeatFilter { All, Whole, Part, Booked, Unknown }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(
    vm: AppViewModel, r: ChartResult, onAsk: () -> Unit = {}, onLive: () -> Unit = {}, onBack: (() -> Unit)? = null,
    watches: List<com.livechart.app.data.SeatWatch> = emptyList(),
    onLayout: (Route.StationLayout) -> Unit = {},
) {
    val goBack = onBack ?: { vm.leaveResult() }
    BackHandler { goBack() }
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var pathClass by rememberSaveable { mutableStateOf<String?>(null) }
    var seatClass by rememberSaveable { mutableStateOf<String?>(null) }
    var seatView by rememberSaveable { mutableStateOf(SeatView.Vacant) }
    var menu by remember { mutableStateOf(false) }
    var selectedCoach by rememberSaveable { mutableStateOf<Int?>(null) }
    var layoutView by rememberSaveable { mutableStateOf(true) }
    var detail by remember { mutableStateOf<BerthRef?>(null) }
    var layoutFor by remember { mutableStateOf<Int?>(null) }
    var info by remember { mutableStateOf(false) }

    val b = r.boardIdx
    val d = r.destIdx
    val rakeCoaches: List<Coach> = remember(r) {
        val hasPos = r.composition.coaches.any { it.positionFromEngine > 0 }
        if (hasPos) r.composition.coaches.sortedBy { it.positionFromEngine }
        else r.composition.coaches.sortedWith(compareBy<Coach>({ classRank(it.cls) }).thenBy(CoachOrder) { it.name })
    }
    val rake = remember(rakeCoaches) { rakeCoaches.map { RakeCoach(it.name, it.cls) } }
    val touching = remember(r) { r.vacancies.filter { Journey.touches(it, b, d) } }
    val wholeCount = remember(r) { touching.count { Journey.covers(it, b, d) } }
    val classes = remember(r) { r.composition.coaches.map { it.cls }.distinct().sortedWith(compareBy({ if (it == r.homeClass) 0 else 1 }, { classRank(it) })) }
    val comfort = ComfortPrefs.current
    // Seats in the berth positions the user likes come first.
    val paths = remember(r, pathClass, comfort.berths) {
        Journey.paths(if (pathClass == null) r.vacancies else r.vacancies.filter { it.cls == pathClass }, b, d, r.homeClass, prefer = { comfort.allowsBerth(it.berthCode) })
    }
    val coachCounts = remember(r) {
        Journey.byCoach(r.vacancies, rakeCoaches.map { it.cls to it.name }, rakeCoaches.associate { "${it.cls}|${it.name}" to it.positionFromEngine }, b, d)
    }
    fun openBerth(cls: String, coach: String, no: Int, code: String) { detail = BerthRef(cls, coach, no, code) }
    val berthRows = remember(r, vm.coachCharts) { BerthRows.build(r, vm.coachCharts) }
    val vacantCount = remember(berthRows) { berthRows.count { it.state == BerthState.FullFree || it.state == BerthState.PartFree } }

    val dayText = vm.date.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH))
    Scaffold { pad ->
        Column(Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            // Gradient header with the three coloured tabs sitting on it.
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)).background(Brand.header)) {
                GradientTopBar(t("Journey options"), "${r.composition.trainNo} · ${r.code(b)} → ${r.code(d)} · $dayText", onBack = goBack) {
                    GlassPill(t("Ask AI"), "✨", onAsk)
                    IconButton(onClick = { vm.refresh() }, enabled = !vm.loading) { Icon(Icons.Default.Refresh, t("Refresh"), tint = Color.White) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null, tint = Color.White) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(t("Live status")) }, leadingIcon = { Icon(Icons.Default.ShareLocation, null) }, onClick = { menu = false; onLive() })
                            DropdownMenuItem(text = { Text(t("Deboarding chart")) }, leadingIcon = { Icon(Icons.Default.DirectionsWalk, null) }, onClick = { menu = false; tab = 3 })
                            DropdownMenuItem(text = { Text(t("Chart history")) }, leadingIcon = { Icon(Icons.Default.History, null) }, onClick = { menu = false; tab = 4 })
                            DropdownMenuItem(text = { Text(t("Coach layout")) }, leadingIcon = { Icon(Icons.Default.GridView, null) }, onClick = { menu = false; layoutFor = 0 })
                        }
                    }
                }
                Box(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                    ColorTabs(
                        listOf(
                            ColorTab(t("Overview"), Icons.Default.Insights, Brand.blue, idle = Color(0xFF5B6478)),
                            ColorTab(t("Paths"), Icons.Default.AltRoute, Brand.blue, paths.size, idle = Brand.lavender),
                            ColorTab(t("All Seats"), Icons.Default.AirlineSeatReclineNormal, Color(0xFFFF6B3D), vacantCount, idle = Brand.peach),
                        ),
                        if (tab > 2) -1 else tab,
                    ) { tab = it }
                }
            }
            if (tab > 2) AssistChip(onClick = { tab = 0 }, label = { Text(if (tab == 3) t("Deboarding chart") else t("Chart history")) },
                trailingIcon = { Icon(Icons.Default.Close, null, Modifier.size(16.dp)) }, modifier = Modifier.padding(horizontal = 12.dp))
            // Still reading coaches: what is shown is what has been found so far, and it updates by itself.
            if (vm.loading) ScanningStrip(vm)
            LazyColumn(
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                vm.error?.let { e -> item { Text(t(e), color = MaterialTheme.colorScheme.error) } }
                item { TrainAlertBanner(r.composition.trainNo, runStart = com.livechart.app.data.TimeUtil.parseNtesDate(r.composition.trainStartDate)) }
                if (tab <= 2) item { ChartStatusCard(vm, r) { info = true } }
                if (tab == 0 && !r.scanning) item { WatchCard(vm, r, watches) }
                if (tab == 0 && !r.scanning) item {
                    ChartInsights(vm, r, onBerth = { cls, coach, no -> openBerth(cls, coach, no, "") }, onClass = { cls ->
                        seatClass = cls; seatView = SeatView.Whole; selectedCoach = null; tab = 2
                    })
                }
                when (tab) {
                    0 -> overview(vm, r, wholeCount, touching.size - wholeCount, paths.size, coachCounts, rake, vacantCount,
                        onLive = onLive,
                        onPaths = { tab = 1 },
                        onSeats = { f, cls ->
                            seatView = when (f) { SeatFilter.Whole -> SeatView.Whole; SeatFilter.Part -> SeatView.Partial; else -> SeatView.All }
                            seatClass = cls; selectedCoach = null; tab = 2
                        },
                        onCoach = { i -> layoutFor = i },
                    )
                    1 -> pathsTab(vm, r, paths, classes, pathClass, { pathClass = it }) { v -> openBerth(v.cls, v.coach, v.berthNo, v.berthCode) }
                    2 -> allSeatsV2(
                        vm, r, berthRows, rake, rakeCoaches, selectedCoach, { selectedCoach = it }, seatClass, { seatClass = it },
                        seatView, { seatView = it }, layoutView, { layoutView = it },
                        comfort, { ComfortPrefs.update(ctx, it) },
                    ) { row -> openBerth(row.cls, row.coach, row.no, row.code) }
                    3 -> deboarding(r) { v -> openBerth(v.cls, v.coach, v.berthNo, v.berthCode) }
                    else -> history(vm, r)
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    detail?.let { ref ->
        LaunchedEffect(ref) { vm.loadCoach(ref.cls, ref.coach) }
        BerthDetailSheet(
            ref, r, vm.coachCharts["${ref.cls}|${ref.coach}"]?.firstOrNull { it.berthNo == ref.berthNo },
            onLayout = { layoutFor = rake.indexOfFirst { it.label == ref.coach && it.cls == ref.cls }.coerceAtLeast(0); detail = null },
            onDismiss = { detail = null },
            guide = coachSpot(r.composition, ref.coach, ref.cls, r.code(b), vm.liveStops[r.code(b)]),
            onStationMap = { spot -> detail = null; onLayout(spot.layoutRoute(r.stations.getOrNull(b + 1)?.code)) },
        )
    }
    layoutFor?.let { i ->
        val c = rakeCoaches.getOrNull(i)
        LaunchedEffect(c) { c?.let { vm.loadCoach(it.cls, it.name) } }
        CoachLayoutDialog(
            "${r.composition.trainNo} · ${r.code(b)} → ${r.code(d)}", rake, i, stateMap(vm, r, rakeCoaches),
            onBerth = { coach, no -> layoutFor = null; openBerth(coach.cls, coach.label, no, "") },
        ) { layoutFor = null }
    }
    if (info) {
        AlertDialog(
            onDismissRequest = { info = false },
            title = { Text(t("About charts")) },
            text = { Text(t("CHART_INFO")) },
            confirmButton = { TextButton(onClick = { info = false }) { Text(t("Close")) } },
        )
    }
    LaunchedEffect(vm.coachErrors) {
        vm.coachErrors.values.lastOrNull()?.let { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show() }
    }
}

/** coach -> berth -> state, preferring the full coach chart when loaded. */
private fun stateMap(vm: AppViewModel, r: ChartResult, coaches: List<Coach>): Map<String, Map<Int, BerthState>> {
    val idx = r.stations.withIndex().associate { it.value.code to it.index }
    val out = HashMap<String, Map<Int, BerthState>>()
    coaches.forEach { c ->
        val chart = vm.coachCharts["${c.cls}|${c.name}"]
        out[c.name] = if (chart != null) chart.associate { it.berthNo to chartState(it, idx, r.boardIdx, r.destIdx) }
        else r.vacancies.filter { it.cls == c.cls && it.coach == c.name }.groupBy { it.berthNo }
            .mapValues { vacancyState(it.value, r.boardIdx, r.destIdx) }.filterValues { it != BerthState.Booked }
    }
    return out
}

@Composable
private fun TabItem(selected: Boolean, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, badge: Int?, onClick: () -> Unit) {
    Tab(selected = selected, onClick = onClick) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
            if (badge != null) {
                Spacer(Modifier.width(6.dp))
                Box(Modifier.background(if (selected) Indigo else MaterialTheme.colorScheme.outline, RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 1.dp)) {
                    Text("$badge", color = Color.White, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun ChartStrip(vm: AppViewModel, r: ChartResult, onInfo: () -> Unit) {
    val c = r.composition
    Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChartChip(t("Chart 1") + " · " + (c.chartOneDate?.let { hm(it) } ?: "--"), r.chartType == 1, c.chartOneDate != null) { vm.selectChart(1) }
                ChartChip(t("Chart 2") + " · " + (c.chartTwoDate?.let { hm(it) } ?: t("not yet")), r.chartType == 2, c.chartTwoDate != null) { vm.selectChart(2) }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onInfo) { Icon(Icons.Default.Info, t("About charts")) }
            }
            val checked = r.composition.coaches.map { it.cls }.distinct().sortedBy { classRank(it) }.joinToString(" ")
            Text(
                "$checked ${t("checked")} ${SimpleDateFormat("HH:mm", Locale.ENGLISH).format(Date(r.fetchedAt))} · ${t("charted at")} ${c.remote}" +
                    (c.nextRemote?.let { " · ${t("next chart at")} $it" } ?: ""),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (r.failedClasses.isNotEmpty()) Surface(color = BookedTint.copy(alpha = 0.12f), shape = RoundedCornerShape(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, null, tint = BookedTint, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("${t("Not loaded after 3 tries")}: ${r.failedClasses.joinToString()}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = BookedTint)
                    TextButton(onClick = { vm.retryFailed() }, enabled = !vm.loading) { Text(t("Retry these")) }
                }
            }
        }
    }
}

private fun hm(s: String) = Regex("""(\d{2}:\d{2})""").find(s)?.value ?: s

@Composable
private fun ChartChip(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(10.dp),
        color = if (selected) FreeTint.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (selected) FreeTint else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (selected) Icons.Default.CheckCircle else Icons.Default.Description, null, Modifier.size(16.dp), tint = if (selected) FreeTint else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
        }
    }
}

// ------------------------------------------------------------------ Overview

private fun LazyListScope.overview(
    vm: AppViewModel,
    r: ChartResult,
    whole: Int,
    part: Int,
    pathCount: Int,
    coachCounts: List<com.livechart.app.domain.CoachCount>,
    rake: List<RakeCoach>,
    seatCount: Int,
    onLive: () -> Unit,
    onPaths: () -> Unit,
    onSeats: (SeatFilter, String?) -> Unit,
    onCoach: (Int) -> Unit,
) {
    val b = r.boardIdx
    val d = r.destIdx
    val legs = Journey.freePerLeg(r.vacancies, b, d)
    item {
        SectionCard {
            // The train itself: tapping it opens its live status.
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onLive).padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${r.composition.trainNo} · ${r.composition.trainName.ifBlank { r.schedule.trainName }.uppercase()}",
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Surface(color = soft(Brand.blue, 0.10f), shape = RoundedCornerShape(50)) {
                    Row(Modifier.padding(start = 8.dp, end = 4.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ShareLocation, null, Modifier.size(14.dp), tint = Brand.blue)
                        Spacer(Modifier.width(4.dp))
                        Text(t("Live status"), style = MaterialTheme.typography.labelMedium, color = Brand.blue, fontWeight = FontWeight.Bold)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp), tint = Brand.blue)
                    }
                }
            }
            Text(
                "${r.stations[b].name.uppercase()} (${r.code(b)}) → ${r.stations[d].name.uppercase()} (${r.code(d)})",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp),
            )
            val dep = r.stations[b].departure
            val arr = r.stations[d].arrival
            val mins = run {
                fun tod(x: String) = Regex("""(\d{1,2}):(\d{2})""").find(x)?.let { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }
                val a = tod(dep); val z = tod(arr)
                if (a == null || z == null) null else ((r.stations[d].day - r.stations[b].day) * 1440 + z - a).takeIf { it > 0 }
            }
            Text(
                "$dep → $arr" + (mins?.let { m -> " (${m / 60}h ${m % 60}m)" } ?: ""),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GradientStat("$whole", "✓ " + t("Berths free the whole way"), listOf(Color(0xFF2BBE7D), Color(0xFF13905A)), Modifier.weight(1f)) { onSeats(SeatFilter.Whole, null) }
                GradientStat("$part", t("Free for part of the way"), listOf(Color(0xFF7180F6), Color(0xFF4A3FCF)), Modifier.weight(1f)) { onSeats(SeatFilter.Part, null) }
            }
            val comfort = ComfortPrefs.current
            if (comfort.berths.isNotEmpty()) {
                val n = r.vacancies.filter { Journey.covers(it, b, d) && comfort.allowsBerth(it.berthCode) }.distinctBy { Triple(it.cls, it.coach, it.berthNo) }.size
                Surface(onClick = { onSeats(SeatFilter.Whole, null) }, color = soft(Brand.lavender, 0.10f), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("💺", fontSize = 16.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(t("{0} of them suit your comfort ({1})").withArgs("$n", comfortText(comfort, withClasses = false)), Modifier.weight(1f),
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Brand.lavender)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            LegBar(r, legs)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onPaths, modifier = Modifier.weight(1.25f).height(48.dp), shape = RoundedCornerShape(50), colors = solidButton(Brand.blue), contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Icon(Icons.Default.AltRoute, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text("${t("See")} $pathCount ${t(if (pathCount == 1) "journey path" else "journey paths")}", maxLines = 1, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = { onSeats(SeatFilter.All, null) }, modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(50), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.Default.AirlineSeatReclineNormal, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("${t("All Seats")} ($seatCount)", maxLines = 1, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    item { FreeAlongRoute(r, legs) }
    item {
        SectionCard {
            SectionHeader(t("By class"), t("Your journey, per class. Tap one to see its seats."))
            Spacer(Modifier.height(8.dp))
            val counts = Journey.byClass(r.vacancies, b, d, r.homeClass)
            val max = (counts.maxOfOrNull { it.whole + it.part } ?: 1).coerceAtLeast(1)
            if (counts.isEmpty()) Text(t("No vacant berth touches your stretch in this chart. Check again after the next chart (Charts tab)."), style = MaterialTheme.typography.bodySmall)
            counts.forEach { c ->
                Row(
                    Modifier.fillMaxWidth().clip18().clickable { onSeats(SeatFilter.All, c.cls) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.background(Indigo.copy(alpha = 0.12f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Text(c.cls, color = Indigo, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(className(c.cls) + if (c.cls == r.homeClass) " · " + t("your class") else "", style = MaterialTheme.typography.bodyMedium)
                        Row(Modifier.fillMaxWidth().height(6.dp).padding(top = 2.dp)) {
                            if (c.whole > 0) Box(Modifier.weight(c.whole.toFloat()).fillMaxHeight().background(FreeTint, RoundedCornerShape(3.dp)))
                            if (c.part > 0) Box(Modifier.weight(c.part.toFloat()).fillMaxHeight().background(PartTint, RoundedCornerShape(3.dp)))
                            val rest = max - c.whole - c.part
                            if (rest > 0) Box(Modifier.weight(rest.toFloat()).fillMaxHeight())
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("${c.whole} ${t("whole")} · ${c.part} ${t("part")}", color = FreeTint, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LegendDot(FreeTint, t("Free whole way")); LegendDot(PartTint, t("Free part way"))
            }
        }
    }
    item {
        SectionCard {
            val best = coachCounts.maxByOrNull { it.whole * 1000 + it.part }
            SectionHeader(t("Coach map"), t("Berths free on your journey, by coach. Tap a coach.")) {
                if (best != null && best.whole + best.part > 0) Pill("${t("Most room")}: ${best.coach}", FreeTint)
            }
            Spacer(Modifier.height(10.dp))
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                coachCounts.forEachIndexed { i, c ->
                    val failed = r.failedCoaches.any { it == "${c.cls}|${c.coach}" }
                    val col = when { failed -> BookedTint; c.whole > 0 -> FreeTint; c.part > 0 -> PartTint; else -> UnknownTint }
                    Surface(
                        onClick = { onCoach(i) }, shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(if (c.whole > 0 || failed) 1.5.dp else 1.dp, col.copy(alpha = if (c.whole > 0 || failed) 0.9f else 0.35f)),
                    ) {
                        Row(Modifier.padding(start = 8.dp, end = 5.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(c.coach, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(5.dp))
                            Box(Modifier.background(if (c.whole > 0) col else soft(col, 0.16f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                Text(if (failed) "!" else "${c.whole}", color = if (c.whole > 0) Color.White else col, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                            if (c.part > 0) Text(" +${c.part}", style = MaterialTheme.typography.labelSmall, color = PartTint, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(t("Tap any coach to see vacant berths. Highlighted numbers show berths free the whole way, +N part of the way, ! not loaded."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun Modifier.clip18() = this.then(Modifier.background(Color.Transparent, RoundedCornerShape(12.dp)))

@Composable
private fun LegendDot(c: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(c, CircleShape)); Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

private fun legColor(n: Int) = when { n >= 30 -> FreeTint; n > 0 -> Color(0xFF8BC34A); else -> BookedTint }

/** Tappable bar: one block per station-to-station leg, coloured by how many berths are free. */
@Composable
private fun LegBar(r: ChartResult, legs: IntArray) {
    var sel by remember(r) { mutableStateOf<Int?>(null) }
    val b = r.boardIdx
    val tight = legs.withIndex().minByOrNull { it.value }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(t("Free berths, leg by leg"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        if (tight != null) Text("${t("tightest")} ${tight.value} · ${r.code(b + tight.index)} → ${r.code(b + tight.index + 1)}", style = MaterialTheme.typography.labelSmall, color = legColor(tight.value), fontWeight = FontWeight.SemiBold)
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth().height(18.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        legs.forEachIndexed { h, n ->
            Box(
                Modifier.weight(1f).fillMaxHeight()
                    .background(legColor(n).copy(alpha = if (sel == null || sel == h) 1f else 0.4f), RoundedCornerShape(4.dp))
                    .clickable { sel = if (sel == h) null else h },
            )
        }
    }
    Row {
        Text(r.code(b), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
        Text(r.code(r.destIdx), style = MaterialTheme.typography.labelSmall)
    }
    sel?.let { h ->
        Surface(color = legColor(legs[h]).copy(alpha = 0.12f), shape = RoundedCornerShape(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            Text(
                "${r.stations[b + h].name} → ${r.stations[b + h + 1].name}: ${legs[h]} ${t("berths free")}",
                Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
            )
        }
    }
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LegendDot(FreeTint, t("Plenty (30+)")); LegendDot(Color(0xFF8BC34A), t("Some")); LegendDot(BookedTint, t("None"))
    }
}

/** Line chart of free berths on each leg, with the tightest stretch called out. */
@Composable
private fun FreeAlongRoute(r: ChartResult, legs: IntArray) {
    if (legs.isEmpty()) return
    val b = r.boardIdx
    val max = (legs.maxOrNull() ?: 0).coerceAtLeast(1)
    val line = FreeTint
    val grid = MaterialTheme.colorScheme.outlineVariant
    SectionCard {
        val tight = legs.withIndex().minByOrNull { it.value }!!
        SectionHeader(t("How free it stays"), t("Berths free on each leg of your journey")) {
            Text(t("Max {0} free").withArgs("$max"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(10.dp))
        Row {
            Column(Modifier.height(120.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text("$max", style = MaterialTheme.typography.labelSmall); Text("${max / 2}", style = MaterialTheme.typography.labelSmall); Text("0", style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.width(6.dp))
            Canvas(Modifier.weight(1f).height(120.dp)) {
                listOf(0f, 0.5f, 1f).forEach { f -> drawLine(grid, Offset(0f, size.height * f), Offset(size.width, size.height * f), 1f) }
                val n = legs.size
                val step = if (n > 1) size.width / (n - 1) else size.width
                val path = Path()
                legs.forEachIndexed { i, v ->
                    val x = if (n > 1) i * step else size.width / 2
                    val y = size.height * (1f - v.toFloat() / max)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                // Soft green fill under the line.
                val fill = Path().apply { addPath(path); lineTo(if (n > 1) (n - 1) * step else size.width / 2, size.height); lineTo(0f, size.height); close() }
                drawPath(fill, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(line.copy(alpha = 0.28f), line.copy(alpha = 0.02f))))
                drawPath(path, line, style = Stroke(5f, cap = StrokeCap.Round))
                legs.forEachIndexed { i, v ->
                    val x = if (n > 1) i * step else size.width / 2
                    drawCircle(legColor(v), 6f, Offset(x, size.height * (1f - v.toFloat() / max)))
                }
            }
        }
        Row(Modifier.padding(start = 24.dp)) {
            Text(r.code(b), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text(r.code(r.destIdx), style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(10.dp))
        Surface(color = BookedTint.copy(alpha = 0.10f), shape = RoundedCornerShape(10.dp)) {
            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Groups, null, tint = BookedTint)
                Spacer(Modifier.width(8.dp))
                Text("${t("Tightest")}: ${r.stations[b + tight.index].name} → ${r.stations[b + tight.index + 1].name}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                Text("${tight.value} ${t("free")}", color = BookedTint, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ------------------------------------------------------------------ Paths

private fun LazyListScope.pathsTab(
    vm: AppViewModel,
    r: ChartResult,
    paths: List<JourneyPath>,
    classes: List<String>,
    pathClass: String?,
    setClass: (String?) -> Unit,
    onSeat: (Vacancy) -> Unit,
) {
    item {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoicePill(t("All"), pathClass == null, { setClass(null) })
            classes.forEach { c -> ChoicePill(t(className(c)), pathClass == c, { setClass(c) }) }
        }
    }
    if (paths.isEmpty()) {
        item { SectionCard { Text(t("No vacant berth touches your stretch in this chart. Check again after the next chart (Charts tab).")) } }
        return
    }
    paths.forEachIndexed { n, p -> item(key = "path-$n-${p.signature}") { PathCard(vm, r, n, p, onSeat) } }
}

@Composable
private fun PathCard(vm: AppViewModel, r: ChartResult, n: Int, p: JourneyPath, onSeat: (Vacancy) -> Unit) {
    val ctx = LocalContext.current
    val accent = when { p.direct -> Brand.green; p.whole -> Brand.blue; else -> PartTint }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).background(accent, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                Text("${n + 1}", color = Color.White, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (p.direct) t("Direct journey") else if (p.whole) t("Seat hopping path") else t("Partial path"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        p.direct -> t("One seat for entire journey")
                        p.whole -> "${p.legs.size} ${t("seats to complete journey")}"
                        else -> "${100 * p.seatedHops() / (r.destIdx - r.boardIdx).coerceAtLeast(1)}% ${t("of the journey with a seat")}"
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (n == 0 && p.whole) OutlinePill(t("Best"), Brand.green)
            else if (p.changes > 0) OutlinePill("${p.changes} ${t(if (p.changes == 1) "change" else "changes")}", Brand.blue)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinePill("✓ ${t("Verified against chart")} ${r.chartType}", Brand.green)
            if (p.classes.size > 1 || (r.homeClass != null && p.classes.any { it != r.homeClass })) OutlinePill(t("Other class: ask TTE"), PartTint)
        }
        Spacer(Modifier.height(12.dp))
        val events = (p.legs.map { it.boardIdx to (it as Any) } + p.gaps.map { it.fromIdx to (it as Any) }).sortedBy { it.first }
        events.forEachIndexed { k, (_, ev) ->
            when (ev) {
                is com.livechart.app.domain.PathLeg -> LegBlock(vm, r, ev, onSeat)
                is com.livechart.app.domain.Gap -> GapBlock(r, ev)
            }
            val next = events.getOrNull(k + 1)?.second
            if (ev is com.livechart.app.domain.PathLeg && next is com.livechart.app.domain.PathLeg) {
                Surface(color = soft(PartTint, 0.12f), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, PartTint.copy(alpha = 0.3f)), modifier = Modifier.padding(vertical = 8.dp)) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.SwapHoriz, null, tint = PartTint, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("${t("Switch seat at")} ${r.stations[next.boardIdx].name} → ${next.seat.coach} ${next.seat.berthNo}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = PartTint)
                    }
                }
            } else if (k < events.lastIndex) Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(10.dp))
        if (p.whole) OutlinePill("⚑ ${t("Destination reached")}", Brand.green)
        Spacer(Modifier.height(12.dp))
        val savedMsg = t("Saved to Trips → My routes")
        OutlinedButton(
            onClick = { vm.saveRoute(r, p); Toast.makeText(ctx, savedMsg, Toast.LENGTH_SHORT).show() },
            modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(12.dp),
        ) { Icon(Icons.Default.Bookmark, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Save as my route"), fontWeight = FontWeight.Bold) }
    }
}

/** "KANPUR CENTRAL JN. (CNB)" on a light green chip. */
@Composable
private fun RouteStationChip(name: String, code: String, modifier: Modifier = Modifier) {
    Surface(color = soft(Brand.green, 0.12f), shape = RoundedCornerShape(8.dp), modifier = modifier) {
        Text(
            "${name.ifBlank { code }.uppercase()} ($code)", color = if (isDarkUi()) Color(0xFF8BE0B5) else Color(0xFF0E6B43),
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LegBlock(vm: AppViewModel, r: ChartResult, leg: com.livechart.app.domain.PathLeg, onSeat: (Vacancy) -> Unit) {
    var more by remember { mutableStateOf(false) }
    val v = leg.seat
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RouteStationChip(r.stations[leg.boardIdx].name, r.code(leg.boardIdx), Modifier.weight(1f, fill = false))
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.padding(horizontal = 6.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                RouteStationChip(r.stations[leg.leaveIdx].name, r.code(leg.leaveIdx), Modifier.weight(1f, fill = false))
            }
            SeatCard(
                v, "${t("Coach")} ${v.coach} · ${t(className(v.cls))}" + if (v.toIdx > r.destIdx && leg.leaveIdx == r.destIdx) " · " + t("stays free after your stop") else "",
                BerthState.FullFree, selected = true,
            ) { onSeat(v) }
            // Where to stand for this seat at the station where it starts.
            val at = r.code(leg.boardIdx)
            CoachGuideLine(coachSpot(r.composition, v.coach, v.cls, at, vm.liveStops[at]), Modifier.padding(start = 4.dp))
            if (leg.alternatives.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.EventSeat, null, Modifier.size(16.dp), tint = Brand.blue)
                    Spacer(Modifier.width(6.dp))
                    Text("${t("More seats for this segment")} (${leg.alternatives.size})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(if (more) t("Hide") else t("See all"), style = MaterialTheme.typography.labelLarge, color = Brand.blue, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { more = !more }.padding(horizontal = 4.dp, vertical = 2.dp))
                }
                if (more) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        leg.alternatives.take(60).forEach { alt -> MiniSeat(alt) { onSeat(alt) } }
                    }
                    if (leg.alternatives.size > 60) Text("+${leg.alternatives.size - 60} ${t("more")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(leg.alternatives.take(8)) { alt -> MiniSeat(alt) { onSeat(alt) } }
                }
            }
        }
    }
}

@Composable
private fun GapBlock(r: ChartResult, g: com.livechart.app.domain.Gap) {
    Surface(shape = RoundedCornerShape(14.dp), color = soft(BookedTint, 0.10f), border = BorderStroke(1.dp, BookedTint.copy(alpha = 0.3f))) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, null, tint = BookedTint)
            Spacer(Modifier.width(8.dp))
            Column {
                Text("${r.stations[g.fromIdx].name} → ${r.stations[g.toIdx].name}", fontWeight = FontWeight.SemiBold)
                Text(t("No vacant berth on this stretch. Stay on your own ticket or ask the TTE."), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// ------------------------------------------------------------------ All seats

private fun LazyListScope.allSeats(
    vm: AppViewModel,
    r: ChartResult,
    rake: List<RakeCoach>,
    rakeCoaches: List<Coach>,
    coachCounts: List<com.livechart.app.domain.CoachCount>,
    touching: List<Vacancy>,
    classes: List<String>,
    seatClass: String?,
    setClass: (String?) -> Unit,
    filter: SeatFilter,
    setFilter: (SeatFilter) -> Unit,
    selected: Int?,
    select: (Int?) -> Unit,
    layoutView: Boolean,
    setLayout: (Boolean) -> Unit,
    onBerth: (cls: String, coach: String, no: Int, code: String) -> Unit,
) {
    val b = r.boardIdx
    val d = r.destIdx
    item {
        SectionCard {
            TrainRake(rake, selected, badge = { c -> coachCounts.firstOrNull { it.coach == c.label && it.cls == c.cls }?.whole }, onSelect = select)
            Surface(color = PartTint.copy(alpha = 0.12f), shape = RoundedCornerShape(10.dp)) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, null, tint = PartTint, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(t("Coaches are listed by class, not by their real position in the train. Check coach position at the station."), style = MaterialTheme.typography.labelSmall, color = PartTint)
                }
            }
        }
    }
    val coach = selected?.let { rakeCoaches.getOrNull(it) }
    if (coach == null) {
        val base = touching.filter { seatClass == null || it.cls == seatClass }
        val whole = base.filter { Journey.covers(it, b, d) }
        val shown = when (filter) {
            SeatFilter.Whole -> whole
            SeatFilter.Part -> base - whole.toSet()
            else -> base
        }.sortedWith(compareBy<Vacancy>({ if (Journey.covers(it, b, d)) 0 else 1 }).then(Planner.seatOrder(r.homeClass)))
        item {
            SectionCard {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = seatClass == null, onClick = { setClass(null) }, label = { Text(t("All classes")) })
                    classes.forEach { c -> FilterChip(selected = seatClass == c, onClick = { setClass(c) }, label = { Text(c) }) }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CountChip("${base.size}", t("Total"), Indigo, filter == SeatFilter.All) { setFilter(SeatFilter.All) }
                    CountChip("${whole.size}", t("Whole way"), FreeTint, filter == SeatFilter.Whole) { setFilter(SeatFilter.Whole) }
                    CountChip("${base.size - whole.size}", t("Partial"), PartTint, filter == SeatFilter.Part) { setFilter(SeatFilter.Part) }
                }
                Text(t("Tap a coach above for its full chart, including booked berths."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }
        }
        if (shown.isEmpty()) item { SectionCard { Text(t("No berths match this filter.")) } }
        items(shown.take(400), key = { "v-" + it.key }) { v ->
            BerthListCard(r, v.cls, v.coach, v.berthNo, v.berthCode, null, vacancyState(listOf(v), b, d), listOf(v.fromIdx to v.toIdx)) {
                onBerth(v.cls, v.coach, v.berthNo, v.berthCode)
            }
        }
        if (shown.size > 400) item { Text("+${shown.size - 400} ${t("more. Use the filters to narrow down.")}", style = MaterialTheme.typography.labelSmall) }
        return
    }

    // A single coach: load its full chart.
    val key = "${coach.cls}|${coach.name}"
    val chart = vm.coachCharts[key]
    val loading = key in vm.coachLoading
    val idx = r.stations.withIndex().associate { it.value.code to it.index }
    val vacs = r.vacancies.filter { it.cls == coach.cls && it.coach == coach.name }.groupBy { it.berthNo }
    val berths: List<Triple<Int, String, BerthState>> = if (chart != null) {
        chart.map { Triple(it.berthNo, it.code, chartState(it, idx, b, d)) }
    } else {
        vacs.map { (no, l) -> Triple(no, l.first().berthCode, vacancyState(l, b, d)) }.filter { it.third != BerthState.Booked }
    }
    item {
        LaunchedEffect(key) { vm.loadCoach(coach.cls, coach.name) }
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${coach.name} · ${className(coach.cls)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            chart != null -> "${chart.size} ${t("berths in full coach chart")}"
                            loading -> t("Loading full coach chart…")
                            else -> t("Showing vacant berths only (full chart not loaded)")
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else if (chart == null) TextButton(onClick = { vm.loadCoach(coach.cls, coach.name) }) { Text(t("Retry")) }
            }
            Spacer(Modifier.height(8.dp))
            val counts = BerthState.entries.associateWith { s -> berths.count { it.third == s } }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CountChip("${berths.size}", t("Total"), Indigo, filter == SeatFilter.All) { setFilter(SeatFilter.All) }
                CountChip("${counts[BerthState.FullFree]}", t("Vacant"), FreeTint, filter == SeatFilter.Whole) { setFilter(SeatFilter.Whole) }
                CountChip("${counts[BerthState.PartFree]}", t("Partial"), PartTint, filter == SeatFilter.Part) { setFilter(SeatFilter.Part) }
                if (chart != null) {
                    CountChip("${counts[BerthState.Booked]}", t("Booked"), BookedTint, filter == SeatFilter.Booked) { setFilter(SeatFilter.Booked) }
                    CountChip("${counts[BerthState.Unknown]}", t("Unknown"), UnknownTint, filter == SeatFilter.Unknown) { setFilter(SeatFilter.Unknown) }
                }
            }
            Spacer(Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(selected = layoutView, onClick = { setLayout(true) }, shape = SegmentedButtonDefaults.itemShape(0, 2), icon = { Icon(Icons.Default.GridView, null, Modifier.size(16.dp)) }) { Text(t("Layout")) }
                SegmentedButton(selected = !layoutView, onClick = { setLayout(false) }, shape = SegmentedButtonDefaults.itemShape(1, 2), icon = { Icon(Icons.AutoMirrored.Filled.List, null, Modifier.size(16.dp)) }) { Text(t("List")) }
            }
        }
    }
    val wanted: (BerthState) -> Boolean = { s ->
        when (filter) {
            SeatFilter.All -> true
            SeatFilter.Whole -> s == BerthState.FullFree
            SeatFilter.Part -> s == BerthState.PartFree
            SeatFilter.Booked -> s == BerthState.Booked
            SeatFilter.Unknown -> s == BerthState.Unknown
        }
    }
    if (layoutView) {
        val states = berths.filter { wanted(it.third) }.associate { it.first to it.third }
        val layout = bays(coach.cls, berths.maxOfOrNull { it.first } ?: 0)
        item {
            Surface(color = Color(0xFF1E1F24), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LegendDotDark(FreeTint, t("Vacant")); LegendDotDark(PartTint, t("Partial"))
                        if (chart != null) LegendDotDark(Color(0xFF5B2C33), t("Booked"))
                    }
                    if (layout == null) Text(t("No berth layout for this coach (unreserved, luggage or engine)."), color = Color.White)
                    layout?.forEach { bay ->
                        BayView(bay, states) { no -> onBerth(coach.cls, coach.name, no, berths.firstOrNull { it.first == no }?.second.orEmpty()) }
                    }
                }
            }
        }
    } else {
        val list = berths.filter { wanted(it.third) }.sortedBy { it.first }
        if (list.isEmpty()) item { SectionCard { Text(t("No berths match this filter.")) } }
        items(list, key = { "c-$key-${it.first}" }) { (no, code, st) ->
            val ranges = chart?.firstOrNull { it.berthNo == no }?.segments?.filter { !it.occupied }?.mapNotNull { s ->
                val f = idx[s.from]; val tt = idx[s.to]; if (f != null && tt != null) f to tt else null
            } ?: vacs[no].orEmpty().map { it.fromIdx to it.toIdx }
            BerthListCard(r, coach.cls, coach.name, no, code, chart?.firstOrNull { it.berthNo == no }?.cabin, st, ranges) {
                onBerth(coach.cls, coach.name, no, code)
            }
        }
    }
}

@Composable
private fun LegendDotDark(c: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(c, RoundedCornerShape(3.dp))); Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}

@Composable
private fun CountChip(value: String, label: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(10.dp),
        color = if (selected) color.copy(alpha = 0.22f) else color.copy(alpha = 0.08f),
        border = BorderStroke(if (selected) 2.dp else 1.dp, color.copy(alpha = if (selected) 1f else 0.3f)),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(value, color = color, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(5.dp))
            Text(label, color = color, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun BerthListCard(
    r: ChartResult, cls: String, coach: String, no: Int, code: String, cabin: String?, state: BerthState,
    freeRanges: List<Pair<Int, Int>>, onClick: () -> Unit,
) {
    val b = r.boardIdx
    val d = r.destIdx
    val freeLbl = t("Free")
    SectionCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BerthAvatar(code, stateColor(state))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${t("Berth")} $no", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.width(6.dp))
                    Text(t(berthName(code)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (cabin != null) { Spacer(Modifier.width(6.dp)); Pill("${t("Cabin")} $cabin", Indigo) }
                }
                Text("${t("Coach")} $coach · ${className(cls)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Pill(stateLabel(state), stateColor(state))
        }
        Spacer(Modifier.height(10.dp))
        Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), shape = RoundedCornerShape(10.dp)) {
            Column(Modifier.fillMaxWidth().padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Route, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text(t("Route coverage"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(6.dp))
                JourneyBar(freeRanges, b, d)
                val txt = when {
                    state == BerthState.Unknown -> t("Seat segment not received for your stretch")
                    freeRanges.none { it.second > b && it.first < d } -> t("Booked on your whole stretch")
                    else -> freeRanges.filter { it.second > b && it.first < d }.joinToString(" · ") { "$freeLbl ${r.code(maxOf(it.first, b))} → ${r.code(minOf(it.second, d))}" }
                }
                Text(txt, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ------------------------------------------------------------------ Deboarding

private fun LazyListScope.deboarding(r: ChartResult, onSeat: (Vacancy) -> Unit) {
    val start = r.vacancies.minOfOrNull { it.fromIdx } ?: 0
    val byStation = r.vacancies.filter { it.fromIdx > start }.groupBy { it.fromIdx }.toSortedMap()
    item {
        SectionCard {
            SectionHeader(t("Deboarding chart"), t("Berths that become free at each station when passengers get off. Stations between your boarding and destination are highlighted."))
        }
    }
    if (byStation.isEmpty()) {
        item { SectionCard { Text(t("No deboarding vacancies in this chart.")) } }
        return
    }
    byStation.forEach { (idx, list) ->
        item(key = "deb-$idx") {
            val st = r.stations[idx]
            val onTrip = idx in r.boardIdx until r.destIdx
            var open by remember { mutableStateOf(onTrip) }
            SectionCard(onClick = { open = !open }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).background(if (onTrip) Indigo else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                        Text("${list.size}", color = if (onTrip) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${st.name} (${st.code})", fontWeight = FontWeight.Bold)
                        Text(
                            "${t("Arr")} ${st.arrival.ifBlank { "--" }} · " + list.groupBy { it.cls }.entries.sortedBy { classRank(it.key) }.joinToString { "${it.key} ${it.value.size}" },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (onTrip) Pill(t("On your trip"), Indigo)
                    Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                }
                AnimatedVisibility(open) {
                    LazyRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(list.sortedWith(Planner.seatOrder(r.homeClass))) { v -> MiniSeat(v) { onSeat(v) } }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ History

private fun LazyListScope.history(vm: AppViewModel, r: ChartResult) {
    item {
        SectionCard {
            SectionHeader(t("Which chart"))
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = vm.chartChoice == 0, onClick = { vm.selectChart(0) }, label = { Text(t("Latest")) })
                FilterChip(selected = vm.chartChoice == 1, onClick = { vm.selectChart(1) }, label = { Text(t("Chart 1")) })
                FilterChip(selected = vm.chartChoice == 2, onClick = { vm.selectChart(2) }, enabled = r.composition.chartTwoDate != null, label = { Text(t("Chart 2")) })
            }
            Text(t("CHART_INFO"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t("Auto-refresh every 5 minutes"), style = MaterialTheme.typography.bodyMedium)
                    Text(t("Works while the app stays open"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = vm.autoRefresh, onCheckedChange = { vm.toggleAutoRefresh() })
            }
        }
    }
    if (r.history.isEmpty()) {
        item { SectionCard { Text(t("No saved snapshots yet.")) } }
        return
    }
    val idx = r.stations.withIndex().associate { it.value.code to it.index }
    val snaps = r.history.withIndex().reversed().toList()
    items(snaps, key = { it.value.fetchedAt }) { (i, s) ->
        val prev = r.history.getOrNull(i - 1)
        fun rel(key: String): Boolean {
            val p = key.split("|"); if (p.size < 5) return false
            val f = idx[p[3]] ?: return false; val tt = idx[p[4]] ?: return false
            return tt > r.boardIdx && f < r.destIdx
        }
        fun full(key: String): Boolean {
            val p = key.split("|"); val f = idx[p.getOrNull(3)] ?: return false; val tt = idx[p.getOrNull(4)] ?: return false
            return f <= r.boardIdx && tt >= r.destIdx
        }
        val mine = s.segments.filter(::rel).toSet()
        val (added, removed) = if (prev != null) Planner.diff(prev.segments.filter(::rel).toSet(), mine) else emptySet<String>() to emptySet()
        var open by remember { mutableStateOf(false) }
        SectionCard(onClick = { open = !open }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(s.fetchedAt)), fontWeight = FontWeight.Bold)
                    Text("${t("Chart")} ${s.chartType} · ${t("charted at")} ${s.remote}", style = MaterialTheme.typography.bodySmall)
                }
                if (i == r.history.lastIndex) Pill(t("Latest"), Indigo)
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("${mine.count(::full)} ${t("whole")}", FreeTint)
                Pill("${mine.size} ${t("on your stretch")}", Indigo)
                if (prev != null) {
                    if (added.isNotEmpty()) Pill("+${added.size}", FreeTint, filled = true)
                    if (removed.isNotEmpty()) Pill("−${removed.size}", BookedTint, filled = true)
                    if (added.isEmpty() && removed.isEmpty()) Pill(t("No change"), UnknownTint)
                }
            }
            AnimatedVisibility(open && (added.isNotEmpty() || removed.isNotEmpty())) {
                Column(Modifier.padding(top = 8.dp)) {
                    added.sorted().forEach { Text("+ ${seg(it)}", style = MaterialTheme.typography.bodySmall, color = FreeTint) }
                    removed.sorted().forEach { Text("− ${seg(it)}", style = MaterialTheme.typography.bodySmall, color = BookedTint) }
                }
            }
        }
    }
}

private fun seg(key: String): String {
    val p = key.split("|")
    return if (p.size >= 5) "${p[1]} berth ${p[2]} (${p[0]}) ${p[3]}→${p[4]}" else key
}

/** Filled gradient tile with a big white number. */
@Composable
private fun GradientStat(value: String, label: String, colors: List<Color>, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(androidx.compose.ui.graphics.Brush.linearGradient(colors)).clickable(onClick = onClick).padding(14.dp)) {
        Column {
            Text(value, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text(label, color = Color.White.copy(alpha = 0.95f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Shown while coaches are still being read: the numbers on screen grow as each coach loads. */
@Composable
private fun ScanningStrip(vm: AppViewModel) {
    val p = vm.loadProgress
    Surface(color = soft(Brand.blue, 0.10f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Column {
            Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Brand.blue)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (p.step >= 3 && p.coaches.isNotEmpty()) t("Still reading coaches · {0} of {1} done").withArgs("${p.coachesDone}", "${p.coaches.size}") else t(p.retry ?: p.message.ifEmpty { "Starting…" }),
                        style = MaterialTheme.typography.labelLarge, color = Brand.blue, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        if (vm.result?.scanning == true) t("Seats appear here as each coach loads. You can keep looking.") else t("Showing the last check until the new one is done."),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { vm.cancelLoad() }) { Text(t("Stop")) }
            }
            LinearProgressIndicator(progress = { p.percent / 100f }, modifier = Modifier.fillMaxWidth(), color = Brand.blue, trackColor = Color.Transparent)
        }
    }
}

