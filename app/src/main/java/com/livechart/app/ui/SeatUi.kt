package com.livechart.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.livechart.app.data.CoachBerth
import com.livechart.app.domain.Vacancy

// ------------------------------------------------------------------ palette

val FreeTint = Color(0xFF2E9E5B)
val PartTint = Color(0xFFE0A100)
val BookedTint = Color(0xFFD9534F)
val UnknownTint = Color(0xFF8A8F98)
val Indigo = Color(0xFF283593)

/** Card with a soft border, used for every section. */
@Composable
fun SectionCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    // Light screens: white card with a soft shadow. Dark screens: shadows do not show, so a thin border instead.
    val dark = isDarkUi()
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (dark) 0.6f else 0.35f))
    val lift = if (dark) 0.dp else 2.dp
    if (onClick != null) {
        Surface(onClick = onClick, shape = shape, border = border, color = MaterialTheme.colorScheme.surface, shadowElevation = lift, modifier = modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), content = content)
        }
    } else {
        Surface(shape = shape, border = border, color = MaterialTheme.colorScheme.surface, shadowElevation = lift, modifier = modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), content = content)
        }
    }
}

@Composable
fun SectionHeader(title: String, subtitle: String? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

@Composable
fun Pill(text: String, color: Color, filled: Boolean = false, modifier: Modifier = Modifier) {
    Surface(
        color = if (filled) color else color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(50),
        modifier = modifier,
    ) {
        Text(
            text, color = if (filled) Color.White else color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp), maxLines = 1,
        )
    }
}

