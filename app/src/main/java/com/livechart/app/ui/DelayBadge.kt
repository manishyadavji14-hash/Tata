package com.livechart.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.livechart.app.data.DelayStat
import com.livechart.app.data.DelayStats

/**
 * How late a train usually is at a station over its last 7 runs. Loaded only when the card has been on screen for a
 * moment (fast scrolling asks nothing), kept for 20 hours.
 */
@Composable
fun rememberDelayStat(trainNo: String, station: String?): DelayStat? {
    val ctx = LocalContext.current
    if (station.isNullOrBlank() || trainNo.isBlank()) return null
    val stat by produceState(DelayStats.cached(ctx, trainNo, station), trainNo, station) {
        if (value != null) return@produceState
        kotlinx.coroutines.delay(700)
        value = DelayStats.get(ctx, Ntes.client, trainNo, station)
    }
    return stat
}

fun usualTint(avg: Int): Color = when { avg <= 5 -> Color(0xFF1E9E66); avg <= 20 -> Color(0xFFB7791F); else -> Color(0xFFD64545) }

/** "Usually on time" or "Avg +12m", coloured green / amber / red. Nothing while unknown. */
@Composable
fun DelayBadge(trainNo: String, station: String?, modifier: Modifier = Modifier) {
    val s = rememberDelayStat(trainNo, station) ?: return
    val c = usualTint(s.avgMin)
    val text = if (s.avgMin <= 5) t("Usually on time") else t("Avg +{0}m").withArgs("${s.avgMin}")
    val spoken = if (s.avgMin <= 5) t("Usually on time at {0} (last {1} runs)").withArgs(s.station, "${s.runs}")
    else t("Usually {0} min late at {1} (last {2} runs, up to {3} min)").withArgs("${s.avgMin}", s.station, "${s.runs}", "${s.maxMin}")
    Surface(color = c.copy(alpha = 0.13f), shape = RoundedCornerShape(50), modifier = modifier.semantics { contentDescription = spoken }) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, color = c, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
