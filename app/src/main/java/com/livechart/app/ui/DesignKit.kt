package com.livechart.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colours of the 4.3 design: blue-to-teal headers, an orange call to action, soft tinted chips. */
object Brand {
    val headerStart = Color(0xFF2443C4)
    val headerMid = Color(0xFF1E6FD9)
    val headerEnd = Color(0xFF10A79B)
    val ctaStart = Color(0xFFFF8B4D)
    val ctaEnd = Color(0xFFFF5A3C)
    val green = Color(0xFF1E9E66)
    val blue = Color(0xFF2F5BEA)
    val lavender = Color(0xFF7A5AE0)
    val peach = Color(0xFFEA6A25)
    val amber = Color(0xFFB7791F)
    val red = Color(0xFFD64545)
    val teal = Color(0xFF0E9F9A)
    val navy = Color(0xFF1B2A4E)

    /** Left to right, so the strip behind the status bar continues the header exactly. */
    val header = Brush.horizontalGradient(listOf(headerStart, headerMid, headerEnd))
    /** Map top bar and overlays. */
    val mapNavy = Color(0xFF10172A)
    val cta = Brush.horizontalGradient(listOf(ctaStart, ctaEnd))
}

@Composable
fun isDarkUi(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.4f

/** A soft tint of `c` for chip and tile backgrounds; stronger on dark screens so it still shows. */
@Composable
fun soft(c: Color, alpha: Float = 0.12f): Color = c.copy(alpha = if (isDarkUi()) alpha + 0.12f else alpha)

/** Blue-to-teal header with rounded bottom corners (Home, Live). */
@Composable
fun GradientHeader(modifier: Modifier = Modifier, bottomRadius: Dp = 26.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = bottomRadius, bottomEnd = bottomRadius))
            .background(Brand.header)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        content = content,
    )
}

/** Top bar on the blue-to-teal gradient with white title, optional subtitle and actions. */
@Composable
fun GradientTopBar(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(Brand.header).padding(start = 4.dp, end = 6.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back"), tint = Color.White) }
        else Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Color.White) { actions() }
    }
}

/** Glassy outlined pill on the gradient, e.g. "✨ Ask AI". */
@Composable
fun GlassPill(text: String, emoji: String? = null, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(50), color = Color.White.copy(alpha = 0.16f), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.65f))) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            if (emoji != null) { Text(emoji, fontSize = 14.sp); Spacer(Modifier.width(5.dp)) }
            Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Orange gradient pill: the main action of a screen. */
