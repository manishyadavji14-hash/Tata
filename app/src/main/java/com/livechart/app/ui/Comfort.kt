package com.livechart.app.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Berth (or seat) positions a passenger can prefer: the six in sleeper and AC coaches, plus chair-car seats. */
enum class BerthKind(val label: String, val short: String) {
    Lower("Lower", "L"), Middle("Middle", "M"), Upper("Upper", "U"),
    SideLower("Side lower", "SL"), SideMiddle("Side middle", "SM"), SideUpper("Side upper", "SU"),
    Window("Window", "W"), Aisle("Aisle", "A"),
}

/** Position of a berth from its IRCTC code (L, M, U, R, D, P, W, A…); null for cabins, coupes and odd codes. */
fun berthKind(code: String): BerthKind? = when (berthName(code)) {
    "Lower" -> BerthKind.Lower
    "Middle", "Middle seat" -> BerthKind.Middle
    "Upper" -> BerthKind.Upper
    "Side lower" -> BerthKind.SideLower
    "Side middle" -> BerthKind.SideMiddle
    "Side upper" -> BerthKind.SideUpper
    "Window" -> BerthKind.Window
    "Aisle" -> BerthKind.Aisle
    else -> null
}

/** The seats a passenger is happy with: classes to check, berth positions, and whether a part-way berth is any use. */
data class ComfortPref(
    val classes: Set<String> = emptySet(),
    val berths: Set<BerthKind> = emptySet(),
    val wholeOnly: Boolean = false,
) {
    fun allowsClass(cls: String) = classes.isEmpty() || cls.uppercase() in classes

    /** Berths without a known position (cabins, coupes) always pass, so 1A berths are never hidden. */
    fun allowsBerth(code: String): Boolean {
        if (berths.isEmpty()) return true
        val k = berthKind(code) ?: return true
        return k in berths
    }

    val isDefault get() = classes.isEmpty() && berths.isEmpty() && !wholeOnly
}

/** Classes offered when choosing what to check, in the order people book them. */
val COMFORT_CLASSES = listOf("SL", "3E", "3A", "2A", "1A", "CC", "EC", "2S", "EA")

private fun <T> Set<T>.toggle(x: T): Set<T> = if (x in this) this - x else this + x

/** The comfort choice shared by every screen and remembered on the phone. */
object ComfortPrefs {
    var current by mutableStateOf(ComfortPref())
        private set
    @Volatile
    private var loaded = false

    fun load(ctx: Context): ComfortPref {
        if (!loaded) {
            loaded = true
            val p = ctx.getSharedPreferences("comfort", Context.MODE_PRIVATE)
            current = ComfortPref(
                classes = p.getString("classes", "").orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
                berths = p.getString("berths", "").orEmpty().split(",").mapNotNull { n -> BerthKind.entries.firstOrNull { it.name == n } }.toSet(),
                wholeOnly = p.getBoolean("wholeOnly", false),
            )
        }
        return current
    }

    /** Reads the choice from the phone again (after a backup was restored). */
    fun reload(ctx: Context): ComfortPref {
        loaded = false
        return load(ctx)
    }

    fun update(ctx: Context, c: ComfortPref) {
        current = c
        ctx.getSharedPreferences("comfort", Context.MODE_PRIVATE).edit()
            .putString("classes", c.classes.joinToString(","))
            .putString("berths", c.berths.joinToString(",") { it.name })
            .putBoolean("wholeOnly", c.wholeOnly)
            .apply()
    }
}

/** "Lower, Side lower" or "3A, 2A · Lower" for short summaries. */
@Composable
fun comfortText(c: ComfortPref, withClasses: Boolean): String {
    val parts = buildList {
        if (withClasses && c.classes.isNotEmpty()) add(COMFORT_CLASSES.filter { it in c.classes }.joinToString(", "))
        if (c.berths.isNotEmpty()) add(BerthKind.entries.filter { it in c.berths }.map { t(it.label) }.joinToString(", "))
        if (c.wholeOnly) add(t("whole way only"))
    }
    return parts.joinToString(" · ")
}

/**
 * "Your comfort": classes to check (optional), berth positions and "free the whole way only".
 * Changes are saved at once and apply everywhere.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ComfortPicker(pref: ComfortPref, onChange: (ComfortPref) -> Unit, showClasses: Boolean, modifier: Modifier = Modifier, showWhole: Boolean = true, header: Boolean = true) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (header) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("💺", fontSize = 18.sp)
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(t("Your comfort"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(t("Remembered for next time"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!pref.isDefault) Text(
            t("Reset to any seat"), color = Brand.blue, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onChange(ComfortPref()) }.padding(vertical = 2.dp),
        )
        if (showClasses) {
            Text(t("Classes to check"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoicePill(t("All classes"), pref.classes.isEmpty(), { onChange(pref.copy(classes = emptySet())) })
                COMFORT_CLASSES.forEach { c -> ChoicePill(c, c in pref.classes, { onChange(pref.copy(classes = pref.classes.toggle(c))) }) }
            }
        }
        Text(t("Berth"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoicePill(t("Any berth"), pref.berths.isEmpty(), { onChange(pref.copy(berths = emptySet())) })
            BerthKind.entries.forEach { k -> ChoicePill(t(k.label), k in pref.berths, { onChange(pref.copy(berths = pref.berths.toggle(k))) }) }
        }
        if (showWhole) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t("Free the whole way only"), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                Text(t("Hide berths that are free for only part of your journey"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = pref.wholeOnly, onCheckedChange = { onChange(pref.copy(wholeOnly = it)) },
                colors = SwitchDefaults.colors(checkedTrackColor = Brand.blue, checkedThumbColor = Color.White, checkedBorderColor = Brand.blue),
            )
        }
        if (showClasses && pref.classes.isNotEmpty()) Text(
            t("Only these classes are read, so checking is faster."),
            style = MaterialTheme.typography.labelSmall, color = Brand.green, fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * "Your comfort" as one line ("💺 3A, 2A · Lower") that opens the full choice when tapped, so lists below stay
 * close to the top. It opens by itself the first time, while nothing has been chosen.
 */
@Composable
fun ComfortCard(pref: ComfortPref, onChange: (ComfortPref) -> Unit, showClasses: Boolean, showWhole: Boolean = true) {
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    SectionCard {
        Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Text("💺", fontSize = 18.sp)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(t("Your comfort"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    comfortText(pref, withClasses = showClasses).ifEmpty { if (showClasses) t("All classes · Any berth") else t("Any berth") },
                    style = MaterialTheme.typography.labelMedium, color = if (pref.isDefault) MaterialTheme.colorScheme.onSurfaceVariant else Brand.blue,
                    fontWeight = if (pref.isDefault) FontWeight.Normal else FontWeight.SemiBold,
                )
            }
            Text(if (open) t("Done") else t("Change"), color = Brand.blue, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
            androidx.compose.material3.Icon(
                if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                null, tint = Brand.blue,
            )
        }
        if (open) ComfortPicker(pref, onChange, showClasses, Modifier.padding(top = 10.dp), showWhole = showWhole, header = false)
    }
}

