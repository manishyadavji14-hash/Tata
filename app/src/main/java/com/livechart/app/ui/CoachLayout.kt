package com.livechart.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Train
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** One coach in the rake, in order from the engine. */
data class RakeCoach(val label: String, val cls: String)

enum class BerthState { FullFree, PartFree, Booked, Unknown }

/** Builds the rake from NTES strings like "ENG-SLRD-GEN-S7-S6" and "ENG-SLRD-GEN-SL-SL". */
fun rakeFrom(position: String, classes: String): List<RakeCoach> {
    val names = position.split("-").map { it.trim() }.filter { it.isNotEmpty() }
    val cls = classes.split("-").map { it.trim() }
    return names.mapIndexed { i, n -> RakeCoach(n, cls.getOrElse(i) { guessClass(n) }.ifEmpty { guessClass(n) }) }
}

fun guessClass(coach: String): String {
    val c = coach.uppercase()
    return when {
        c.startsWith("ENG") || c == "L" -> "ENG"
        c.startsWith("SLR") || c.startsWith("LPR") || c.startsWith("EOG") || c.startsWith("VP") || c.startsWith("PC") -> c
        c.startsWith("GEN") || c.startsWith("GS") || c.startsWith("UR") -> "GEN"
        c.startsWith("S") -> "SL"
        c.startsWith("M") -> "3E"
        c.startsWith("B") || c.startsWith("G") -> "3A"
        c.startsWith("A") -> "2A"
        c.startsWith("H") -> "1A"
        c.startsWith("E") -> "EC"
        c.startsWith("C") -> "CC"
        c.startsWith("D") -> "2S"
        else -> c
    }
}

fun coachColor(cls: String): Color {
    val c = cls.uppercase()
    return when {
        c.startsWith("ENG") || c == "L" -> Color(0xFF455A64)
        c.contains("SLR") || c.contains("LPR") || c.contains("EOG") || c.startsWith("VP") || c.startsWith("PC") -> Color(0xFF795548)
        c.contains("GEN") || c == "GS" || c == "UR" -> Color(0xFFEF6C00)
        c == "SL" -> Color(0xFF1565C0)
        c == "3A" || c == "3E" -> Color(0xFF6A1B9A)
        c == "2A" -> Color(0xFF2E7D32)
        c == "1A" || c == "FC" -> Color(0xFFC62828)
        c == "CC" || c == "EC" || c == "2S" -> Color(0xFF00838F)
        else -> Color(0xFF616161)
    }
}

internal data class Seat(val no: Int, val code: String)

/** A bay ("cabin") with seats on the main side (rows) and on the side. */
internal data class Bay(val main: List<List<Seat>>, val side: List<Seat>)

internal fun bays(cls: String, minBerths: Int): List<Bay>? {
    fun count(default: Int, per: Int) = maxOf(default, (minBerths + per - 1) / per)
    return when (cls.uppercase()) {
        "SL", "3A", "3E" -> {
            val n = count(if (cls == "SL") 9 else if (cls == "3E") 10 else 8, 8)
            (0 until n).map { k ->
                val b = k * 8
                Bay(
                    main = listOf(listOf(Seat(b + 1, "LOWER"), Seat(b + 2, "MIDDLE"), Seat(b + 3, "UPPER")), listOf(Seat(b + 4, "LOWER"), Seat(b + 5, "MIDDLE"), Seat(b + 6, "UPPER"))),
                    side = listOf(Seat(b + 7, "S.LOWER"), Seat(b + 8, "S.UPPER")),
                )
            }
        }
        "2A" -> (0 until count(8, 6)).map { k ->
            val b = k * 6
            Bay(listOf(listOf(Seat(b + 1, "LOWER"), Seat(b + 2, "UPPER")), listOf(Seat(b + 3, "LOWER"), Seat(b + 4, "UPPER"))), listOf(Seat(b + 5, "S.LOWER"), Seat(b + 6, "S.UPPER")))
        }
        "1A" -> (0 until count(6, 4)).map { k ->
            val b = k * 4
            Bay(listOf(listOf(Seat(b + 1, "LOWER"), Seat(b + 2, "UPPER")), listOf(Seat(b + 3, "LOWER"), Seat(b + 4, "UPPER"))), emptyList())
        }
        "CC" -> (0 until count(16, 5)).map { k ->
            val b = k * 5
            Bay(listOf(listOf(Seat(b + 1, "WINDOW"), Seat(b + 2, "MIDDLE"), Seat(b + 3, "AISLE"))), listOf(Seat(b + 4, "AISLE"), Seat(b + 5, "WINDOW")))
        }
        "EC" -> (0 until count(14, 4)).map { k ->
            val b = k * 4
            Bay(listOf(listOf(Seat(b + 1, "WINDOW"), Seat(b + 2, "AISLE"))), listOf(Seat(b + 3, "AISLE"), Seat(b + 4, "WINDOW")))
        }
        "2S" -> (0 until count(18, 6)).map { k ->
            val b = k * 6
            Bay(listOf(listOf(Seat(b + 1, "WINDOW"), Seat(b + 2, "MIDDLE"), Seat(b + 3, "AISLE"))), listOf(Seat(b + 4, "AISLE"), Seat(b + 5, "MIDDLE"), Seat(b + 6, "WINDOW")))
        }
        else -> null
    }
}