/** Big tappable number tile ("1136 berths free the whole way"). */
@Composable
fun StatTile(value: String, label: String, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, color.copy(alpha = 0.35f)), modifier = modifier) {
        Column(Modifier.padding(14.dp)) {
            Text(value, color = color, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
fun StationChip(code: String, name: String, accent: Boolean = false) {
    Surface(
        color = if (accent) FreeTint else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(8.dp),
    ) {
        Text(
            name.ifBlank { code }, color = if (accent) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

fun berthLetter(code: String): String = when (berthName(code)) {
    "Lower" -> "L"; "Middle" -> "M"; "Upper" -> "U"
    "Side lower" -> "SL"; "Side upper" -> "SU"; "Side middle" -> "SM"
    "Window" -> "W"; "Aisle" -> "A"
    else -> code.take(2).ifEmpty { "?" }
}

/** Rounded square with the berth type letter, coloured by status. */
@Composable
fun BerthAvatar(code: String, color: Color, size: Dp = 46.dp) {
    val spoken = t(berthName(code))
    Box(Modifier.size(size).background(color, RoundedCornerShape(12.dp)).semantics { contentDescription = spoken }, contentAlignment = Alignment.Center) {
        Text(berthLetter(code), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

fun stateColor(s: BerthState) = when (s) {
    BerthState.FullFree -> FreeTint
    BerthState.PartFree -> PartTint
    BerthState.Booked -> BookedTint
    BerthState.Unknown -> UnknownTint
}

@Composable
fun stateLabel(s: BerthState) = when (s) {
    BerthState.FullFree -> t("Free whole way")
    BerthState.PartFree -> t("Partly free")
    BerthState.Booked -> t("Booked")
    BerthState.Unknown -> t("Unknown")
}

// ------------------------------------------------------------------ train picture

/**
 * Drawn train: an "All" tile, the coaches as orange cars with their names, and the engine at the end.
 * Each car is tappable; the chosen one turns blue. `badge` is the number under each car (berths free the whole way).
 */
@Composable
fun TrainRake(coaches: List<RakeCoach>, selected: Int?, badge: (RakeCoach) -> Int?, onSelect: (Int?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        val all = selected == null
        Surface(
            onClick = { onSelect(null) }, shape = RoundedCornerShape(12.dp), color = if (all) Brand.blue else MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, if (all) Brand.blue else MaterialTheme.colorScheme.outlineVariant), shadowElevation = if (all) 3.dp else 0.dp,
            modifier = Modifier.size(width = 54.dp, height = 62.dp),
        ) {
            Box(contentAlignment = Alignment.Center) { Text(t("All"), color = if (all) Color.White else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.width(6.dp))
        coaches.forEachIndexed { i, c -> Car(c, i == selected, badge(c)) { onSelect(i) } }
        Engine()
    }
}

/** Locomotive with a sloped nose, facing right. */
@Composable
private fun Engine() {
    val spoken = t("Engine")
    Canvas(Modifier.padding(start = 2.dp).size(width = 92.dp, height = 62.dp).semantics { contentDescription = spoken }) {
        val w = size.width; val h = size.height
        val body = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.02f, h * 0.14f); lineTo(w * 0.60f, h * 0.14f)
            quadraticTo(w * 0.80f, h * 0.16f, w * 0.97f, h * 0.52f)
            lineTo(w * 0.97f, h * 0.78f); lineTo(w * 0.02f, h * 0.78f); close()
        }
        drawPath(body, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFFFF7A3D), Color(0xFFE2452B)), startY = h * 0.14f, endY = h * 0.78f))
        // Windscreen, side windows, a yellow band and the headlight.
        val screen = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.62f, h * 0.22f); quadraticTo(w * 0.76f, h * 0.24f, w * 0.88f, h * 0.48f); lineTo(w * 0.62f, h * 0.48f); close()
        }
        drawPath(screen, Color(0xFF1E2A44))
        for (k in 0 until 2) drawRoundRect(Color(0xFFCFE6FF), Offset(w * (0.10f + k * 0.22f), h * 0.26f), Size(w * 0.16f, h * 0.18f), CornerRadius(4f, 4f))
        drawRect(Color(0xFFFFC83D), Offset(w * 0.02f, h * 0.62f), Size(w * 0.95f, h * 0.05f))
        drawCircle(Color(0xFFFFF4C2), h * 0.05f, Offset(w * 0.91f, h * 0.64f))
        drawRect(Color(0xFF3A3F4B), Offset(w * 0.02f, h * 0.78f), Size(w * 0.95f, h * 0.06f))
        listOf(0.16f, 0.30f, 0.66f, 0.80f).forEach { drawCircle(Color(0xFF2B2F3A), h * 0.075f, Offset(w * it, h * 0.89f)) }
    }
}

@Composable
private fun Car(c: RakeCoach, selected: Boolean, badge: Int?, onClick: () -> Unit) {
    val top = if (selected) Color(0xFF5B86FF) else Color(0xFFFF7A3D)
    val bottom = if (selected) Brand.blue else Color(0xFFE2452B)
    // TalkBack: "Coach B2, Sleeper, 5 berths free the whole way, selected".
    val spoken = listOfNotNull(
        t("Coach") + " " + c.label, t(className(c.cls)),
        badge?.let { if (it > 0) t("{0} berths free the whole way").withArgs("$it") else t("no berth free the whole way") },
        if (selected) t("selected") else null,
    ).joinToString(", ")
    Column(Modifier.padding(end = 3.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).clearAndSetSemantics { contentDescription = spoken; role = androidx.compose.ui.semantics.Role.Button },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.TopCenter) {
            Canvas(Modifier.size(width = 86.dp, height = 62.dp)) {
                val w = size.width; val h = size.height
                drawRoundRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(top, bottom), startY = h * 0.10f, endY = h * 0.78f),
                    Offset(w * 0.02f, h * 0.10f), Size(w * 0.96f, h * 0.68f), CornerRadius(14f, 14f))
                drawRoundRect(Color.Black.copy(alpha = 0.18f), Offset(w * 0.02f, h * 0.10f), Size(w * 0.96f, h * 0.07f), CornerRadius(14f, 14f))
                for (k in 0 until 4) drawRoundRect(Color(0xFFCFE6FF), Offset(w * (0.08f + k * 0.225f), h * 0.46f), Size(w * 0.16f, h * 0.15f), CornerRadius(4f, 4f))
                drawRect(Color(0xFF3A3F4B), Offset(w * 0.02f, h * 0.78f), Size(w * 0.96f, h * 0.06f))
                listOf(0.14f, 0.27f, 0.73f, 0.86f).forEach { drawCircle(Color(0xFF2B2F3A), h * 0.075f, Offset(w * it, h * 0.89f)) }
                if (selected) drawRoundRect(Color.White, Offset(w * 0.02f, h * 0.10f), Size(w * 0.96f, h * 0.68f), CornerRadius(14f, 14f), style = androidx.compose.ui.graphics.drawscope.Stroke(4f))
            }
            // Coach name on a white plate.
            Surface(color = Color.White, shape = RoundedCornerShape(5.dp), modifier = Modifier.padding(top = 11.dp)) {
                Text(c.label, color = Color(0xFF172033), fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp))
            }
        }
        if (badge != null) Text(if (badge > 0) "$badge" else "–", style = MaterialTheme.typography.labelLarge, color = if (badge > 0) FreeTint else UnknownTint, fontWeight = FontWeight.Bold)
    }
}

