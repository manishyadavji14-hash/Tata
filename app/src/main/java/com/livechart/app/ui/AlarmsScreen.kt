package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livechart.app.data.LiveStop
import com.livechart.app.data.LivePosition
import com.livechart.app.data.NtesClient
import com.livechart.app.data.StationAlarm
import com.livechart.app.data.TimeUtil
import com.livechart.app.data.TrainInstance
import com.livechart.app.work.AlarmService
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

/** Loads a train's runs and stops for the alarm form. */
class AlarmFormViewModel : ViewModel() {
    var trainNo by mutableStateOf("")
        private set
    var trainName by mutableStateOf("")
        private set
    var instances by mutableStateOf<List<TrainInstance>>(emptyList())
        private set
    var startDate by mutableStateOf("")
        private set
    var stops by mutableStateOf<List<LiveStop>>(emptyList())
        private set
    var passedIdx by mutableIntStateOf(-1)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun load(no: String, name: String, date: String?) {
        if (no == trainNo && (date == null || date == startDate) && stops.isNotEmpty()) return
        trainNo = no; trainName = name; stops = emptyList(); error = null
        viewModelScope.launch {
            loading = true
            try {
                val (n, list) = Ntes.client.instances(no)
                if (n.isNotBlank()) trainName = n
                instances = list
                startDate = date ?: list.firstOrNull { it.status == 1 }?.startDate ?: list.firstOrNull { it.status == 0 }?.startDate
                    ?: list.firstOrNull()?.startDate ?: NtesClient.date(LocalDate.now())
                loadStops()
            } catch (e: Exception) { e.rethrowIfCancelled();
                error = e.message
            } finally {
                loading = false
            }
        }
    }

    fun selectDate(d: String) {
        startDate = d
        viewModelScope.launch { loading = true; try { loadStops() } finally { loading = false } }
    }

