package com.livechart.app

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
        com.livechart.app.data.NtesClient.init(applicationContext)
        com.livechart.app.work.Tatkal.rearm(applicationContext)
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
            val dark = when (nav.themeMode) { "dark", "black" -> true; "system" -> system; else -> false }
            // Fixed railway-blue theme (dynamic colours made the blue headers inconsistent).
            // True black: pure black backgrounds save battery on OLED screens and are easiest on the eyes at night.
            val colors = if (nav.themeMode == "black") com.livechart.app.ui.LivechartDark.copy(
                background = Color.Black, surface = Color.Black, surfaceVariant = Color(0xFF141414),
                surfaceContainer = Color(0xFF0A0A0A), surfaceContainerLow = Color(0xFF050505), surfaceContainerHigh = Color(0xFF121212),
                surfaceContainerHighest = Color(0xFF181818), surfaceContainerLowest = Color.Black, outlineVariant = Color(0xFF2A2A2A),
            ) else if (dark) com.livechart.app.ui.LivechartDark else {
                lightColorScheme(
                    primary = Color(0xFF2F5BEA), onPrimary = Color.White, primaryContainer = Color(0xFFDDE5FF), onPrimaryContainer = Color(0xFF0B1F6B),
                    secondary = Color(0xFF1E9E66), onSecondary = Color.White, secondaryContainer = Color(0xFFD6F3E4), onSecondaryContainer = Color(0xFF0B5E3A),
                    tertiary = Color(0xFFEA6A25), tertiaryContainer = Color(0xFFFFE6D6),
                    background = Color(0xFFF3F6FB), surface = Color.White, surfaceVariant = Color(0xFFEDF1F8),
                    onSurface = Color(0xFF172033), onSurfaceVariant = Color(0xFF5B6478), outlineVariant = Color(0xFFDCE2EE),
                )
            }
            MaterialTheme(colorScheme = colors) {
                // The area behind the phone's status bar continues the screen's own header (gradient, dark map bar or plain).
                val top = com.livechart.app.ui.topStyle(nav, chart)
                val lightIcons = dark || top == com.livechart.app.ui.TopStyle.Gradient || top == com.livechart.app.ui.TopStyle.Dark
                androidx.compose.runtime.LaunchedEffect(lightIcons, dark) {
                    val clear = android.graphics.Color.TRANSPARENT
                    enableEdgeToEdge(
                        statusBarStyle = if (lightIcons) androidx.activity.SystemBarStyle.dark(clear) else androidx.activity.SystemBarStyle.light(clear, clear),
                        navigationBarStyle = if (dark) androidx.activity.SystemBarStyle.dark(clear) else androidx.activity.SystemBarStyle.light(clear, clear),
                    )
                }
                val strip = when (top) {
                    com.livechart.app.ui.TopStyle.Gradient -> com.livechart.app.ui.Brand.header
                    com.livechart.app.ui.TopStyle.Dark -> androidx.compose.ui.graphics.SolidColor(com.livechart.app.ui.Brand.mapNavy)
                    com.livechart.app.ui.TopStyle.Surface -> androidx.compose.ui.graphics.SolidColor(colors.surface)
                    com.livechart.app.ui.TopStyle.Background -> androidx.compose.ui.graphics.SolidColor(colors.background)
                }
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(colors.surface)) {
                    androidx.compose.foundation.layout.Box(
                        Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(strip),
                    )
                    Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                        // "Text size" in Settings scales all text on top of the phone's own font size.
                        val base = androidx.compose.ui.platform.LocalDensity.current
                        androidx.compose.runtime.CompositionLocalProvider(
                            androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(base.density, base.fontScale * nav.textScale),
                        ) { AppRoot(nav, chart) }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private var lastWidgetRefresh = 0L

    override fun onResume() {
        super.onResume()
        nav.reload()
        // Journey widgets pick up a new search or PNR when the app is opened.
        // At most every 10 minutes, so switching apps back and forth does not keep calling NTES.
        val now = System.currentTimeMillis()
        if (now - lastWidgetRefresh > 10 * 60_000L && com.livechart.app.work.JourneyWidgets.any(this)) {
            lastWidgetRefresh = now
            com.livechart.app.work.LiveWidget.refreshAll(this)
        }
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
                    intent.getStringExtra("date")?.let { safely { LocalDate.parse(it) }.getOrNull() }, null, autoSearch = true,
                )
                nav.goTab(Tab.Seats)
            }
            "live" -> nav.open(Route.Live(train, intent.getStringExtra("date")))
            // A background seat scan: show what it found (or its progress).
            "seats" -> { chart.showPartial = true; chart.seenScan(); nav.goTab(Tab.Seats) }
            // Chart out for a waitlisted or RAC PNR: the PNR screen with the number filled in and a fresh captcha.
            "pnr" -> intent.getStringExtra("pnr")?.let { nav.pendingPnr = it; nav.goTab(Tab.Pnr) }
            "alarms" -> nav.open(Route.Alarms)
            "specials" -> nav.open(Route.Specials)
        }
        intent.removeExtra("open")
    }
}
