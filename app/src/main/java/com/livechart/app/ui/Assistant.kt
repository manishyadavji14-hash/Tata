package com.livechart.app.ui

import android.app.DownloadManager
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.livechart.app.data.LocalLlm
import com.livechart.app.domain.Journey
import com.livechart.app.domain.Planner
import com.livechart.app.domain.classRank
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class ChatMsg(val fromUser: Boolean, val text: String, val source: String = "")

/** Compact facts about the current chart, used by both the quick answers and the AI. */
object ChartFacts {
    fun build(r: ChartResult): String {
        val b = r.boardIdx; val d = r.destIdx
        val touching = r.vacancies.filter { Journey.touches(it, b, d) }
        val whole = touching.filter { Journey.covers(it, b, d) }.sortedWith(Planner.seatOrder(r.homeClass))
        val legs = Journey.freePerLeg(r.vacancies, b, d)
        val tight = legs.withIndex().minByOrNull { it.value }
        val byClass = Journey.byClass(r.vacancies, b, d, r.homeClass)
        val paths = Journey.paths(r.vacancies, b, d, r.homeClass, max = 3)
        return buildString {
            appendLine("Train ${r.composition.trainNo} ${r.composition.trainName}. Journey ${r.stations[b].name} (${r.code(b)}) to ${r.stations[d].name} (${r.code(d)}), ${d - b} station hops.")
            appendLine("Chart ${r.chartType} prepared at ${r.composition.remote}. Chart 1: ${r.composition.chartOneDate ?: "not prepared"}. Chart 2: ${r.composition.chartTwoDate ?: "not prepared"}.")
            appendLine("Passenger's class: ${r.homeClass ?: "not set"}.")
            appendLine("Berths free the whole way: ${whole.size}. Free part of the way: ${touching.size - whole.size}.")
            appendLine("By class (whole/part): " + byClass.joinToString { "${it.cls} ${it.whole}/${it.part}" } + ".")
            if (whole.isNotEmpty()) appendLine("Best whole-way berths: " + whole.take(5).joinToString { "${it.coach} berth ${it.berthNo} ${berthName(it.berthCode)} (${it.cls})" } + ".")
            if (tight != null) appendLine("Tightest stretch: ${r.code(b + tight.index)} to ${r.code(b + tight.index + 1)} with ${tight.value} free berths.")
            paths.forEachIndexed { i, p ->
                appendLine("Path ${i + 1}: " + p.legs.joinToString(" then ") { "${it.seat.coach}/${it.seat.berthNo} from ${r.code(it.boardIdx)} to ${r.code(it.leaveIdx)}" } +
                    if (p.gaps.isNotEmpty()) " (no seat on " + p.gaps.joinToString { "${r.code(it.fromIdx)}-${r.code(it.toIdx)}" } + ")" else "")
            }
            if (r.failedClasses.isNotEmpty()) appendLine("Classes not loaded: ${r.failedClasses.joinToString()}.")
        }
    }