    private suspend fun loadStops() {
        try {
            val s = Ntes.client.liveStatus(trainNo, startDate)
            stops = s.stops
            passedIdx = LivePosition.estimate(s).position?.takeIf { !it.notStarted }?.anchorIdx ?: -1
            error = null
        } catch (e: Exception) { e.rethrowIfCancelled();
            stops = emptyList()
            error = e.message
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmsScreen(nav: MainViewModel, chart: AppViewModel) {
    val ctx = LocalContext.current
    val form: AlarmFormViewModel = viewModel()
    val draft = nav.alarmDraft
    var editingId by remember { mutableStateOf<Long?>(null) }
    var station by remember { mutableStateOf<LiveStop?>(null) }
    var mode by remember { mutableStateOf("time") }
    var minutes by remember { mutableFloatStateOf(15f) }
    var km by remember { mutableFloatStateOf(5f) }
    var gentle by remember { mutableStateOf(false) }
    var pickTrain by remember { mutableStateOf(false) }
    var pickStation by remember { mutableStateOf(false) }
    var confirmGps by remember { mutableStateOf(false) }
    var dateMenu by remember { mutableStateOf(false) }
    val locate = rememberLocationEnabler()
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    LaunchedEffect(draft) {
        draft ?: return@LaunchedEffect
        form.load(draft.trainNo, draft.trainName, draft.startDate.ifEmpty { null })
        mode = draft.mode; minutes = draft.minutesBefore.toFloat(); km = draft.kmBefore.toFloat(); gentle = draft.gentle
        editingId = if (draft.station.isNotEmpty() && nav.alarms.any { it.id == draft.id }) draft.id else null
        nav.alarmDraft = draft.copy(trainNo = draft.trainNo) // keep for station match below
    }
    LaunchedEffect(form.stops, draft) {
        val code = draft?.station.orEmpty()
        if (code.isNotEmpty()) station = form.stops.firstOrNull { it.code == code } ?: station
    }

    fun save() {
        val st = station ?: return
        if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        nav.setAlarm(
            StationAlarm(
                trainNo = form.trainNo, trainName = form.trainName, startDate = form.startDate,
                station = st.code, stationName = st.name.toTitleCase(), minutesBefore = minutes.toInt(),
                mode = mode, kmBefore = km.toInt(), id = editingId ?: System.currentTimeMillis(), gentle = gentle,
            )
        )
        editingId = null; station = null; nav.alarmDraft = null
    }

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { nav.alarmDraft = null; nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
            title = { Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.NotificationsActive, null); Spacer(Modifier.width(10.dp)); Text(t("Alarms & alerts"), fontWeight = FontWeight.Bold) } },
        )
    }) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
            contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SectionCard {
                    SectionHeader(if (editingId != null) t("Edit station alarm") else t("New station alarm"), t("We wake you before your station, even if the phone is locked."))
                    Spacer(Modifier.height(12.dp))
                    // Train
                    FormRow(Icons.Default.Train, t("Train")) {
                        Surface(onClick = { pickTrain = true }, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (form.trainNo.isNotEmpty()) { CodeBadge(form.trainNo); Spacer(Modifier.width(10.dp)); Text(form.trainName.toTitleCase(), Modifier.weight(1f)) }
                                else Text(t("Choose train"), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                Icon(Icons.Default.Search, null)
                            }
                        }
                    }
                    if (form.trainNo.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        FormRow(Icons.Default.CalendarMonth, t("Run")) {
                            Box {
                                OutlinedButton(onClick = { dateMenu = true }) {
                                    val inst = form.instances.firstOrNull { it.startDate == form.startDate }
                                    Text((if (inst?.status == 1) t("Running now") + " · " else "") + t("Started") + " " + form.startDate)
                                    Icon(Icons.Default.ArrowDropDown, null)
                                }
                                DropdownMenu(expanded = dateMenu, onDismissRequest = { dateMenu = false }) {
                                    form.instances.forEach { i ->
                                        DropdownMenuItem(text = { Column { Text(t("Started") + " " + i.startDate); Text(i.position, style = MaterialTheme.typography.bodySmall, maxLines = 1) } },
                                            onClick = { dateMenu = false; station = null; form.selectDate(i.startDate) })
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    // Where
                    FormRow(Icons.Default.Place, t("Where")) {
                        Surface(
                            onClick = { if (form.stops.isNotEmpty()) pickStation = true }, enabled = form.trainNo.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                val st = station
                                if (st != null) {
                                    CodeBadge(st.code, 48); Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(st.name.toTitleCase(), fontWeight = FontWeight.SemiBold)
                                        Text("${t("Scheduled arrival")} ${TimeUtil.hhmmTo12h(st.sta)}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    IconButton(onClick = { station = null }) { Icon(Icons.Default.Cancel, t("Clear")) }
                                } else {
                                    Text(if (form.loading) t("Loading stations…") else t("Alarm station"), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                    if (form.loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.ArrowDropDown, null)
                                }
                            }
                        }
                    }
                    form.error?.let { Text(t(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Spacer(Modifier.height(12.dp))
                    // How
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(selected = mode == "time", onClick = { mode = "time" }, shape = SegmentedButtonDefaults.itemShape(0, 3), icon = { Icon(Icons.Default.Schedule, null, Modifier.size(16.dp)) }) { Text(t("By time")) }
                        // No halt before the train's first station: "Prev. halt" makes no sense there.
                        val hasPrev = station == null || form.stops.indexOfFirst { it.code == station?.code } > 0
                        LaunchedEffect(hasPrev) { if (!hasPrev && mode == "prev") mode = "time" }
                        SegmentedButton(selected = mode == "prev", onClick = { mode = "prev" }, enabled = hasPrev, shape = SegmentedButtonDefaults.itemShape(1, 3), icon = { Icon(Icons.Default.Train, null, Modifier.size(16.dp)) }) { Text(t("Prev. halt"), maxLines = 1) }
                        SegmentedButton(selected = mode == "gps", onClick = { mode = "gps" }, shape = SegmentedButtonDefaults.itemShape(2, 3), icon = { Icon(Icons.Default.MyLocation, null, Modifier.size(16.dp)) }) { Text(t("By GPS")) }
                    }
                    Text(
                        when (mode) {
                            "time" -> t("Uses NTES expected arrival. Works anywhere, even if you are not on the train.")
                            "prev" -> t("Rings when the train leaves the halt before your station. Best when trains wait at outer signals or make up time. The time check stays on as a backup.")
                            else -> t("Uses your phone's location. Works only if you are inside the train. Most accurate.")
                        },
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    // When
                    FormRow(Icons.Default.Alarm, t("When")) {
                        Column {
                            if (mode == "prev") {
                                val prev = station?.let { st -> form.stops.getOrNull(form.stops.indexOfFirst { it.code == st.code } - 1) }
                                Text(prev?.let { t("When it leaves {0}").withArgs("${it.name.toTitleCase()} (${it.code})") } ?: t("When it leaves the halt before your station"),
                                    fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                                Text(t("Backup: {0} minutes before").withArgs("${minutes.toInt()}"), style = MaterialTheme.typography.labelMedium)
                                Slider(value = minutes, onValueChange = { minutes = it }, valueRange = 5f..60f, steps = 10)
                            } else if (mode == "time") {
                                Text("${minutes.toInt()} ${t("minutes before")}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                                Slider(value = minutes, onValueChange = { minutes = it }, valueRange = 5f..60f, steps = 10)
                            } else {
                                Text("${km.toInt()} km ${t("before the station")}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                                Slider(value = km, onValueChange = { km = it }, valueRange = 1f..30f, steps = 28)
                            }
                        }
                    }
                    // Silent wake-up for sleeper and AC coaches.
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(t("Silent wake-up"), fontWeight = FontWeight.SemiBold)
                            Text(t("Vibrates and slowly brightens the screen, so the coach is not woken. A soft sound follows if you do not stop it within a minute."),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = gentle, onCheckedChange = { gentle = it })
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { if (mode == "gps") confirmGps = true else save() },
                        enabled = station != null,
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B873F), contentColor = androidx.compose.ui.graphics.Color.White),
                    ) { Icon(Icons.Default.AlarmAdd, null); Spacer(Modifier.width(8.dp)); Text(if (editingId != null) t("Update alarm") else t("Set destination alarm")) }
                }
            }

            // Upcoming and past alarms
            val upcoming = nav.alarms.filter { it.active }
            val done = nav.alarms.filterNot { it.active }
            item { Text(t("Upcoming alarms"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            if (upcoming.isEmpty()) item { SectionCard { Text(t("No upcoming alarms. Set one above or from a train's live status.")) } }
            items(upcoming, key = { "a" + it.id }) { a ->
                AlarmCard(a, nav,
                    onEdit = { nav.alarmDraft = a; station = null },
                )
            }
            if (done.isNotEmpty()) {
                item { Text(t("Finished or turned off"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(done, key = { "d" + it.id }) { a -> AlarmCard(a, nav, onEdit = { nav.alarmDraft = a; station = null }) }
            }

            // Chart alerts
            item {
                SectionCard {
                    SectionHeader(t("Chart alerts"), t("Get a notification when the reservation chart is ready."))
                    Spacer(Modifier.height(6.dp))
                    if (nav.journeys.isEmpty()) Text(t("Search vacant seats for a train first; it appears here."), style = MaterialTheme.typography.bodySmall)
                    nav.journeys.take(8).forEach { j ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${j.trainNo} ${j.from} → ${j.to}", fontWeight = FontWeight.SemiBold)
                                Text("${j.date} · ${t("dep")} ${j.departure}" + if (j.alerted) " · " + t("chart ready, notified") else "", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = j.alert, onCheckedChange = { nav.toggleAlert(j) })
                        }
                    }
                }
            }

            // Phone settings that make alarms reliable
            item { FullScreenPrompt() }
            item { AlarmHealth() }
        }
    }

    if (pickTrain) TrainSearchDialog(nav.searches, chart.trainList, onPick = { tr ->
        pickTrain = false; station = null; editingId = null
        form.load(tr.number, tr.name, null)
    }, onDismiss = { pickTrain = false })

    if (pickStation) StopPickerDialog(form.stops, form.passedIdx, onPick = { station = it; pickStation = false }) { pickStation = false }

    if (confirmGps) {
        AlertDialog(
            onDismissRequest = { confirmGps = false },
            icon = { Icon(Icons.Default.Warning, null) },
            title = { Text(t("Warning")) },
            text = { Text(t("GPS alarm works only if you are inside the train. Keep location on. The NTES time check also stays active as a backup.")) },
            dismissButton = { TextButton(onClick = { confirmGps = false }) { Text(t("Cancel")) } },
            confirmButton = {
                TextButton(onClick = {
                    confirmGps = false
                    locate.request { ok -> if (ok) save() else { mode = "time"; save() } }
                }) { Text(t("Set destination alarm")) }
            },
        )
    }
}

@Composable
private fun FormRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, content: @Composable () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
private fun AlarmCard(a: StationAlarm, nav: MainViewModel, onEdit: () -> Unit) {
    var confirmDelete by remember { mutableStateOf(false) }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Train, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            CodeBadge(a.trainNo)
            Spacer(Modifier.width(8.dp))
            Text(a.trainName.toTitleCase(), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
            Switch(checked = a.active, onCheckedChange = { nav.toggleAlarm(a) })
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(when (a.mode) { "gps" -> Icons.Default.MyLocation; "prev" -> Icons.Default.Train; else -> Icons.Default.Schedule }, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(when (a.mode) {
                "gps" -> "${a.kmBefore} km ${t("before the station")} · GPS"
                "prev" -> t("When it leaves the halt before your station")
                else -> "${a.minutesBefore} ${t("minutes before")}"
            } + if (a.gentle) " · " + t("Silent") else "")
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Place, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            CodeBadge(a.station, 44)
            Spacer(Modifier.width(8.dp))
            Text(a.stationName, modifier = Modifier.weight(1f))
            Text(a.startDate, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                a.fired -> Pill(t("Rang"), FreeTint)
                !a.enabled -> Pill(t("Off"), UnknownTint)
                else -> Pill(t("Watching"), Indigo)
            }
            if (a.etaMs > 0) Pill("ETA " + SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date(a.etaMs)), PartTint)
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Row {
            TextButton(onClick = { nav.open(Route.Live(a.trainNo, a.startDate)) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Visibility, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(t("Show")) }
            TextButton(onClick = onEdit, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Edit, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(t("Edit")) }
            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Delete, null, Modifier.size(16.dp), tint = BookedTint); Spacer(Modifier.width(4.dp)); Text(t("Delete"), color = BookedTint) }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(t("Delete alarm?")) },
        text = { Text("${a.trainNo} → ${a.stationName}") },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(t("Cancel")) } },
        confirmButton = { TextButton(onClick = { confirmDelete = false; nav.removeAlarm(a) }) { Text(t("Delete"), color = BookedTint) } },
    )
}

/** Shows which phone settings could stop an alarm from ringing, with buttons to fix them. */
@Composable
private fun AlarmHealth() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val nm = ctx.getSystemService(NotificationManager::class.java)
    val pm = ctx.getSystemService(PowerManager::class.java)
    val notifOk = remember(tick) { com.livechart.app.work.Notifier.canNotify(ctx) }
    val fullOk = remember(tick) { Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent() }
    val batteryOk = remember(tick) { pm.isIgnoringBatteryOptimizations(ctx.packageName) }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    SectionCard {
        SectionHeader(t("Make alarms reliable"), t("Phone settings that can stop an alarm from ringing."))
        Spacer(Modifier.height(8.dp))
        HealthRow(t("Notifications allowed"), notifOk) {
            if (Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS)
            else ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        }
        HealthRow(t("Show alarm over lock screen"), fullOk) {
            if (Build.VERSION.SDK_INT >= 34) safely { ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + ctx.packageName))) }
        }
        HealthRow(t("Not stopped by battery saver"), batteryOk) {
            safely { ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))) }
                .onFailure { safely { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { AlarmService.test(ctx) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.VolumeUp, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Test alarm")) }
            OutlinedButton(onClick = { tick++ }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Check again")) }
        }
    }
}

@Composable
private fun HealthRow(label: String, ok: Boolean, fix: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ok) Icons.Default.CheckCircle else Icons.Default.Error, null, tint = if (ok) FreeTint else PartTint)
        Spacer(Modifier.width(10.dp))
        Text(label, Modifier.weight(1f))
        if (!ok) TextButton(onClick = fix) { Text(t("Fix")) }
    }
}

@Composable
private fun StopPickerDialog(stops: List<LiveStop>, passedIdx: Int, onPick: (LiveStop) -> Unit, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column {
                Surface(color = MaterialTheme.colorScheme.primary) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back"), tint = MaterialTheme.colorScheme.onPrimary) }
                        Text(t("Alarm station"), color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.titleMedium)
                    }
                }
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(12.dp), placeholder = { Text(t("Station name or code")) }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) })
                LazyColumn {
                    val list = stops.withIndex().filter { (_, s) -> q.isBlank() || s.name.contains(q, true) || s.code.contains(q, true) }
                    items(list, key = { it.index }) { (i, s) ->
                        val passed = i <= passedIdx
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = !passed) { onPick(s) }.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CodeBadge(s.code, 56)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(s.name.toTitleCase(), color = if (passed) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface)
                                Text("${s.distanceKm} km · ${t("arr")} ${TimeUtil.hhmmTo12h(s.sta)}" + if (passed) " · " + t("already passed") else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

fun String.toTitleCase(): String = com.livechart.app.data.StationDb.titleCase(this)


/** Android 14+: without this permission the alarm cannot take over the lock screen; it then only shows a notification. */
@Composable
private fun FullScreenPrompt() {
    if (android.os.Build.VERSION.SDK_INT < 34) return
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(true) }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) allowed = ctx.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    if (allowed) return
    SectionCard {
        Text(t("Let the alarm wake you on the lock screen"), fontWeight = FontWeight.Bold)
        Text(t("Android needs your permission for a full-screen alarm. Without it you only get a notification, which is easy to sleep through."),
            style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = {
            safely { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, android.net.Uri.parse("package:" + ctx.packageName))) }
        }) { Text(t("Allow"), fontWeight = FontWeight.Bold) }
    }
}
