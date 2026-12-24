package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livechart.app.data.SeatWatch

/** The comfort choice a watch looks for. */
fun SeatWatch.pref() = ComfortPref(classes, berths.mapNotNull { n -> BerthKind.entries.firstOrNull { it.name == n } }.toSet(), wholeOnly)

/** "3A · Lower, Side lower · whole way only", or "Any berth". */
@Composable
fun watchText(w: SeatWatch): String = comfortText(w.pref(), withClasses = true).ifEmpty { t("Any class, any berth") }

/** Choose what to watch for: classes, berth positions and whole way only. */
@Composable
fun SeatWatchDialog(initial: ComfortPref, subtitle: String, onSave: (ComfortPref) -> Unit, onDismiss: () -> Unit) {
    var pref by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(t("Seat watch"), fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    t("You get a notification when a berth like this is free on your stretch. Each new chart is checked in the background (chart 1, chart 2 and later charting stations), until the train leaves your station."),
                    style = MaterialTheme.typography.bodySmall,
                )
                ComfortPicker(pref, { pref = it }, showClasses = true, header = false)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(pref) }) { Text(t("Watch seats"), fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
    )
}

/** On a journey's chart: start a watch, or see the one already set. */
@Composable
fun WatchCard(vm: AppViewModel, r: ChartResult, watches: List<SeatWatch>) {
    var open by remember { mutableStateOf(false) }
    val from = r.code(r.boardIdx)
    val to = r.code(r.destIdx)
    val w = watches.firstOrNull { it.trainNo == r.composition.trainNo && it.date == vm.date.toString() && it.from == from && it.to == to }
    val final = r.composition.chartTwoDate != null && r.composition.nextRemote.isNullOrBlank()
    Surface(onClick = { open = true }, color = soft(Brand.lavender, 0.08f), shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, Brand.lavender.copy(alpha = 0.3f))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.NotificationsActive, null, tint = Brand.lavender)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(if (w?.active == true) t("Watching") + ": " + watchText(w) else t("Seat watch"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        w?.active == true -> t("You will be told about new berths in the next chart.")
                        final -> t("This is the final chart, but berths can still free up at later stations.")
                        else -> t("Tell me when a berth I like frees up in the next chart.")
                    },
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(if (w?.active == true) t("Change") else t("Watch"), color = Brand.lavender, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        }
    }
    if (open) SeatWatchDialog(w?.pref() ?: ComfortPrefs.current, "${r.composition.trainNo} · $from → $to", onSave = { vm.addWatch(it); open = false }, onDismiss = { open = false })
}

/** Trips: every seat watch, with pause and remove. */
@Composable
fun WatchesSection(nav: MainViewModel, chart: AppViewModel) {
    if (nav.watches.isEmpty()) return
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🔔", fontSize = 22.sp)
            Spacer(Modifier.width(8.dp))
            Text(t("Seat watches"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        nav.watches.forEach { w ->
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${w.trainNo} · ${w.from} → ${w.to} · ${dayLabelOf(w.date)}", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(watchText(w), style = MaterialTheme.typography.bodySmall, color = Brand.lavender, fontWeight = FontWeight.SemiBold)
                    val status = when {
                        w.note == "left" -> t("Stopped: the train has left your station.")
                        !w.active -> t("Paused")
                        w.found < 0 -> t("Waiting for the chart")
                        else -> t("{0} matching berths in the last chart (checked {1})").withArgs("${w.found}", clock(w.checkedAt))
                    }
                    Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (w.found >= 0) Text(
                        t("See the seats"), color = Brand.blue, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 2.dp).clip(RoundedCornerShape(6.dp)).clickable {
                            chart.prefill(w.trainNo, w.from, w.to, safely { java.time.LocalDate.parse(w.date) }.getOrNull(), null, autoSearch = true)
                            nav.open(Route.Chart)
                        },
                    )
                }
                if (w.note != "left") IconButton(onClick = { nav.toggleWatch(w.id) }) {
                    Icon(if (w.active) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff, t(if (w.active) "Pause" else "Resume"),
                        tint = if (w.active) Brand.lavender else MaterialTheme.colorScheme.outline)
                }
                IconButton(onClick = { nav.removeWatch(w.id) }) { Icon(Icons.Outlined.Delete, t("Remove"), Modifier.size(22.dp), tint = Brand.red) }
            }
        }
    }
}
