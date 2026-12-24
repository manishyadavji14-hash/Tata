package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.livechart.app.BuildConfig

const val APK_LINK = "https://github.com/manishyadavji14-hash/Tata/raw/livechart/dist/livechart.apk"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlainTopBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
        title = { Text(title) },
    )
}

@Composable
fun SettingsScreen(nav: MainViewModel) {
    val ctx = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        nav.changeNotifications(granted)
    }
    val shareMsg = t("Find vacant train berths after chart preparation with Livechart:") + " $APK_LINK"
    Scaffold(topBar = { PlainTopBar(t("Settings"), { nav.back() }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Section(t("GENERAL"))
            Card {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Language, null)
                    Spacer(Modifier.size(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t("Language"), fontWeight = FontWeight.SemiBold)
                        Text(t("Choose app language"), style = MaterialTheme.typography.bodySmall)
                    }
                    FilterChip(selected = !nav.hindi, onClick = { nav.setLanguage(false) }, label = { Text("English") })
                    Spacer(Modifier.size(6.dp))
                    FilterChip(selected = nav.hindi, onClick = { nav.setLanguage(true) }, label = { Text("हिंदी") })
                }
            }
            Card {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Palette, null)
                    Spacer(Modifier.size(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t("Theme"), fontWeight = FontWeight.SemiBold)
                        Text(t("Light is the app's own look"), style = MaterialTheme.typography.bodySmall)
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("light" to t("Light"), "dark" to t("Dark"), "black" to t("True black"), "system" to t("Same as phone")).forEach { (m, label) ->
                        FilterChip(selected = nav.themeMode == m, onClick = { nav.changeTheme(m) }, label = { Text(label) })
                    }
                }
            }
            Card {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Aa", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Spacer(Modifier.size(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t("Text size"), fontWeight = FontWeight.SemiBold)
                        Text(t("Bigger text everywhere in the app"), style = MaterialTheme.typography.bodySmall)
                    }
                }
                Row(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1f to t("Normal"), 1.15f to t("Large"), 1.3f to t("Extra large")).forEach { (v, label) ->
                        FilterChip(selected = kotlin.math.abs(nav.textScale - v) < 0.01f, onClick = { nav.changeTextScale(v) }, label = { Text(label) })
                    }
                }
            }
            Section(t("SUPPORT"))
            Card {
                SettingRow(Icons.Default.Share, t("Share App"), t("Share Livechart with friends and family")) {
                    shareText(ctx, shareMsg)
                }
            }
            Section(t("NOTIFICATIONS"))
            Card {
                Column {
                    SwitchRow(Icons.Default.Notifications, t("Notifications"), t("Chart alerts and station alarms"), nav.notifications) { on ->
                        if (on && Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else nav.changeNotifications(on)
                    }
                    HorizontalDivider()
                    SwitchRow(Icons.Default.Route, t("Journey reminders"), t("Notify about an hour before departure"), nav.reminders) { nav.changeReminders(it) }
                    HorizontalDivider()
                    SettingRow(Icons.Default.Notifications, t("Alarms & alerts"), t("Station alarms, chart alerts, alarm test")) { nav.open(Route.Alarms) }
                }
            }
            Section(t("BACKGROUND"))
            BackgroundSettingsCard(nav)
            Section(t("BACKUP"))
            BackupCard(nav)
            Section(t("ABOUT"))
            Card {
                SettingRow(Icons.Default.Info, t("About Livechart"), t("Created by {0} · version {1} · updates").withArgs(CREATOR, BuildConfig.VERSION_NAME)) { nav.open(Route.About) }
            }
            Section(t("LEGAL"))
            Card {
                Column {
                    SettingRow(Icons.Default.Shield, t("Privacy Policy"), t("How we handle your data")) { nav.open(Route.Legal("privacy")) }
                    HorizontalDivider()
                    SettingRow(Icons.Default.Info, t("Disclaimer"), t("Data accuracy and limitations")) { nav.open(Route.Legal("disclaimer")) }
                    HorizontalDivider()
                    SettingRow(Icons.Default.Gavel, t("Terms & Conditions"), t("Rules for using Livechart")) { nav.open(Route.Legal("terms")) }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("${t("Version")} ${BuildConfig.VERSION_NAME}", Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            Text(t("Made in India") + " · " + t("Created by") + " " + CREATOR, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun Section(t: String) = Text(t, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))

@Composable
private fun SettingRow(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    androidx.compose.material3.Surface(onClick = onClick, color = androidx.compose.ui.graphics.Color.Transparent) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null)
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(sub, style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
}

@Composable
private fun SwitchRow(icon: ImageVector, title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null)
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(sub, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun LegalScreen(nav: MainViewModel, kind: String) {
    val (title, body) = when (kind) {
        "privacy" -> t("Privacy Policy") to t("LEGAL_PRIVACY")
        "terms" -> t("Terms & Conditions") to t("LEGAL_TERMS")
        else -> t("Disclaimer") to t("LEGAL_DISCLAIMER")
    }
    Scaffold(topBar = { PlainTopBar(title, { nav.back() }) }) { pad ->
        Text(body, Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

// ------------------------------------------------------------------ speedometer

@SuppressLint("MissingPermission")
@Composable
fun SpeedometerScreen(nav: MainViewModel) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(hasLocation(ctx)) }
    val locate = rememberLocationEnabler()
    // Ask for permission and to switch GPS on, like Google Maps does.
    LaunchedEffect(Unit) { locate.request { granted = it } }
    var speed by remember { mutableFloatStateOf(0f) }
    var max by remember { mutableFloatStateOf(0f) }
    var distance by remember { mutableFloatStateOf(0f) }
    var accuracy by remember { mutableFloatStateOf(0f) }
    var startedAt by remember { mutableStateOf(0L) }
    var last by remember { mutableStateOf<Location?>(null) }

    if (granted) {
        DisposableEffect(Unit) {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val listener = LocationListener { loc ->
                val kmh = if (loc.hasSpeed()) loc.speed * 3.6f else last?.let { p ->
                    val dt = (loc.time - p.time) / 1000f
                    if (dt > 0) p.distanceTo(loc) / dt * 3.6f else 0f
                } ?: 0f
                speed = kmh
                if (kmh > max) max = kmh
                last?.let { p -> if (loc.accuracy < 50) distance += p.distanceTo(loc) }
                accuracy = loc.accuracy
                last = loc
                if (startedAt == 0L) startedAt = System.currentTimeMillis()
            }
            safely { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener) }
            onDispose { lm.removeUpdates(listener) }
        }
    }

    Scaffold(topBar = { PlainTopBar(t("Speedometer"), { nav.back() }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (!granted) {
                Text(t("The speedometer uses your phone's GPS. Location stays on the phone."))
                Button(onClick = { locate.request { granted = it } }) { Text(t("Turn on location")) }
            } else {
                Spacer(Modifier.height(24.dp))
                Box(contentAlignment = Alignment.Center) {
                    androidx.compose.material3.CircularProgressIndicator(
                        progress = { (speed / 160f).coerceIn(0f, 1f) },
                        modifier = Modifier.size(240.dp),
                        strokeWidth = 14.dp,
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("%.0f".format(speed), fontSize = 64.sp, fontWeight = FontWeight.Bold)
                        Text("km/h")
                    }
                }
                val hours = if (startedAt > 0) (System.currentTimeMillis() - startedAt) / 3_600_000f else 0f
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Stat("%.0f".format(max), t("Max km/h"))
                    Stat("%.1f".format(distance / 1000f), "km")
                    Stat(if (hours > 0.01f) "%.0f".format(distance / 1000f / hours) else "-", t("Avg km/h"))
                }
                Text(if (accuracy > 0) "${t("GPS accuracy")} ±${accuracy.toInt()} m" else t("Waiting for GPS… sit near a window."), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { max = 0f; distance = 0f; startedAt = 0L; last = null }) { Text(t("Reset")) }
            }
        }
    }
}

@Composable
private fun Stat(v: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(v, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

private fun hasLocation(ctx: Context) =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
