package com.livechart.app.ui

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Open or closed state of a folding card, remembered on the phone under `key` (null = only while the screen is open). */
@Composable
fun rememberFold(key: String?, default: Boolean): MutableState<Boolean> {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    val state = remember(key) { mutableStateOf(if (key == null) default else prefs.getBoolean("fold:$key", default)) }
    if (key != null) LaunchedEffect(state.value) { prefs.edit().putBoolean("fold:$key", state.value).apply() }
    return state
}

/**
 * A card that shows one summary line and opens on a tap ("💺 Your comfort · 3A, Lower  Change ▾").
 * Used wherever a block of settings or details would otherwise push the useful content down.
 */
@Composable
fun FoldCard(
    emoji: String, title: String, summary: String, open: Boolean, onToggle: () -> Unit,
    modifier: Modifier = Modifier, summaryColor: androidx.compose.ui.graphics.Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    SectionCard(modifier) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, fontSize = 18.sp)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (summary.isNotEmpty()) Text(summary, style = MaterialTheme.typography.labelMedium, color = summaryColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(if (open) t("Done") else t("Open"), color = Brand.blue, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = Brand.blue)
        }
        AnimatedVisibility(open, enter = expandVertically(tween(180)) + fadeIn(tween(180)), exit = shrinkVertically(tween(150)) + fadeOut(tween(120))) {
            Column(Modifier.padding(top = 10.dp), content = content)
        }
    }
}

/** A grey block that gently pulses while the real content loads. */
@Composable
fun SkeletonBox(width: Dp? = null, height: Dp = 14.dp, modifier: Modifier = Modifier) {
    val a by rememberInfiniteTransition(label = "skeleton").animateFloat(0.35f, 0.8f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
    Box(
        (if (width != null) modifier.width(width) else modifier.fillMaxWidth()).height(height).alpha(a)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f), RoundedCornerShape(6.dp)),
    )
}

/** Placeholder cards shaped like the list that is loading, so the screen is laid out at once. */
@Composable
fun SkeletonCards(count: Int = 4, lines: Int = 3, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(count) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SkeletonBox(56.dp, 22.dp)
                    Spacer(Modifier.width(10.dp))
                    SkeletonBox(height = 16.dp, modifier = Modifier.weight(1f))
                }
                repeat(lines - 1) { i ->
                    Spacer(Modifier.height(8.dp))
                    SkeletonBox(height = 12.dp, modifier = Modifier.fillMaxWidth(if (i % 2 == 0) 0.8f else 0.55f))
                }
            }
        }
    }
}

/** Placeholder rows for a timeline or a board (time, dot, name). */
@Composable
fun SkeletonRows(count: Int = 8, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(count) { i ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonBox(44.dp, 12.dp)
                Spacer(Modifier.width(14.dp))
                Box(Modifier.size(12.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f), RoundedCornerShape(50)))
                Spacer(Modifier.width(14.dp))
                SkeletonBox(height = 14.dp, modifier = Modifier.fillMaxWidth(if (i % 3 == 0) 0.7f else 0.5f))
            }
        }
    }
}
