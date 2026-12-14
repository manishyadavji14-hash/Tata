package com.livechart.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.SubdirectoryArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livechart.app.data.BoardTrain
import com.livechart.app.data.NtesStation
import com.livechart.app.data.TimeUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BlueTopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.primary,
            titleContentColor = MaterialTheme.colorScheme.onPrimary,
            navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
            actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        actions = { actions() },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StationBoardScreen(nav: MainViewModel, route: Route.Board) {
    val vm: BoardViewModel = viewModel(key = "board-${route.code}")
    LaunchedEffect(route) { vm.open(route.code, route.name, route.hours, route.toCode?.let { it to (route.toName ?: it) }) }
    val ctx = LocalContext.current
    var pickTo by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var raw by remember { mutableStateOf(false) }
    val recentStations = nav.searches.filter { it.kind == "station" }.map { NtesStation(it.a, it.title) }
    val liveLbl = t("Live station")
    val expLbl = t("Exp")

    Scaffold(topBar = {
        BlueTopBar("${vm.stationName.ifEmpty { route.name }} (${route.code})", { nav.back() }) {
            IconButton(onClick = { nav.open(Route.Map(station = route.code)) }) { Icon(Icons.Default.Map, t("Map")) }
            IconButton(onClick = { vm.load() }) { Icon(Icons.Default.Refresh, t("Refresh")) }
            IconButton(onClick = {
                shareText(ctx, "$liveLbl ${route.code}\n" + vm.visible().take(15).joinToString("\n") {
                    "${it.train.number} ${it.train.name} · $expLbl ${it.sortAt?.let { d -> fmt12(d) } ?: "-"} · PF ${it.train.platform}"
                })
            }) { Icon(Icons.Default.Share, t("Share")) }
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(t("Show raw data")) }, onClick = { menu = false; raw = true })
            }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().clickable { pickTo = true }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.SubdirectoryArrowRight, null, tint = LateRed)
                Spacer(Modifier.size(10.dp))
                val to = vm.toStation
                Text(if (to == null) t("To Station (Optional)") else "${to.second} (${to.first})", modifier = Modifier.weight(1f), color = if (to == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                if (to != null) IconButton(onClick = { vm.setTo(null) }) { Icon(Icons.Default.Close, t("Clear")) }
            }
            HorizontalDivider()
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                BoardFilter.entries.forEachIndexed { i, f ->
                    SegmentedButton(
                        selected = vm.filter == f,
                        onClick = { vm.filter = f },
                        shape = SegmentedButtonDefaults.itemShape(i, BoardFilter.entries.size),
                    ) { Text(t(when (f) { BoardFilter.All -> "All"; BoardFilter.Local -> "Local"; BoardFilter.NonLocal -> "Non Local" })) }
                }
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t("Next"), style = MaterialTheme.typography.labelLarge)
                listOf(2, 4, 8).forEach { h -> FilterChip(selected = vm.hours == h, onClick = { vm.changeHours(h) }, label = { Text("$h ${t("hours")}") }) }
            }
            val list = vm.visible()
            Row(Modifier.fillMaxWidth().background(Color(0xFF222222)).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${list.size} ${t("trains")}", color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                SortHeader(t("SCHEDULED"), vm.sort == BoardSort.Scheduled) { vm.sort = BoardSort.Scheduled }
                SortHeader(t("EXPECTED"), vm.sort == BoardSort.Expected) { vm.sort = BoardSort.Expected }
            }
            if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            vm.error?.let { Text(t(it), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            if (!vm.loading && vm.error == null && list.isEmpty()) Text(t("No trains in this time window."), Modifier.padding(16.dp))
            LazyColumn {
                itemsIndexed(list, key = { i, it -> "${it.train.number}-${it.train.startDate}-$i" }) { _, item ->
                    BoardRow(item) { nav.open(Route.Live(item.train.number, item.train.startDate.ifEmpty { null })) }
                    HorizontalDivider()
                }
            }
        }
    }
    if (pickTo) StationSearchDialog(recentStations, onPick = { pickTo = false; vm.setTo(it.code to it.name) }, onDismiss = { pickTo = false })
    if (raw) RawDialog(Ntes.client.lastRaw) { raw = false }
}

