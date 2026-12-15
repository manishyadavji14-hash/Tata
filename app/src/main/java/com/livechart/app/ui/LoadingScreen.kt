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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bed
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EventSeat
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Icon for a coach's class: a berth for sleeper and AC classes, a seat for chair cars. */
fun classIcon(cls: String?): ImageVector = when (cls?.uppercase()) {
    "CC", "EC", "EA", "EV", "VS", "2S", "GN", "GEN" -> Icons.Default.EventSeat
    else -> Icons.Default.Bed
}

/** A colour per class, so coaches of one class look alike everywhere. */
fun classTint(cls: String?): Color = when (cls?.uppercase()) {
    "1A", "FC" -> Color(0xFF8E44AD)
    "2A" -> Color(0xFF0E9F9A)
    "3A" -> Color(0xFF2F6FE0)
    "3E" -> Color(0xFF2E9E5B)
    "SL" -> Color(0xFF4F7A8A)
    "CC", "EC", "EA", "EV", "VS" -> Color(0xFFD9468F)
    "2S" -> Color(0xFFE07B1A)
    else -> Color(0xFF7A8294)
}

/**
 * Full screen "Finding vacant seats…": a progress ring, the steps, a live coach grid and the running total.
 * Two ways out keep the scan going: look at the seats found so far (they update live) or let it run in the background.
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

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(onClick = onClose, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))) {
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
                    ProgressRing(ring, p.percent)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t("Finding vacant seats…"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                        Text(
                            t(p.retry ?: p.message.ifEmpty { "Starting…" }),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (p.retry != null) PartTint else MaterialTheme.colorScheme.onSurfaceVariant,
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
                    onClick = onPartial, enabled = partialReady, colors = solidButton(Brand.blue), shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).height(48.dp), contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    Icon(Icons.Default.Visibility, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(t("Show seats so far"), maxLines = 1, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = onBackground, shape = RoundedCornerShape(50), modifier = Modifier.weight(1f).height(48.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Icon(Icons.Default.Home, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(t("Check in background"), maxLines = 1, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
            SectionCard {
                val steps = listOf("Fetching train schedule", "Fetching train composition", "Checking vacancy lists", "Reading every coach's chart", "Computing journey paths")
                steps.forEachIndexed { i, label ->
                    val done = i < p.step
                    val current = i == p.step
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        when {
                            done -> Box(Modifier.size(26.dp).background(Brand.green, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                            current -> CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp, color = Brand.blue, trackColor = soft(Brand.blue, 0.14f))
                            else -> Surface(Modifier.size(26.dp), shape = CircleShape, border = BorderStroke(2.dp, MaterialTheme.colorScheme.outlineVariant), color = Color.Transparent) {}
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            t(label), Modifier.weight(1f),
                            fontWeight = when { current -> FontWeight.Bold; done -> FontWeight.Medium; else -> FontWeight.Normal },
                            color = when { done -> Brand.green; current -> MaterialTheme.colorScheme.onSurface; else -> MaterialTheme.colorScheme.onSurfaceVariant },
                        )
                        val count = when {
                            i == 2 && p.classesTotal > 0 -> "${p.classesDone}/${p.classesTotal} ${t("classes")}"
                            i == 3 && p.coaches.isNotEmpty() -> "${p.coachesDone}/${p.coaches.size} ${t("coaches")}"
                            else -> null
                        }
                        if (count != null) Surface(color = if (current) soft(Brand.blue, 0.12f) else MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(8.dp)) {
                            Text(count, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall,
                                color = if (current) Brand.blue else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (i < steps.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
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
                            CoachChip(coach, p.classes[coach] ?: guessClass(coach), n, coach in p.inFlight, coach in p.read, pulse.value)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(t("Blue: reading now. Outlined number: from the class list, waiting for the full coach chart. Filled: final."),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        // Running total, pinned at the bottom. It also opens the seats found so far.
        FreeSoFarBar(p.vacantSoFar, partialReady, onPartial)
    }
}

/** Ring in many colours around a small picture, with the percentage on it. */
@Composable
private fun ProgressRing(frac: Float, percent: Int) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Box(Modifier.size(116.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().rotate(-90f)) {
            val w = 11.dp.toPx()
            val tl = Offset(w / 2, w / 2)
            val sz = Size(size.width - w, size.height - w)
            drawArc(track, 0f, 360f, false, tl, sz, style = Stroke(w))
            val colors = listOf(Color(0xFF2F80ED), Color(0xFF7B61FF), Color(0xFFFF6FA8), Color(0xFFFFA62B), Color(0xFF2BC48A), Color(0xFF2F80ED))
            drawArc(Brush.sweepGradient(colors), 0f, 360f * frac.coerceIn(0.01f, 1f), false, tl, sz, style = Stroke(w, cap = StrokeCap.Round))
        }
        Box(
            Modifier.size(82.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(Color(0xFFD9EAFF), Color(0xFFFFEFD9)))),
            contentAlignment = Alignment.Center,
        ) {
            Text("💺", fontSize = 34.sp, modifier = Modifier.offset(x = (-8).dp, y = (-8).dp))
            Text("🔍", fontSize = 22.sp, modifier = Modifier.offset(x = 15.dp, y = (-12).dp))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xB3101828)).padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
                Text("$percent%", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }
    }
}