@Composable
fun PrimaryCta(text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false, trailing: ImageVector? = null) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier.fillMaxWidth().height(52.dp)
            .shadow(if (enabled) 6.dp else 0.dp, shape, ambientColor = Brand.ctaEnd, spotColor = Brand.ctaEnd)
            .clip(shape)
            .background(if (enabled) Brand.cta else SolidColor(Color(0xFFB9BECB)))
            .clickable(enabled = enabled && !loading, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
            else if (icon != null) Icon(icon, null, tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text(text, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
            if (trailing != null) { Spacer(Modifier.width(6.dp)); Icon(trailing, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
        }
    }
}

/** Outlined light-blue pill: the second action. */
@Composable
fun SecondaryCta(text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = if (isDarkUi()) MaterialTheme.colorScheme.primary else Brand.navy
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(50), color = soft(Brand.blue, 0.08f),
        border = BorderStroke(1.5.dp, (if (isDarkUi()) MaterialTheme.colorScheme.primary else Brand.navy).copy(alpha = if (enabled) 0.8f else 0.3f)),
        modifier = modifier.fillMaxWidth().height(50.dp),
    ) {
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Icon(icon, null, tint = c.copy(alpha = if (enabled) 1f else 0.4f))
            Spacer(Modifier.width(8.dp))
            Text(text, color = c.copy(alpha = if (enabled) 1f else 0.4f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** Small tinted tag such as "ON TIME" or "10M DELAY". */
@Composable
fun StatusTag(text: String, color: Color, dot: Boolean = true) {
    Surface(color = soft(color, 0.14f), shape = RoundedCornerShape(8.dp)) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            if (dot) { Box(Modifier.size(7.dp).background(color, CircleShape)); Spacer(Modifier.width(5.dp)) }
            Text(text, color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
    }
}

/** Two or more segments in a light rounded container; the chosen one is solid blue. */
@Composable
fun SegmentedControl(items: List<Pair<String, ImageVector>>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f), modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(4.dp)) {
            items.forEachIndexed { i, (label, icon) ->
                val on = i == selected
                Surface(onClick = { onSelect(i) }, shape = RoundedCornerShape(12.dp), color = if (on) Brand.blue else Color.Transparent, shadowElevation = if (on) 2.dp else 0.dp, modifier = Modifier.weight(1f)) {
                    Row(Modifier.padding(vertical = 11.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        val c = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                        Icon(icon, null, Modifier.size(18.dp), tint = c)
                        Spacer(Modifier.width(6.dp))
                        Text(label, color = c, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

/**
 * Tabs that each have their own colours (Overview / Paths / All Seats): solid `color` when chosen,
 * a soft `idle` tint otherwise. Counts sit in a small badge.
 */
@Composable
fun ColorTabs(items: List<ColorTab>, selected: Int, onSelect: (Int) -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f), shadowElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            items.forEachIndexed { i, tab ->
                val on = i == selected
                Surface(onClick = { onSelect(i) }, shape = RoundedCornerShape(14.dp), color = if (on) tab.color else soft(tab.idle, 0.13f), shadowElevation = if (on) 2.dp else 0.dp, modifier = Modifier.weight(1f)) {
                    Row(Modifier.padding(vertical = 10.dp, horizontal = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        val c = if (on) Color.White else tab.idle
                        Icon(tab.icon, null, Modifier.size(16.dp), tint = c)
                        Spacer(Modifier.width(4.dp))
                        Text(tab.label, color = c, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (tab.badge != null) {
                            Spacer(Modifier.width(4.dp))
                            Box(Modifier.background(if (on) Color.White else Brand.green, RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                Text("${tab.badge}", style = MaterialTheme.typography.labelSmall, color = if (on) tab.color else Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

data class ColorTab(val label: String, val icon: ImageVector, val color: Color, val badge: Int? = null, val idle: Color = color)

/** Filter chip of the new design: solid green with a tick when chosen, white with a thin outline otherwise. */
@Composable
fun ChoicePill(label: String, selected: Boolean, onClick: () -> Unit, color: Color = Brand.green) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(10.dp), color = if (selected) color else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (selected) color else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected) {
                Icon(Icons.Default.Check, null, Modifier.size(15.dp), tint = Color.White)
                Spacer(Modifier.width(4.dp))
            }
            Text(label, color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        }
    }
}

/** Soft pill with a thin border of the same colour ("Best", "✓ Verified against chart 2", "Cabin 66"). */
@Composable
fun OutlinePill(text: String, color: Color, modifier: Modifier = Modifier) {
    Surface(color = soft(color, 0.10f), shape = RoundedCornerShape(50), border = BorderStroke(1.dp, color.copy(alpha = 0.30f)), modifier = modifier) {
        Text(text, color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp))
    }
}

/** Light button with a dashed border, used for "+ Add PNR to track status". */
@Composable
fun DashedAction(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Brand.blue) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.fillMaxWidth().clip(shape).background(soft(color, 0.06f))
            .drawBehind {
                drawRoundRect(
                    color.copy(alpha = 0.55f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
                )
            }
            .clickable(onClick = onClick).padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp), tint = color)
            Spacer(Modifier.width(6.dp))
            Text(text, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** The app's dark palette, also used for the map's dark top bar and overlays. */
val LivechartDark = androidx.compose.material3.darkColorScheme(
    primary = Color(0xFF9FA8FF), onPrimary = Color(0xFF101447), primaryContainer = Color(0xFF2B3275), onPrimaryContainer = Color(0xFFE0E3FF),
    secondary = Color(0xFF5CD68D), onSecondary = Color(0xFF00391C), secondaryContainer = Color(0xFF1B5E36),
    tertiary = Color(0xFFFFB26B), tertiaryContainer = Color(0xFF6B3A00),
    background = Color(0xFF0E1120), surface = Color(0xFF151A2E), surfaceVariant = Color(0xFF232945),
    onSurfaceVariant = Color(0xFFC3C7DB), outlineVariant = Color(0xFF353B5A),
)

/** Service tile with a colourful picture (emoji), a pastel background and a thin border. */
@Composable
fun ServiceTile(emoji: String, label: String, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.height(96.dp).clip(shape)
            .background(Brush.verticalGradient(listOf(soft(accent, 0.16f), soft(accent, 0.05f))))
            .border(1.dp, accent.copy(alpha = 0.35f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(emoji, fontSize = 32.sp, modifier = Modifier.padding(top = 2.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2, fontWeight = FontWeight.Medium, lineHeight = 14.sp)
    }
}

/** Tinted note box with an emoji, like the "Charts come out…" tip. */
@Composable
fun NoteBox(text: String, color: Color, emoji: String = "ℹ️", modifier: Modifier = Modifier) {
    Surface(color = soft(color, 0.12f), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, color.copy(alpha = 0.25f)), modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
            Text(emoji, fontSize = 14.sp)
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** Section title with an optional "Clear"-style action on the right. */
@Composable
fun SectionTitle(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (action != null) Text(action, color = Brand.blue, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(horizontal = 8.dp, vertical = 4.dp))
    }
}