    /** Instant answers that need no AI model. */
    fun quick(r: ChartResult?, q: Int): String {
        if (r == null && q != 4 && q != 5 && q != 6) return "Search vacant seats for a train first (Seats tab), then ask again. I explain the chart you are looking at."
        return when (q) {
            0 -> {
                r!!
                val b = r.boardIdx; val d = r.destIdx
                val whole = r.vacancies.filter { Journey.covers(it, b, d) }.sortedWith(Planner.seatOrder(r.homeClass))
                val mine = whole.filter { it.cls == r.homeClass }
                when {
                    mine.isNotEmpty() -> "In your class (${r.homeClass}) ${mine.size} berths are free all the way. Try ${mine.take(3).joinToString { "${it.coach} berth ${it.berthNo} (${berthName(it.berthCode)})" }}. Lower berths are easiest to ask the TTE for."
                    whole.isNotEmpty() -> "No whole-way berth in ${r.homeClass ?: "your class"}, but ${whole.size} in other classes, e.g. ${whole.take(3).joinToString { "${it.coach} ${it.berthNo} (${it.cls})" }}. Another class needs the TTE's permission and may need a fare difference."
                    else -> {
                        val p = Journey.paths(r.vacancies, b, d, r.homeClass, 1).firstOrNull()
                        if (p == null) "No vacant berth touches your stretch in this chart. Check again after the next chart."
                        else "No single berth is free the whole way. Best plan: " + p.legs.joinToString(", then ") { "${it.seat.coach} ${it.seat.berthNo} from ${r.code(it.boardIdx)} to ${r.code(it.leaveIdx)}" } + "."
                    }
                }
            }
            1 -> {
                r!!
                val own = r.homeClass?.let { c -> Journey.paths(r.vacancies.filter { it.cls == c }, r.boardIdx, r.destIdx, c, 3) }.orEmpty()
                val paths = own.takeIf { it.any { p -> p.whole } } ?: Journey.paths(r.vacancies, r.boardIdx, r.destIdx, r.homeClass, 3)
                val prefix = if (r.homeClass != null && paths !== own) "Not possible within ${r.homeClass} alone. " else if (r.homeClass != null) "In ${r.homeClass}: " else ""
                prefix + when {
                    paths.isEmpty() -> "No vacant seat on your stretch in this chart."
                    paths.first().direct -> "No change needed: ${paths.first().legs.first().seat.let { "${it.coach} berth ${it.berthNo}" }} is free for your whole journey."
                    paths.first().whole -> "Yes, ${paths.first().changes} change. " + paths.first().legs.joinToString(" → ") { "${it.seat.coach} ${it.seat.berthNo} till ${r.code(it.leaveIdx)}" } + ". See the Paths tab for more options."
                    else -> "Seats cover only part of your trip. " + paths.first().gaps.joinToString { "No seat from ${r.code(it.fromIdx)} to ${r.code(it.toIdx)}" } + "."
                }
            }
            2 -> {
                r!!
                val c = r.vacancies.filter { Journey.covers(it, r.boardIdx, r.destIdx) }.groupBy { it.cls to it.coach }.maxByOrNull { it.value.size }
                if (c == null) "No coach has a berth free for your whole stretch."
                else "${c.key.second} (${c.key.first}) has the most room: ${c.value.size} berths free all the way. Open it in All Seats to see the layout."
            }
            3 -> {
                r!!
                val legs = Journey.freePerLeg(r.vacancies, r.boardIdx, r.destIdx)
                val tight = legs.withIndex().minByOrNull { it.value } ?: return "Not enough data."
                val loose = legs.withIndex().maxByOrNull { it.value }!!
                if (tight.value == loose.value) return "Free berths stay the same (${tight.value}) on every stretch of your journey."
                "Most crowded between ${r.stations[r.boardIdx + tight.index].name} and ${r.stations[r.boardIdx + tight.index + 1].name} (${tight.value} free). Most room between ${r.stations[r.boardIdx + loose.index].name} and ${r.stations[r.boardIdx + loose.index + 1].name} (${loose.value} free)."
            }
            4 -> "Chart 1 is made about 4 hours before the train leaves its first station. Chart 2 is made about 30 minutes before departure, after current bookings and cancellations. Big stations down the route make their own charts, so free berths can change at each one." +
                (r?.let { " This train: Chart 1 ${it.composition.chartOneDate ?: "not ready"}, Chart 2 ${it.composition.chartTwoDate ?: "not ready yet"}." } ?: "")
            5 -> "Berth codes: L lower, M middle, U upper, R side lower, P side upper, D side middle. Chair cars: W window, M middle, S/A aisle. Green = free the whole way, amber = free part of the way."
            else -> "Vacant berths are allotted by the TTE, usually first to RAC and waiting-list passengers. Show the TTE the berth number from the chart and ask. Sitting in a higher class needs a valid ticket or paying the fare difference."
        }
    }

    val QUICK = listOf(
        "Which seat is best for me?", "Will I need to change seats?", "Which coach has the most room?",
        "Where does the train get full?", "Explain chart 1 and chart 2", "What do berth codes mean?", "Can I take a vacant berth?",
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantScreen(nav: MainViewModel, chart: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val r = chart.result
    val msgs = remember { mutableStateListOf<ChatMsg>() }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var installed by remember { mutableStateOf(LocalLlm.installed(ctx)) }
    var dl by remember { mutableStateOf(LocalLlm.progress(ctx)) }
    var confirmDl by remember { mutableStateOf(false) }
    val hi = LocalHindi.current
    val list = rememberLazyListState()

    LaunchedEffect(Unit) {
        while (true) {
            dl = LocalLlm.progress(ctx)
            installed = LocalLlm.installed(ctx)
            delay(1000)
        }
    }
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) list.animateScrollToItem(msgs.lastIndex) }

