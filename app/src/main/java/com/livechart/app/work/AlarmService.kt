package com.livechart.app.work

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.livechart.app.MainActivity
import com.livechart.app.R
import com.livechart.app.data.LivePosition
import com.livechart.app.data.LocalStore
import com.livechart.app.data.NtesClient
import com.livechart.app.data.StationAlarm
import com.livechart.app.data.StationDb
import com.livechart.app.data.TimeUtil
import com.livechart.app.ui.Lang
import com.livechart.app.ui.withArgs
import com.livechart.app.ui.hasLocationPermission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZoneId

/**
 * Keeps station alarms working while the phone is locked.
 *  - Time alarms: checks NTES every 2 minutes and rings when the expected arrival
 *    is within the chosen minutes.
 *  - GPS alarms: listens to the phone's location and rings when the station is
 *    within the chosen km (also falls back to the NTES time check).
 * Ringing plays the alarm sound and vibrates until Stop or Snooze is pressed.
 */
class AlarmService : Service() {

    companion object {
        const val CH_RUN = "alarm_run"
        const val CH_RING = "alarm_ring"
        private const val ID_RUN = 4100
        private const val ID_RING = 4101
        const val ACTION_STOP_RING = "stop_ring"
        const val ACTION_SNOOZE = "snooze"
        const val ACTION_TEST = "test"
        /** Sent by AlarmManager when a snooze is over (survives the service being stopped meanwhile). */
        const val ACTION_SNOOZE_FIRE = "snooze_fire"
        const val EXTRA_ID = "alarm_id"

        /** True while the service runs in this process (the worker then leaves the journey-day notification to it). */
        @Volatile
        var running = false
            private set

        fun sync(ctx: Context) {
            val any = LocalStore(ctx).alarms().any { it.active } || JourneyDay.current(ctx) != null
            val i = Intent(ctx, AlarmService::class.java)
            if (any) safely { androidx.core.content.ContextCompat.startForegroundService(ctx, i) }
            else ctx.stopService(i)
        }

        fun test(ctx: Context) {
            val i = Intent(ctx, AlarmService::class.java).setAction(ACTION_TEST)
            safely { androidx.core.content.ContextCompat.startForegroundService(ctx, i) }
        }

        fun channels(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_RUN, "Station alarm running", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CH_RING, "Station alarm ringing", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null) // sound is played by the service so it loops until stopped
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            })
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loop: Job? = null
    private var player: MediaPlayer? = null
    private var lastLocation: Location? = null
    private var listener: LocationListener? = null
    private val ntes = NtesClient()
    private var lastNtesCheck = HashMap<Long, Long>()
    private var ringingId: Long? = null
    /** The journey-day text, refreshed every 2 minutes. */
    private var journey: JourneyDay.Info? = null
    private var lastJourneyCheck = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        StationDb.init(this)
        channels(this)
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // If Android does not let the service go to the foreground, stop at once instead of crashing 10 s later.
        if (!startInForeground(runningText())) { stopSelf(); return START_NOT_STICKY }
        when (intent?.action) {
            ACTION_STOP_RING -> stopRinging(snoozeMin = 0)
            ACTION_SNOOZE -> stopRinging(snoozeMin = 5)
            ACTION_TEST -> ring(null, Lang.t(hi(), "Test alarm"), Lang.t(hi(), "This is how your station alarm will sound."))
            ACTION_SNOOZE_FIRE -> {
                val id = intent.getLongExtra(EXTRA_ID, -1L)
                // Only if the alarm still exists and was not switched off during the snooze.
                LocalStore(this).alarms().firstOrNull { it.id == id && it.enabled }?.let { fire(it.copy(fired = false), Lang.t(hi(), "snoozed alarm")) }
            }
        }
        if (loop == null) loop = scope.launch { run() }
        startGpsIfNeeded()
        return START_STICKY
    }

    private fun hi() = LocalStore(this).language == "hi"

    /** True once startForeground() succeeded; later updates only refresh the notification. */
    private var inForeground = false

    /**
     * Android 15 allows a dataSync foreground service 6 hours a day, then calls onTimeout(). The service must stop
     * within seconds or the app crashes. It stops and says so; opening the app starts it again (as a location service
     * when the app is open, which has no such limit).
     */
    override fun onTimeout(startId: Int, fgsType: Int) = timedOut()

    override fun onTimeout(startId: Int) = timedOut()

    private fun timedOut() {
        val store = LocalStore(this)
        if (store.alarms().any { it.active }) Notifier.show(
            this, ID_RUN + 7, Notifier.CHANNEL_ALARM,
            Lang.t(hi(), "Station alarm paused by Android"),
            Lang.t(hi(), "Android limits background running to 6 hours a day. Open Livechart to keep the station alarm running."),
            mapOf("open" to "alarms", "trainNo" to "-"),
        )
        safely { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        inForeground = false
        stopSelf()
    }

    /** Shows (or updates) the running notification. Returns false when the service could not go to the foreground. */
    private fun startInForeground(text: String): Boolean {
        val jd = journey
        val target = if (jd != null) Intent(this, MainActivity::class.java).putExtra("open", "live").putExtra("trainNo", jd.journey.trainNo)
        else Intent(this, MainActivity::class.java).putExtra("open", "alarms").putExtra("trainNo", "-")
        val open = PendingIntent.getActivity(this, 1, target, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, CH_RUN)
            .setSmallIcon(R.drawable.ic_stat_train)
            .setContentTitle(jd?.title ?: Lang.t(hi(), "Station alarm is on"))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        if (inForeground) {
            safely { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(ID_RUN, n) }
            return true
        }
        // A location service may only be started while the app is on screen (Android 14+); from the background the
        // service runs as dataSync, and GPS alarms then fall back to the NTES time check.
        val needGps = LocalStore(this).alarms().any { it.active && it.mode == "gps" }
        val canLocate = hasLocationPermission(this) && needGps && com.livechart.app.data.AppState.foreground
        val types = if (Build.VERSION.SDK_INT >= 29) {
            listOfNotNull(if (canLocate) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else null, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else listOf(0)
        for (type in types) {
            if (safely { ServiceCompat.startForeground(this, ID_RUN, n, type) }.isSuccess) {
                inForeground = true
                locationType = Build.VERSION.SDK_INT >= 29 && type == ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                return true
            }
        }
        return false
    }

    /** The service runs as a location service, so GPS updates are allowed with the screen off. */
    private var locationType = false

    private fun runningText(): String {
        val a = LocalStore(this).alarms().filter { it.active }
        val jd = journey?.text
        if (a.isEmpty()) return jd ?: Lang.t(hi(), "No active alarms")
        return (if (jd != null) "$jd\n" else "") + a.joinToString("\n") { al ->
            val eta = if (al.etaMs > 0) " · ETA " + java.text.SimpleDateFormat("h:mm a", java.util.Locale.ENGLISH).format(java.util.Date(al.etaMs)) else ""
            val dist = lastLocation?.let { loc -> StationDb.latLon(al.station)?.let { s -> " · %.0f km".format(StationDb.km(loc.latitude to loc.longitude, s)) } } ?: ""
            "${al.trainNo} → ${al.stationName}$eta$dist"
        }
    }

    @SuppressLint("MissingPermission")
    private fun startGpsIfNeeded() {
        val needGps = LocalStore(this).alarms().any { it.active && it.mode == "gps" }
        if (!needGps || listener != null || !hasLocationPermission(this)) return
        // Without the location type, Android 14+ stops background location; the NTES time check still runs.
        if (Build.VERSION.SDK_INT >= 34 && !locationType && !com.livechart.app.data.AppState.foreground) return
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        val l = LocationListener { loc -> lastLocation = loc; checkGps() }
        listener = l
        safely { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 15_000L, 50f, l) }
        safely { lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 30_000L, 100f, l) }
    }

    private fun checkGps() {
        val loc = lastLocation ?: return
        LocalStore(this).alarms().filter { it.active && it.mode == "gps" }.forEach { a ->
            val st = StationDb.latLon(a.station) ?: return@forEach
            val km = StationDb.km(loc.latitude to loc.longitude, st)
            if (km <= a.kmBefore) fire(a, "%.1f km %s".format(km, Lang.t(hi(), "to go")))
        }
    }

    private suspend fun run() {
        while (scope.isActive) {
            val store = LocalStore(this)
            val active = store.alarms().filter { it.active }
            val today = JourneyDay.current(this, store)
            if (active.isEmpty() && ringingId == null && today == null) { stopSelf(); return }
            if (today == null) journey = null
            else if (System.currentTimeMillis() - lastJourneyCheck > 120_000L) {
                lastJourneyCheck = System.currentTimeMillis()
                journey = safely { JourneyDay.update(this, ntes) }.getOrNull()
                // The worker's copy of this notification is not needed while the service shows it.
                Notifier.cancel(this, JourneyDay.NOTIFICATION_ID)
            }
            for (a in active) {
                val last = lastNtesCheck[a.id] ?: 0L
                // Check NTES every 2 minutes, every minute when close.
                val close = a.etaMs > 0 && a.etaMs - System.currentTimeMillis() < (a.minutesBefore + 20) * 60_000L
                if (System.currentTimeMillis() - last < if (close) 60_000L else 120_000L) continue
                lastNtesCheck[a.id] = System.currentTimeMillis()
                val s = safely { ntes.liveStatus(a.trainNo, a.startDate) }.getOrNull() ?: continue
                val stop = s.stops.firstOrNull { it.code.equals(a.station, true) } ?: continue
                val (eta, _) = LivePosition.expectedArrival(s, stop)
                val etaMs = eta?.atZone(TimeUtil.IST)?.toInstant()?.toEpochMilli() ?: 0L
                store.updateAlarm(a.id) { it.copy(etaMs = etaMs) }
                val mins = eta?.let { Duration.between(TimeUtil.nowIst(), it).toMinutes() }
                val pos = LivePosition.estimate(s).position
                val idx = s.stops.indexOf(stop)
                val passed = pos?.let { p -> idx <= p.anchorIdx } ?: false
                // "When it leaves the halt before": NTES says it departed there, or the train is already past it.
                val prev = s.stops.getOrNull(idx - 1)
                val leftPrev = a.mode == "prev" && prev != null &&
                    (prev.departed || (pos != null && !pos.notStarted && (pos.anchorIdx > idx - 1 || (pos.anchorIdx == idx - 1 && !pos.atStation))))
                if (leftPrev && !passed) {
                    fire(a, Lang.t(hi(), "left {0}").withArgs(prev!!.name) + (if (mins != null && mins > 0) " · ${Lang.t(hi(), "expected in")} $mins ${Lang.t(hi(), "min")}" else ""))
                } else if (passed || (mins != null && mins <= a.minutesBefore)) {
                    fire(a, if (mins != null && mins > 0) "${Lang.t(hi(), "expected in")} $mins ${Lang.t(hi(), "min")}" else Lang.t(hi(), "arriving now"))
                }
            }
            startInForeground(runningText())
            checkGps()
            delay(30_000)
        }
    }

    private fun fire(a: StationAlarm, detail: String) {
        if (ringingId != null) return
        LocalStore(this).updateAlarm(a.id) { it.copy(fired = true) }
        ring(a.id, "${Lang.t(hi(), "Wake up! Your station is near")}: ${a.stationName}", "${a.trainNo} ${a.trainName} · $detail", a.gentle)
    }

    /** The silent wake-up's "soft sound after a minute" step, cancelled when the alarm is stopped. */
    private var gentleJob: Job? = null

    private fun ring(id: Long?, title: String, text: String, gentle: Boolean = false) {
        ringingId = id ?: -1L
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        // Android 14+: full-screen alarms need the user's permission; without it the alarm is a loud heads-up instead.
        val fullScreen = Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent()
        val stop = PendingIntent.getService(this, 2, Intent(this, AlarmService::class.java).setAction(ACTION_STOP_RING), PendingIntent.FLAG_IMMUTABLE)
        val snooze = PendingIntent.getService(this, 3, Intent(this, AlarmService::class.java).setAction(ACTION_SNOOZE), PendingIntent.FLAG_IMMUTABLE)
        val full = PendingIntent.getActivity(
            this, 4,
            Intent(this, AlarmRingActivity::class.java).putExtra("title", title).putExtra("text", text).putExtra("gentle", gentle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(this, CH_RING)
            .setSmallIcon(R.drawable.ic_stat_train)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .apply { if (fullScreen) setFullScreenIntent(full, true) }
            .setContentIntent(full)
            .setOngoing(true)
            .addAction(0, Lang.t(hi(), "Stop"), stop)
            .addAction(0, Lang.t(hi(), "Snooze 5 min"), snooze)
            .build()
        safely { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(ID_RING, n) }
        safely { startActivity(Intent(this, AlarmRingActivity::class.java).putExtra("title", title).putExtra("text", text).putExtra("gentle", gentle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        if (!gentle) { playSound(); return }
        // Silent wake-up: soft vibration pulses first; a quiet sound only if nobody stopped it within a minute.
        vibrator()?.let { v ->
            val pattern = longArrayOf(0, 400, 900, 400, 900, 700, 1200)
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pattern, 1)) else @Suppress("DEPRECATION") v.vibrate(pattern, 1)
        }
        val myId = ringingId
        gentleJob?.cancel()
        gentleJob = scope.launch {
            delay(60_000)
            if (ringingId != null && ringingId == myId) playSound(volume = 0.25f)
        }
    }

    private fun playSound(volume: Float = 1f) {
        if (player != null) return
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        // Prepared in the background (prepare() can block the main thread); a failed player is always released.
        val mp = MediaPlayer()
        player = mp
        val ok = safely {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            mp.setDataSource(this@AlarmService, uri)
            mp.isLooping = true
            mp.setVolume(volume, volume)
            mp.setOnPreparedListener { if (player === it) safely { it.start() } }
            mp.setOnErrorListener { p, _, _ -> releasePlayer(p); true }
            mp.prepareAsync()
        }.isSuccess
        if (!ok) releasePlayer(mp)
        vibrator()?.let { v ->
            val pattern = longArrayOf(0, 800, 600)
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pattern, 0)) else @Suppress("DEPRECATION") v.vibrate(pattern, 0)
        }
    }

    private fun vibrator(): Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
    } else @Suppress("DEPRECATION") (getSystemService(VIBRATOR_SERVICE) as Vibrator)

    private fun releasePlayer(p: MediaPlayer? = player) {
        if (p == null) return
        safely { if (p.isPlaying) p.stop() }
        safely { p.release() }
        if (player === p) player = null
    }

    private fun stopRinging(snoozeMin: Int) {
        gentleJob?.cancel(); gentleJob = null
        releasePlayer()
        vibrator()?.cancel()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(ID_RING)
        sendBroadcast(Intent(AlarmRingActivity.ACTION_CLOSE).setPackage(packageName))
        val id = ringingId
        ringingId = null
        if (snoozeMin > 0 && id != null && id > 0) {
            // AlarmManager wakes the service again even if Android stopped it meanwhile.
            val am = getSystemService(android.app.AlarmManager::class.java)
            val pi = PendingIntent.getForegroundService(this, 6, Intent(this, AlarmService::class.java).setAction(ACTION_SNOOZE_FIRE).putExtra(EXTRA_ID, id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val at = System.currentTimeMillis() + snoozeMin * 60_000L
            safely {
                if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pi)
                else am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pi)
            }
        }
    }

    override fun onDestroy() {
        running = false
        gentleJob?.cancel()
        releasePlayer()
        vibrator()?.cancel()
        // Nothing keeps ringing once the service is gone.
        safely { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(ID_RING) }
        safely { sendBroadcast(Intent(AlarmRingActivity.ACTION_CLOSE).setPackage(packageName)) }
        listener?.let { (getSystemService(LOCATION_SERVICE) as LocationManager).removeUpdates(it) }
        scope.cancel()
        super.onDestroy()
    }
}
