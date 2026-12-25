package com.livechart.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.TripOrigin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

private val COMMON_CLASSES = listOf("SL", "3E", "3A", "2A", "1A", "CC", "EC", "2S")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(vm: AppViewModel, onSavedCharts: (() -> Unit)? = null, onAllTrains: () -> Unit = {}) {
    var pickBoarding by remember { mutableStateOf(false) }
    var watch by remember { mutableStateOf(false) }
    var watchSaved by remember { mutableStateOf(false) }
    var pickDest by remember { mutableStateOf(false) }
    var trainFocused by remember { mutableStateOf(false) }
    val schedule = vm.schedule

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column {
            Text(t("Vacant seat finder"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Find empty berths after chart preparation and plan seat changes to reach your station.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Train number with suggestions
        Column {
            OutlinedTextField(
                value = vm.trainNo,
                onValueChange = { vm.updateTrainNo(it); trainFocused = true },
                label = { Text(t("Train number")) },
                placeholder = { Text(t("e.g. 12951")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                supportingText = {
                    when {
                        vm.scheduleLoading -> Text(t("Loading route…"))
                        vm.scheduleError != null -> Text(t(vm.scheduleError!!), color = MaterialTheme.colorScheme.error)
                        schedule != null -> Text("${schedule.trainName} · ${schedule.stations.first().code} → ${schedule.stations.last().code} · ${schedule.stations.size} stops")
                        else -> Text(t("Type 5 digits"))
                    }
                },
            )
            val sugg = if (trainFocused && schedule == null) vm.suggestions(vm.trainNo) else emptyList()
            if (sugg.isNotEmpty()) {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    sugg.forEach { t ->
                        Text(
                            "${t.number} · ${t.name}",
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.updateTrainNo(t.number); trainFocused = false }
                                .padding(12.dp),
                        )
                        HorizontalDivider()
                    }
                }
            }
            if (vm.scheduleError != null) {
                TextButton(onClick = { vm.loadSchedule() }) { Text(t("Retry")) }
            }
        }

        // Date
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(t("Journey date (at your boarding station)"), style = MaterialTheme.typography.labelLarge)
            DayChips(vm.date, { vm.date = it })
        }

        // Stations
        val stations = schedule?.stations.orEmpty()
        val bIdx = stations.indexOfFirst { it.code == vm.boarding }
        val dIdx = stations.indexOfFirst { it.code == vm.destination }
        StationField(t("From (boarding)"), stations.getOrNull(bIdx), Icons.Default.TripOrigin, enabled = schedule != null) { pickBoarding = true }
        StationField(t("To (destination)"), stations.getOrNull(dIdx), Icons.Default.Flag, enabled = schedule != null && bIdx >= 0) { pickDest = true }

        // Ticket class
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(t("Your ticket class (preferred in plans)"), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = vm.homeClass == null, onClick = { vm.homeClass = null }, label = { Text(t("Any")) })
                COMMON_CLASSES.forEach { c ->
                    FilterChip(selected = vm.homeClass == c, onClick = { vm.homeClass = c }, label = { Text(c) })
                }
            }
        }

        // Berth positions the passenger likes: lists show them, and journey paths use them first.
        val ctx = androidx.compose.ui.platform.LocalContext.current
        ComfortCard(ComfortPrefs.current, { ComfortPrefs.update(ctx, it) }, showClasses = false, showWhole = false)

        // The screen's one main action, in the app's orange.
        PrimaryCta(
            if (vm.loading) vm.progress.ifBlank { "Loading…" } else t("Find vacant seats"), null,
            onClick = { vm.search() }, enabled = schedule != null && bIdx >= 0 && dIdx > bIdx, loading = vm.loading,
        )

        androidx.compose.material3.OutlinedButton(onClick = { onAllTrains() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Icon(Icons.Default.Search, null); Spacer(Modifier.size(8.dp)); Text(t("Search all trains between two stations"))
        }
        // Chart not out yet (or no seat now): watch the next charts in the background.
        androidx.compose.material3.OutlinedButton(
            onClick = { watch = true }, enabled = schedule != null && bIdx >= 0 && dIdx > bIdx, modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Icon(Icons.Default.NotificationsActive, null); Spacer(Modifier.size(8.dp))
            Text(if (watchSaved) t("Watching · you will get a notification") else t("Seat watch: tell me when a berth frees up"))
        }
        if (onSavedCharts != null) TextButton(onClick = onSavedCharts, modifier = Modifier.fillMaxWidth()) {
            Text("💾 " + t("Saved charts (open without internet)"), fontWeight = FontWeight.Bold)
        }

        vm.error?.let {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(t(it), Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }

        Text(
            "Livechart only reads the public IRCTC reservation chart. It does not book tickets or guarantee a seat; " +
                "the TTE allots berths. Not affiliated with IRCTC or Indian Railways. No login, no personal data collected.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
        )
    }

    if (watch) SeatWatchDialog(ComfortPrefs.current, "${vm.trainNo} · ${vm.boarding.orEmpty()} → ${vm.destination.orEmpty()}",
        onSave = { vm.addWatch(it); watch = false; watchSaved = true }, onDismiss = { watch = false })
    // Where this train is right now (NTES), so the station lists open there instead of at the first station.
    val ctxL = androidx.compose.ui.platform.LocalContext.current
    val live by androidx.compose.runtime.produceState<Pair<Int, String>?>(null, schedule?.trainNo, pickBoarding || pickDest) {
        val s = schedule ?: return@produceState
        if (!(pickBoarding || pickDest) || value != null) return@produceState
        value = com.livechart.app.data.safely { liveIndex(s) }.getOrNull()
    }
    val hi = LocalHindi.current
    val liveText = live?.let { (i, head) -> head.ifBlank { Lang.t(hi, "Train is near {0}").withArgs(schedule?.stations?.getOrNull(i)?.name.orEmpty()) } }
    if (pickBoarding && schedule != null) {
        val cur = schedule.stations.indexOfFirst { it.code == vm.boarding }
        StationPickerDialog(t("Boarding station"), schedule.stations, 0, schedule.stations.lastIndex - 1,
            focusIdx = live?.first ?: cur.takeIf { it >= 0 }, liveIdx = live?.first, liveText = liveText, onPick = {
            vm.boarding = it.code
            val b = schedule.stations.indexOf(it)
            val d = schedule.stations.indexOfFirst { s -> s.code == vm.destination }
            if (d <= b) vm.destination = null
            pickBoarding = false
        }, onDismiss = { pickBoarding = false })
    }
    if (pickDest && schedule != null) {
        val b = schedule.stations.indexOfFirst { it.code == vm.boarding }
        val cur = schedule.stations.indexOfFirst { it.code == vm.destination }
        // Destination: from the later of your boarding station and where the train is now.
        val from = maxOf(b + 1, (live?.first ?: -1) + 1)
        StationPickerDialog(t("Destination station"), schedule.stations, b + 1, schedule.stations.lastIndex,
            focusIdx = cur.takeIf { it > b } ?: from, liveIdx = live?.first, liveText = liveText, onPick = {
            vm.destination = it.code
            pickDest = false
        }, onDismiss = { pickDest = false })
    }
}

@Composable
private fun StationField(label: String, station: com.livechart.app.data.Station?, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.size(12.dp))
            Column {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    station?.let { "${it.name} (${it.code})" } ?: if (enabled) t("Tap to choose") else t("Enter train first"),
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (station != null) {
                    Text(
                        "Day ${station.day} · arr ${station.arrival.ifBlank { "--" }} · dep ${station.departure.ifBlank { "--" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}


/**
 * Index in the route of the station the train is at or last passed on its run now (NTES), with the headline.
 * Null when it is not running.
 */
internal suspend fun liveIndex(s: com.livechart.app.data.Schedule): Pair<Int, String>? {
    val (_, runs) = Ntes.client.instances(s.trainNo, keep = true)
    val run = runs.firstOrNull { it.status == 1 } ?: return null
    val st = Ntes.client.liveStatus(s.trainNo, run.startDate, keep = true)
    val p = com.livechart.app.data.LivePosition.estimate(st).position ?: return null
    if (p.notStarted || st.reachedDestination) return null
    val code = st.stops.getOrNull(p.anchorIdx)?.code ?: return null
    val i = s.stations.indexOfFirst { it.code == code }.takeIf { it >= 0 } ?: return null
    return i to (liveSummary(st)?.headline ?: "")
}