/**
 * Full-screen coach view: the rake from the engine at the top, then the berth layout
 * of the selected coach. `vacancy` (coach name -> berth -> state) colours free berths.
 */
@Composable
fun CoachLayoutDialog(
    title: String,
    rake: List<RakeCoach>,
    initial: Int,
    vacancy: Map<String, Map<Int, BerthState>>,
    onBerth: ((coach: RakeCoach, berthNo: Int) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    var sel by remember { mutableIntStateOf(initial.coerceIn(0, (rake.size - 1).coerceAtLeast(0))) }
    val coach = rake.getOrNull(sel)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF1E1F24)) {
            Column {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back"), tint = Color.White) }
                    Column(Modifier.weight(1f)) {
                        Text(coach?.let { "${it.label} - ${className(it.cls)}" } ?: t("Coach"), color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(title, color = Color(0xFFB0B4BE), style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = {
                        shareText(ctx, "$title\n" + rake.mapIndexed { i, c -> "${i + 1}:${c.label}" }.joinToString(" "))
                    }) { Icon(Icons.Default.Share, t("Share"), tint = Color.White) }
                }
                // Rake strip
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF2A2C33)).horizontalScroll(rememberScrollState()).padding(10.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Icon(Icons.Default.Train, null, tint = Color(0xFFFF8A65), modifier = Modifier.size(34.dp))
                    rake.forEachIndexed { i, c ->
                        val spoken = "${i + 1}. " + c.label + ", " + className(c.cls) + if (i == sel) ", selected" else ""
                        Column(Modifier.padding(horizontal = 2.dp).clickable { sel = i }.clearAndSetSemantics { contentDescription = spoken; role = androidx.compose.ui.semantics.Role.Button },
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(c.label, color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            Box(
                                Modifier.size(width = 44.dp, height = 22.dp)
                                    .background(coachColor(c.cls), RoundedCornerShape(4.dp))
                                    .border(if (i == sel) 2.dp else 0.dp, if (i == sel) Color.White else Color.Transparent, RoundedCornerShape(4.dp)),
                            )
                            Box(
                                Modifier.padding(top = 4.dp).size(22.dp).background(if (i == sel) Color(0xFF90CAF9) else Color.Transparent, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { Text("${i + 1}", color = if (i == sel) Color.Black else Color.White, fontSize = 11.sp) }
                        }
                    }
                }
                Surface(color = Color(0xFFC62828)) {
                    Text(
                        t("Coach position may not be accurate for some trains. Please check at the station."),
                        color = Color.White, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().padding(10.dp),
                    )
                }
                val states = coach?.let { vacancy[it.label] }.orEmpty()
                if (states.isNotEmpty()) {
                    Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Legend(VacantGreen, t("Free whole journey"))
                        Legend(SwitchAmber, t("Free part of the way"))
                        if (states.values.any { it == BerthState.Booked }) Legend(Color(0xFF5B2C33), t("Booked"))
                    }
                }
                val layout = coach?.let { bays(it.cls, states.keys.maxOrNull() ?: 0) }
                if (layout == null) {
                    Text(
                        if (coach == null) t("Coach position not available.") else t("No berth layout for this coach (unreserved, luggage or engine)."),
                        color = Color.White, modifier = Modifier.padding(20.dp),
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { Spacer(Modifier.height(4.dp)) }
                        items(layout) { bay -> BayView(bay, states) { no -> onBerth?.invoke(coach!!, no) } }
                        item { Spacer(Modifier.height(24.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Legend(c: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(c, RoundedCornerShape(3.dp)))
        Spacer(Modifier.size(6.dp))
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun BayView(bay: Bay, states: Map<Int, BerthState>, onClick: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().border(BorderStroke(1.dp, Color(0xFF3A3D45)), RoundedCornerShape(6.dp)).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            bay.main.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { row.forEach { SeatBox(it, states[it.no]) { onClick(it.no) } } }
            }
        }
        Spacer(Modifier.weight(1f))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { bay.side.forEach { SeatBox(it, states[it.no]) { onClick(it.no) } } }
    }
}

@Composable
private fun SeatBox(seat: Seat, state: BerthState?, onClick: () -> Unit) {
    // TalkBack: "Berth 12, Lower, free the whole way".
    val spoken = t("Berth") + " ${seat.no}, " + t(seat.code) + ", " + when (state) {
        BerthState.FullFree -> t("Free whole journey"); BerthState.PartFree -> t("Free part of the way"); BerthState.Booked -> t("Booked"); else -> t("Unknown")
    }
    val bg = when (state) {
        BerthState.FullFree -> VacantGreen
        BerthState.PartFree -> SwitchAmber
        BerthState.Booked -> Color(0xFF5B2C33)
        else -> Color(0xFF2C2F36)
    }
    Column(
        Modifier.width(58.dp).background(bg, RoundedCornerShape(6.dp)).border(1.dp, Color(0xFF4A4E58), RoundedCornerShape(6.dp))
            .clickable(onClick = onClick).clearAndSetSemantics { contentDescription = spoken; role = androidx.compose.ui.semantics.Role.Button }.padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("${seat.no}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(t(seat.code), color = Color(0xFFDADDE3), fontSize = 9.sp, textAlign = TextAlign.Center)
    }
}