// ------------------------------------------------------------------ berth status from data

/** Status of a berth on the passenger's stretch from the vacantBerth rows. */
fun vacancyState(list: List<Vacancy>, b: Int, d: Int): BerthState = when {
    list.any { it.fromIdx <= b && it.toIdx >= d } -> BerthState.FullFree
    list.any { it.toIdx > b && it.fromIdx < d } -> BerthState.PartFree
    else -> BerthState.Booked
}

/** Status from the full coach chart: every hop free, some free, none free, or no data. */
fun chartState(berth: CoachBerth, idx: Map<String, Int>, b: Int, d: Int): BerthState {
    if (d <= b) return BerthState.Unknown
    val free = BooleanArray(d - b)
    val known = BooleanArray(d - b)
    berth.segments.forEach { s ->
        val f = idx[s.from] ?: return@forEach
        val t = idx[s.to] ?: return@forEach
        for (h in maxOf(f, b) until minOf(t, d)) {
            known[h - b] = true
            if (!s.occupied) free[h - b] = true
        }
    }
    return when {
        known.none { it } -> BerthState.Unknown
        free.all { it } -> BerthState.FullFree
        free.any { it } -> BerthState.PartFree
        known.all { it } -> BerthState.Booked
        else -> BerthState.Unknown
    }
}

// ------------------------------------------------------------------ berth detail sheet

