package com.livechart.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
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
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livechart.app.data.LiveStatus
import com.livechart.app.data.LiveStop
import com.livechart.app.data.NtesClient
import com.livechart.app.data.RecentSearch
import com.livechart.app.data.StationAlarm
import com.livechart.app.data.TimeUtil
import java.time.LocalDate

val LateRed = Color(0xFFD32F2F)

fun shareText(ctx: Context, text: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(i, null))
}

fun openDirections(ctx: Context, stationName: String) {
    val uri = Uri.parse("geo:0,0?q=" + Uri.encode("$stationName railway station"))
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
}

// ------------------------------------------------------------------ Live tab

@Composable
fun LiveTab(nav: MainViewModel) {
    var pick by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(t("Live train status"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Card(onClick = { pick = true }) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null)
                Spacer(Modifier.size(10.dp))
                Text(t("Train No. / Train Name"))
            }
        }
        if (nav.alarms.isNotEmpty()) {
            Text(t("Station alarms"), style = MaterialTheme.typography.titleMedium)
            nav.alarms.forEach { a ->
                Card(onClick = { nav.open(Route.Live(a.trainNo, a.startDate)) }) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Alarm, null, tint = if (a.fired) MaterialTheme.colorScheme.outline else LateRed)
                        Spacer(Modifier.size(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${a.trainNo} → ${a.stationName}", fontWeight = FontWeight.SemiBold)
                            Text(
                                if (a.fired) t("Alarm done") else "${a.minutesBefore} ${t("min before arrival")} · ${a.startDate}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        IconButton(onClick = { nav.removeAlarm(a) }) { Icon(Icons.Default.Close, t("Remove")) }
                    }
                }
            }
        }
        val recent = nav.searches.filter { it.kind == "train" }
        if (recent.isNotEmpty()) {
            Text(t("Recent trains"), style = MaterialTheme.typography.titleMedium)
            recent.forEach { r ->
                Card(onClick = { nav.open(Route.Live(r.a)) }) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        CodeBadge(r.a)
                        Spacer(Modifier.size(10.dp))
                        Column {
                            Text(r.title, fontWeight = FontWeight.SemiBold)
                            if (r.subtitle.isNotEmpty()) Text(r.subtitle, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
    if (pick) TrainSearchDialog(nav.searches, onPick = { tr ->
        pick = false
        nav.addSearch(RecentSearch("train", tr.name, if (tr.src.isNotEmpty()) "${tr.src} - ${tr.dst}" else "", tr.number, ""))
        nav.open(Route.Live(tr.number))
    }, onDismiss = { pick = false })
}

// ------------------------------------------------------------------ Live status screen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveStatusScreen(nav: MainViewModel, chart: AppViewModel, route: Route.Live) {
    val vm: LiveViewModel = viewModel(key = "live-${route.trainNo}")
    LaunchedEffect(route) { vm.open(route.trainNo, route.startDate) }
    val ctx = LocalContext.current
    val s = vm.status
    var dateMenu by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showRaw by remember { mutableStateOf(false) }
    var coachFor by remember { mutableStateOf<LiveStop?>(null) }
    var stopAction by remember { mutableStateOf<LiveStop?>(null) }
    var alarmPick by remember { mutableStateOf(false) }
    val hi = LocalHindi.current

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
                title = {
                    val name = if (hi && (s?.trainNameHi?.length ?: 0) > 2) s!!.trainNameHi else vm.trainName
                    Text("${route.trainNo} - $name", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                },
                actions = {
                    IconButton(onClick = { vm.refresh() }) { Icon(Icons.Default.Refresh, t("Refresh")) }
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(t("Find vacant seats")) }, onClick = {
                            menu = false
                            chart.prefill(route.trainNo, null, null, null, null, autoSearch = false)
                            nav.goTab(Tab.Seats)
                        })
                        DropdownMenuItem(text = { Text(t("Show raw data")) }, onClick = { menu = false; showRaw = true })
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            // Action chips
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primary).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box {
                    ChipOnBlue(dateLabel(vm.startDate)) { dateMenu = true }
                    DropdownMenu(expanded = dateMenu, onDismissRequest = { dateMenu = false }) {
                        vm.instances.forEach { inst ->
                            DropdownMenuItem(
                                text = { Column { Text(dateLabel(inst.startDate)); Text(inst.position, style = MaterialTheme.typography.bodySmall, maxLines = 2) } },
                                onClick = { dateMenu = false; vm.selectDate(inst.startDate) },
                            )
                        }
                        if (vm.instances.isEmpty()) {
                            listOf(0L, 1L, 2L).forEach { d ->
                                val ds = NtesClient.date(LocalDate.now().minusDays(d))
                                DropdownMenuItem(text = { Text(dateLabel(ds)) }, onClick = { dateMenu = false; vm.selectDate(ds) })
                            }
                        }
                    }
                }
                ChipOnBlue(t("Alarm"), Icons.Default.Alarm) { alarmPick = true }
                ChipOnBlue(t("Coach"), Icons.Default.ViewWeek) { coachFor = s?.stops?.firstOrNull { it.coachPosition.isNotEmpty() } }
                ChipOnBlue(t("Share"), Icons.Default.Share) {
                    shareText(ctx, "${route.trainNo} ${vm.trainName}\n${s?.position ?: ""}\n${s?.lastUpdate ?: ""}\n— Livechart")
                }
            }
            if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            vm.error?.let { Text(t(it), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            if (s != null) LiveTimeline(s, onStop = { stopAction = it })
        }
    }

    if (showRaw) RawDialog(vm.raw()) { showRaw = false }
    coachFor?.let { CoachDialog(it) { coachFor = null } }
    stopAction?.let { stop ->
        AlertDialog(
            onDismissRequest = { stopAction = null },
            title = { Text("${stop.name} (${stop.code})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { stopAction = null; setAlarm(nav, vm, s, stop) }) { Icon(Icons.Default.Alarm, null); Spacer(Modifier.size(8.dp)); Text(t("Wake me before this station")) }
                    TextButton(onClick = { stopAction = null; nav.open(Route.Board(stop.code, stop.name)) }) { Icon(Icons.Default.Train, null); Spacer(Modifier.size(8.dp)); Text(t("Live station")) }
                    TextButton(onClick = { stopAction = null; openDirections(ctx, stop.name) }) { Icon(Icons.Default.Directions, null); Spacer(Modifier.size(8.dp)); Text(t("Get directions")) }
                    if (stop.coachPosition.isNotEmpty()) TextButton(onClick = { stopAction = null; coachFor = stop }) { Icon(Icons.Default.ViewWeek, null); Spacer(Modifier.size(8.dp)); Text(t("Coach position here")) }
                }
            },
            confirmButton = { TextButton(onClick = { stopAction = null }) { Text(t("Close")) } },
        )
    }
    if (alarmPick && s != null) {
        AlertDialog(
            onDismissRequest = { alarmPick = false },
            title = { Text(t("Wake me before")) },
            text = {
                LazyColumn(Modifier.height(380.dp)) {
                    items(s.stops.filter { it.sr > s.lastStationSr }) { st ->
                        Text(
                            "${st.code}  ${st.name}",
                            Modifier.fillMaxWidth().clickable { alarmPick = false; setAlarm(nav, vm, s, st) }.padding(vertical = 10.dp),
                        )
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = { TextButton(onClick = { alarmPick = false }) { Text(t("Close")) } },
        )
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
        else -> ntesDate
    }
}

@Composable
private fun ChipOnBlue(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = Color.White) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(6.dp))
            }
            Text(text, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun LiveTimeline(s: LiveStatus, onStop: (LiveStop) -> Unit) {
    val hi = LocalHindi.current
    val listState = rememberLazyListState()
    val currentIdx = s.stops.indexOfFirst { it.sr == s.lastStationSr }.coerceAtLeast(0)
    LaunchedEffect(s.lastStationSr) { if (currentIdx > 2) listState.scrollToItem(currentIdx) }
    Column {
        Card(Modifier.fillMaxWidth().padding(10.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text(s.position.ifEmpty { s.lastUpdate }, fontWeight = FontWeight.SemiBold)
                if (s.lastUpdate.isNotEmpty() && s.lastUpdate != s.position) Text(s.lastUpdate, style = MaterialTheme.typography.bodySmall)
                val late = s.delayMin.toIntOrNull()
                if (late != null) Text(TimeUtil.delayText(late), color = if (late > 0) LateRed else VacantGreen, style = MaterialTheme.typography.bodySmall)
                if (s.totalKm > 0) {
                    Spacer(Modifier.height(6.dp))
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { (s.coveredKm.toFloat() / s.totalKm).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("${s.coveredKm} / ${s.totalKm} km", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(Color(0xFF222222)).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(t("Arrival"), color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(70.dp))
            Text(t("Station"), color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f).padding(start = 30.dp))
            Text(t("Departure"), color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
        LazyColumn(state = listState) {
            itemsIndexed(s.stops, key = { i, st -> "${st.sr}-$i" }) { i, st ->
                val passed = st.sr < s.lastStationSr || (st.sr == s.lastStationSr && st.departed)
                val current = st.sr == s.lastStationSr
                val halt = st.sta != st.std || st.sta.equals("Source", true) || st.std.equals("Destination", true)
                val bg = if (!halt) Color(0x22607D8B) else Color.Transparent
                Row(Modifier.fillMaxWidth().background(bg).clickable { onStop(st) }.padding(horizontal = 12.dp)) {
                    // Arrival times
                    Column(Modifier.width(70.dp).padding(vertical = 10.dp)) {
                        TimePair(st.sta, st.eta, st.delayArr)
                    }
                    // Line + dot
                    Box(Modifier.width(30.dp).height(if (halt) 72.dp else 52.dp), contentAlignment = Alignment.TopCenter) {
                        Box(Modifier.width(6.dp).fillMaxHeight().background(if (passed) Color(0xFF90CAF9) else Color(0xFFE0E0E0)))
                        if (current) {
                            Box(Modifier.padding(top = 6.dp).size(26.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Train, null, tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        } else {
                            Box(Modifier.padding(top = 12.dp).size(12.dp).background(if (passed) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape))
                        }
                    }
                    Column(Modifier.weight(1f).padding(vertical = 10.dp, horizontal = 4.dp)) {
                        Text(if (hi && st.nameHi.length > 1) st.nameHi else st.name, fontWeight = if (halt) FontWeight.SemiBold else FontWeight.Normal)
                        Text(
                            "${st.distanceKm} km" + if (st.platform.isNotEmpty() && st.platform != "0") "  ·  ${t("Platform")} ${st.platform}" else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.End) {
                        TimePair(st.std, st.etd, st.delayDep)
                    }
                }
                if (i < s.stops.lastIndex) HorizontalDivider(color = Color(0x11000000))
            }
        }
    }
}

@Composable
private fun TimePair(scheduled: String, expected: String, delay: String) {
    val sch = TimeUtil.hhmm(scheduled)
    val exp = TimeUtil.hhmm(expected)
    val late = (TimeUtil.delayMinutes(delay) ?: 0) > 0
    Text(if (sch.contains(":")) TimeUtil.hhmmTo12h(sch) else t(sch.ifEmpty { "--" }), style = MaterialTheme.typography.bodySmall)
    Text(
        if (exp.contains(":")) TimeUtil.hhmmTo12h(exp) else "---",
        style = MaterialTheme.typography.bodySmall,
        color = if (late) LateRed else VacantGreen,
        fontWeight = FontWeight.SemiBold,
    )
}

// ------------------------------------------------------------------ coach position

private fun coachColor(cls: String): Color = when {
    cls.startsWith("ENG") || cls == "L" -> Color(0xFF455A64)
    cls.contains("SLR") || cls.contains("LPR") || cls.contains("EOG") || cls.contains("PC") -> Color(0xFF795548)
    cls.contains("GEN") || cls == "GS" || cls == "UR" || cls == "2S" -> Color(0xFFEF6C00)
    cls == "SL" -> Color(0xFF1565C0)
    cls == "3A" || cls == "3E" -> Color(0xFF6A1B9A)
    cls == "2A" -> Color(0xFF2E7D32)
    cls == "1A" || cls == "FC" -> Color(0xFFC62828)
    cls == "CC" || cls == "EC" -> Color(0xFF00838F)
    else -> Color(0xFF616161)
}

@Composable
fun CoachDialog(stop: LiveStop, onDismiss: () -> Unit) {
    val coaches = stop.coachPosition.split("-").filter { it.isNotBlank() }
    val classes = stop.coachClasses.split("-")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${t("Coach position at")} ${stop.code}") },
        text = {
            Column {
                Text(t("Engine is on the left. Scroll sideways."), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    coaches.forEachIndexed { i, c ->
                        val cls = classes.getOrElse(i) { c }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.size(width = 52.dp, height = 40.dp).background(coachColor(cls), RoundedCornerShape(6.dp)),
                                contentAlignment = Alignment.Center,
                            ) { Text(c, color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold) }
                            Text("${i}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                if (coaches.isEmpty()) Text(t("Coach position not available."))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("Close")) } },
    )
}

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
