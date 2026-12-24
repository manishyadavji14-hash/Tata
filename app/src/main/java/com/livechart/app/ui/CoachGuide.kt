package com.livechart.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.livechart.app.data.Composition
import com.livechart.app.data.LiveStop
import com.livechart.app.domain.CoachOrder
import com.livechart.app.domain.classRank

/** Where a coach stands in the train at one station, and the platform there. */
data class CoachSpot(
    val coach: String,
    /** Counted from the engine (1 = first coach behind it); null when not known. */
    val pos: Int?,
    /** "ntes" (coach order reported for this station), "irctc" (chart's position from engine) or "guess" (class order). */
    val source: String,
    val platform: String?,
    val station: String,
    /** The whole train from the engine end, for the strip. */
    val rake: List<RakeCoach>,
)

private fun isEngine(label: String) = label.uppercase().let { it.startsWith("ENG") || it == "L" || it == "LOCO" }

/**
 * Finds the coach in the order NTES reports for this station (best: it is what the station display uses), else in
 * IRCTC's position from engine, else in class order (marked as a guess).
 */
fun coachSpot(comp: Composition, coach: String, cls: String, station: String, stop: LiveStop?): CoachSpot {
    val platform = stop?.platform?.trim()?.takeIf { it.isNotEmpty() && it != "0" && it != "-" && !it.equals("NA", true) }
    val ntes = stop?.coachPosition?.takeIf { it.isNotBlank() }?.let { rakeFrom(it, stop.coachClasses) }
    if (ntes != null && ntes.size > 1) {
        // Engine at the far end: turn the list round so it always starts at the engine.
        val list = if (isEngine(ntes.last().label) && !isEngine(ntes.first().label)) ntes.reversed() else ntes
        val i = list.indexOfFirst { it.label.equals(coach, true) }
        if (i >= 0) {
            val engines = list.take(i).count { isEngine(it.label) }
            val pos = if (engines > 0) i - engines + 1 else i + 1
            return CoachSpot(coach, pos, "ntes", platform, station, list)
        }
    }
    val withPos = comp.coaches.filter { it.positionFromEngine > 0 }
    if (withPos.isNotEmpty()) {
        val sorted = comp.coaches.sortedBy { if (it.positionFromEngine > 0) it.positionFromEngine else Int.MAX_VALUE }
        val c = comp.coaches.firstOrNull { it.name.equals(coach, true) && it.cls.equals(cls, true) } ?: comp.coaches.firstOrNull { it.name.equals(coach, true) }
        val pos = c?.positionFromEngine?.takeIf { it > 0 }
        if (pos != null) return CoachSpot(coach, pos, "irctc", platform, station, listOf(RakeCoach("ENG", "ENG")) + sorted.map { RakeCoach(it.name, it.cls) })
    }
    val guess = comp.coaches.sortedWith(compareBy<com.livechart.app.data.Coach>({ classRank(it.cls) }).thenBy(CoachOrder) { it.name })
    return CoachSpot(coach, null, "guess", platform, station, guess.map { RakeCoach(it.name, it.cls) })
}

internal fun ordinal(n: Int): String {
    val suffix = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
    return "$n$suffix"
}

/** Where the coach is along the train: 0 = next to the engine, 1 = the last coach. Null when the position is not known. */
fun CoachSpot.fraction(): Float? {
    val p = pos ?: return null
    val n = rake.count { !isEngine(it.label) }.takeIf { it > 1 } ?: return null
    return ((p - 0.5f) / n).coerceIn(0f, 1f)
}

/** The station map for this coach's platform, with the coach marked. `towards` = the next station on the route. */
fun CoachSpot.layoutRoute(towards: String?): Route.StationLayout =
    Route.StationLayout(station, com.livechart.app.data.StationDb.name(station) ?: station, platform, coach, fraction(), towards)

/** "B2 · 7th from the engine · Platform 3 at CNB". */
@Composable
fun coachSpotText(s: CoachSpot): String {
    val hi = LocalHindi.current
    val parts = buildList {
        add(s.coach)
        if (s.pos != null) add(t("{0} from the engine").withArgs(if (hi) "${s.pos}" else ordinal(s.pos)))
        else add(t("position not known"))
        if (s.platform != null) add(t("Platform {0} at {1}").withArgs(s.platform, s.station))
    }
    return parts.joinToString(" · ")
}

/** One line for seat plans. */
@Composable
fun CoachGuideLine(s: CoachSpot, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("🚃", fontSize = 13.sp)
        Spacer(Modifier.width(6.dp))
        Text(coachSpotText(s), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Brand.blue,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The line, a small strip of the train with the coach lit up, and the reminder to check at the station. */
@Composable
fun CoachGuideCard(s: CoachSpot, onMap: (() -> Unit)? = null) {
    Surface(color = soft(Brand.blue, 0.07f), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(t("Where to stand"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            CoachGuideLine(s)
            MiniRake(s.rake, s.coach)
            if (onMap != null) androidx.compose.material3.OutlinedButton(onClick = onMap, modifier = Modifier.fillMaxWidth()) {
                Text("🧭 " + t("Where on the platform") + (s.platform?.let { " · PF $it" } ?: ""), fontWeight = FontWeight.SemiBold)
            }
            Text(
                when (s.source) {
                    "ntes" -> t("Coach order reported for {0}. It can change; check the coach display at the station.").withArgs(s.station)
                    "irctc" -> t("Position from the IRCTC chart. It can differ at the station; check the coach display.")
                    else -> t("IRCTC did not give coach positions for this train, so this order is a guess. Check at the station.")
                },
                style = MaterialTheme.typography.labelSmall, color = if (s.source == "guess") Brand.amber else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Compact train: engine first, every coach as a small box, the user's coach in blue. Scrolled to that coach. */
@Composable
fun MiniRake(rake: List<RakeCoach>, highlight: String) {
    val idx = rake.indexOfFirst { it.label.equals(highlight, true) }
    val spoken = t("Train from the engine") + ": " + rake.joinToString(", ") { it.label } + if (idx >= 0) ". " + t("Your coach") + ": $highlight" else ""
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (idx - 3).coerceAtLeast(0))
    LazyRow(state = state, modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = spoken }, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(rake) { i, c ->
            val on = i == idx
            val engine = isEngine(c.label)
            Box(
                Modifier.widthIn(min = if (engine) 34.dp else 30.dp)
                    .background(
                        when { on -> Brand.blue; engine -> Color(0xFFE2452B); else -> coachColor(c.cls).copy(alpha = 0.18f) },
                        RoundedCornerShape(if (engine) 8.dp else 4.dp),
                    )
                    .padding(horizontal = 4.dp, vertical = if (on) 6.dp else 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (engine) "🚂" else c.label, fontSize = if (on) 12.sp else 10.sp, maxLines = 1,
                    fontWeight = if (on) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = if (on) Color.White else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
    if (idx < 0) Spacer(Modifier.size(0.dp))
}
