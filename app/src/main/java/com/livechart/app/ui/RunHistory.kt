package com.livechart.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.livechart.app.data.LiveStatus
import com.livechart.app.data.NtesClient
import com.livechart.app.data.TimeUtil
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "When did the train start from <source>?" with quick days and a calendar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RunDateDialog(vm: LiveViewModel, sourceName: String?, onDismiss: () -> Unit) {
    var calendar by remember { mutableStateOf(false) }
    val today = LocalDate.now()
    val current = TimeUtil.parseNtesDate(vm.startDate)
    val dayFmt = DateTimeFormatter.ofPattern("EEE dd", Locale.ENGLISH)
    val options = listOf(
        t("Day before yesterday") to today.minusDays(2),
        t("Yesterday") to today.minusDays(1),
        t("Today") to today,
        t("Tomorrow") to today.plusDays(1),
    )
    if (calendar) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (current ?: today).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { calendar = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { vm.selectDate(NtesClient.date(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())) }
                    calendar = false; onDismiss()
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { calendar = false }) { Text(t("Cancel")) } },
        ) { DatePicker(state) }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${t("When did the train start from")} ${sourceName ?: t("its first station")}?") },
        text = {
            Column {
                Row(Modifier.fillMaxWidth().clickable { calendar = true }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CalendarMonth, null)
                    Spacer(Modifier.width(14.dp))
                    Text(t("Choose from calendar"))
                }
                options.forEach { (label, d) ->
                    val inst = vm.instances.firstOrNull { TimeUtil.parseNtesDate(it.startDate) == d }
                    Row(
                        Modifier.fillMaxWidth().clickable { vm.selectDate(NtesClient.date(d)); onDismiss() }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = current == d, onClick = { vm.selectDate(NtesClient.date(d)); onDismiss() })
                        Spacer(Modifier.width(6.dp))
                        Column {
                            Text("$label (${d.format(dayFmt)})")
                            if (inst != null) Text(
                                (if (inst.status == 1) "● " + t("Running now") + " · " else "") + inst.position,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (inst.status == 1) VacantGreen else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
    )
}

/** Delay at every stop over the last 7 runs, to see how this train usually runs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RunHistoryDialog(vm: LiveViewModel, trainNo: String, onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadHistory() }
    val runs = vm.history.entries.filter { it.value != null }.map { it.key to it.value!! }
    val stops = (vm.status ?: runs.firstOrNull()?.second)?.stops.orEmpty()
    val short = DateTimeFormatter.ofPattern("dd MMM", Locale.ENGLISH)
    fun delayAt(r: LiveStatus, code: String, src: Boolean): Int? {
        val st = r.stops.firstOrNull { it.code == code } ?: return null
        if (!st.arrived && !st.departed && !src) return null
        return TimeUtil.delayMinutes(if (src) st.delayDep else st.delayArr.ifEmpty { st.delayDep })
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
                    title = {
                        Column {
                            Text(t("Run history"), fontWeight = FontWeight.Bold)
                            Text("$trainNo · ${t("delay at each stop, last 7 days")}", style = MaterialTheme.typography.labelMedium)
                        }
                    },
                )
                if (vm.historyLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (!vm.historyLoading && runs.isEmpty()) Text(t("NTES has no past runs for this train."), Modifier.padding(16.dp))
                // Run summary cards
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    runs.forEach { (d, r) ->
                        val date = TimeUtil.parseNtesDate(d)
                        val end = r.stops.lastOrNull()?.let { delayAt(r, it.code, false) }
                        val worst = r.stops.mapNotNull { delayAt(r, it.code, it == r.stops.first()) }.maxOrNull()
                        Surface(
                            onClick = { vm.selectDate(d); onDismiss() }, shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Column(Modifier.padding(10.dp).width(120.dp)) {
                                Text(date?.format(short) ?: d, fontWeight = FontWeight.Bold)
                                Text(
                                    when {
                                        r.reachedDestination -> t("Reached") + (end?.let { " · " + delayShort(it) } ?: "")
                                        r.stops.none { it.departed } -> t("Not started")
                                        else -> t("Running now")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                if (worst != null) Text("${t("Max")} ${delayShort(worst)}", style = MaterialTheme.typography.labelSmall, color = delayTint(worst))
                                Text(t("Open timeline"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                HorizontalDivider()
                val hs = rememberScrollState()
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 8.dp)) {
                    Text(t("Station"), Modifier.width(130.dp).padding(start = 12.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(Modifier.horizontalScroll(hs)) {
                        Text(t("Avg"), Modifier.width(58.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        runs.forEach { (d, _) ->
                            Text(TimeUtil.parseNtesDate(d)?.format(short) ?: d, Modifier.width(58.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                LazyColumn {
                    items(stops, key = { it.sr }) { st ->
                        val src = st == stops.first()
                        val vals = runs.map { delayAt(it.second, st.code, src) }
                        val known = vals.filterNotNull()
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.width(130.dp).padding(start = 12.dp)) {
                                Text(st.name.toTitleCase(), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text("${st.code} · ${TimeUtil.hhmmTo12h(if (src) st.std else st.sta)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(Modifier.horizontalScroll(hs)) {
                                DelayCell(if (known.isEmpty()) null else known.average().toInt(), bold = true)
                                vals.forEach { DelayCell(it) }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}

private fun delayShort(m: Int) = when {
    m <= 0 -> "On time"
    m < 60 -> "+${m}m"
    else -> "+${m / 60}h ${m % 60}m"
}

private fun delayTint(m: Int) = when {
    m <= 5 -> VacantGreen
    m <= 30 -> Color(0xFFE0A100)
    else -> LateRed
}

@Composable
private fun DelayCell(m: Int?, bold: Boolean = false) {
    Box(Modifier.width(58.dp).padding(horizontal = 3.dp), contentAlignment = Alignment.Center) {
        if (m == null) Text("–", color = MaterialTheme.colorScheme.outline)
        else Surface(color = delayTint(m).copy(alpha = 0.15f), shape = RoundedCornerShape(6.dp)) {
            Text(
                if (m <= 0) "✓" else if (m < 60) "+$m" else "+${m / 60}h${m % 60}",
                Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = delayTint(m),
                style = MaterialTheme.typography.labelMedium, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
            )
        }
    }
}
