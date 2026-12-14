package com.livechart.app.ui

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Full screen "Finding vacant seats…" with steps, a progress ring and a coach grid. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChartLoadingScreen(title: String, subtitle: String, p: LoadProgress, onClose: () -> Unit) {
    val ring by animateFloatAsState(p.percent / 100f, label = "ring")
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(onClick = onClose, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp) {
                Icon(Icons.Default.Close, t("Close"), Modifier.padding(12.dp))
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
                    val col = MaterialTheme.colorScheme.primary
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
                }
            }
        }
        SectionCard {
            val steps = listOf("Fetching train schedule", "Fetching train composition", "Reading every coach's chart", "Checking vacancy lists", "Computing journey paths")
            steps.forEachIndexed { i, label ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    when {
                        i < p.step -> Box(Modifier.size(26.dp).background(FreeTint.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Check, null, tint = FreeTint, modifier = Modifier.size(16.dp))
                        }
                        i == p.step -> CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp)
                        else -> Box(Modifier.size(26.dp).background(Color.Transparent, CircleShape).then(Modifier.padding(1.dp))) {
                            Surface(Modifier.fillMaxSize(), shape = CircleShape, border = BorderStroke(2.dp, MaterialTheme.colorScheme.outlineVariant), color = Color.Transparent) {}
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(t(label), Modifier.weight(1f), fontWeight = if (i == p.step) FontWeight.Bold else FontWeight.Normal,
                        color = if (i > p.step) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    if (i == 2 && p.coaches.isNotEmpty()) Text("${p.coachesDone}/${p.coaches.size} ${t("coaches")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (i == 3 && p.classesTotal > 0) Text("${p.classesDone}/${p.classesTotal} ${t("classes")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        val (bg, border, txt) = when {
                            n == null -> Triple(Color.Transparent, MaterialTheme.colorScheme.onSurface, "…")
                            n < 0 -> Triple(BookedTint.copy(alpha = 0.12f), BookedTint, "!")
                            n == 0 -> Triple(MaterialTheme.colorScheme.surfaceVariant, Color.Transparent, "–")
                            else -> Triple(FreeTint.copy(alpha = 0.15f), Color.Transparent, "$n")
                        }
                        Surface(shape = RoundedCornerShape(10.dp), color = bg, border = BorderStroke(if (n == null) 2.dp else 0.dp, border)) {
                            Column(Modifier.width(52.dp).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(coach, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                                Text(txt, color = if ((n ?: 0) > 0) FreeTint else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(FreeTint, CircleShape))
                    Spacer(Modifier.width(10.dp))
                    Text("${p.vacantSoFar}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.width(6.dp))
                    Text(t("berths free on your stretch so far"), Modifier.weight(1f))
                }
            }
        }
    }
}
