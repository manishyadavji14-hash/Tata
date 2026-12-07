package com.livechart.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.livechart.app.domain.Planner
import com.livechart.app.domain.CoachOrder
import com.livechart.app.domain.classRank
import com.livechart.app.domain.Vacancy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(vm: AppViewModel, r: ChartResult) {
    BackHandler { vm.clearResult() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val coachSort = rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    val b = r.boardIdx
    val d = r.destIdx

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { vm.clearResult() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                title = {
                    Column {
                        Text(
                            "${r.composition.trainNo} ${r.composition.trainName.ifBlank { r.schedule.trainName }}",
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "${r.code(b)} → ${r.code(d)} · ${vm.date}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refresh() }, enabled = !vm.loading) { Icon(Icons.Default.Refresh, "Refresh chart") }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            vm.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            }
            PrimaryTabRow(selectedTabIndex = tab) {
                listOf("Plan", "Full seats", "Deboarding", "Coaches", "Charts").forEachIndexed { i, label ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t(label), maxLines = 1, style = MaterialTheme.typography.labelMedium) })
                }
            }
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item { SummaryCard(r) }
                when (tab) {
                    0 -> planTab(vm, r)
                    1 -> fullSeatsTab(r)
                    2 -> deboardingTab(r)
                    3 -> coachesTab(r, coachSort)
                    else -> chartsTab(vm, r)
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(r: ChartResult) {
    val c = r.composition
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Stat("${r.fullSeats.size}", "full-route berths")
                Stat("${r.plans.count { it.plan.coversWholeJourney }}", "seat plans")
                Stat("${r.partialSeats.size}", "part-route berths")
            }
            Text(
                "${t("Showing chart")} ${r.chartType} · ${t("charted at")} ${c.remote}" +
                    (c.nextRemote?.let { " · ${t("next chart at")} $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "${t("Chart 1")}: ${c.chartOneDate ?: t("not prepared")} · ${t("Chart 2")}: ${c.chartTwoDate ?: t("not prepared yet")}",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("${t("Updated")} ${timeFmt(r.fetchedAt)}", style = MaterialTheme.typography.bodySmall)
            if (r.failedClasses.isNotEmpty()) {
                Text("Could not load: ${r.failedClasses.joinToString()}. Tap refresh to retry.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

// ------------------------------------------------------------------ Plan tab

@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.planTab(vm: AppViewModel, r: ChartResult) {
    val classes = r.composition.coaches.map { it.cls }.distinct().sortedBy { classRank(it) }
    item {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(t("Your ticket class"), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = r.homeClass == null, onClick = { vm.changeHomeClass(null) }, label = { Text(t("Any")) })
                classes.forEach { c ->
                    FilterChip(selected = r.homeClass == c, onClick = { vm.changeHomeClass(c) }, label = { Text(c) })
                }
            }
        }
    }
    if (r.plans.isEmpty()) {
        item { EmptyNote(t("No vacant berth touches your stretch in this chart. Check again after the next chart (Charts tab).")) }
        return
    }
    items(r.plans, key = { it.kind.name + it.plan.signature }) { opt ->
        val p = opt.plan
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t(opt.kind.title).uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text(opt.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(t(opt.kind.subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val total = r.destIdx - r.boardIdx
                val pct = 100 * p.seatedHops() / total.coerceAtLeast(1)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = {}, label = { Text(if (p.coversWholeJourney) t("Whole journey") else "${t("Covers")} $pct%") })
                    AssistChip(onClick = {}, label = { Text(if (p.seatChanges == 0) t("No seat change") else "${p.seatChanges} ${t("seat changes")}") })
                    if (p.classes.size > 1) AssistChip(onClick = {}, label = { Text("Classes: ${p.classes.joinToString("→")}") })
                }
                JourneyBar(p.legs.map { it.boardIdx to it.leaveIdx }, r.boardIdx, r.destIdx)
                PlanTimeline(p, r.stations, r.destIdx)
                if (r.homeClass != null && p.classes.any { it != r.homeClass }) {
                    Text(
                        "Sitting in another class needs the TTE's permission and may need a fare difference.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Full seats tab

private fun LazyListScope.fullSeatsTab(r: ChartResult) {
    if (r.fullSeats.isEmpty()) {
        item { EmptyNote(t("No single berth is free for your whole stretch. See the Plan tab for seat-change plans.")) }
    } else {
        item { SectionTitle(t("Free for your whole journey") + " (${r.fullSeats.size})") }
        r.fullSeats.groupBy { it.cls }.entries
            .sortedWith(compareBy({ if (it.key == r.homeClass) 0 else 1 }, { classRank(it.key) }))
            .forEach { (cls, list) ->
            item(key = "full-$cls") {
                SeatGroupCard("$cls · ${className(cls)}", list, r)
            }
        }
    }
    if (r.partialSeats.isNotEmpty()) {
        item { SectionTitle(t("Free for part of your journey") + " (${r.partialSeats.size})") }
        r.partialSeats.groupBy { it.cls }.entries
            .sortedWith(compareBy({ if (it.key == r.homeClass) 0 else 1 }, { classRank(it.key) }))
            .forEach { (cls, list) ->
            item(key = "part-$cls") {
                SeatGroupCard("$cls · ${className(cls)}", list, r, startCollapsed = true)
            }
        }
    }
}

@Composable
private fun SeatGroupCard(title: String, seats: List<Vacancy>, r: ChartResult, startCollapsed: Boolean = false) {
    var open by remember { mutableStateOf(!startCollapsed) }
    OutlinedCard(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$title (${seats.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            }
            AnimatedVisibility(open) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                    seats.sortedWith(compareBy(CoachOrder) { v: Vacancy -> v.coach }.thenBy { it.berthNo }).forEach { SeatRow(it, r) }
                }
            }
        }
    }
}

@Composable
private fun SeatRow(v: Vacancy, r: ChartResult) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${v.coach} · ${v.berthNo}", fontWeight = FontWeight.Bold, modifier = Modifier.width(96.dp))
            Text(berthName(v.berthCode), modifier = Modifier.weight(1f))
            if (v.coachPosition > 0) Text("#${v.coachPosition} ${t("from engine")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val extra = buildList {
            add("Free ${r.code(v.fromIdx)} → ${r.code(v.toIdx)}")
            if (v.toIdx > r.destIdx) add("stays free ${v.toIdx - r.destIdx} stop(s) after yours")
            if (v.fromIdx > r.boardIdx) add("free from stop ${v.fromIdx - r.boardIdx} of your trip")
            if (v.toIdx < r.destIdx) add("taken from ${r.code(v.toIdx)}")
        }.joinToString(" · ")
        Text(extra, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(4.dp))
        JourneyBar(listOf(v.fromIdx to v.toIdx), r.boardIdx, r.destIdx)
    }
}

// ------------------------------------------------------------------ Deboarding tab

/**
 * Station-wise list of berths that become free because their passenger gets off there.
 * Berths already free when the chart starts are not "deboarding", so the first station
 * with any vacancy is treated as the chart start and skipped.
 */
private fun LazyListScope.deboardingTab(r: ChartResult) {
    val start = r.vacancies.minOfOrNull { it.fromIdx } ?: 0
    val byStation = r.vacancies.filter { it.fromIdx > start }.groupBy { it.fromIdx }.toSortedMap()
    item {
        Text(
            t("Berths that become free at each station when passengers get off. Stations between your boarding and destination are highlighted."),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (byStation.isEmpty()) {
        item { EmptyNote(t("No deboarding vacancies in this chart.")) }
        return
    }
    byStation.forEach { (idx, list) ->
        item(key = "deb-$idx") {
            val st = r.stations[idx]
            val onTrip = idx in r.boardIdx until r.destIdx
            var open by remember { mutableStateOf(onTrip) }
            OutlinedCard(
                onClick = { open = !open },
                modifier = Modifier.fillMaxWidth(),
                colors = if (onTrip) CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)) else CardDefaults.outlinedCardColors(),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${st.code} · ${st.name}", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${t("Arr")} ${st.arrival.ifBlank { "--" }} · ${list.size} ${t("berths free from here")}" +
                                    list.groupBy { it.cls }.entries.joinToString(prefix = " (", postfix = ")") { "${it.key} ${it.value.size}" },
                                style = MaterialTheme.typography.bodySmall, color = VacantGreen,
                            )
                        }
                        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                    }
                    AnimatedVisibility(open) {
                        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            list.sortedWith(compareBy<Vacancy>({ if (it.cls == r.homeClass) 0 else 1 }, { classRank(it.cls) }).thenBy(CoachOrder) { it.coach }.thenBy { it.berthNo }).forEach { v ->
                                Row {
                                    Text("${v.coach} · ${v.berthNo}", fontWeight = FontWeight.Bold, modifier = Modifier.width(90.dp))
                                    Text(berthName(v.berthCode), modifier = Modifier.weight(1f))
                                    Text("${t("till")} ${r.code(v.toIdx)}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Coaches tab

private fun LazyListScope.coachesTab(r: ChartResult, coachSort: androidx.compose.runtime.MutableIntState) {
    item {
        Text(
            "Coaches in order from the engine. Green bars show where each berth is free between ${r.code(r.boardIdx)} and ${r.code(r.destIdx)}.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    val byCoach = r.vacancies.filter { it.toIdx > r.boardIdx && it.fromIdx < r.destIdx }.groupBy { it.cls to it.coach }
    fun fullCount(c: com.livechart.app.data.Coach) = byCoach[c.cls to c.name].orEmpty().count { it.fromIdx <= r.boardIdx && it.toIdx >= r.destIdx }
    val hasPositions = r.composition.coaches.any { it.positionFromEngine > 0 }
    val natural = compareBy<com.livechart.app.data.Coach>({ if (it.cls == r.homeClass) 0 else 1 }, { classRank(it.cls) }).thenBy(CoachOrder) { it.name }
    val coaches = when (coachSort.intValue) {
        1 -> r.composition.coaches.sortedWith(compareByDescending<com.livechart.app.data.Coach> { fullCount(it) }.thenByDescending { byCoach[it.cls to it.name].orEmpty().size }.then(natural))
        2 -> if (hasPositions) r.composition.coaches.sortedBy { it.positionFromEngine } else r.composition.coaches
        else -> r.composition.coaches.sortedWith(natural)
    }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("By class", "Most free", "Train order").forEachIndexed { i, label ->
                androidx.compose.material3.FilterChip(selected = coachSort.intValue == i, onClick = { coachSort.intValue = i }, label = { Text(t(label)) })
            }
        }
    }
    items(coaches, key = { "${it.cls}|${it.name}" }) { c ->
        val seats = byCoach[c.cls to c.name].orEmpty()
        val full = seats.count { it.fromIdx <= r.boardIdx && it.toIdx >= r.destIdx }
        var open by remember { mutableStateOf(false) }
        var layoutOpen by remember { mutableStateOf(false) }
        if (layoutOpen) {
            val rake = coaches.map { RakeCoach(it.name, it.cls) }
            CoachLayoutDialog(
                "${r.composition.trainNo} · ${r.code(r.boardIdx)} → ${r.code(r.destIdx)}",
                rake, coaches.indexOf(c), vacancyMap(r),
            ) { layoutOpen = false }
        }
        OutlinedCard(onClick = { open = !open }, enabled = seats.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            (if (c.positionFromEngine > 0) "#${c.positionFromEngine}  " else "") + "${c.name} · ${c.cls}",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            if (seats.isEmpty()) "No vacancy on your stretch" else "$full full-route · ${seats.size - full} part-route",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (full > 0) VacantGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (seats.isNotEmpty()) Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                }
                AnimatedVisibility(open) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 10.dp)) {
                        seats.groupBy { it.berthNo }.toSortedMap().forEach { (berth, segs) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("$berth ${segs.first().berthCode}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(64.dp))
                                JourneyBar(segs.map { it.fromIdx to it.toIdx }, r.boardIdx, r.destIdx, Modifier.weight(1f))
                            }
                        }
                        Row {
                            Text(r.code(r.boardIdx), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 64.dp).weight(1f))
                            Text(r.code(r.destIdx), style = MaterialTheme.typography.labelSmall)
                        }
                        androidx.compose.material3.TextButton(onClick = { layoutOpen = true }) { Text(t("Berth layout")) }
                    }
                }
            }
        }
    }
}

/** coach -> berth -> free state for the user's stretch. */
private fun vacancyMap(r: ChartResult): Map<String, Map<Int, BerthState>> {
    val out = HashMap<String, HashMap<Int, BerthState>>()
    r.vacancies.filter { it.toIdx > r.boardIdx && it.fromIdx < r.destIdx }.forEach { v ->
        val full = v.fromIdx <= r.boardIdx && v.toIdx >= r.destIdx
        val m = out.getOrPut(v.coach) { HashMap() }
        if (full || m[v.berthNo] != BerthState.FullFree) m[v.berthNo] = if (full) BerthState.FullFree else BerthState.PartFree
    }
    return out
}

// ------------------------------------------------------------------ Charts tab

private fun LazyListScope.chartsTab(vm: AppViewModel, r: ChartResult) {
    item {
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("Which chart"), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = vm.chartChoice == 0, onClick = { vm.selectChart(0) }, label = { Text(t("Latest")) })
                    FilterChip(selected = vm.chartChoice == 1, onClick = { vm.selectChart(1) }, label = { Text(t("Chart 1")) })
                    FilterChip(
                        selected = vm.chartChoice == 2,
                        onClick = { vm.selectChart(2) },
                        enabled = r.composition.chartTwoDate != null,
                        label = { Text(t("Chart 2")) },
                    )
                }
                Text(
                    "Chart 1 is prepared a few hours before departure. Chart 2 is prepared about 30 minutes before, " +
                        "after current-booking and cancellations. Each charting station down the route makes its own chart.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t("Auto-refresh every 5 minutes"), style = MaterialTheme.typography.bodyMedium)
                        Text(t("Works while the app stays open"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = vm.autoRefresh, onCheckedChange = { vm.toggleAutoRefresh() })
                }
            }
        }
    }
    item { SectionTitle(t("Chart history on this phone") + " (${r.history.size})") }
    if (r.history.isEmpty()) {
        item { EmptyNote(t("No saved snapshots yet.")) }
        return
    }
    val idx = r.stations.withIndex().associate { it.value.code to it.index }
    val snaps = r.history.withIndex().reversed()
    items(snaps.toList(), key = { it.value.fetchedAt }) { (i, s) ->
        val prev = r.history.getOrNull(i - 1)
        // Only count segments that matter for this journey.
        fun relevant(key: String): Boolean {
            val p = key.split("|")
            if (p.size < 5) return false
            val f = idx[p[3]] ?: return false
            val t = idx[p[4]] ?: return false
            return t > r.boardIdx && f < r.destIdx
        }
        fun fullFor(key: String): Boolean {
            val p = key.split("|")
            val f = idx[p.getOrNull(3)] ?: return false
            val t = idx[p.getOrNull(4)] ?: return false
            return f <= r.boardIdx && t >= r.destIdx
        }
        val mine = s.segments.filter(::relevant).toSet()
        val (added, removed) = if (prev != null) Planner.diff(prev.segments.filter(::relevant).toSet(), mine) else emptySet<String>() to emptySet()
        var open by remember { mutableStateOf(false) }
        OutlinedCard(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${timeFmt(s.fetchedAt)} · Chart ${s.chartType} @ ${s.remote}" + if (i == r.history.lastIndex) " · latest" else "",
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                    )
                    if (prev != null && (added.isNotEmpty() || removed.isNotEmpty())) Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                }
                Text("${mine.count(::fullFor)} full-route · ${mine.size} berths touching your stretch", style = MaterialTheme.typography.bodySmall)
                if (prev != null) {
                    Text(
                        if (added.isEmpty() && removed.isEmpty()) "No change from previous" else "+${added.size} newly free · −${removed.size} filled",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (added.size >= removed.size) VacantGreen else GapRed,
                    )
                }
                AnimatedVisibility(open) {
                    Column(Modifier.padding(top = 6.dp)) {
                        added.sorted().forEach { Text("+ ${prettySeg(it)}", style = MaterialTheme.typography.bodySmall, color = VacantGreen) }
                        removed.sorted().forEach { Text("− ${prettySeg(it)}", style = MaterialTheme.typography.bodySmall, color = GapRed) }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ helpers

@Composable
private fun SectionTitle(t: String) = Text(t, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

@Composable
private fun EmptyNote(t: String) = Card { Text(t, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium) }

private fun prettySeg(key: String): String {
    val p = key.split("|")
    return if (p.size >= 5) "${p[1]} berth ${p[2]} (${p[0]}) ${p[3]}→${p[4]}" else key
}

private fun timeFmt(ms: Long): String = SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(ms))
