package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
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
import androidx.compose.material3.Surface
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp

/** Best-effort parse of the PNR journey date (formats vary). */
fun parsePnrDate(s: String): LocalDate? {
    val clean = s.trim()
    val patterns = listOf("MMM d, yyyy h:mm:ss a", "MMM d, yyyy", "dd-MM-yyyy", "d-M-yyyy", "dd/MM/yyyy", "yyyy-MM-dd", "dd-MMM-yyyy")
    for (p in patterns) {
        safely {
            val f = DateTimeFormatter.ofPattern(p, Locale.ENGLISH)
            return if (p.contains("h:")) java.time.LocalDateTime.parse(clean, f).toLocalDate() else LocalDate.parse(clean, f)
        }
    }
    Regex("""([A-Za-z]{3}) (\d{1,2}), (\d{4})""").find(clean)?.let { m ->
        return safely { LocalDate.parse("${m.groupValues[1]} ${m.groupValues[2]}, ${m.groupValues[3]}", DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)) }.getOrNull()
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
        // From Trips or a "Chart is out" notification: the number filled in and a fresh picture to answer.
        nav.pendingPnr?.let { vm.pnr = it; nav.pendingPnr = null; vm.loadCaptcha() }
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
        PrimaryCta(t("Check PNR"), null, loading = vm.loading, onClick = {
            vm.check { r ->
                nav.saveTrip(SavedTrip(r.pnr, r.trainNo, r.trainName, r.journeyDate, r.boarding, r.upto, r.cls, r.passengers.joinToString { it.current }, System.currentTimeMillis()))
            }
        })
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
                        color = pnrColor(p.current),
                    )
                }
            }
            HorizontalDivider()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    chart.prefill(r.trainNo, r.boarding, r.upto, parsePnrDate(r.journeyDate), r.cls, autoSearch = true)
                    nav.goTab(Tab.Seats)
                }) { Text(t("Find vacant seats")) }
                OutlinedButton(onClick = { nav.open(Route.Live(r.trainNo)) }) { Text(t("Live status")) }
                OutlinedButton(onClick = onShare) { Text(t("Share")) }
            }
            if (r.chartPrepared && r.passengers.any { com.livechart.app.work.BackgroundWorker.waiting(it.current) }) {
                StillWaitingCard(r) {
                    chart.prefill(r.trainNo, r.boarding, r.upto, parsePnrDate(r.journeyDate), r.cls, autoSearch = true)
                    nav.goTab(Tab.Seats)
                }
            } else if (r.passengers.any { !it.current.startsWith("CNF") }) {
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
    var confirmClear by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🧳", fontSize = 30.sp)
            Spacer(Modifier.width(8.dp))
            Text(t("Trips"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
            Text(" ✨", fontSize = 16.sp)
        }
        // Saved PNRs
        SectionCard {
            CardTitle("🎫", t("Saved PNRs"), if (nav.trips.isEmpty()) t("PNRs you check are saved here.") else null)
            nav.trips.forEach { tr ->
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { nav.pendingPnr = tr.pnr; nav.goTab(Tab.Pnr) }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("PNR ${tr.pnr}", fontWeight = FontWeight.Bold)
                        Text("${tr.trainNo} · ${tr.trainName.toTitleCase()}", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${tr.date} · ${tr.from} → ${tr.to} · ${tr.cls}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (tr.lastStatus.isNotEmpty()) Text("${t("Last status")}: ${tr.lastStatus}", style = MaterialTheme.typography.bodySmall, color = Brand.blue, fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onClick = { nav.removeTrip(tr.pnr) }) { Icon(Icons.Outlined.Delete, t("Remove"), tint = Brand.red) }
                }
            }
            Spacer(Modifier.height(12.dp))
            DashedAction(t("Add PNR to track status"), Icons.Default.Add, { nav.goTab(Tab.Pnr) })
        }
        OfflineTripsSection(nav)
        WatchesSection(nav, chart)
        // My routes
        SectionCard {
            CardTitle("📍", t("My routes"), if (nav.routes.isEmpty()) t("Tap \"Save as my route\" on a journey path to keep it here.") else null)
            nav.routes.forEach { rt ->
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                    chart.prefill(rt.trainNo, rt.from, rt.to, safely { LocalDate.parse(rt.date) }.getOrNull(), null, autoSearch = true)
                    nav.goTab(Tab.Seats)
                }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${rt.trainNo} · ${rt.trainName.uppercase()}", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${prettyDate(rt.date)} · ${rt.from} → ${rt.to}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(rt.legs, style = MaterialTheme.typography.bodySmall, color = Brand.blue, fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onClick = { nav.removeRoute(rt.savedAt) }) { Icon(Icons.Outlined.Delete, t("Remove"), tint = Brand.red) }
                }
            }
        }
        // Seat searches
        SectionTitle(t("Seat searches"), if (nav.journeys.isNotEmpty()) t("Clear all") else null) { confirmClear = true }
        if (nav.journeys.isEmpty()) Text(t("Journeys you search for vacant seats appear here."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        nav.journeys.forEach { j ->
            SectionCard(onClick = {
                chart.prefill(j.trainNo, j.from, j.to, safely { LocalDate.parse(j.date) }.getOrNull(), null, autoSearch = true)
                nav.goTab(Tab.Seats)
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        // The train itself opens its live status; the rest of the card searches the seats again.
                        Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { nav.open(Route.Live(j.trainNo, null, j.from, j.to, j.date)) }, verticalAlignment = Alignment.CenterVertically) {
                            Text("🚆", fontSize = 15.sp)
                            Spacer(Modifier.width(6.dp))
                            Text("${j.trainNo} · ${j.trainName.ifBlank { t("Train") }.uppercase()}", fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Train, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(4.dp))
                            Text("${j.from} → ${j.to} · ${prettyDate(j.date)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (j.departure.isNotBlank()) {
                                Text("  ·  ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Icon(Icons.Outlined.Schedule, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(3.dp))
                                Text("${t("dep")} ${j.departure}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    IconButton(onClick = { nav.toggleAlert(j) }) {
                        Icon(if (j.alert) Icons.Default.NotificationsActive else Icons.Outlined.Notifications, t("Chart alert"), tint = Color(0xFFE0A100))
                    }
                    IconButton(onClick = { nav.removeJourney(j) }) { Icon(Icons.Outlined.Delete, t("Remove"), tint = Brand.red) }
                }
                // Upcoming journeys: wake-me alarm, Tatkal reminder and share in one row.
                val day = safely { LocalDate.parse(j.date) }.getOrNull()
                if (day != null && !day.isBefore(todayIst())) {
                    val src = if (j.srcDepartureMs > 0) java.time.Instant.ofEpochMilli(j.srcDepartureMs).atZone(com.livechart.app.data.TimeUtil.IST).toLocalDate() else null
                    val ticket = nav.trips.firstOrNull { it.trainNo == j.trainNo && parsePnrDate(it.date) == day }
                    Spacer(Modifier.height(8.dp))
                    JourneyActions(nav, JourneyRef(j.trainNo, j.trainName, j.from, j.to, j.date, src, ticket?.cls, hasTicket = ticket != null)) {
                        "🚆 ${j.trainNo} ${j.trainName} · ${j.from} → ${j.to} · ${prettyDate(j.date)}" + (if (j.departure.isNotBlank()) " · ${j.departure}" else "") +
                            (ticket?.let { "\nPNR ${it.pnr}: ${it.lastStatus}" } ?: "") + "\n— Livechart"
                    }
                }
            }
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(t("Clear all seat searches?")) },
        text = { Text(t("They are removed from this phone, and their chart alerts stop.")) },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(t("Cancel")) } },
        confirmButton = { TextButton(onClick = { confirmClear = false; nav.clearJourneys() }) { Text(t("Clear all"), color = Brand.red, fontWeight = FontWeight.Bold) } },
    )
}

