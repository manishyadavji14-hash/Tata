package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.livechart.app.data.RecentSearch
import com.livechart.app.data.StationDb

/**
 * One search box for everything: a train number or name, a route ("Orai to Bhopal"),
 * a station, or a 10-digit PNR. Suggestions show what each tap will open.
 */
@Composable
fun UniversalSearchDialog(nav: MainViewModel, chart: AppViewModel, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { chart.ensureTrainList(); safely { focus.requestFocus() } }
    val text = q.trim()
    val digits = text.filter { it.isDigit() }
    val pair = remember(text) { if (text.length >= 5) AssistantBrain.stationPair(text) else null }
    val date = remember(text) { AssistantBrain.parseDate(text) }
    val trains = remember(text, chart.trainList) {
        if (text.length < 2) emptyList() else if (text.all { it.isDigit() }) chart.trainList.filter { it.number.startsWith(text) }.take(12)
        else chart.trainList.filter { it.name.contains(text, true) }.take(12)
    }
    val station = remember(text) { if (text.length >= 3 && pair == null && !text.all { it.isDigit() }) StationDb.find(text) else null }

    fun done(action: () -> Unit) { onDismiss(); action() }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) }
                    OutlinedTextField(
                        q, { q = it }, Modifier.weight(1f).focusRequester(focus), singleLine = true, shape = RoundedCornerShape(28.dp),
                        placeholder = { Text(t("Train, route, station or PNR")) }, leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Default.Close, t("Clear")) } },
                    )
                }
                LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (digits.length == 10 && text.length <= 12) item {
                        SearchRow(Icons.Default.ConfirmationNumber, "${t("Check PNR")} $digits", t("Booking and current status"), Color(0xFF1565C0)) {
                            done { nav.pendingPnr = digits; nav.goTab(Tab.Pnr) }
                        }
                    }
                    if (pair != null) {
                        val (a, b) = pair
                        val d = date ?: java.time.LocalDate.now()
                        item {
                            SearchRow(Icons.Default.AirlineSeatReclineNormal, "${t("Vacant seats")} · ${a.name} → ${b.name}",
                                "${t("All trains with a ready chart")} · " + d.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH)), FreeTint) {
                                done {
                                    nav.addSearch(RecentSearch("between", "${a.code} → ${b.code}", "${a.name} → ${b.name}", "${a.code}|${a.name}", "${b.code}|${b.name}"))
                                    nav.open(Route.SeatsAll(a.code, a.name, b.code, b.name, autoCheck = true, date = d.toString()))
                                }
                            }
                        }
                        item {
                            SearchRow(Icons.Default.SwapVert, "${t("Trains between")} ${a.code} → ${b.code}", "${a.name} → ${b.name}", Indigo) {
                                done { nav.open(Route.Between(a.code, a.name, b.code, b.name)) }
                            }
                        }
                    }
                    if (digits.length == 5 && text.length == 5 && trains.none { it.number == digits }) item {
                        SearchRow(Icons.Default.Train, "${t("Live status of")} $digits", t("Open this train number"), Color(0xFFE65100)) { done { nav.open(Route.Live(digits)) } }
                    }
                    station?.let { s ->
                        item {
                            SearchRow(Icons.Default.LocationOn, "${t("Live station")} · ${s.name} (${s.code})", t("Trains in the next 8 hours"), Color(0xFF6A1B9A)) {
                                done { nav.addSearch(RecentSearch("station", s.name, "", s.code, "")); nav.open(Route.Board(s.code, s.name, 8)) }
                            }
                        }
                    }
                    items(trains, key = { it.number }) { tr ->
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                CodeBadge(tr.number)
                                Spacer(Modifier.width(10.dp))
                                Text(tr.name.toTitleCase(), Modifier.weight(1f).clickable { done { nav.addSearch(RecentSearch("train", tr.name, "", tr.number, "")); nav.open(Route.Live(tr.number)) } }, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                AssistChip(onClick = { done { nav.addSearch(RecentSearch("train", tr.name, "", tr.number, "")); nav.open(Route.Live(tr.number)) } }, label = { Text(t("Live")) })
                                Spacer(Modifier.width(6.dp))
                                AssistChip(onClick = { done { chart.prefill(tr.number, null, null, null, null, false); nav.goTab(Tab.Seats) } }, label = { Text(t("Seats")) })
                            }
                        }
                    }
                    if (text.isEmpty()) {
                        item { Text(t("Try: 12801 · Orai to Bhopal tomorrow · Prayagraj · a 10-digit PNR"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        items(nav.searches.take(8)) { s ->
                            SearchRow(Icons.Default.History, s.title, s.subtitle.ifEmpty { s.a }, MaterialTheme.colorScheme.onSurfaceVariant) {
                                done {
                                    when (s.kind) {
                                        "train" -> nav.open(Route.Live(s.a))
                                        "station" -> nav.open(Route.Board(s.a, s.title, 8))
                                        else -> {
                                            val fp = s.a.split("|"); val tp = s.b.split("|")
                                            nav.open(Route.Between(fp[0], fp.getOrElse(1) { fp[0] }, tp[0], tp.getOrElse(1) { tp[0] }))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchRow(icon: ImageVector, title: String, sub: String, tint: Color, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(10.dp), color = tint.copy(alpha = 0.14f)) { Icon(icon, null, Modifier.padding(8.dp), tint = tint) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
        }
    }
}
