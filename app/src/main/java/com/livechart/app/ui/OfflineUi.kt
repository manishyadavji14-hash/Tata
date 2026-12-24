package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livechart.app.data.Net
import com.livechart.app.domain.classRank
import java.time.LocalDate

/** "Offline · saved 10:42 AM": what is on screen is the copy kept on the phone. */
@Composable
fun OfflineBanner(savedAt: Long, modifier: Modifier = Modifier) {
    Surface(color = soft(Brand.amber, 0.12f), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, Brand.amber.copy(alpha = 0.35f)), modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("📴", fontSize = 16.sp)
            Spacer(Modifier.width(8.dp))
            Column {
                Text(t("Offline · saved {0}").withArgs(clock(savedAt)), fontWeight = FontWeight.Bold, color = Brand.amber, style = MaterialTheme.typography.labelLarge)
                Text(t("No internet, so this is the copy saved on this phone. It updates by itself when you are back online."),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Home: "12 charts saved on this phone", one tap to the list. Hidden when nothing is saved. */
@Composable
fun SavedChartsEntry(nav: MainViewModel) {
    val ctx = LocalContext.current
    val n by produceState(0, nav.journeys) {
        val store = com.livechart.app.data.LocalStore(ctx)
        safely { ChartCache.pruneFinished(ctx) { destFor(store, it) } }
        value = safely { ChartCache.count(ctx) }.getOrDefault(0)
    }
    val online by produceState(true, nav.journeys) { value = Net.online(ctx) }
    if (n == 0) return
    SectionCard(onClick = { nav.open(Route.SavedCharts) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (online) "💾" else "📴", fontSize = 24.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(t("Saved charts"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                Text(
                    if (online) t("{0} charts on this phone · open them without internet").withArgs("$n")
                    else t("You are offline. {0} charts on this phone still open.").withArgs("$n"),
                    style = MaterialTheme.typography.labelMedium, color = if (online) MaterialTheme.colorScheme.onSurfaceVariant else Brand.amber,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Brand.blue)
        }
    }
}

/** The user's destination for a saved chart (from a seat search or a seat watch), else null. */
fun destFor(store: com.livechart.app.data.LocalStore, sv: SavedChart): String? =
    store.journeys().firstOrNull { it.trainNo == sv.trainNo && it.date == sv.date && it.from == sv.board }?.to
        ?: store.watches().firstOrNull { it.trainNo == sv.trainNo && it.date == sv.date && it.from == sv.board }?.to

/**
 * Every chart kept on the phone, to open with one tap (also without internet). Charts of journeys that are over are
 * deleted by themselves; a long press deletes one, and the bin deletes all.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedChartsScreen(nav: MainViewModel, chart: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { com.livechart.app.data.LocalStore(ctx) }
    var reload by remember { mutableIntStateOf(0) }
    var cleaned by remember { mutableIntStateOf(0) }
    // Each chart with its destination and when it will be deleted.
    val list by produceState<List<Triple<SavedChart, String, java.time.LocalDateTime?>>?>(null, reload) {
        if (reload == 0) cleaned = safely { ChartCache.pruneFinished(ctx) { destFor(store, it) } }.getOrDefault(0)
        val irctc = com.livechart.app.data.IrctcClient(ctx)
        value = safely { ChartCache.all(ctx) }.getOrDefault(emptyList()).map { sv ->
            val to = destFor(store, sv) ?: sv.comp.to
            val end = safely { ChartCache.journeyEnd(irctc.schedule(sv.trainNo), sv, to) }.getOrNull()
            Triple(sv, to, end)
        }
    }
    var menuFor by remember { mutableStateOf<SavedChart?>(null) }
    var confirmAll by remember { mutableStateOf(false) }
    val online = Net.online(ctx)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        GradientTopBar(t("Saved charts"), t("Open without internet"), onBack = { nav.back() }) {
            if (!list.isNullOrEmpty()) IconButton(onClick = { confirmAll = true }) { Icon(Icons.Default.DeleteSweep, t("Delete all")) }
        }
        val l = list
        when {
            l == null -> Column(Modifier.padding(14.dp)) { SkeletonCards(4) }
            l.isEmpty() -> Text(t("No charts saved yet. Every chart you read is kept here until the train reaches your station."), Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!online) item { OfflineBanner(l.maxOf { it.first.scannedAt }) }
                item {
                    Text(
                        t("A chart is deleted by itself once the train has reached your station. Long press a chart to delete it now.") +
                            if (cleaned > 0) " " + t("{0} finished journeys were removed.").withArgs("$cleaned") else "",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(l, key = { "${it.first.trainNo}_${it.first.date}_${it.first.board}" }) { (sv, to, end) ->
                    SavedChartRow(sv, to, end, onLong = { menuFor = sv }) {
                        chart.prefill(sv.trainNo, sv.board, to, safely { LocalDate.parse(sv.date) }.getOrNull(), null, autoSearch = true)
                        nav.open(Route.Chart)
                    }
                }
            }
        }
    }
    menuFor?.let { sv ->
        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${sv.trainNo} · ${sv.comp.trainName.uppercase()}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text("${sv.board} · ${dayLabelOf(sv.date)}", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = {
                    menuFor = null
                    scope.launch { ChartCache.remove(ctx, sv.trainNo, sv.date, sv.board); reload++ }
                }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Brand.red)) {
                    Icon(Icons.Default.Delete, null); Spacer(Modifier.width(6.dp)); Text(t("Delete this chart"), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    if (confirmAll) AlertDialog(
        onDismissRequest = { confirmAll = false },
        title = { Text(t("Delete all saved charts?")) },
        text = { Text(t("They are read again from IRCTC the next time you open a journey.")) },
        dismissButton = { TextButton(onClick = { confirmAll = false }) { Text(t("Cancel")) } },
        confirmButton = { TextButton(onClick = { confirmAll = false; scope.launch { ChartCache.removeAll(ctx); reload++ } }) { Text(t("Delete all"), color = Brand.red, fontWeight = FontWeight.Bold) } },
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SavedChartRow(sv: SavedChart, to: String, end: java.time.LocalDateTime?, onLong: () -> Unit, onOpen: () -> Unit) {
    SectionCard(Modifier.clip(RoundedCornerShape(20.dp)).combinedClickable(onClick = onOpen, onLongClick = onLong)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${sv.trainNo} · ${sv.comp.trainName.uppercase()}", fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${sv.board} → $to · ${dayLabelOf(sv.date)}", style = MaterialTheme.typography.bodyMedium)
                val chartNo = sv.read.chartType
                val bits = listOfNotNull(
                    t("Chart {0}").withArgs("$chartNo") + (if (sv.final) " · " + t("final") else ""),
                    t("read {0}").withArgs(clock(sv.scannedAt)),
                    sv.classes?.let { c -> c.sortedBy { classRank(it) }.joinToString(", ") + " " + t("only") },
                )
                Text(bits.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (end != null) Text(
                    t("Deleted after {0} (arrival at {1} plus time for delays)").withArgs(
                        end.format(java.time.format.DateTimeFormatter.ofPattern("d MMM, h:mm a", java.util.Locale.ENGLISH)), to),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(24.dp), tint = Brand.blue)
        }
    }
}

/** "Today", "Tomorrow" or "Tue, 16 Dec" for a yyyy-MM-dd date. */
@Composable
internal fun dayLabelOf(iso: String): String {
    val d = safely { LocalDate.parse(iso) }.getOrNull() ?: return iso
    val today = todayIst()
    return when (d) {
        today -> t("Today")
        today.plusDays(1) -> t("Tomorrow")
        today.minusDays(1) -> t("Yesterday")
        else -> d.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM", java.util.Locale.ENGLISH))
    }
}
