package com.livechart.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.livechart.app.data.Station
import com.livechart.app.domain.Plan

val VacantGreen = Color(0xFF2E9E5B)
val GapRed = Color(0xFFD9534F)
val SwitchAmber = Color(0xFFE0A100)

/**
 * IRCTC chart berth codes. Sleeper/AC charts use single letters:
 * L lower, M middle, U upper, R side lower, D side middle, P side upper.
 * Chair cars use W window, M middle, S/A aisle.
 */
fun berthName(code: String): String = when (code.uppercase()) {
    "LB", "L" -> "Lower"
    "MB", "M" -> "Middle"
    "UB", "U" -> "Upper"
    "SL", "SLB", "R" -> "Side lower"
    "SM", "D" -> "Side middle"
    "SU", "SUB", "P" -> "Side upper"
    "WS", "W" -> "Window"
    "MS" -> "Middle seat"
    "AS", "A", "S" -> "Aisle"
    "CB" -> "Cabin"
    "CP" -> "Coupe"
    else -> code
}

fun className(cls: String): String = when (cls.uppercase()) {
    "SL" -> "Sleeper"
    "3A" -> "AC 3 Tier"
    "3E" -> "AC 3 Economy"
    "2A" -> "AC 2 Tier"
    "1A" -> "AC First"
    "CC" -> "AC Chair Car"
    "EC" -> "Exec. Chair Car"
    "EA" -> "Anubhuti"
    "2S" -> "Second Sitting"
    "FC" -> "First Class"
    "VS" -> "Vistadome"
    else -> cls
}

/**
 * Horizontal bar for the journey from station `b` to `d`.
 * Green parts are where the berth is free; grey parts are where it is taken.
 */
@Composable
fun JourneyBar(ranges: List<Pair<Int, Int>>, b: Int, d: Int, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))) {
        drawRect(track)
        val span = (d - b).coerceAtLeast(1).toFloat()
        ranges.forEach { (f, t) ->
            val s = ((maxOf(f, b) - b) / span).coerceIn(0f, 1f)
            val e = ((minOf(t, d) - b) / span).coerceIn(0f, 1f)
            if (e > s) drawRoundRect(VacantGreen, Offset(size.width * s, 0f), Size(size.width * (e - s), size.height), CornerRadius(5f, 5f))
        }
        // Station ticks
        val hops = d - b
        if (hops in 2..40) for (i in 1 until hops) {
            val x = size.width * i / span
            drawLine(Color.White.copy(alpha = 0.7f), Offset(x, 0f), Offset(x, size.height), 2f)
        }
    }
}

/** Vertical step-by-step journey timeline for a plan. */
@Composable
fun PlanTimeline(plan: Plan, stations: List<Station>, d: Int) {
    data class Step(val stationIdx: Int, val title: String, val detail: String, val color: Color)

    val steps = ArrayList<Step>()
    val events: List<Pair<Int, Any>> =
        (plan.legs.map { it.boardIdx to (it as Any) } + plan.gaps.map { it.fromIdx to (it as Any) }).sortedBy { it.first }
    var hadSeat = false
    for ((idx, ev) in events) {
        when (ev) {
            is com.livechart.app.domain.Leg -> {
                val s = ev.seat
                val verb = if (!hadSeat) t("Take") else t("Move to")
                val first = !hadSeat
                hadSeat = true
                val until = stations[ev.leaveIdx]
                steps.add(
                    Step(
                        idx,
                        "$verb ${s.coach} · ${t("Berth")} ${s.berthNo} ${t(berthName(s.berthCode))}",
                        "${className(s.cls)} · ${t("sit till")} ${until.code} ${until.name}" +
                            if (s.toIdx > d && ev.leaveIdx == d) " " + t("(berth stays free after your stop)") else "",
                        if (first) VacantGreen else SwitchAmber,
                    )
                )
            }
            is com.livechart.app.domain.Gap -> {
                val until = stations[ev.toIdx]
                steps.add(
                    Step(
                        idx,
                        t("No vacant berth found"),
                        "${t("Stay on your own ticket till")} ${until.code} ${until.name}, ${t("or ask the TTE")}",
                        GapRed,
                    )
                )
            }
        }
    }
    steps.add(Step(d, t("Arrive"), t("Your destination"), MaterialTheme.colorScheme.primary))

    Column {
        steps.forEachIndexed { i, step ->
            val st = stations[step.stationIdx]
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.width(56.dp)) {
                    Text(st.code, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    val time = (if (i == steps.lastIndex) st.arrival else st.departure).takeIf { it.isNotBlank() && it != "--" }
                    if (time != null) Text(time, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box(Modifier.width(24.dp), contentAlignment = Alignment.TopCenter) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.padding(top = 4.dp).size(12.dp).clip(CircleShape).background(step.color))
                        if (i != steps.lastIndex) {
                            Box(Modifier.width(3.dp).height(44.dp).background(step.color.copy(alpha = 0.5f)))
                        }
                    }
                }
                Column(Modifier.weight(1f).padding(start = 6.dp, bottom = 8.dp)) {
                    Text(step.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(step.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Full-screen searchable station list. */
@Composable
fun StationPickerDialog(
    title: String,
    stations: List<Station>,
    enabledFrom: Int,
    enabledTo: Int,
    onPick: (Station) -> Unit,
    onDismiss: () -> Unit,
    /** Station the list opens at (the train's live position, or the station chosen before). */
    focusIdx: Int? = null,
    /** Where the train is now, for the "Train is here" mark. */
    liveIdx: Int? = null,
    liveText: String? = null,
) {
    var query by remember { mutableStateOf("") }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // Open one row above the focus station, so the train's last stop is in sight too.
    androidx.compose.runtime.LaunchedEffect(focusIdx) { focusIdx?.let { if (query.isBlank()) listState.scrollToItem((it - 1).coerceAtLeast(0)) } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "Close") }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    placeholder = { Text(t("Station name or code")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                val q = query.trim()
                val filtered = stations.withIndex().filter { (_, s) ->
                    q.isEmpty() || s.code.contains(q, true) || s.name.contains(q, true)
                }
                if (liveText != null) Surface(color = soft(Brand.blue, 0.10f), shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    Text("🚆 $liveText", Modifier.padding(10.dp), style = MaterialTheme.typography.labelMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                }
                LazyColumn(Modifier.fillMaxHeight(), state = listState) {
                    itemsIndexed(filtered, key = { _, it -> it.index }) { _, (i, s) ->
                        val enabled = i in enabledFrom..enabledTo
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = enabled) { onPick(s) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            val c = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
                            Text("${i + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.width(24.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${s.name} (${s.code})", color = c, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (i == liveIdx) androidx.compose.ui.text.font.FontWeight.Bold else null)
                                if (i == liveIdx) Text("🚆 " + t("Train is here now"), style = MaterialTheme.typography.labelSmall, color = Brand.blue,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                Text(
                                    "Day ${s.day} · arr ${s.arrival.ifBlank { "--" }} · dep ${s.departure.ifBlank { "--" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
