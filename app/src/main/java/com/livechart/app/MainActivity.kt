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
                darkColorScheme(primary = Color(0xFF8FB4FF), onPrimary = Color(0xFF0B1F44), primaryContainer = Color(0xFF1E3A6E))
            } else {
                lightColorScheme(primary = Color(0xFF1B4F9C), onPrimary = Color.White, primaryContainer = Color(0xFFD8E5FF))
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
        }
        intent.removeExtra("open")
    }
}
