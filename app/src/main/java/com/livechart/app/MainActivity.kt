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
            val dark = isSystemInDarkTheme()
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
                    primary = Color(0xFF283593), onPrimary = Color.White, primaryContainer = Color(0xFFDDE1FF), onPrimaryContainer = Color(0xFF0B1452),
                    secondary = Color(0xFF1B873F), onSecondary = Color.White, secondaryContainer = Color(0xFFCDEFD8),
                    tertiary = Color(0xFFE65100), tertiaryContainer = Color(0xFFFFE0CC),
                    background = Color(0xFFF4F6FC), surface = Color.White, surfaceVariant = Color(0xFFE9ECF7),
                    onSurfaceVariant = Color(0xFF555B73), outlineVariant = Color(0xFFD5D9E8),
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
            "alarms" -> nav.open(Route.Alarms)
            "specials" -> nav.open(Route.Specials)
        }
        intent.removeExtra("open")
    }
}
