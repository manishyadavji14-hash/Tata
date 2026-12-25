package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livechart.app.BuildConfig
import com.livechart.app.data.AppUpdate
import com.livechart.app.data.Backup
import com.livechart.app.data.UpdateChecker
import kotlinx.coroutines.launch

const val CREATOR = "Maneesh Yadav"

/** What this version brought, for About (English; translated through [t]). */
val WHATS_NEW = listOf(
    "Station list stays above the keyboard; Find trains opens at the next train; station lists open where the train is now",
    "Type a station right on Home: top 5 matches as you type",
    "Live status no longer guesses far ahead when NTES reports are late",
    "Safer and steadier: key and model checks, exact Tatkal times, alarm fixes, correct dates around New Year, many smaller fixes",
    "New speedometer: dial, 3-minute graph, moving time, screen stays on",
    "Save a trip offline: seats, coach position, timetable, platforms, station maps and PNR in one card",
    "Station map marks where your coach stops and the nearest stairs, bridge or gate",
    "New widgets: next journey and chart countdown; shares are now image cards",
    "Delay badges on train lists, and a risk warning for tight changes",
    "Station alarm: silent wake-up and a when it leaves the previous halt trigger",
    "True black theme, and screen reader labels on coaches and berths",
    "Steadier station alarms on Android 14 and 15, less battery and data use, faster IRCTC requests",
    "Many more trains on the map: every train due at about 45 big stations is shown",
    "Station layout: platforms, foot overbridges, entry and exit gates, and the walk to your platform",
    "Train map: search any train, show or hide train types, follow a train, swipe up for live status",
    "Saved charts delete themselves once the train reaches your station; long press to delete one",
    "Your 4 recent trains on Home, with live delay and a Seats button",
    "Cleaner screens: search forms, chart status, Home extras and Settings fold into one line until you tap",
    "Details slide up from the bottom; screens show their layout at once while data loads",
    "Train map groups crowded trains into bubbles and draws only what is in view",
    "Text size setting, one main orange button per screen, and smooth screen changes",
    "Special trains on your route, with a Currently running filter and the date they run",
    "Chart 2 alert: which berths freed up or were taken since chart 1",
    "Journey day: one notification with platform, delay and where to stand, and a platform change alert",
    "Tatkal reminder 5 minutes before booking opens",
    "Show the TTE: free berths in big text, in English and Hindi",
    "Upgrade tip, quota berths, and how late the train usually is at your station",
    "Wake-me alarm and Share my journey from the next-journey card",
    "One change at a junction when direct trains have no seat",
    "Backup and restore, background check setting, and update notices in the app",
)