data class BerthRef(val cls: String, val coach: String, val berthNo: Int, val code: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BerthDetailSheet(
    ref: BerthRef,
    r: ChartResult,
    chart: CoachBerth?,
    onLayout: () -> Unit,
    onDismiss: () -> Unit,
    guide: CoachSpot? = null,
    onStationMap: ((CoachSpot) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val mine = r.vacancies.filter { it.cls == ref.cls && it.coach == ref.coach && it.berthNo == ref.berthNo }
    val idx = r.stations.withIndex().associate { it.value.code to it.index }
    val state = chart?.let { chartState(it, idx, r.boardIdx, r.destIdx) } ?: vacancyState(mine, r.boardIdx, r.destIdx)
    val code = ref.code.ifEmpty { chart?.code ?: mine.firstOrNull()?.berthCode.orEmpty() }
    val berthLbl = t("Berth")
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BerthAvatar(code, stateColor(state), 56.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("${t("Berth")} ${ref.berthNo} · ${t(berthName(code))}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "${t("Coach")} ${ref.coach} · ${className(ref.cls)}" + (chart?.cabin?.let { " · ${t("Cabin")} $it" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Pill(stateLabel(state), stateColor(state))
            }
            if (guide != null) CoachGuideCard(guide, onStationMap?.let { f -> { f(guide) } })
            QuotaNote(
                (mine.filter { it.toIdx > r.boardIdx && it.fromIdx < r.destIdx }.map { it.quota } +
                    chart?.segments?.filter { !it.occupied }?.map { it.quota }.orEmpty()).toSet(),
            )

            // Hop-by-hop status on the passenger's stretch.
            Text(t("On your journey"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Column {
                for (i in r.boardIdx..r.destIdx) {
                    val st = r.stations[i]
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).background(if (i == r.boardIdx || i == r.destIdx) Indigo else MaterialTheme.colorScheme.outline, CircleShape))
                        Spacer(Modifier.width(10.dp))
                        Text("${st.name} (${st.code})", fontWeight = if (i == r.boardIdx || i == r.destIdx) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                        Text(st.departure.ifBlank { st.arrival }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (i < r.destIdx) {
                        val freeHere = mine.any { it.fromIdx <= i && it.toIdx >= i + 1 }
                        val seg = chart?.segments?.firstOrNull { s -> (idx[s.from] ?: 99) <= i && (idx[s.to] ?: -1) >= i + 1 }
                        val (txt, col) = when {
                            seg != null && !seg.occupied || seg == null && freeHere -> (t("Free") + (seg?.quota?.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "")) to FreeTint
                            seg != null -> (t("Booked") + (seg.quota.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "")) to BookedTint
                            chart == null -> t("Booked or not in chart") to UnknownTint
                            else -> t("No data") to UnknownTint
                        }
                        Row(Modifier.height(30.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.padding(start = 5.dp).width(2.dp).fillMaxHeight().background(col))
                            Spacer(Modifier.width(17.dp))
                            Text(txt, color = col, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Free stretches anywhere on the route (may start before or end after the passenger's stretch).
            if (mine.isNotEmpty()) {
                Text(t("Free stretches in this chart"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                mine.sortedBy { it.fromIdx }.forEach { v ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StationChip(v.fromIdx.let { r.code(it) }, r.stations[v.fromIdx].name, accent = true)
                        Text("  →  ")
                        StationChip(r.code(v.toIdx), r.stations[v.toIdx].name, accent = true)
                    }
                    JourneyBar(listOf(v.fromIdx to v.toIdx), r.boardIdx, r.destIdx)
                }
            }
            if (chart == null) {
                Text(t("Open the coach in All Seats to load the full coach chart with booked segments and quotas."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onLayout, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.ViewWeek, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Coach layout"))
                }
                Button(onClick = {
                    shareText(
                        ctx,
                        "${r.composition.trainNo} ${r.composition.trainName} ${r.code(r.boardIdx)}→${r.code(r.destIdx)}\n" +
                            "${ref.coach} $berthLbl ${ref.berthNo} (${berthName(code)}): ${stateLabelPlain(state)}\n" +
                            mine.joinToString("\n") { "Free ${r.code(it.fromIdx)} → ${r.code(it.toIdx)}" } + "\n— Livechart",
                    )
                }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Share"))
                }
            }
            Text(t("The TTE allots vacant berths. Show this to the TTE and ask before sitting."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Start)
        }
    }
}

private fun stateLabelPlain(s: BerthState) = when (s) {
    BerthState.FullFree -> "free the whole way"
    BerthState.PartFree -> "free part of the way"
    BerthState.Booked -> "booked"
    BerthState.Unknown -> "unknown"
}

/** Small tappable seat tile used in "More seats for this segment": berth number, coach, berth type. */
@Composable
fun MiniSeat(v: Vacancy, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.widthIn(min = 50.dp).padding(horizontal = 10.dp, vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${v.berthNo}", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(v.coach, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Text(berthLetter(v.berthCode), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Seat card used in paths and lists; the chosen seat has a green outline and a tick. */
@Composable
fun SeatCard(v: Vacancy, subtitle: String, state: BerthState, selected: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) FreeTint else MaterialTheme.colorScheme.outlineVariant),
        color = if (selected) soft(FreeTint, 0.05f) else MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            BerthAvatar(v.berthCode, stateColor(state))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("${t("Seat")} ${v.berthNo} · ${t(berthName(v.berthCode))}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (selected) Icon(Icons.Default.Check, null, tint = FreeTint, modifier = Modifier.size(26.dp))
        }
    }
}
