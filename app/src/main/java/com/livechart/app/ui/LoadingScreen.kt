package com.livechart.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AirlineSeatReclineNormal
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Full screen "Finding vacant seats…": steps, a progress ring and a live coach grid, plus two ways out that keep
 * the scan going: look at the seats found so far (updating live) or let it run in the background.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChartLoadingScreen(
    title: String,
    subtitle: String,
    p: LoadProgress,
    partialReady: Boolean,
    onPartial: () -> Unit,
    onBackground: () -> Unit,
    onClose: () -> Unit,
) {
    val ring by animateFloatAsState(p.percent / 100f, label = "ring")
    // Ticks every few seconds so a long silence from IRCTC shows up as "slow".
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(3000); now = System.currentTimeMillis() } }
    val quietSec = ((now - p.updatedAt) / 1000).coerceAtLeast(0)
    val pulse = rememberInfiniteTransition(label = "pulse").animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(onClick = onClose, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp) {
                Icon(Icons.Default.Close, t("Stop"), Modifier.padding(12.dp))
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(48.dp))
        }
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(110.dp), contentAlignment = Alignment.Center) {
                    val track = MaterialTheme.colorScheme.surfaceVariant
                    val col = Brand.green
                    Canvas(Modifier.fillMaxSize()) {
                        val w = 10.dp.toPx()
                        drawArc(track, 0f, 360f, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w))
                        drawArc(col, -90f, 360f * ring, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.AirlineSeatReclineNormal, null, tint = FreeTint)
                        Text("${p.percent}%", fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(t("Finding vacant seats…"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                    Text(
                        t(p.retry ?: p.message.ifEmpty { "Starting…" }),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (p.retry != null) PartTint else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (p.vacantSoFar > 0) Text(
                        "${p.vacantSoFar} ${t("berths free on your stretch so far")}",
                        style = MaterialTheme.typography.labelLarge, color = Brand.green, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            if (quietSec >= 20) NoteBox(
                t("IRCTC is slow right now. The scan keeps going: look at the seats found so far, or let it finish in the background."),
                PartTint, "🐢", Modifier.padding(top = 10.dp),
            )
        }
        // The two ways to keep the scan going without waiting here.
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onPartial, enabled = partialReady, colors = solidButton(Brand.blue),
                modifier = Modifier.weight(1f).height(52.dp), contentPadding = PaddingValues(horizontal = 10.dp),
            ) {
                Icon(Icons.Default.Visibility, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(t("Show seats so far"), maxLines = 2, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(onClick = onBackground, modifier = Modifier.weight(1f).height(52.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                Icon(Icons.Default.Home, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(t("Check in background"), maxLines = 2, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
        Text(
            if (partialReady) t("Seats found so far update live while the other coaches load.") else t("Seats appear as soon as the first class list loads."),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SectionCard {
            val steps = listOf("Fetching train schedule", "Fetching train composition", "Checking vacancy lists", "Reading every coach's chart", "Computing journey paths")
            steps.forEachIndexed { i, label ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    when {
                        i < p.step -> Box(Modifier.size(26.dp).background(FreeTint.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Check, null, tint = FreeTint, modifier = Modifier.size(16.dp))
                        }
                        i == p.step -> CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp)
                        else -> Surface(Modifier.size(26.dp), shape = CircleShape, border = BorderStroke(2.dp, MaterialTheme.colorScheme.outlineVariant), color = Color.Transparent) {}
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(t(label), Modifier.weight(1f), fontWeight = if (i == p.step) FontWeight.Bold else FontWeight.Normal,
                        color = if (i > p.step) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    if (i == 2 && p.classesTotal > 0) Text("${p.classesDone}/${p.classesTotal} ${t("classes")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (i == 3 && p.coaches.isNotEmpty()) Text("${p.coachesDone}/${p.coaches.size} ${t("coaches")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (i < steps.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
        }
        if (p.coaches.isNotEmpty()) {
            SectionCard {
                Row {
                    Text(t("COACHES"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(t("Free berths on your stretch"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    p.coaches.forEach { (coach, n) ->
                        val reading = coach in p.inFlight
                        val final = coach in p.read
                        val txt = when { n == null -> "…"; n < 0 -> "!"; n == 0 -> "–"; else -> "$n" }
                        val (bg, border) = when {
                            reading -> soft(Brand.blue, 0.10f) to Brand.blue
                            n == null -> Color.Transparent to MaterialTheme.colorScheme.outlineVariant
                            n < 0 -> BookedTint.copy(alpha = 0.12f) to BookedTint
                            // From the class list only: outlined until the coach's own chart confirms it.
                            !final -> Color.Transparent to (if (n > 0) FreeTint.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant)
                            n == 0 -> MaterialTheme.colorScheme.surfaceVariant to Color.Transparent
                            else -> FreeTint.copy(alpha = 0.18f) to Color.Transparent
                        }
                        Surface(shape = RoundedCornerShape(10.dp), color = bg, border = BorderStroke(if (reading || !final) 1.5.dp else 0.dp, border),
                            modifier = if (reading) Modifier.alpha(pulse.value) else Modifier) {
                            Column(Modifier.width(52.dp).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(coach, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                                Text(txt, color = if ((n ?: 0) > 0) FreeTint else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(t("Blue: reading now. Outlined number: from the class list, waiting for the full coach chart. Filled: final."),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