private fun fmt12(d: java.time.LocalDateTime): String =
    d.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH))

private fun String.titleCase(): String =
    if (any { it.isLowerCase() }) this else lowercase().split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

@Composable
private fun SortHeader(label: String, active: Boolean, onClick: () -> Unit) {
    Row(Modifier.width(84.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = if (active) Color.White else Color(0xFF9E9E9E), style = MaterialTheme.typography.labelSmall, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
        if (active) Text(" ▲", color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun BoardRow(item: com.livechart.app.data.BoardItem, onClick: () -> Unit) {
    val tr = item.train
    val hi = LocalHindi.current
    val delay = item.delayMin
    val today = TimeUtil.nowIst().toLocalDate()
    fun dayTag(d: java.time.LocalDateTime?): String = when (d?.toLocalDate()) {
        null, today -> ""
        today.plusDays(1) -> " +1"
        today.minusDays(1) -> " -1"
        else -> ""
    }
    val gone = item.state == com.livechart.app.data.BoardState.Departed
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .background(if (item.state == com.livechart.app.data.BoardState.AtPlatform) VacantGreen.copy(alpha = 0.08f) else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CodeBadge(tr.number)
            Spacer(Modifier.weight(1f))
            Text(item.scheduledAt?.let { fmt12(it) + dayTag(it) } ?: "-", fontWeight = FontWeight.Bold, modifier = Modifier.width(84.dp),
                color = if (gone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
            Text(
                item.expectedAt?.let { fmt12(it) + dayTag(it) } ?: "-", fontWeight = FontWeight.Bold,
                color = when { delay == null -> MaterialTheme.colorScheme.onSurface; delay > 0 -> LateRed; else -> VacantGreen },
                modifier = Modifier.width(84.dp),
            )
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (hi && tr.nameHi.length > 2) tr.nameHi else tr.name.titleCase(), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 2,
                color = if (gone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
            when {
                delay == null -> {}
                delay > 0 -> Text(TimeUtil.delayText(delay), color = LateRed, style = MaterialTheme.typography.labelMedium)
                delay < 0 -> Text("${-delay} ${t("mins early")}", color = VacantGreen, style = MaterialTheme.typography.labelMedium)
                else -> Text(t("On time"), color = VacantGreen, style = MaterialTheme.typography.labelMedium)
            }
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(VacantGreen, CircleShape)); Spacer(Modifier.size(8.dp))
                    Text(tr.sourceName.ifEmpty { tr.source }.titleCase(), style = MaterialTheme.typography.bodyMedium)
                }
                Box(Modifier.padding(start = 3.dp).width(2.dp).height(12.dp).background(Color.Gray))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(LateRed, CircleShape)); Spacer(Modifier.size(8.dp))
                    Text(tr.destinationName.ifEmpty { tr.destination }.titleCase(), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                if (tr.platform.isNotEmpty() && tr.platform != "0") Text("${t("Platform")} ${tr.platform}")
                val (label, color) = when {
                    item.state == com.livechart.app.data.BoardState.Cancelled -> t("CANCELLED") to LateRed
                    tr.diverted -> t("DIVERTED") to Color(0xFFE0A100)
                    item.state == com.livechart.app.data.BoardState.Departed -> t("DEPARTED") to LateRed
                    item.state == com.livechart.app.data.BoardState.AtPlatform -> t("AT PLATFORM") to VacantGreen
                    item.startsHere -> t("STARTS HERE") to Color(0xFF1565C0)
                    item.endsHere -> t("ENDS HERE") to Color(0xFF6A1B9A)
                    else -> "" to Color.Transparent
                }
                if (label.isNotEmpty()) {
                    Surface(color = color, shape = RoundedCornerShape(3.dp), modifier = Modifier.padding(top = 4.dp)) {
                        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ trains between

@Composable
fun TrainsBetweenScreen(nav: MainViewModel, chart: AppViewModel, route: Route.Between) {
    val vm: BetweenViewModel = viewModel(key = "between-${route.from}-${route.to}")
    LaunchedEffect(route) { vm.open(route.from, route.to) }
    var picked by remember { mutableStateOf<com.livechart.app.data.BetweenTrain?>(null) }
    Scaffold(topBar = { BlueTopBar("${route.from} → ${route.to}", { nav.back() }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text("${route.fromName.toTitleCase()} → ${route.toName.toTitleCase()}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val today = java.time.LocalDate.now()
                    listOf(t("Today") to today, t("Tomorrow") to today.plusDays(1), t("Day after") to today.plusDays(2)).forEach { (l, d) ->
                        FilterChip(selected = vm.date == d, onClick = { vm.date = d }, label = { Text(l) })
                    }
                }
                Button(
                    onClick = { nav.open(Route.SeatsAll(route.from, route.fromName, route.to, route.toName, autoCheck = true, date = vm.date.toString())) },
                    modifier = Modifier.fillMaxWidth().height(46.dp), colors = ButtonDefaults.buttonColors(containerColor = FreeTint),
                ) { Text(t("Find vacant seats on these trains")) }
            }
            if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            vm.error?.let { Text(t(it), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            val sorted = vm.trains.sortedBy { if (vm.runs(it) == false) 1 else 0 }
            if (vm.trains.isNotEmpty()) Text("${vm.trains.count { vm.runs(it) != false }} ${t("of")} ${vm.trains.size} ${t("trains run on this day")}", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelLarge)
            LazyColumn {
                itemsIndexed(sorted, key = { i, it -> "${it.number}-$i" }) { _, tr ->
                    val runs = vm.runs(tr)
                    val off = runs == false
                    val w = if (!off) vm.window(tr) else null
                    Column(Modifier.fillMaxWidth().clickable { picked = tr }.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CodeBadge(tr.number)
                            Spacer(Modifier.size(10.dp))
                            Text(tr.name.toTitleCase(), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (off) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface)
                            if (off) Surface(color = BookedTint.copy(alpha = 0.12f), shape = RoundedCornerShape(8.dp)) { Text(t("Not on this day"), Modifier.padding(horizontal = 8.dp, vertical = 2.dp), color = BookedTint, style = MaterialTheme.typography.labelSmall) }
                        }
                        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text(TimeUtil.hhmmTo12h(tr.dep), fontWeight = FontWeight.Bold)
                                Text(tr.from.ifEmpty { route.from }, style = MaterialTheme.typography.bodySmall)
                            }
                            Text("  ——  ${tr.duration}  ——  ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(TimeUtil.hhmmTo12h(tr.arr), fontWeight = FontWeight.Bold)
                                Text(tr.to.ifEmpty { route.to }, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        val sc = vm.schedules[tr.number]
                        val extra = listOf(sc?.runsText()?.let { "${t("Runs")} $it" } ?: tr.days, tr.type, tr.classes).filter { it.isNotBlank() }.joinToString(" · ")
                        if (extra.isNotEmpty()) Text(extra, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                        w?.let {
                            Text(t(it.label()), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                                color = when (it.state) { com.livechart.app.data.ChartWindow.State.Ready -> VacantGreen; com.livechart.app.data.ChartWindow.State.NotYet -> Color(0xFFE0A100); com.livechart.app.data.ChartWindow.State.Departed -> LateRed; else -> MaterialTheme.colorScheme.onSurfaceVariant })
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    picked?.let { tr ->
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text("${tr.number} ${tr.name}") },
            text = {
                Column {
                    TextButton(onClick = { picked = null; nav.open(Route.Live(tr.number)) }) { Text(t("Live status")) }
                    TextButton(onClick = {
                        picked = null
                        chart.prefill(tr.number, tr.from.ifEmpty { route.from }, tr.to.ifEmpty { route.to }, vm.date, null, autoSearch = true)
                        nav.goTab(Tab.Seats)
                    }) { Text(t("Find vacant seats")) }
                }
            },
            confirmButton = { TextButton(onClick = { picked = null }) { Text(t("Close")) } },
        )
    }
}
