package com.livechart.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.foundation.border
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.livechart.app.data.Coach
import com.livechart.app.data.CoachBerth
import com.livechart.app.domain.CoachOrder
import com.livechart.app.domain.Vacancy
import com.livechart.app.domain.classRank

/** One berth on the user's stretch, from the full coach chart and/or the vacancy lists. */
data class BerthRow(
    val cls: String,
    val coach: String,
    val no: Int,
    val code: String,
    val cabin: String?,
    val state: BerthState,
    /** Segments clipped to the stretch: (fromIdx, toIdx, free, quota). */
    val coverage: List<CoverageSeg>,
)

data class CoverageSeg(val from: Int, val to: Int, val free: Boolean?, val quota: String)

object BerthRows {
    private fun rank(s: BerthState) = when (s) { BerthState.FullFree -> 3; BerthState.PartFree -> 2; BerthState.Booked -> 1; BerthState.Unknown -> 0 }

    /**
     * Every berth of every coach. Coaches whose full chart loaded list all their berths;
     * other coaches list only berths from the vacancy lists. When the two sources
     * disagree, the freer state wins (both come from IRCTC; vacancy lists can be newer).
     */
    fun build(r: ChartResult, charts: Map<String, List<CoachBerth>>): List<BerthRow> {
        val b = r.boardIdx; val d = r.destIdx
        val idx = ChartEngine.stationIndex(r.schedule)
        val vac = r.vacancies.groupBy { Triple(it.cls, it.coach, it.berthNo) }
        val out = HashMap<Triple<String, String, Int>, BerthRow>()
        charts.forEach { (key, berths) ->
            val (cls, coach) = key.split("|").let { it[0] to it[1] }
            berths.forEach { cb ->
                val segs = cb.segments.mapNotNull { s ->
                    val f = idx[s.from] ?: return@mapNotNull null; val t = idx[s.to] ?: return@mapNotNull null
                    val ff = maxOf(f, b); val tt = minOf(t, d)
                    if (tt <= ff) null else CoverageSeg(ff, tt, !s.occupied, s.quota)
                }.sortedBy { it.from }
                out[Triple(cls, coach, cb.berthNo)] = BerthRow(cls, coach, cb.berthNo, cb.code, cb.cabin, chartState(cb, idx, b, d), fill(segs, b, d))
            }
        }
        vac.forEach { (k, list) ->
            val st = vacancyState(list, b, d)
            val segs = list.filter { it.toIdx > b && it.fromIdx < d }.map { CoverageSeg(maxOf(it.fromIdx, b), minOf(it.toIdx, d), true, it.quota) }.sortedBy { it.from }
            val cur = out[k]
            if (cur == null || rank(st) > rank(cur.state)) {
                out[k] = BerthRow(k.first, k.second, k.third, list.first().berthCode.ifEmpty { cur?.code.orEmpty() }, cur?.cabin, st,
                    if (cur != null && cur.coverage.isNotEmpty()) mergeFree(cur.coverage, segs, b, d) else fill(segs, b, d))
            }
        }
        return out.values.toList()
    }

    /** Adds "no data" gaps so the coverage always spans the whole stretch. */
    private fun fill(segs: List<CoverageSeg>, b: Int, d: Int): List<CoverageSeg> {
        val res = ArrayList<CoverageSeg>()
        var pos = b
        segs.sortedBy { it.from }.forEach { s ->
            if (s.from > pos) res += CoverageSeg(pos, s.from, null, "")
            if (s.to > pos) { res += s.copy(from = maxOf(s.from, pos)); pos = s.to }
        }
        if (pos < d) res += CoverageSeg(pos, d, null, "")
        return res
    }

    private fun mergeFree(base: List<CoverageSeg>, free: List<CoverageSeg>, b: Int, d: Int): List<CoverageSeg> {
        val res = ArrayList<CoverageSeg>()
        base.forEach { s ->
            val isFree = free.any { it.from <= s.from && it.to >= s.to }
            res += if (isFree && s.free != true) s.copy(free = true) else s
        }
        return fill(res, b, d)
    }
}

// ------------------------------------------------------------------ chart status

