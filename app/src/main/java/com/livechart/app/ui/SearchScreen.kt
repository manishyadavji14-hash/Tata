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
import androidx.compose.material.icons.filled.TripOrigin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val COMMON_CLASSES = listOf("SL", "3E", "3A", "2A", "1A", "CC", "EC", "2S")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(vm: AppViewModel, onAllTrains: () -> Unit = {}) {
    var pickBoarding by remember { mutableStateOf(false) }
    var pickDest by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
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
            val today = LocalDate.now()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Yesterday" to today.minusDays(1), "Today" to today, "Tomorrow" to today.plusDays(1)).forEach { (label, d) ->
                    FilterChip(selected = vm.date == d, onClick = { vm.date = d }, label = { Text(t(label)) })
                }
                FilterChip(
                    selected = vm.date !in listOf(today.minusDays(1), today, today.plusDays(1)),
                    onClick = { pickDate = true },
                    leadingIcon = { Icon(Icons.Default.CalendarMonth, null, Modifier.size(18.dp)) },
                    label = { Text(vm.date.format(DateTimeFormatter.ofPattern("d MMM yyyy"))) },
                )
            }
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

        Button(
            onClick = { vm.search() },
            enabled = !vm.loading && schedule != null && bIdx >= 0 && dIdx > bIdx,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            if (vm.loading) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.size(10.dp))
                Text(vm.progress.ifBlank { "Loading…" })
            } else {
                Text(t("Find vacant seats"))
            }
        }

        androidx.compose.material3.OutlinedButton(onClick = { onAllTrains() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Icon(Icons.Default.Search, null); Spacer(Modifier.size(8.dp)); Text(t("Search all trains between two stations"))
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

    if (pickBoarding && schedule != null) {
        StationPickerDialog(t("Boarding station"), schedule.stations, 0, schedule.stations.lastIndex - 1, onPick = {
            vm.boarding = it.code
            val b = schedule.stations.indexOf(it)
            val d = schedule.stations.indexOfFirst { s -> s.code == vm.destination }
            if (d <= b) vm.destination = null
            pickBoarding = false
        }, onDismiss = { pickBoarding = false })
    }
    if (pickDest && schedule != null) {
        val b = schedule.stations.indexOfFirst { it.code == vm.boarding }
        StationPickerDialog(t("Destination station"), schedule.stations, b + 1, schedule.stations.lastIndex, onPick = {
            vm.destination = it.code
            pickDest = false
        }, onDismiss = { pickDest = false })
    }
    if (pickDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = vm.date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { vm.date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickDate = false
                }) { Text(t("OK")) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text(t("Cancel")) } },
        ) { DatePicker(state) }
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
