package com.livechart.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.livechart.app.ui.AppRoot
import com.livechart.app.ui.AppViewModel
import com.livechart.app.ui.MainViewModel
import com.livechart.app.ui.Route
import com.livechart.app.ui.Tab
import com.livechart.app.work.BackgroundWorker
import com.livechart.app.work.Notifier
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val nav: MainViewModel by viewModels()
    private val chart: AppViewModel by viewModels()

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Notifier.createChannels(this)
        com.livechart.app.work.AlarmService.channels(this)
        Thread { com.livechart.app.data.StationDb.init(applicationContext) }.start()
        com.livechart.app.work.AlarmService.sync(this)
        BackgroundWorker.schedule(this)
        if (Build.VERSION.SDK_INT >= 33 && nav.notifications && !Notifier.canNotify(this)) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        handle(intent)
        setContent {
            val system = isSystemInDarkTheme()
            val dark = when (nav.themeMode) { "dark" -> true; "system" -> system; else -> false }
            // Status bar icons must match the app's theme, not the phone's.
            androidx.compose.runtime.LaunchedEffect(dark) {
                val style = if (dark) androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            // Fixed railway-blue theme (dynamic colours made the blue headers inconsistent).
            val colors = if (dark) {
                darkColorScheme(
                    primary = Color(0xFF9FA8FF), onPrimary = Color(0xFF101447), primaryContainer = Color(0xFF2B3275), onPrimaryContainer = Color(0xFFE0E3FF),
                    secondary = Color(0xFF5CD68D), onSecondary = Color(0xFF00391C), secondaryContainer = Color(0xFF1B5E36),
                    tertiary = Color(0xFFFFB26B), tertiaryContainer = Color(0xFF6B3A00),
                    background = Color(0xFF0E1120), surface = Color(0xFF151A2E), surfaceVariant = Color(0xFF232945),
                    onSurfaceVariant = Color(0xFFC3C7DB), outlineVariant = Color(0xFF353B5A),
                )
            } else {
                lightColorScheme(
                    primary = Color(0xFF2F5BEA), onPrimary = Color.White, primaryContainer = Color(0xFFDDE5FF), onPrimaryContainer = Color(0xFF0B1F6B),
                    secondary = Color(0xFF1E9E66), onSecondary = Color.White, secondaryContainer = Color(0xFFD6F3E4), onSecondaryContainer = Color(0xFF0B5E3A),
                    tertiary = Color(0xFFEA6A25), tertiaryContainer = Color(0xFFFFE6D6),
                    background = Color(0xFFF3F6FB), surface = Color.White, surfaceVariant = Color(0xFFEDF1F8),
                    onSurface = Color(0xFF172033), onSurfaceVariant = Color(0xFF5B6478), outlineVariant = Color(0xFFDCE2EE),
                )
            }
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    AppRoot(nav, chart)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        nav.reload()
    }

    override fun onStart() {
        super.onStart()
        com.livechart.app.data.AppState.foreground = true
    }

    override fun onStop() {
        super.onStop()
        com.livechart.app.data.AppState.foreground = false
    }

    /** Opens the screen a notification points to. */
    private fun handle(intent: Intent?) {
        val open = intent?.getStringExtra("open") ?: return
        val train = intent.getStringExtra("trainNo") ?: return
        when (open) {
            "chart" -> {
                chart.prefill(
                    train, intent.getStringExtra("from"), intent.getStringExtra("to"),
                    intent.getStringExtra("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }, null, autoSearch = true,
                )
                nav.goTab(Tab.Seats)
            }
            "live" -> nav.open(Route.Live(train, intent.getStringExtra("date")))
            // A background seat scan: show what it found (or its progress).
            "seats" -> { chart.showPartial = true; chart.seenScan(); nav.goTab(Tab.Seats) }
            "alarms" -> nav.open(Route.Alarms)
            "specials" -> nav.open(Route.Specials)
        }
        intent.removeExtra("open")
    }
}
