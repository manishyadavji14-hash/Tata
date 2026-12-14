package com.livechart.app.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.livechart.app.data.ExcpKind
import com.livechart.app.data.TrainAlerts
import com.livechart.app.data.TrainException

fun excpColor(k: ExcpKind) = when (k) {
    ExcpKind.Cancelled -> Color(0xFFC62828)
    ExcpKind.PartlyCancelled -> Color(0xFFE65100)
    ExcpKind.Diverted -> Color(0xFFF9A825)
    ExcpKind.Rescheduled -> Color(0xFF1565C0)
    ExcpKind.Changed -> Color(0xFF6A1B9A)
    ExcpKind.Normal -> Color(0xFF2E7D32)
}

fun excpLabel(k: ExcpKind) = when (k) {
    ExcpKind.Cancelled -> "Train cancelled"
    ExcpKind.PartlyCancelled -> "Partly cancelled"
    ExcpKind.Diverted -> "Train diverted"
    ExcpKind.Rescheduled -> "Train rescheduled"
    ExcpKind.Changed -> "Schedule changed"
    ExcpKind.Normal -> "Running normally"
}

/** Loads (cached 3 h) and shows a coloured banner when a train is cancelled, diverted or rescheduled. */
@Composable
fun TrainAlertBanner(trainNo: String, modifier: Modifier = Modifier, showNormal: Boolean = false) {
    val ctx = LocalContext.current
    var e by remember(trainNo) { mutableStateOf(TrainAlerts.cached(ctx, trainNo)) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(trainNo) { TrainAlerts.get(ctx, Ntes.client, trainNo)?.let { e = it } }
    val x = e ?: return
    if (!x.isProblem && !showNormal) return
    val c = excpColor(x.kind)
    Surface(onClick = { open = !open }, color = c.copy(alpha = 0.13f), shape = RoundedCornerShape(12.dp), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (x.isProblem) Icons.Default.Warning else Icons.Default.CheckCircle, null, tint = c, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(t(excpLabel(x.kind)), color = c, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (x.lines.isNotEmpty()) Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = c)
            }
            if (!open && x.lines.isNotEmpty()) Text(x.lines.first(), style = MaterialTheme.typography.labelSmall, maxLines = 1)
            AnimatedVisibility(open) {
                Column(Modifier.padding(top = 4.dp)) {
                    x.lines.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    Text(t("Source: NTES exceptional train info. Checked") + " " + java.text.SimpleDateFormat("d MMM h:mm a", java.util.Locale.ENGLISH).format(java.util.Date(x.checkedAt)),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** All special trains from the IRCTC train list, grouped by type, newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpecialTrainsScreen(nav: MainViewModel, chart: AppViewModel) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { chart.ensureTrainList() }
    var kind by remember { mutableStateOf<TrainAlerts.SpecialKind?>(null) }
    var q by remember { mutableStateOf("") }
    val fresh = remember(chart.trainList) { TrainAlerts.newSpecials(ctx) }
    val specials = remember(chart.trainList) {
        chart.trainList.filter { TrainAlerts.isSpecial(it) }.map { it to TrainAlerts.specialKind(it.name) }
            .sortedWith(compareBy({ if (it.first.number in fresh) 0 else 1 }, { it.first.number }))
    }
    val shown = specials.filter { (tr, k) -> (kind == null || k == kind) && (q.isBlank() || tr.number.startsWith(q) || tr.name.contains(q, true)) }
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
            title = { Column { Text(t("Special trains"), fontWeight = FontWeight.Bold); Text("${specials.size} ${t("running or announced")}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) } },
            actions = { IconButton(onClick = { chart.refreshTrainList() }) { Icon(Icons.Default.Refresh, t("Refresh")) } },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), placeholder = { Text(t("Train No. / Train Name")) }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) })
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = kind == null, onClick = { kind = null }, label = { Text("${t("All")} ${specials.size}") })
                TrainAlerts.SpecialKind.entries.forEach { k ->
                    val n = specials.count { it.second == k }
                    if (n > 0) FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text("${t(k.label)} $n") })
                }
            }
            if (chart.trainList.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(t("Train numbers starting with 0 and names with SPL are special trains. The list refreshes every day; new ones are marked NEW."),
                Modifier.padding(horizontal = 14.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shown, key = { it.first.number }) { (tr, k) ->
                    SectionCard(onClick = { nav.open(Route.Live(tr.number)) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CodeBadge(tr.number)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(tr.name.toTitleCase(), fontWeight = FontWeight.SemiBold)
                                Text(t(k.label), style = MaterialTheme.typography.labelSmall, color = specialColor(k))
                            }
                            if (tr.number in fresh) Pill(t("NEW"), Color(0xFFD81B60), filled = true)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                        }
                    }
                }
            }
        }
    }
}

fun specialColor(k: TrainAlerts.SpecialKind) = when (k) {
    TrainAlerts.SpecialKind.Kumbh -> Color(0xFFEF6C00)
    TrainAlerts.SpecialKind.Exam -> Color(0xFF1565C0)
    TrainAlerts.SpecialKind.Festival -> Color(0xFFD81B60)
    TrainAlerts.SpecialKind.Holiday -> Color(0xFF00897B)
    TrainAlerts.SpecialKind.Other -> Color(0xFF6A1B9A)
}
