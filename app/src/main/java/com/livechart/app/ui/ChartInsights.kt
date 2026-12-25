package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.livechart.app.data.HistoryStore
import com.livechart.app.data.Snapshot
import com.livechart.app.domain.Journey
import com.livechart.app.domain.Vacancy
import com.livechart.app.domain.classRank

// ------------------------------------------------------------------ quotas

/** Quotas whose unused berths the TTE may give out after departure (general and RAC berths are not "held"). */
private val QUOTA_NAMES = mapOf(
    "TQ" to "Tatkal", "PT" to "Premium Tatkal", "HO" to "Headquarters (emergency)", "DF" to "Defence", "FT" to "Foreign tourist",
    "LD" to "Ladies", "SS" to "Senior citizen", "HP" to "Divyang", "PH" to "Divyang", "DP" to "Duty pass", "YU" to "Yuva",
    "PQ" to "Pooled quota", "RL" to "Remote location", "RS" to "Roadside station", "TTE" to "TTE",
)

fun heldQuota(q: String): Boolean = q.trim().uppercase().let { it.isNotEmpty() && it !in setOf("GN", "CK", "RAC", "RC", "NA", "-") }

fun quotaName(q: String): String = QUOTA_NAMES[q.trim().uppercase()] ?: q.trim().uppercase()

/** Berth sheet: what a quota on a free berth means for the passenger. */
@Composable
fun QuotaNote(quotas: Set<String>) {
    val held = quotas.filter { heldQuota(it) }
    if (held.isEmpty()) return
    val hi = LocalHindi.current
    NoteBox(
        t("Held under {0} quota. Unused quota berths are often given out by the TTE once the train has left; ask early.")
            .withArgs(held.joinToString(", ") { "${Lang.t(hi, quotaName(it))} (${it.uppercase()})" }),
        Brand.lavender, "🎟️",
    )
}

// ------------------------------------------------------------------ what changed between charts

/** Berths on the stretch in one snapshot ("cls|coach|berth"). */
internal fun berthsOnStretch(s: Snapshot, idx: Map<String, Int>, b: Int, d: Int): Set<String> = s.segments.mapNotNull { k ->
    val p = k.split("|")
    if (p.size < 5) return@mapNotNull null
    val f = idx[p[3]] ?: return@mapNotNull null
    val tt = idx[p[4]] ?: return@mapNotNull null
    if (f < d && tt > b) "${p[0]}|${p[1]}|${p[2]}" else null
}.toSet()

/**
 * The snapshot of the chart on screen and the latest snapshot of the chart before it (chart 1, or the previous
 * charting station). Null when only one chart was ever read.
 */
