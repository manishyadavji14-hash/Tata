package com.livechart.app.work

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmOn
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.livechart.app.data.LocalStore
import com.livechart.app.ui.Lang

/** Full-screen "your station is near" screen with Stop and Snooze, shown over the lock screen. */
class AlarmRingActivity : ComponentActivity() {
    companion object { const val ACTION_CLOSE = "com.livechart.app.CLOSE_RING" }

    private val closer = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ContextCompat.registerReceiver(this, closer, IntentFilter(ACTION_CLOSE), ContextCompat.RECEIVER_NOT_EXPORTED)
        val hi = LocalStore(this).language == "hi"
        show(intent)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize(), color = Color(0xFF0D1B3E)) {
                    Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "pulse").animateFloat(
                            if (gentle) 0.08f else 0.18f, if (gentle) 0.45f else 0.18f,
                            androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1400), androidx.compose.animation.core.RepeatMode.Reverse), label = "a",
                        )
                        Box(Modifier.size(140.dp).background(Color(0xFFFFC107).copy(alpha = pulse), CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.AlarmOn, null, tint = Color(0xFFFFC107), modifier = Modifier.size(84.dp))
                        }
                        Spacer(Modifier.height(28.dp))
                        Text(title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(10.dp))
                        Text(text, color = Color(0xFFC5CAE9), fontSize = 17.sp, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(48.dp))
                        Button(
                            onClick = { startService(Intent(this@AlarmRingActivity, AlarmService::class.java).setAction(AlarmService.ACTION_STOP_RING)); finish() },
                            modifier = Modifier.fillMaxWidth().height(60.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E9E5B), contentColor = androidx.compose.ui.graphics.Color.White),
                        ) { Text(Lang.t(hi, "Stop"), fontSize = 20.sp) }
                        Spacer(Modifier.height(14.dp))
                        OutlinedButton(
                            onClick = { startService(Intent(this@AlarmRingActivity, AlarmService::class.java).setAction(AlarmService.ACTION_SNOOZE)); finish() },
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                        ) { Text(Lang.t(hi, "Snooze 5 min"), fontSize = 18.sp, color = Color.White) }
                    }
                }
            }
        }
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var title by androidx.compose.runtime.mutableStateOf("")
    private var text by androidx.compose.runtime.mutableStateOf("")
    private var gentle by androidx.compose.runtime.mutableStateOf(false)

    /** Reads the alarm from the intent; a second alarm (or a snooze ringing again) replaces the text on screen. */
    private fun show(i: Intent?) {
        title = i?.getStringExtra("title").orEmpty()
        text = i?.getStringExtra("text").orEmpty()
        gentle = i?.getBooleanExtra("gentle", false) == true
        handler.removeCallbacksAndMessages(null)
        // Silent wake-up: the screen starts dim and brightens over 30 seconds, and the circle pulses.
        if (gentle) for (k in 0..15) handler.postDelayed({
            if (!isFinishing) window.attributes = window.attributes.apply { screenBrightness = (0.05f + k / 15f * 0.95f).coerceAtMost(1f) }
        }, k * 2000L)
        else window.attributes = window.attributes.apply { screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        show(intent)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        safely { unregisterReceiver(closer) }
        super.onDestroy()
    }
}
