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
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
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
            IconButton(onClick = { vm.load() }) { Icon(Icons.Default.Refresh, t("Refresh")) }
            IconButton(onClick = {
                shareText(ctx, "$liveLbl ${route.code}\n" + vm.visible().take(15).joinToString("\n") {
                    "${it.number} ${it.name} · $expLbl ${TimeUtil.hhmm(BoardViewModel.expected(it))} · PF ${it.platform}"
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
            Row(Modifier.fillMaxWidth().background(Color(0xFF222222)).padding(horizontal = 16.dp, vertical = 8.dp)) {
                Spacer(Modifier.weight(1f))
                Text(t("SCHEDULED"), color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(80.dp))
                Text(t("EXPECTED"), color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(80.dp))
            }
            if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            vm.error?.let { Text(t(it), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            val list = vm.visible()
            if (!vm.loading && vm.error == null && list.isEmpty()) Text(t("No trains in this time window."), Modifier.padding(16.dp))
            LazyColumn {
                itemsIndexed(list, key = { i, it -> "${it.number}-${it.startDate}-$i" }) { _, tr ->
                    BoardRow(tr) { nav.open(Route.Live(tr.number, tr.startDate.ifEmpty { null })) }
                    HorizontalDivider()
                }
            }
        }
    }
    if (pickTo) StationSearchDialog(recentStations, onPick = { pickTo = false; vm.setTo(it.code to it.name) }, onDismiss = { pickTo = false })
    if (raw) RawDialog(Ntes.client.lastRaw) { raw = false }
}

@Composable
private fun BoardRow(tr: BoardTrain, onClick: () -> Unit) {
    val hi = LocalHindi.current
    val delay = BoardViewModel.delay(tr)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CodeBadge(tr.number)
            Spacer(Modifier.weight(1f))
            Text(TimeUtil.hhmmTo12h(BoardViewModel.scheduled(tr)), fontWeight = FontWeight.Bold, modifier = Modifier.width(80.dp))
            Text(
                TimeUtil.hhmmTo12h(BoardViewModel.expected(tr)), fontWeight = FontWeight.Bold,
                color = if ((delay ?: 0) > 0) LateRed else VacantGreen, modifier = Modifier.width(80.dp),
            )
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (hi && tr.nameHi.length > 2) tr.nameHi else tr.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 2)
            if (delay != null && delay > 0) Text(TimeUtil.delayText(delay), color = LateRed, style = MaterialTheme.typography.labelMedium)
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(VacantGreen, CircleShape)); Spacer(Modifier.size(8.dp))
                    Text(tr.sourceName.ifEmpty { tr.source }, style = MaterialTheme.typography.bodyMedium)
                }
                Box(Modifier.padding(start = 3.dp).width(2.dp).height(12.dp).background(Color.Gray))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(LateRed, CircleShape)); Spacer(Modifier.size(8.dp))
                    Text(tr.destinationName.ifEmpty { tr.destination }, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                if (tr.platform.isNotEmpty() && tr.platform != "0") Text("${t("Platform")} ${tr.platform}")
                val (label, color) = when {
                    tr.cancelled -> t("CANCELLED") to LateRed
                    tr.diverted -> t("DIVERTED") to Color(0xFFE0A100)
                    tr.departed -> t("DEPARTED") to LateRed
                    tr.arrived -> t("ARRIVED") to VacantGreen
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
            Text("${route.fromName} → ${route.toName}", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            vm.error?.let { Text(t(it), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            if (vm.trains.isNotEmpty()) Text("${vm.trains.size} ${t("trains")}", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelLarge)
            LazyColumn {
                itemsIndexed(vm.trains, key = { i, it -> "${it.number}-$i" }) { _, tr ->
                    Column(Modifier.fillMaxWidth().clickable { picked = tr }.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CodeBadge(tr.number)
                            Spacer(Modifier.size(10.dp))
                            Text(tr.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        val extra = listOf(tr.days, tr.type, tr.classes).filter { it.isNotBlank() }.joinToString(" · ")
                        if (extra.isNotEmpty()) Text(extra, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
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
                        chart.prefill(tr.number, tr.from.ifEmpty { route.from }, tr.to.ifEmpty { route.to }, null, null, autoSearch = false)
                        nav.goTab(Tab.Seats)
                    }) { Text(t("Find vacant seats")) }
                }
            },
            confirmButton = { TextButton(onClick = { picked = null }) { Text(t("Close")) } },
        )
    }
}
