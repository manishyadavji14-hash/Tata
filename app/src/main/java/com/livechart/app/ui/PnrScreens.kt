package com.livechart.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livechart.app.data.PnrStatus
import com.livechart.app.data.SavedTrip
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Best-effort parse of the PNR journey date (formats vary). */
fun parsePnrDate(s: String): LocalDate? {
    val clean = s.trim()
    val patterns = listOf("MMM d, yyyy h:mm:ss a", "MMM d, yyyy", "dd-MM-yyyy", "d-M-yyyy", "dd/MM/yyyy", "yyyy-MM-dd", "dd-MMM-yyyy")
    for (p in patterns) {
        runCatching {
            val f = DateTimeFormatter.ofPattern(p, Locale.ENGLISH)
            return if (p.contains("h:")) java.time.LocalDateTime.parse(clean, f).toLocalDate() else LocalDate.parse(clean, f)
        }
    }
    Regex("""([A-Za-z]{3}) (\d{1,2}), (\d{4})""").find(clean)?.let { m ->
        return runCatching { LocalDate.parse("${m.groupValues[1]} ${m.groupValues[2]}, ${m.groupValues[3]}", DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)) }.getOrNull()
    }
    return null
}

@Composable
fun PnrTab(nav: MainViewModel, chart: AppViewModel) {
    val vm: PnrViewModel = viewModel()
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { if (vm.captcha == null) vm.loadCaptcha() }
    val chartLbl = t("Chart")
    LaunchedEffect(nav.pendingPnr) {
        nav.pendingPnr?.let { vm.pnr = it; nav.pendingPnr = null }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(t("PNR status"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = vm.pnr,
            onValueChange = { vm.pnr = it.filter(Char::isDigit).take(10) },
            label = { Text(t("10-digit PNR")) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(t("Indian Railways asks a small sum to prove you are a person. Type the answer."), style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 160.dp, height = 56.dp).background(Color.White), contentAlignment = Alignment.Center) {
                val bmp = vm.captcha
                when {
                    vm.captchaLoading -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    bmp != null -> Image(bmp.asImageBitmap(), t("Captcha"), Modifier.fillMaxSize())
                    else -> Text("-")
                }
            }
            IconButton(onClick = { vm.loadCaptcha() }) { Icon(Icons.Default.Refresh, t("New picture")) }
            OutlinedTextField(
                value = vm.answer,
                onValueChange = { vm.answer = it.filter { c -> c.isDigit() || c == '-' }.take(4) },
                label = { Text(t("Answer")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
        }
        Button(onClick = {
            vm.check { r ->
                nav.saveTrip(SavedTrip(r.pnr, r.trainNo, r.trainName, r.journeyDate, r.boarding, r.upto, r.cls, r.passengers.joinToString { it.current }, System.currentTimeMillis()))
            }
        }, enabled = !vm.loading, modifier = Modifier.fillMaxWidth().height(50.dp)) {
            if (vm.loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary) else Text(t("Check PNR"))
        }
        vm.error?.let {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(t(it), Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
        vm.result?.let { r -> PnrResultCard(r, nav, chart, onShare = {
            shareText(ctx, "PNR ${r.pnr}\n${r.trainNo} ${r.trainName}\n${r.journeyDate} ${r.boarding} → ${r.upto} (${r.cls})\n" +
                r.passengers.joinToString("\n") { "P${it.serial}: ${it.current}" } + "\n$chartLbl: ${r.chartStatus}")
        }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PnrResultCard(r: PnrStatus, nav: MainViewModel, chart: AppViewModel, onShare: () -> Unit) {
    Card {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CodeBadge(r.trainNo)
                Spacer(Modifier.size(10.dp))
                Text(r.trainName, fontWeight = FontWeight.SemiBold)
            }
            Text("${r.journeyDate} · ${r.boarding} → ${r.upto} · ${r.cls} · ${r.quota}", style = MaterialTheme.typography.bodyMedium)
            Text(
                "${t("Chart")}: ${r.chartStatus.ifEmpty { "-" }}",
                color = if (r.chartPrepared) VacantGreen else Color(0xFFB07800), fontWeight = FontWeight.SemiBold,
            )
            if (r.fare.isNotEmpty()) Text("${t("Fare")}: ₹${r.fare}", style = MaterialTheme.typography.bodySmall)
            HorizontalDivider()
            Row {
                Text("#", Modifier.width(28.dp), style = MaterialTheme.typography.labelMedium)
                Text(t("Booking status"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Text(t("Current status"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            }
            r.passengers.forEach { p ->
                Row {
                    Text(p.serial, Modifier.width(28.dp))
                    Text(p.booking, Modifier.weight(1f))
                    Text(
                        p.current, Modifier.weight(1f), fontWeight = FontWeight.SemiBold,
                        color = when {
                            p.current.startsWith("CNF") || p.current.contains("/") -> VacantGreen
                            p.current.contains("RAC") -> Color(0xFFB07800)
                            else -> LateRed
                        },
                    )
                }
            }
            HorizontalDivider()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    chart.prefill(r.trainNo, r.boarding, r.upto, parsePnrDate(r.journeyDate), r.cls, autoSearch = true)
                    nav.goTab(Tab.Seats)
                }) { Text(t("Find vacant seats")) }
                OutlinedButton(onClick = { nav.open(Route.Live(r.trainNo)) }) { Text(t("Live status")) }
                OutlinedButton(onClick = onShare) { Text(t("Share")) }
            }
            if (r.passengers.any { !it.current.startsWith("CNF") }) {
                Text(
                    t("RAC or waiting list? After the chart is prepared, use Find vacant seats to see empty berths you can ask the TTE for."),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
fun TripsTab(nav: MainViewModel, chart: AppViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(t("Trips"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(t("Saved PNRs"), style = MaterialTheme.typography.titleMedium)
        if (nav.trips.isEmpty()) Text(t("PNRs you check are saved here."), style = MaterialTheme.typography.bodySmall)
        nav.trips.forEach { tr ->
            Card(onClick = { nav.pendingPnr = tr.pnr; nav.goTab(Tab.Pnr) }) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("PNR ${tr.pnr}", fontWeight = FontWeight.Bold)
                        Text("${tr.trainNo} ${tr.trainName}", style = MaterialTheme.typography.bodyMedium)
                        Text("${tr.date} · ${tr.from} → ${tr.to} · ${tr.cls}", style = MaterialTheme.typography.bodySmall)
                        if (tr.lastStatus.isNotEmpty()) Text("${t("Last status")}: ${tr.lastStatus}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { nav.removeTrip(tr.pnr) }) { Icon(Icons.Default.Delete, t("Remove")) }
                }
            }
        }
        Text(t("My routes"), style = MaterialTheme.typography.titleMedium)
        if (nav.routes.isEmpty()) Text(t("Tap \"Save as my route\" on a journey path to keep it here."), style = MaterialTheme.typography.bodySmall)
        nav.routes.forEach { rt ->
            Card(onClick = {
                chart.prefill(rt.trainNo, rt.from, rt.to, runCatching { LocalDate.parse(rt.date) }.getOrNull(), null, autoSearch = true)
                nav.goTab(Tab.Seats)
            }) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${rt.trainNo} ${rt.trainName}", fontWeight = FontWeight.Bold)
                        Text("${rt.date} · ${rt.from} → ${rt.to}", style = MaterialTheme.typography.bodySmall)
                        Text(rt.legs, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { nav.removeRoute(rt.savedAt) }) { Icon(Icons.Default.Delete, t("Remove")) }
                }
            }
        }
        Text(t("Seat searches"), style = MaterialTheme.typography.titleMedium)
        if (nav.journeys.isEmpty()) Text(t("Journeys you search for vacant seats appear here."), style = MaterialTheme.typography.bodySmall)
        nav.journeys.forEach { j ->
            Card(onClick = {
                chart.prefill(j.trainNo, j.from, j.to, runCatching { LocalDate.parse(j.date) }.getOrNull(), null, autoSearch = true)
                nav.goTab(Tab.Seats)
            }) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${j.trainNo} ${j.trainName}", fontWeight = FontWeight.Bold)
                        Text("${j.date} · ${j.from} → ${j.to} · ${t("dep")} ${j.departure}", style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { nav.toggleAlert(j) }) {
                        Icon(if (j.alert) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone, t("Chart alert"))
                    }
                    IconButton(onClick = { nav.removeJourney(j) }) { Icon(Icons.Default.Delete, t("Remove")) }
                }
            }
        }
    }
}
