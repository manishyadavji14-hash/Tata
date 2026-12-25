package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livechart.app.data.LocalStore
import com.livechart.app.data.TatkalReminder
import com.livechart.app.data.TimeUtil
import com.livechart.app.work.Tatkal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A journey the quick actions work on. `srcDate` = the day the train leaves its first station (null if unknown). */
data class JourneyRef(
    val trainNo: String, val trainName: String, val from: String, val to: String,
    /** yyyy-MM-dd at the boarding station. */
    val date: String, val srcDate: LocalDate?, val cls: String?, val hasTicket: Boolean,
)

/** "⏰ Wake me", "⚡ Tatkal", "📤 Share" for a journey. `share` builds the text (live details when known). */
@Composable
fun JourneyActions(nav: MainViewModel, j: JourneyRef, platform: String? = null, card: (() -> ShareCard)? = null, coach: CoachSpot? = null, towards: String? = null, share: () -> String) {
    val ctx = LocalContext.current
    var tatkal by remember { mutableStateOf(false) }
    val alarmOn = nav.alarms.any { it.active && it.trainNo == j.trainNo && it.station == j.to }
    val tatkalOn = remember(j, tatkal) { LocalStore(ctx).tatkal().any { it.key.startsWith(tatkalKey(j)) && it.at > System.currentTimeMillis() } }
    val setMsg = t("Alarm set: 30 min before {0}. Change it in Alarms.").withArgs(j.to)
    val noDate = t("Run date not known yet. Open the live status once and try again.")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionPill(if (alarmOn) "⏰ " + t("Alarm on") else "⏰ " + t("Wake me"), Brand.red, alarmOn) {
            val sd = j.srcDate
            if (alarmOn) nav.open(Route.Alarms)
            else if (sd == null) Toast.makeText(ctx, noDate, Toast.LENGTH_LONG).show()
            else { nav.wakeMe(j.trainNo, j.trainName, sd, j.to); Toast.makeText(ctx, setMsg, Toast.LENGTH_LONG).show() }
        }
        if (!j.hasTicket) ActionPill(if (tatkalOn) "⚡ " + t("Tatkal reminder on") else "⚡ " + t("Tatkal reminder"), Brand.amber, tatkalOn) { tatkal = true }
        ActionPill("🧭 " + t("Station layout") + (platform?.let { " · PF $it" } ?: ""), Brand.teal, false) {
            // With a known coach, the map marks where it stops on the platform.
            nav.open(coach?.takeIf { it.station == j.from }?.layoutRoute(towards)?.let { if (it.platform == null) it.copy(platform = platform) else it }
                ?: Route.StationLayout(j.from, com.livechart.app.data.StationDb.name(j.from) ?: j.from, platform, towards = towards))
        }
        ActionPill("💾 " + t("Save offline"), Brand.green, false) {
            nav.open(Route.OfflineTrip(j.trainNo, j.trainName, j.from, j.to, j.date, j.srcDate?.toString(), j.cls))
        }
        ActionPill("📤 " + t("Share journey"), Brand.blue, false) { val c = card?.invoke(); if (c != null) ShareCards.share(ctx, c, share()) else shareText(ctx, share()) }
    }
    if (tatkal) TatkalDialog(j) { tatkal = false }
}

private fun tatkalKey(j: JourneyRef) = "${j.trainNo}|${j.from}|${j.to}|${j.date}"

@Composable
private fun ActionPill(label: String, color: Color, on: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(50), color = if (on) soft(color, 0.16f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, color.copy(alpha = if (on) 0.6f else 0.35f))) {
        Text(label, Modifier.padding(horizontal = 12.dp, vertical = 7.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
            color = if (on) color else MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

/** Pick AC or Sleeper; shows when Tatkal opens and sets the reminder 5 minutes before. */
@Composable
private fun TatkalDialog(j: JourneyRef, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var ac by remember { mutableStateOf(j.cls?.let { Tatkal.isAc(it) } ?: true) }
    val sd = j.srcDate ?: safely { LocalDate.parse(j.date) }.getOrNull()
    val opens = sd?.let { Tatkal.opensAt(it, ac) }
    val remind = sd?.let { Tatkal.remindAt(it, ac) }
    val now = TimeUtil.nowIst()
    val f = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.ENGLISH)
    val hi = LocalHindi.current
    val done = t("Reminder set for {0}.")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Tatkal reminder"), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${j.trainNo} · ${j.from} → ${j.to} · ${dayLabelOf(j.date)}", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoicePill(t("AC classes · 10 AM"), ac, { ac = true })
                    ChoicePill(t("Sleeper / 2S · 11 AM"), !ac, { ac = false })
                }
                when {
                    opens == null -> Text(t("Journey date not known."))
                    now.isAfter(opens) -> Text(t("Tatkal booking for this journey opened on {0}. Book now if seats are left.").withArgs(opens.format(f)), color = Brand.amber)
                    else -> Text(t("Tatkal opens {0} (the day before the train leaves its first station). You get a reminder 5 minutes before, so you can log in to IRCTC in time.").withArgs(opens.format(f)))
                }
                Text(t("Tapping the reminder opens the IRCTC website."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Android 12+: an exact time needs "Alarms & reminders"; without it Android may ring a few minutes late.
                if (android.os.Build.VERSION.SDK_INT >= 31 && !ctx.getSystemService(android.app.AlarmManager::class.java).canScheduleExactAlarms()) {
                    Text(t("Turn on Alarms & reminders for Livechart, or the reminder may come a few minutes late."), style = MaterialTheme.typography.labelSmall, color = Brand.amber)
                    TextButton(onClick = {
                        safely { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + ctx.packageName))) }
                    }) { Text(t("Allow exact time"), fontWeight = FontWeight.Bold) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = remind != null && now.isBefore(remind), onClick = {
                val at = remind ?: return@TextButton
                val o = opens ?: return@TextButton
                val kind = if (ac) "AC" else "SL"
                Tatkal.set(ctx, TatkalReminder(
                    "${tatkalKey(j)}|$kind", Tatkal.epoch(at),
                    Lang.t(hi, "Tatkal opens in 5 minutes") + " · ${j.trainNo}",
                    Lang.t(hi, "{0} {1} → {2} on {3}. Tatkal ({4}) opens at {5}. Log in to IRCTC now.")
                        .withArgs(j.trainNo, j.from, j.to, j.date, if (ac) "AC" else "SL/2S", o.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))),
                ))
                Toast.makeText(ctx, done.withArgs(at.format(f)), Toast.LENGTH_LONG).show()
                onDismiss()
            }) { Text(t("Set reminder"), fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
    )
}