internal fun previousChart(history: List<Snapshot>, chartType: Int, remote: String): Pair<Snapshot, Snapshot>? {
    val cur = history.lastOrNull { it.chartType == chartType && it.remote.equals(remote, true) } ?: return null
    val prev = history.lastOrNull { (it.chartType != chartType || !it.remote.equals(remote, true)) && it.fetchedAt <= cur.fetchedAt } ?: return null
    return cur to prev
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartChangeCard(r: ChartResult, onBerth: (String, String, Int) -> Unit) {
    val ctx = LocalContext.current
    val history by produceState(r.history, r.composition.trainStartDate, r.fetchedAt) {
        value = safely { HistoryStore(ctx).load(r.composition.trainNo, r.composition.trainStartDate, r.code(r.boardIdx)) }.getOrDefault(r.history).ifEmpty { r.history }
    }
    val pair = remember(history, r.chartType) { previousChart(history, r.chartType, r.composition.remote) } ?: return
    val (cur, prev) = pair
    val idx = remember(r) { ChartEngine.stationIndex(r.schedule) }
    val now = remember(cur) { berthsOnStretch(cur, idx, r.boardIdx, r.destIdx) }
    val before = remember(prev) { berthsOnStretch(prev, idx, r.boardIdx, r.destIdx) }
    val freed = (now - before).sortedWith(compareBy({ classRank(it.substringBefore("|")) }, { it }))
    val taken = before - now
    val label = if (prev.chartType != cur.chartType) t("Since chart {0}").withArgs("${prev.chartType}") else t("Since the chart of {0}").withArgs(prev.remote)
    Surface(color = soft(Brand.teal, 0.08f), shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, Brand.teal.copy(alpha = 0.3f))) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("🔄 $label · " + t("{0} freed, {1} taken").withArgs("${freed.size}", "${taken.size}"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
            Text(t("Berths on your stretch, compared with the chart read {0}.").withArgs(clock(prev.fetchedAt)), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (freed.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                freed.take(24).forEach { k ->
                    val p = k.split("|")
                    Surface(onClick = { onBerth(p[0], p[1], p[2].toInt()) }, shape = RoundedCornerShape(8.dp), color = soft(FreeTint, 0.14f)) {
                        Text("${p[1]} ${p[2]}", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = FreeTint, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (freed.size > 24) Text("+${freed.size - 24}", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

// ------------------------------------------------------------------ upgrade

@Composable
private fun UpgradeCard(vm: AppViewModel, r: ChartResult, onClass: (String) -> Unit) {
    val home = r.homeClass ?: ComfortPrefs.current.classes.singleOrNull() ?: return
    val whole = r.fullSeats.groupBy { it.cls }.mapValues { (_, l) -> l.distinctBy { it.coach to it.berthNo }.size }
    if ((whole[home] ?: 0) > 0) return
    // Higher classes (classRank: lower = higher class) with a berth free the whole way.
    val up = whole.filter { (c, n) -> n > 0 && classRank(c) < classRank(home) }.toList().sortedBy { classRank(it.first) }.reversed()
    if (up.isEmpty()) return
    val (cls, n) = up.first()
    val diff by produceState<Int?>(null, cls, home) { value = vm.fareDifference(home, cls) }
    Surface(onClick = { onClass(cls) }, color = soft(Brand.peach, 0.09f), shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, Brand.peach.copy(alpha = 0.35f))) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text("⬆️ " + t("No {0} berth the whole way, but {1} has {2}").withArgs(home, cls, "$n"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
            Text(
                (diff?.let { t("About ₹{0} more per person (IRCTC fare). ").withArgs("$it") } ?: "") +
                    t("Ask the TTE to move you to {0} and pay the difference.").withArgs(cls) +
                    if (up.size > 1) " " + t("Also free: {0}.").withArgs(up.drop(1).joinToString(", ") { "${it.first} ${it.second}" }) else "",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ------------------------------------------------------------------ show the TTE

/** Free berths the passenger can ask for: the comfort ones first, whole way first, lower berths first. */
internal fun tteList(r: ChartResult, c: ComfortPref, max: Int = 10): List<Pair<Vacancy, Boolean>> {
    val b = r.boardIdx; val d = r.destIdx
    val rows = r.vacancies.filter { Journey.touches(it, b, d) }.groupBy { Triple(it.cls, it.coach, it.berthNo) }
        .map { (_, l) -> l.first() to l.any { Journey.covers(it, b, d) } }
    return rows.sortedWith(compareBy(
        { if (c.allowsClass(it.first.cls) && c.allowsBerth(it.first.berthCode)) 0 else 1 },
        { if (it.second) 0 else 1 },
        { if (r.homeClass != null && it.first.cls == r.homeClass) 0 else 1 },
        { if (berthKind(it.first.berthCode).let { k -> k == BerthKind.Lower || k == BerthKind.SideLower }) 0 else 1 },
    )).take(max)
}

@Composable
fun TteDialog(vm: AppViewModel, r: ChartResult, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val list = remember(r) { tteList(r, ComfortPrefs.current) }
    val c = r.composition
    val chartAt = chartClock(if (r.chartType == 2) c.chartTwoDate else c.chartOneDate)
    val from = r.code(r.boardIdx); val to = r.code(r.destIdx)
    val dateText = vm.date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH))
    val hiNow = LocalHindi.current
    val en = "Sir, as per the IRCTC chart (chart ${r.chartType}, $chartAt), these berths are vacant on my journey $from to $to. Please allot me one."
    val hiLine = "सर, IRCTC चार्ट (चार्ट ${r.chartType}, $chartAt) के अनुसार मेरी यात्रा $from से $to पर ये बर्थ खाली हैं। कृपया मुझे एक बर्थ दे दें।"
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.White) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${c.trainNo} · ${c.trainName.ifBlank { r.schedule.trainName }.uppercase()}", color = Color(0xFF172033), fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, t("Close"), tint = Color(0xFF172033)) }
                }
                Text("$from → $to · $dateText", color = Color(0xFF172033), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(en, color = Color(0xFF172033), fontSize = 17.sp)
                Text(hiLine, color = Color(0xFF172033), fontSize = 17.sp)
                if (list.isEmpty()) Text(t("No vacant berth on your stretch in this chart."), color = Color(0xFFB00020), fontSize = 18.sp)
                list.forEach { (v, whole) ->
                    Surface(color = if (whole) Color(0xFFE3F6EC) else Color(0xFFFFF4D6), shape = RoundedCornerShape(12.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${v.coach}  ${v.berthNo}", color = Color(0xFF172033), fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                            Column(horizontalAlignment = Alignment.End) {
                                Text("${v.cls} · ${berthName(v.berthCode)}", color = Color(0xFF172033), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (whole) "$from → $to" else "${r.code(maxOf(v.fromIdx, r.boardIdx))} → ${r.code(minOf(v.toIdx, r.destIdx))}",
                                    color = if (whole) Color(0xFF0E6B43) else Color(0xFF8A5A00), fontSize = 14.sp,
                                )
                            }
                        }
                    }
                }
                Text(t("Data: IRCTC reservation chart, read by Livechart. The TTE decides who gets a berth."), color = Color(0xFF5B6478), fontSize = 12.sp, textAlign = TextAlign.Start)
                OutlinedButton(onClick = {
                    val text = "${c.trainNo} $from→$to $dateText\n$en\n" + list.joinToString("\n") { (v, w) -> "${v.coach} ${v.berthNo} ${berthName(v.berthCode)} (${v.cls})" + if (w) "" else " part way" }
                    ShareCards.share(ctx, ShareCard(
                        title = "${c.trainNo} · ${c.trainName.ifBlank { r.schedule.trainName }}", subtitle = "$from → $to · $dateText",
                        badge = Lang.t(hiNow, "Chart {0}").withArgs("${r.chartType}") + " · $chartAt" to 0xFF1E9E66.toInt(),
                        headline = if (list.isEmpty()) Lang.t(hiNow, "No vacant berth on your stretch in this chart.") else Lang.t(hiNow, "{0} vacant berths on my journey").withArgs("${list.size}"),
                        tiles = list.map { (v, w) -> CardTile("${v.coach} ${v.berthNo}", "${v.cls} · ${berthName(v.berthCode)}" + if (w) "" else " · " + Lang.t(hiNow, "part"), if (w) 0xFF1E9E66.toInt() else 0xFFE0A100.toInt()) },
                        note = "$en\n$hiLine",
                    ), text)
                }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Share, null); Spacer(Modifier.width(6.dp)); Text(t("Share")) }
            }
        }
    }
}

// ------------------------------------------------------------------ the block on the Overview tab

/** Show the TTE, what changed since the last chart, an upgrade tip and quota berths. */
@Composable
fun ChartInsights(vm: AppViewModel, r: ChartResult, onBerth: (String, String, Int) -> Unit, onClass: (String) -> Unit) {
    var tte by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = { tte = true }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Badge, null); Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(t("Show the TTE"), fontWeight = FontWeight.Bold)
                Text(t("Free berths in big text, in English and Hindi"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ChartChangeCard(r, onBerth)
        UpgradeCard(vm, r, onClass)
        val b = r.boardIdx; val d = r.destIdx
        val held = remember(r) {
            r.vacancies.filter { Journey.touches(it, b, d) && heldQuota(it.quota) }.distinctBy { Triple(it.cls, it.coach, it.berthNo) }
        }
        if (held.isNotEmpty()) Surface(color = soft(Brand.lavender, 0.08f), shape = RoundedCornerShape(14.dp)) {
            Text(
                "🎟️ " + t("{0} of the free berths are held under quotas ({1}). The TTE often gives these out after departure.")
                    .withArgs("${held.size}", held.map { it.quota.uppercase() }.distinct().take(4).joinToString(", ")),
                style = MaterialTheme.typography.labelMedium, modifier = Modifier.fillMaxWidth().padding(12.dp),
            )
        }
    }
    if (tte) TteDialog(vm, r) { tte = false }
}