/** "2026-12-15" -> "Tue, 15 Dec". */
private fun prettyDate(iso: String): String =
    safely { LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)) }.getOrDefault(iso)

@Composable
private fun CardTitle(emoji: String, title: String, sub: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(emoji, fontSize = 22.sp)
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
    if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
}


/**
 * The chart is out and the ticket is still RAC or waitlisted: vacant berths in the ticket's class on the passenger's
 * stretch, counted from the chart saved on the phone when there is one, with one tap to see them.
 */
@Composable
private fun StillWaitingCard(r: PnrStatus, onSeats: () -> Unit) {
    val ctx = LocalContext.current
    val cls = r.cls.trim().uppercase()
    val counts by androidx.compose.runtime.produceState<Pair<Int, Int>?>(null, r.pnr, r.chartStatus) {
        value = safely {
            val date = parsePnrDate(r.journeyDate) ?: return@safely null
            val saved = ChartCache.get(ctx, r.trainNo, date, r.boarding) ?: return@safely null
            if (saved.classes != null && cls !in saved.classes) return@safely null
            val s = com.livechart.app.data.IrctcClient(ctx).schedule(r.trainNo)
            val b = s.stations.indexOfFirst { it.code == r.boarding }
            val d = s.stations.indexOfFirst { it.code == r.upto }
            if (b < 0 || d <= b) return@safely null
            val hits = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { hitsOf(saved.read, s, b, d) }.filter { it.cls == cls }
            hits.size to hits.count { it.whole }
        }.getOrNull()
    }
    Surface(color = soft(Brand.green, 0.10f), shape = RoundedCornerShape(14.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Brand.green.copy(alpha = 0.35f))) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(t("Chart is out and your ticket is still RAC or waitlisted"), fontWeight = FontWeight.Bold)
            val c = counts
            Text(
                if (c != null) t("{0} berths free in {1} on your stretch ({2} the whole way). Show them to the TTE.").withArgs("${c.first}", cls, "${c.second}")
                else t("See the vacant berths in {0} on your stretch and ask the TTE for one.").withArgs(cls),
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = onSeats, colors = solidButton(Brand.green), modifier = Modifier.fillMaxWidth()) {
                Text(t("Show vacant seats in {0}").withArgs(cls), fontWeight = FontWeight.Bold)
            }
        }
    }
}


/** Green only for a confirmed berth (CNF, or a coach/berth such as "B2/17"); RAC amber; waitlist and others red. */
internal fun pnrColor(status: String): Color {
    val u = status.uppercase()
    return when {
        com.livechart.app.work.BackgroundWorker.waiting(u) && "RAC" in u -> Color(0xFFB07800)
        com.livechart.app.work.BackgroundWorker.waiting(u) -> LateRed
        u.startsWith("CNF") || Regex("""^[A-Z]{1,3}\d{1,2}/\d+""").containsMatchIn(u) -> VacantGreen
        else -> LateRed
    }
}