fun openLink(ctx: Context, url: String) {
    safely { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Home: "Livechart 4.7.0 is ready" with a download button, until the user installs it or closes the card. */
@Composable
fun UpdateBanner() {
    val ctx = LocalContext.current
    var u by remember { mutableStateOf<AppUpdate?>(null) }
    LaunchedEffect(Unit) { u = UpdateChecker.check(ctx, BuildConfig.VERSION_CODE)?.takeIf { !UpdateChecker.dismissed(ctx, it.versionCode) } }
    val x = u ?: return
    Surface(color = soft(Brand.green, 0.12f), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, Brand.green.copy(alpha = 0.4f))) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🎉", fontSize = 22.sp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(t("Livechart {0} is ready").withArgs(x.versionName), fontWeight = FontWeight.Bold)
                    Text(t("You have {0}. Your data stays when you install it.").withArgs(BuildConfig.VERSION_NAME), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { UpdateChecker.dismiss(ctx, x.versionCode); u = null }) { Icon(Icons.Default.Close, t("Close"), Modifier.size(18.dp)) }
            }
            x.notes.take(3).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            Button(onClick = { openLink(ctx, x.apk) }, colors = solidButton(Brand.green), modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Download, null); Spacer(Modifier.width(6.dp))
                Text(t("Download update") + if (x.sizeBytes > 0) " (%.1f MB)".format(x.sizeBytes / 1_048_576.0) else "", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun AboutScreen(nav: MainViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf<AppUpdate?>(null) }
    val latest = t("You have the latest version.")
    val failed = t("Could not check. Try again with internet.")
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        GradientTopBar(t("About Livechart"), "${t("Version")} ${BuildConfig.VERSION_NAME}", onBack = { nav.back() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SectionCard {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(72.dp).background(Brand.header, CircleShape), contentAlignment = Alignment.Center) { Text("🚆", fontSize = 36.sp) }
                    Spacer(Modifier.height(10.dp))
                    Text("Livechart", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                    Text("${t("Version")} ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Text(t("Created by"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(CREATOR, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Brand.blue)
                    Spacer(Modifier.height(8.dp))
                    Text(t("Vacant berths after the chart, live trains, PNR and alerts, made for Indian Railways passengers."),
                        style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                }
            }
            SectionCard {
                Text(t("Updates"), fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                val u = update
                if (u != null) {
                    Text(t("Livechart {0} is ready").withArgs(u.versionName), color = Brand.green, fontWeight = FontWeight.SemiBold)
                    u.notes.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    Button(onClick = { openLink(ctx, u.apk) }, colors = solidButton(Brand.green), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) { Text(t("Download update")) }
                } else {
                    result?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    OutlinedButton(onClick = {
                        checking = true
                        scope.launch {
                            val x = safely { UpdateChecker.check(ctx, BuildConfig.VERSION_CODE, force = true) }
                            update = x.getOrNull()
                            result = if (x.isFailure) failed else if (update == null) latest else null
                            checking = false
                        }
                    }, enabled = !checking, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        if (checking) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Text(t("Check for updates"))
                    }
                }
            }
            SectionCard {
                Text(t("What's new in {0}").withArgs(BuildConfig.VERSION_NAME), fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                WHATS_NEW.forEach { Text("• " + t(it), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp)) }
            }
            SectionCard {
                Text(t("Where the data comes from"), fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                listOf(
                    "IRCTC online charts" to t("vacant berths after chart preparation"),
                    "NTES (enquiry.indianrail.gov.in)" to t("live running status, station boards, trains between stations"),
                    "indianrail.gov.in" to t("PNR status"),
                ).forEach { (src, what) -> Text("• $src: $what", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp)) }
                Spacer(Modifier.height(6.dp))
                Text(t("Livechart shows public Indian Railways data for information only. Not affiliated with IRCTC or Indian Railways."),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val shareMsg = t("Find vacant train berths after chart preparation with Livechart:") + " " + UpdateChecker.APK_URL
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { nav.open(Route.Legal("privacy")) }, Modifier.weight(1f)) { Text(t("Privacy Policy"), maxLines = 1) }
                OutlinedButton(onClick = { shareText(ctx, shareMsg) }, Modifier.weight(1f)) {
                    Text(t("Share App"), maxLines = 1)
                }
            }
            Text("${t("Made in India")} · © $CREATOR", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}

/** Settings: background checks (how often) and the journey-day notification. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackgroundSettingsCard(nav: MainViewModel) {
    var open by rememberFold(null, false)
    val modeLabel = when (nav.bgMode) { "saver" -> t("Battery saver (hourly)"); "journeys" -> t("Only near a journey"); else -> t("Every 15 min") }
    Card(onClick = { if (!open) open = true }) {
        Column(Modifier.padding(14.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FoldHeader(t("Background checks"), modeLabel + " · " + t("Journey day notification") + ": " + (if (nav.journeyDay) t("On") else t("Off")), open) { open = !open }
            if (open) {
            Text(t("Chart alerts, seat watches, PNR follow-up and journey reminders run in the background."), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("normal" to t("Every 15 min"), "saver" to t("Battery saver (hourly)"), "journeys" to t("Only near a journey")).forEach { (m, label) ->
                    FilterChip(selected = nav.bgMode == m, onClick = { nav.changeBgMode(m) }, label = { Text(label) })
                }
            }
            Text(
                when (nav.bgMode) {
                    "saver" -> t("Checks once an hour: chart alerts can come up to an hour late.")
                    "journeys" -> t("Checks only when a journey, PNR, seat watch or alarm is within a day and a half. New special trains are not checked.")
                    else -> t("Checks every 15 minutes (the shortest Android allows). Best for chart alerts.")
                },
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t("Journey day notification"), fontWeight = FontWeight.SemiBold)
                    Text(t("From 4 hours before your train: platform, delay, arrival and where to stand. Alerts you if the platform changes."), style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = nav.journeyDay, onCheckedChange = { nav.changeJourneyDay(it) })
            }
            }
        }
    }
}

@Composable
private fun FoldHeader(title: String, summary: String, open: Boolean, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            if (!open) Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
    }
}

/** Settings: save everything to a file (Drive, Downloads, WhatsApp to yourself) and bring it back. */
@Composable
fun BackupCard(nav: MainViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<Pair<android.net.Uri, String>?>(null) }
    val saved = t("Backup saved.")
    val notSaved = t("Could not save the backup.")
    val bad = t("This is not a Livechart backup file.")
    val restored = t("Backup restored.")
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = Backup.write(ctx, uri, Backup.export(ctx))
            Toast.makeText(ctx, if (ok) saved else notSaved, Toast.LENGTH_SHORT).show()
        }
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = Backup.read(ctx, uri)
            val sum = text?.let { Backup.summary(it) }
            if (text == null || sum == null) Toast.makeText(ctx, bad, Toast.LENGTH_LONG).show() else pending = uri to text
        }
    }
    var open by rememberFold(null, false)
    Card(onClick = { if (!open) open = true }) {
        Column(Modifier.padding(14.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FoldHeader(t("Backup and restore"), t("Save everything to one file, or bring it back"), open) { open = !open }
            if (open) {
            Text(t("Saved PNRs, seat searches and alerts, seat watches, routes, alarms, recent searches, comfort choice and settings in one file. Keep it in Drive or send it to yourself."),
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { save.launch("livechart-backup-${todayIst()}.json") }, Modifier.weight(1f)) { Text(t("Save backup")) }
                OutlinedButton(onClick = { openFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) }, Modifier.weight(1f)) { Text(t("Restore")) }
            }
            }
        }
    }
    pending?.let { (_, text) ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(t("Restore this backup?")) },
            text = { Text((Backup.summary(text) ?: "") + "\n\n" + t("Items in the backup replace the same items on this phone.")) },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(t("Cancel")) } },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    if (Backup.restore(ctx, text)) { nav.afterRestore(); Toast.makeText(ctx, restored, Toast.LENGTH_SHORT).show() }
                    else Toast.makeText(ctx, bad, Toast.LENGTH_LONG).show()
                }) { Text(t("Restore"), fontWeight = FontWeight.Bold) }
            },
        )
    }
}
