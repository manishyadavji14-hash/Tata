package com.livechart.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.livechart.app.data.ExcpKind
import com.livechart.app.data.TrainAlerts
import com.livechart.app.data.TrainException

fun excpColor(k: ExcpKind) = when (k) {
    ExcpKind.Cancelled -> Color(0xFFC62828)
    ExcpKind.PartlyCancelled -> Color(0xFFE65100)
    ExcpKind.Diverted -> Color(0xFFF9A825)
    ExcpKind.Rescheduled -> Color(0xFF1565C0)
    ExcpKind.Changed -> Color(0xFF6A1B9A)
    ExcpKind.Normal -> Color(0xFF2E7D32)
}

fun excpLabel(k: ExcpKind) = when (k) {
    ExcpKind.Cancelled -> "Train cancelled"
    ExcpKind.PartlyCancelled -> "Partly cancelled"
    ExcpKind.Diverted -> "Train diverted"
    ExcpKind.Rescheduled -> "Train rescheduled"
    ExcpKind.Changed -> "Schedule changed"
    ExcpKind.Normal -> "Running normally"
}

/**
 * Loads (cached 3 h) and shows a coloured banner when a train is cancelled, diverted or rescheduled.
 * With `runStart` (the run's start date) a cancellation on other days is shown as such, not as "Train cancelled".
 */
@Composable
fun TrainAlertBanner(trainNo: String, modifier: Modifier = Modifier, showNormal: Boolean = false, runStart: java.time.LocalDate? = null) {
    val ctx = LocalContext.current
    var e by remember(trainNo) { mutableStateOf(TrainAlerts.cached(ctx, trainNo)) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(trainNo) { TrainAlerts.get(ctx, Ntes.client, trainNo)?.let { e = it } }
    val x = e ?: return
    if (!x.isProblem && !showNormal) return
    val notices = remember(x) { x.notices() }
    // Cancelled on other days only: still worth knowing, but this run is running.
    val otherDays = x.kind == ExcpKind.Cancelled && runStart != null && !x.cancelledFor(runStart)
    val c = if (otherDays) excpColor(ExcpKind.Diverted) else excpColor(x.kind)
    val dayFmt = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH)
    val title = if (otherDays) t("Cancelled on {0}, not on this run").withArgs(x.dates().joinToString(", ") { it.format(dayFmt) }) else t(excpLabel(x.kind))
    Surface(onClick = { open = !open }, color = c.copy(alpha = 0.13f), shape = RoundedCornerShape(12.dp), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (x.isProblem) Icons.Default.Warning else Icons.Default.CheckCircle, null, tint = c, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, color = c, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (notices.isNotEmpty()) Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = c)
            }
            if (!open && notices.isNotEmpty() && !otherDays) Text(notices.first().readable(), style = MaterialTheme.typography.labelSmall, maxLines = 1)
            AnimatedVisibility(open) {
                Column(Modifier.padding(top = 4.dp)) {
                    notices.forEach { Text("• ${it.readable()}", style = MaterialTheme.typography.bodySmall) }
                    Text(t("Source: NTES exceptional train info. Checked") + " " + java.text.SimpleDateFormat("d MMM h:mm a", java.util.Locale.ENGLISH).format(java.util.Date(x.checkedAt)),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

fun specialColor(k: TrainAlerts.SpecialKind) = when (k) {
    TrainAlerts.SpecialKind.Kumbh -> Color(0xFFEF6C00)
    TrainAlerts.SpecialKind.Exam -> Color(0xFF1565C0)
    TrainAlerts.SpecialKind.Festival -> Color(0xFFD81B60)
    TrainAlerts.SpecialKind.Holiday -> Color(0xFF00897B)
    TrainAlerts.SpecialKind.Other -> Color(0xFF6A1B9A)
}