/** One coach: class icon, name, and berths free on the user's stretch ("…" still reading, "!" not loaded, "–" none). */
@Composable
private fun CoachChip(coach: String, cls: String?, n: Int?, reading: Boolean, final: Boolean, pulse: Float) {
    val txt = when { n == null -> "…"; n < 0 -> "!"; n == 0 -> "–"; else -> "$n" }
    val surface = MaterialTheme.colorScheme.surface
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    val (bg, border, fg) = when {
        reading -> Triple(surface, Brand.blue.copy(alpha = pulse), Brand.blue)
        n == null -> Triple(surface, MaterialTheme.colorScheme.outlineVariant, grey)
        n < 0 -> Triple(soft(BookedTint, 0.12f), BookedTint.copy(alpha = 0.3f), BookedTint)
        // From the class list only: outlined until the coach's own chart confirms it.
        !final -> Triple(surface, if (n > 0) FreeTint.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant, if (n > 0) FreeTint else grey)
        n == 0 -> Triple(soft(UnknownTint, 0.14f), Color.Transparent, grey)
        else -> Triple(soft(FreeTint, 0.14f), Color.Transparent, FreeTint)
    }
    Surface(shape = RoundedCornerShape(12.dp), color = bg, border = BorderStroke(if (reading) 2.dp else 1.dp, border), shadowElevation = if (reading) 3.dp else 0.dp) {
        Column(Modifier.width(64.dp).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(classIcon(cls), null, Modifier.size(14.dp), tint = classTint(cls))
                Spacer(Modifier.width(3.dp))
                Text(coach, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
            Text(txt, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}

/** Green bar: "● 13 berths free on your stretch so far"; tapping it shows those seats. */
@Composable
private fun FreeSoFarBar(n: Int, canOpen: Boolean, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).shadow(6.dp, shape, ambientColor = Brand.green, spotColor = Brand.green).clip(shape)
            .background(Brush.horizontalGradient(listOf(Color(0xFF22B573), Color(0xFF138A56)))).clickable(enabled = canOpen, onClick = onOpen)
            .padding(horizontal = 18.dp, vertical = 13.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).background(Color.White, CircleShape))
            Spacer(Modifier.width(10.dp))
            Text("$n", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 24.sp)
            Spacer(Modifier.width(8.dp))
            Text(t("berths free on your stretch so far"), color = Color.White, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (canOpen) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, t("Show seats so far"), tint = Color.White)
        }
    }
}