@Composable
fun ChartStatusCard(vm: AppViewModel, r: ChartResult, onInfo: () -> Unit) {
    val c = r.composition
    val latest = if (c.chartTwoDate != null) 2 else 1
    val second = r.chartType == 2
    // One line by default (which chart, when it was read); tap for the explanation, chart switch and Rescan.
    var open by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val src = vm.source
    val urgent = src != null && src.check in setOf(ChartCheck.NewerLoading, ChartCheck.NewerFailed, ChartCheck.CheckFailed, ChartCheck.Offline, ChartCheck.Checking)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.animateContentSize()) {
        // Which chart the results come from.
        val col = if (second) Brand.green else Brand.amber
        Surface(onClick = { open = !open }, color = soft(col, 0.12f), shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, col.copy(alpha = 0.3f))) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (second) Icons.Default.CheckCircle else Icons.Default.Info, null, tint = col)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (second) "${t("Chart 2 prepared")} · ${hhmm(c.chartTwoDate)}" else "${t("Chart 1 prepared")} · ${hhmm(c.chartOneDate)}",
                        fontWeight = FontWeight.Bold, color = col,
                    )
                    if (!open) Text(
                        (src?.let { (if (it.saved) t("Saved chart · read {0}") else t("Chart read {0}")).withArgs(clock(it.readAt)) + " · " } ?: "") + t("Tap for details and Rescan"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                    if (open) Text(
                        when {
                            second -> t("Verified against the second chart, made about 30 minutes before departure.")
                            c.chartTwoDate == null -> t("Second chart is not prepared yet (usually about 30 minutes before departure). These results are from the first chart; berths can still change.")
                            else -> t("You chose the first chart. The second chart is newer; switch to it for the latest berths.")
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (open) IconButton(onClick = onInfo) { Icon(Icons.Default.Info, t("About charts"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.padding(end = 8.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // What was read and when, plus switching between the two charts.
        if (open) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(50), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Text(
                    "ℹ️ " + (if (r.coachCharts.isNotEmpty()) "${r.coachCharts.size} ${t("coach charts read")}" else t("class lists only")) +
                        " · ${t("checked")} " + java.text.SimpleDateFormat("h:mm a", java.util.Locale.ENGLISH).format(java.util.Date(r.fetchedAt)),
                    Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ChartPill("${t("Chart 1")} · ${hhmm(c.chartOneDate)}", r.chartType == 1, c.chartOneDate != null) { vm.selectChart(1) }
            ChartPill("${t("Chart 2")} · " + (c.chartTwoDate?.let { hhmm(it) } ?: t("not yet")), r.chartType == 2, c.chartTwoDate != null) { vm.selectChart(2) }
        }
        // A newer chart, a failed check or offline is always shown; the rest only when opened.
        if (open || urgent || src?.classes != null) src?.let { SourceCard(vm, it) }
        if (open && !r.usedCoachCharts && latest != r.chartType) Text(t("Full coach charts always show the latest chart, so only IRCTC's class lists are used for the older chart."),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val missing = r.failedClasses + r.failedCoaches.map { it.substringAfter("|") }
        if (missing.isNotEmpty() && !r.scanning) Surface(color = soft(BookedTint, 0.10f), shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BookedTint.copy(alpha = 0.3f))) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Warning, null, tint = BookedTint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(t("{0} not loaded ({1})").withArgs("${missing.size}", missing.joinToString(", ")), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = BookedTint, fontWeight = FontWeight.SemiBold, maxLines = 2)
                TextButton(onClick = { vm.retryFailed() }, enabled = !vm.loading) { Text(t("Retry"), color = BookedTint, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/** Saved on the phone or read just now, what the check for a newer chart found, and the Rescan button. */
@Composable
private fun SourceCard(vm: AppViewModel, src: ChartSource) {
    val col = if (src.saved) Brand.lavender else Brand.blue
    Surface(color = soft(col, 0.08f), shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, col.copy(alpha = 0.25f))) {
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (src.saved) "💾" else "📡", fontSize = 18.sp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (src.saved) t("Saved chart · read {0}").withArgs(clock(src.readAt)) else t("Chart read {0}").withArgs(clock(src.readAt)),
                        fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
                    )
                    val line = when (src.check) {
                        ChartCheck.Checking -> t("Checking with IRCTC for a newer chart…")
                        ChartCheck.NoNewer -> t("No newer chart yet (checked {0}). The chart is read again only when a new one comes.").withArgs(clock(src.checkedAt))
                        ChartCheck.Final -> t("Final chart for your station. No newer chart will come.")
                        ChartCheck.NewerLoading -> t("A newer chart is out. Reading it now; this one stays until it is ready.")
                        ChartCheck.CheckFailed -> t("Could not reach IRCTC to check for a newer chart. Showing the saved one.")
                        ChartCheck.NewerFailed -> t("A newer chart is out but could not be read yet. Tap Rescan to try again.")
                        ChartCheck.Offline -> t("Offline · saved {0}. No internet, so this is the chart saved on this phone.").withArgs(clock(src.readAt))
                        ChartCheck.None -> if (!src.saved) t("Saved on this phone. Opening this journey again is instant until a new chart comes.") else ""
                    }
                    if (line.isNotEmpty()) Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (src.check == ChartCheck.Checking || src.check == ChartCheck.NewerLoading) {
                            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = col)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(line, style = MaterialTheme.typography.labelSmall,
                            color = if (src.check == ChartCheck.NewerFailed || src.check == ChartCheck.CheckFailed) BookedTint else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                OutlinedButton(onClick = { vm.refresh() }, enabled = !vm.loading, shape = RoundedCornerShape(50), contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Icon(Icons.Default.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(t("Rescan"), fontWeight = FontWeight.Bold)
                }
            }
            src.classes?.let { cls ->
                HorizontalDivider(Modifier.padding(vertical = 6.dp), color = col.copy(alpha = 0.2f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (cls.isEmpty()) t("This train has none of the classes in your comfort choice.")
                        else t("Only {0} read (your comfort choice).").withArgs(cls.sortedBy { classRank(it) }.joinToString(", ")),
                        style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { vm.readAllClasses() }, enabled = !vm.loading) { Text(t("Read all classes"), fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

private fun hhmm(s: String?) = s?.let { Regex("""(\d{2}):(\d{2})""").find(it)?.let { m -> com.livechart.app.data.TimeUtil.hhmmTo12h(m.value) } } ?: "--"

@Composable
private fun ChartPill(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(10.dp),
        color = if (selected) FreeTint.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (selected) FreeTint else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (selected) Icons.Default.CheckCircle else Icons.Default.Description, null, Modifier.size(16.dp), tint = if (selected) FreeTint else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
        }
    }
}

/** Three big pill tabs like a segmented control. */
@Composable
fun PillTabs(selected: Int, items: List<Triple<String, androidx.compose.ui.graphics.vector.ImageVector, Int?>>, onSelect: (Int) -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(4.dp)) {
            items.forEachIndexed { i, (label, icon, badge) ->
                val on = i == selected
                Surface(onClick = { onSelect(i) }, shape = RoundedCornerShape(14.dp), color = if (on) MaterialTheme.colorScheme.inverseSurface else Color.Transparent, modifier = Modifier.weight(1f)) {
                    Row(Modifier.padding(vertical = 10.dp, horizontal = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        val c = if (on) MaterialTheme.colorScheme.inverseOnSurface else MaterialTheme.colorScheme.onSurface
                        Icon(icon, null, Modifier.size(16.dp), tint = c)
                        Spacer(Modifier.width(4.dp))
                        Text(label, color = c, style = MaterialTheme.typography.labelLarge, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (badge != null) {
                            Spacer(Modifier.width(4.dp))
                            Box(Modifier.background(if (on) FreeTint else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                Text("$badge", style = MaterialTheme.typography.labelSmall, color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ All seats (v2)

/** Which berths the All Seats list shows. Whole and Partial are the two halves of Vacant. */
enum class SeatView { Vacant, All, Booked, Unknown, Whole, Partial }

@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.allSeatsV2(
    vm: AppViewModel,
    r: ChartResult,
    rows: List<BerthRow>,
    rake: List<RakeCoach>,
    rakeCoaches: List<Coach>,
    selected: Int?,
    select: (Int?) -> Unit,
    cls: String?,
    setCls: (String?) -> Unit,
    view: SeatView,
    setView: (SeatView) -> Unit,
    layout: Boolean,
    setLayout: (Boolean) -> Unit,
    comfort: ComfortPref,
    onComfort: (ComfortPref) -> Unit,
    onBerth: (BerthRow) -> Unit,
) {
    val coach = selected?.let { rakeCoaches.getOrNull(it) }
    val base = rows.filter { (coach == null || (it.coach == coach.name && it.cls == coach.cls)) && (cls == null || it.cls == cls) }
    // The coach layout shows every berth; lists show only the berth positions the user wants.
    val scope = if (coach != null && layout) base else base.filter { comfort.allowsBerth(it.code) }
    val counts = BerthState.entries.associateWith { s -> scope.count { it.state == s } }
    val classes = rows.map { it.cls }.distinct().sortedWith(compareBy({ if (it == r.homeClass) 0 else 1 }, { classRank(it) }))
    item {
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("Coaches"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (selected != null) TextButton(onClick = { select(null) }) { Text(t("All coaches"), fontWeight = FontWeight.Bold) }
            }
            TrainRake(rake, selected, badge = { c -> rows.count { it.coach == c.label && it.cls == c.cls && (it.state == BerthState.FullFree) } }, onSelect = select)
            NoteBox(t("This is not the real coach position. Check the coach position at the station."), Color(0xFFE0A100), "⚠️")
        }
    }
    item {
        SectionCard {
            // Counts that also filter the list below.
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatChip("${scope.size}", t("Total"), Brand.blue, view == SeatView.All, Modifier.weight(1f)) { setView(SeatView.All) }
                StatChip("${counts[BerthState.FullFree]}", t("Vacant"), Color(0xFF1FA45F), view == SeatView.Whole, Modifier.weight(1f)) { setView(SeatView.Whole) }
                StatChip("${counts[BerthState.PartFree]}", t("Partial"), Color(0xFFF2A516), view == SeatView.Partial, Modifier.weight(1f)) { setView(SeatView.Partial) }
                StatChip("${counts[BerthState.Booked]}", t("Booked"), Color(0xFFE5484D), view == SeatView.Booked, Modifier.weight(1f)) { setView(SeatView.Booked) }
                StatChip("${counts[BerthState.Unknown]}", t("Unknown"), Color(0xFF8E95A3), view == SeatView.Unknown, Modifier.weight(1f)) { setView(SeatView.Unknown) }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoicePill(t("All classes"), cls == null, { setCls(null) })
                classes.forEach { c -> ChoicePill(c, cls == c, { setCls(c) }) }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoicePill(t("Any berth"), comfort.berths.isEmpty(), { onComfort(comfort.copy(berths = emptySet())) }, color = Brand.lavender)
                BerthKind.entries.forEach { k ->
                    ChoicePill(t(k.label), k in comfort.berths, { onComfort(comfort.copy(berths = if (k in comfort.berths) comfort.berths - k else comfort.berths + k)) }, color = Brand.lavender)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t("Vacant only"), fontWeight = FontWeight.Bold)
                    Text("${t("Free for all or part of")} ${r.code(r.boardIdx)} → ${r.code(r.destIdx)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val vacantView = view == SeatView.Vacant || view == SeatView.Whole || view == SeatView.Partial
                Switch(
                    checked = vacantView, onCheckedChange = { setView(if (it) SeatView.Vacant else SeatView.All) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Brand.blue, checkedThumbColor = Color.White, checkedBorderColor = Brand.blue),
                )
            }
            if (coach != null) {
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(selected = layout, onClick = { setLayout(true) }, shape = SegmentedButtonDefaults.itemShape(0, 2), icon = { Icon(Icons.Default.GridView, null, Modifier.size(16.dp)) }) { Text(t("Layout")) }
                    SegmentedButton(selected = !layout, onClick = { setLayout(false) }, shape = SegmentedButtonDefaults.itemShape(1, 2), icon = { Icon(Icons.AutoMirrored.Filled.List, null, Modifier.size(16.dp)) }) { Text(t("List")) }
                }
            }
            if (r.coachCharts.isEmpty()) Text(t("Full coach charts did not load, so booked berths are not known. Tap Retry above."), style = MaterialTheme.typography.labelSmall, color = PartTint)
        }
    }
    val shown = scope.filter {
        when (view) {
            SeatView.Vacant -> it.state == BerthState.FullFree || it.state == BerthState.PartFree
            SeatView.Whole -> it.state == BerthState.FullFree
            SeatView.Partial -> it.state == BerthState.PartFree
            SeatView.All -> true
            SeatView.Booked -> it.state == BerthState.Booked
            SeatView.Unknown -> it.state == BerthState.Unknown
        }
    }.sortedWith(
        compareBy<BerthRow>({ when (it.state) { BerthState.FullFree -> 0; BerthState.PartFree -> 1; BerthState.Booked -> 2; else -> 3 } },
            { if (it.cls == r.homeClass) 0 else 1 }, { classRank(it.cls) }).thenBy(CoachOrder) { it.coach }.thenBy { it.no },
    )
    if (coach != null && layout) {
        val states = shown.associate { it.no to it.state }
        val bayList = bays(coach.cls, scope.maxOfOrNull { it.no } ?: 0)
        item {
            Surface(color = Color(0xFF1E1F24), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${coach.name} · ${className(coach.cls)}", color = Color.White, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DarkLegend(FreeTint, t("Vacant")); DarkLegend(PartTint, t("Partial")); DarkLegend(Color(0xFF5B2C33), t("Booked"))
                    }
                    if (bayList == null) Text(t("No berth layout for this coach (unreserved, luggage or engine)."), color = Color.White)
                    bayList?.forEach { bay -> BayView(bay, states) { no -> scope.firstOrNull { it.no == no }?.let(onBerth) } }
                }
            }
        }
        return
    }
    val vacantList = view == SeatView.Vacant || view == SeatView.Whole || view == SeatView.Partial
    item {
        Text(
            when (view) {
                SeatView.Vacant -> t("VACANT SEATS")
                SeatView.Whole -> t("FREE THE WHOLE WAY")
                SeatView.Partial -> t("FREE PART OF THE WAY")
                SeatView.Booked -> t("BOOKED BERTHS")
                SeatView.Unknown -> t("BERTHS WITHOUT DATA")
                SeatView.All -> t("ALL SEATS")
            },
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (shown.isEmpty()) item { SectionCard { Text(if (vacantList) t("No vacant berth on your stretch in this selection.") else t("No berths match this filter.")) } }
    items(shown.take(300), key = { "b-${it.cls}-${it.coach}-${it.no}" }) { row -> BerthCoverageCard(r, row) { onBerth(row) } }
    if (shown.size > 300) item { Text("+${shown.size - 300} ${t("more. Use the filters to narrow down.")}", style = MaterialTheme.typography.labelSmall) }
}

@Composable
private fun DarkLegend(c: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(c, RoundedCornerShape(3.dp))); Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}

/** Solid coloured count tile ("15 Vacant"); the chosen one has a white ring and a tick. */
@Composable
fun StatChip(value: String, label: String, color: Color, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(12.dp), color = color, shadowElevation = if (selected) 4.dp else 0.dp, modifier = modifier) {
        Box {
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp)) {
                Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1)
                Text(label, color = Color.White.copy(alpha = 0.95f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (selected) {
                Box(Modifier.matchParentSize().border(2.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(12.dp)))
                Icon(Icons.Default.CheckCircle, null, tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(13.dp))
            }
        }
    }
}

/** Berth card with route coverage: station → status (and quota) → station, like a mini timeline. */
@Composable
fun BerthCoverageCard(r: ChartResult, row: BerthRow, onClick: () -> Unit) {
    SectionCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BerthAvatar(row.code, stateColor(row.state), 48.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${t("Berth")} ${row.no}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    if (row.cabin != null) { Spacer(Modifier.width(6.dp)); OutlinePill("${t("Cabin")} ${row.cabin}", Brand.lavender) }
                }
                Text("${t("Coach")} ${row.coach} · ${t(className(row.cls))} · ${t(berthName(row.code))}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinePill(stateLabel(row.state), stateColor(row.state))
        }
        if (row.coverage.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))) {
                Column(Modifier.fillMaxWidth().padding(10.dp)) {
                    Text(t("ROUTE COVERAGE"), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    row.coverage.forEachIndexed { i, seg ->
                        if (i == 0) StationLine(r, seg.from)
                        val col = when (seg.free) { true -> FreeTint; false -> BookedTint; null -> UnknownTint }
                        Row(Modifier.height(30.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.padding(start = 4.dp).width(3.dp).fillMaxHeight().background(col, RoundedCornerShape(2.dp)))
                            Spacer(Modifier.width(14.dp))
                            OutlinePill(when (seg.free) { true -> "✓ " + t("Vacant"); false -> t("Booked"); null -> t("No data") }, col)
                            if (seg.quota.isNotEmpty()) { Spacer(Modifier.width(6.dp)); OutlinePill(seg.quota, MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        StationLine(r, seg.to)
                    }
                    if (row.coverage.any { it.free == true && it.quota.equals("TTE", true) }) {
                        Text(t("TTE quota: held for the TTE to allot on the train. Ask the TTE for it."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun StationLine(r: ChartResult, idx: Int) {
    val st = r.stations[idx]
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(11.dp).background(MaterialTheme.colorScheme.outline, CircleShape))
        Spacer(Modifier.width(10.dp))
        Text(st.name.toTitleCase(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(6.dp))
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(6.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Text(st.code, Modifier.padding(horizontal = 6.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
    }
}
