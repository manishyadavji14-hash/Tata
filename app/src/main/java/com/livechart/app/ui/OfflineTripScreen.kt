package com.livechart.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livechart.app.data.Net
import com.livechart.app.data.safely
import com.livechart.app.data.rethrowIfCancelled
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * One trip saved for low-signal stretches: opens from the file with no network. Saved the first time it is opened
 * (or when Update is tapped) while online.
 */
@Composable
fun OfflineTripScreen(nav: MainViewModel, chart: AppViewModel, route: Route.OfflineTrip) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val key = TripBundles.key(route.trainNo, route.date, route.from, route.to)
    var bundle by remember { mutableStateOf<TripBundle?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val ref = JourneyRef(route.trainNo, route.trainName, route.from, route.to, route.date, route.srcDate?.let { safely { LocalDate.parse(it) }.getOrNull() }, route.cls, false)
    fun update() {
        if (saving != null) return
        if (!Net.online(ctx)) { error = "No internet. The trip can be saved once you are online."; return }
        error = null
        scope.launch {
            try { bundle = TripBundles.save(ctx, ref) { saving = it } } catch (e: Exception) { e.rethrowIfCancelled(); error = e.message }
            finally { saving = null }
        }
    }
    // Read from the phone in the background; saved the first time it is opened while online.
    LaunchedEffect(key) {
        bundle = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { TripBundles.load(ctx, key) }
        loaded = true
        if (bundle == null) update()
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        GradientTopBar(t("Trip saved offline"), "${route.trainNo} · ${route.from} → ${route.to} · ${dayLabelOf(route.date)}", onBack = { nav.back() }) {
            IconButton(onClick = { update() }, enabled = saving == null) { Icon(Icons.Default.Refresh, t("Update")) }
            if (bundle != null) IconButton(onClick = { TripBundles.delete(ctx, key); nav.back() }) { Icon(Icons.Default.Delete, t("Delete")) }
        }
        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            saving?.let { st -> item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp))
                    Text(t("Saving for offline: {0}…").withArgs(t(st)), style = MaterialTheme.typography.bodyMedium)
                }
            } }
            error?.let { e -> item { Text(t(e), color = MaterialTheme.colorScheme.error) } }
            val b = bundle
            if (b == null) { if (saving == null && loaded) item { Text(t("Nothing saved yet."), color = MaterialTheme.colorScheme.onSurfaceVariant) }; return@LazyColumn }
            item {
                Surface(color = soft(Brand.green, 0.10f), shape = RoundedCornerShape(12.dp)) {
                    Text("💾 " + t("Saved {0}. Opens with no signal; tap ↻ when online to update.").withArgs(clock(b.savedAt)),
                        Modifier.fillMaxWidth().padding(10.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
            // Train and where it was.
            item {
                SectionCard {
                    Text("${b.trainNo} · ${b.trainName.toTitleCase()}", fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${b.from} → ${b.to} · ${dayLabelOf(b.date)}" + (b.leaves.takeIf { it.isNotBlank() }?.let { " · " + t("leaves") + " " + com.livechart.app.data.TimeUtil.hhmmTo12h(it) } ?: ""),
                        style = MaterialTheme.typography.bodyMedium)
                    b.headline?.let { h ->
                        Spacer(Modifier.height(6.dp))
                        Text("🚆 $h" + (b.delayMin?.let { d -> " · " + if (d <= 5) t("On time") else t("{0} min late").withArgs("$d") } ?: ""), fontWeight = FontWeight.SemiBold,
                            color = if ((b.delayMin ?: 0) > 30) Brand.red else Brand.green)
                        Text(t("Live status as of {0}").withArgs(clock(b.liveAt)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    b.usualLate?.let { u -> Text("📊 " + if (u <= 5) t("Usually on time at {0}").withArgs(b.from) else t("Usually {0} min late at {1}").withArgs("$u", b.from),
                        style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp)) }
                    b.pnr?.let { Text("🎫 PNR $it" + (b.pnrStatus?.let { s -> " · $s" } ?: ""), style = MaterialTheme.typography.labelLarge, color = Brand.blue, modifier = Modifier.padding(top = 4.dp)) }
                }
            }
            // Platform and where to stand.
            item {
                SectionCard {
                    Text(t("Where to stand"), fontWeight = FontWeight.Bold)
                    Text(
                        (b.platform?.let { t("Platform {0} at {1}").withArgs(it, b.from) } ?: t("Platform not announced yet")) +
                            (b.coach?.let { c -> " · $c" + (b.coachPos?.let { p -> " · " + t("{0} from the engine").withArgs(ordinal(p)) } ?: "") } ?: ""),
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp),
                    )
                    if (b.rake.isNotEmpty()) MiniRake(b.rake, b.coach.orEmpty())
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            nav.open(Route.StationLayout(b.from, b.from, b.platform, b.coach, b.coachFrac, b.towards))
                        }, enabled = b.mapFrom, modifier = Modifier.weight(1f)) { Text("🧭 ${b.from}", maxLines = 1) }
                        OutlinedButton(onClick = { nav.open(Route.StationLayout(b.to, b.to)) }, enabled = b.mapTo, modifier = Modifier.weight(1f)) { Text("🧭 ${b.to}", maxLines = 1) }
                    }
                    if (!b.mapFrom || !b.mapTo) Text(t("A station without a map is not drawn in detail on OpenStreetMap."), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // Seats from the chart.
            item {
                SectionCard {
                    Text(if (b.chartNo != null) t("Chart {0}").withArgs("${b.chartNo}") + (b.chartAt?.let { " · $it" } ?: "") else t("Chart not out when saved"), fontWeight = FontWeight.Bold)
                    if (b.chartNo != null) {
                        Text(t("{0} free ({1} the whole way)").withArgs("${b.whole + b.part}", "${b.whole}"), color = Brand.green, fontWeight = FontWeight.SemiBold)
                        b.berths.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                        TextButton(onClick = {
                            chart.prefill(b.trainNo, b.from, b.to, safely { LocalDate.parse(b.date) }.getOrNull(), b.cls, autoSearch = true); nav.open(Route.Chart)
                        }) { Text(t("Open the full chart"), fontWeight = FontWeight.Bold) }
                    } else Text(t("Tap ↻ after the chart is out to add the seats."), style = MaterialTheme.typography.bodySmall)
                }
            }
            // Timetable with platforms.
            if (b.stops.isNotEmpty()) item {
                SectionCard {
                    Text(t("Timetable"), fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    b.stops.forEachIndexed { i, s ->
                        val end = i == 0 || i == b.stops.lastIndex
                        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).background(if (end) Brand.blue else MaterialTheme.colorScheme.outline, CircleShape))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${s.name} (${s.code})", fontWeight = if (end) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(t("Day {0}").withArgs("${s.day}") + (s.platform.takeIf { it.isNotEmpty() }?.let { " · PF $it" } ?: ""), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(listOf(s.arr, s.dep).filter { it.isNotBlank() && it != "--" }.distinct().joinToString(" / ") { com.livechart.app.data.TimeUtil.hhmmTo12h(it) },
                                style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}

/** Trips tab: trips saved for offline use. */
@Composable
fun OfflineTripsSection(nav: MainViewModel) {
    val ctx = LocalContext.current
    val version = TripBundles.version
    val list by produceState(emptyList<TripBundle>(), nav.journeys, version) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { TripBundles.all(ctx) }
    }
    if (list.isEmpty()) return
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("💾", fontSize = 22.sp)
            Spacer(Modifier.width(8.dp))
            Text(t("Trips saved offline"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        list.forEach { b ->
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Surface(onClick = { nav.open(Route.OfflineTrip(b.trainNo, b.trainName, b.from, b.to, b.date, null, b.cls)) }, color = androidx.compose.ui.graphics.Color.Transparent,
                border = BorderStroke(0.dp, androidx.compose.ui.graphics.Color.Transparent)) {
                Column(Modifier.fillMaxWidth()) {
                    Text("${b.trainNo} · ${b.from} → ${b.to} · ${dayLabelOf(b.date)}", fontWeight = FontWeight.Bold)
                    Text(t("Saved {0}").withArgs(clock(b.savedAt)) + (b.platform?.let { " · PF $it" } ?: "") + (b.coach?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