    fun send(text: String) {
        if (text.isBlank() || busy) return
        msgs += ChatMsg(true, text)
        input = ""
        val idx = ChartFacts.QUICK.indexOf(text)
        if (idx >= 0 && !installed) { msgs += ChatMsg(false, ChartFacts.quick(r, idx), "Quick answer"); return }
        if (!installed) {
            msgs += ChatMsg(false, "For free questions, download the offline AI model (about 550 MB, once). Meanwhile try the quick questions above.", "Livechart")
            return
        }
        busy = true
        msgs += ChatMsg(false, "…", "On-device AI")
        val at = msgs.lastIndex
        scope.launch {
            try {
                val system = "You are the helper inside Livechart, an Indian Railways vacant-berth app. Answer in 2-5 short sentences" +
                    (if (hi) " in simple Hindi" else " in simple English") +
                    ". Use only the chart facts given. If the facts do not answer it, say so. The TTE allots vacant berths; never promise a seat."
                val facts = r?.let { ChartFacts.build(it) } ?: "No chart is open."
                val quickHint = if (idx >= 0) "\nHelpful pre-computed answer: " + ChartFacts.quick(r, idx) else ""
                LocalLlm.ask(ctx, system, "Chart facts:\n$facts$quickHint\n\nQuestion: $text") { part -> msgs[at] = ChatMsg(false, part.ifEmpty { "…" }, "On-device AI") }
            } catch (e: Exception) {
                msgs[at] = ChatMsg(false, (if (idx >= 0) ChartFacts.quick(r, idx) + "\n\n" else "") + (e.message ?: "AI failed."), "Quick answer")
            } finally {
                busy = false
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
            title = {
                Column {
                    Text(t("Ask Livechart"), fontWeight = FontWeight.Bold)
                    Text(
                        (if (installed) t("Offline AI ready") else t("Quick answers · AI not downloaded")) +
                            (r?.let { " · ${it.composition.trainNo} ${it.code(it.boardIdx)}→${it.code(it.destIdx)}" } ?: ""),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                    )
                }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            // Model card
            Surface(
                Modifier.fillMaxWidth().padding(12.dp), shape = RoundedCornerShape(16.dp),
                color = Color.Transparent,
            ) {
                Box(Modifier.background(Brush.horizontalGradient(listOf(Color(0xFF3949AB), Color(0xFF8E24AA))), RoundedCornerShape(16.dp)).padding(14.dp)) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AutoAwesome, null, tint = Color.White)
                            Spacer(Modifier.width(8.dp))
                            Text(t("Offline AI (Qwen2.5 0.5B)"), color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            if (installed) TextButton(onClick = { LocalLlm.delete(ctx); installed = false }) { Text(t("Delete"), color = Color.White) }
                        }
                        val d = dl
                        when {
                            installed -> Text(t("Runs fully on your phone. Your chart never leaves the device."), color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodySmall)
                            d != null && d.status in listOf(DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PENDING, DownloadManager.STATUS_PAUSED) -> {
                                Text("${t("Downloading")} ${d.done / 1_000_000} / ${d.total / 1_000_000} MB" + if (d.status == DownloadManager.STATUS_PAUSED) " · " + t("paused (waiting for network)") else "", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                LinearProgressIndicator(progress = { (d.done.toFloat() / d.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), color = Color.White, trackColor = Color.White.copy(alpha = 0.3f))
                                TextButton(onClick = { LocalLlm.cancelDownload(ctx) }) { Text(t("Cancel"), color = Color.White) }
                            }
                            else -> {
                                Text(t("Optional. Download once (about 550 MB, Wi-Fi recommended) to ask anything about your chart offline. Quick answers work without it."), color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodySmall)
                                if (d?.status == DownloadManager.STATUS_FAILED) Text(t("Last download failed. Try again."), color = Color(0xFFFFCDD2), style = MaterialTheme.typography.labelSmall)
                                Button(onClick = { confirmDl = true }, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF3949AB)), modifier = Modifier.padding(top = 6.dp)) {
                                    Icon(Icons.Default.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Download AI model"))
                                }
                            }
                        }
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChartFacts.QUICK.forEach { q -> AssistChip(onClick = { send(q) }, label = { Text(t(q)) }, leadingIcon = { Icon(Icons.Default.Bolt, null, Modifier.size(16.dp), tint = PartTint) }) }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (msgs.isEmpty()) item {
                    Text(
                        if (r == null) t("Open a chart in the Seats tab, then ask about seats, coaches and seat changes.") else t("Ask about this chart, or tap a quick question."),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(msgs.size) { i ->
                    val m = msgs[i]
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (m.fromUser) Indigo else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.widthIn(max = 320.dp),
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(m.text, color = if (m.fromUser) Color.White else MaterialTheme.colorScheme.onSurface)
                                if (m.source.isNotEmpty()) Text(t(m.source), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text(t("Ask about seats, coaches, charts…")) }, maxLines = 3, shape = RoundedCornerShape(24.dp))
                Spacer(Modifier.width(8.dp))
                FilledIconButton(onClick = { send(input.trim()) }, enabled = !busy && input.isNotBlank()) {
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.AutoMirrored.Filled.Send, t("Send"))
                }
            }
        }
    }
    if (confirmDl) AlertDialog(
        onDismissRequest = { confirmDl = false },
        icon = { Icon(Icons.Default.Download, null) },
        title = { Text(t("Download AI model?")) },
        text = { Text(t("About 550 MB from Hugging Face (Qwen2.5-0.5B-Instruct, Apache 2.0). Use Wi-Fi if you can. It is stored only on this phone and you can delete it any time.")) },
        dismissButton = { TextButton(onClick = { confirmDl = false }) { Text(t("Cancel")) } },
        confirmButton = { TextButton(onClick = { confirmDl = false; LocalLlm.startDownload(ctx) }) { Text(t("Download")) } },
    )
}
