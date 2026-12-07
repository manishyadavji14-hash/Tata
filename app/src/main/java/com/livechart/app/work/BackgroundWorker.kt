package com.livechart.app.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.livechart.app.data.IrctcClient
import com.livechart.app.data.LocalStore
import com.livechart.app.data.NtesClient
import com.livechart.app.data.TimeUtil
import com.livechart.app.ui.Lang
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Runs about every 15 minutes (Android's minimum) and:
 *  1. checks whether the chart is out for journeys with "Alert me" on,
 *  2. fires station alarms when the train is close to the chosen station,
 *  3. reminds the user an hour before a searched journey departs.
 */
class BackgroundWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    companion object {
        private const val NAME = "livechart-background"
        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<BackgroundWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }

    override suspend fun doWork(): Result {
        val store = LocalStore(applicationContext)
        if (!store.notifications) return Result.success()
        val hi = store.language == "hi"
        fun t(s: String) = Lang.t(hi, s)
        val now = System.currentTimeMillis()

        // 1) Chart alerts
        val journeys = store.journeys()
        if (journeys.any { it.alert && !it.alerted }) {
            val irctc = IrctcClient(applicationContext)
            val updated = journeys.map { j ->
                val windowOpen = j.srcDepartureMs == 0L || now >= j.srcDepartureMs - 10 * 3600_000L
                val notGone = j.srcDepartureMs == 0L || now <= j.srcDepartureMs + 36 * 3600_000L
                if (!j.alert || j.alerted || !windowOpen || !notGone) return@map j
                val ready = runCatching { irctc.composition(j.trainNo, j.date, j.from) }.isSuccess
                if (ready) {
                    Notifier.show(
                        applicationContext, j.key.hashCode(), Notifier.CHANNEL_ALERTS,
                        t("Chart prepared") + ": ${j.trainNo} ${j.from} → ${j.to}",
                        t("Tap to find vacant berths for your journey."),
                        mapOf("open" to "chart", "trainNo" to j.trainNo, "from" to j.from, "to" to j.to, "date" to j.date),
                    )
                    j.copy(alerted = true)
                } else j
            }
            store.saveJourneys(updated)
        }

        // 2) Station alarms
        val alarms = store.alarms()
        if (alarms.any { !it.fired }) {
            val ntes = NtesClient()
            val updated = alarms.map { a ->
                if (a.fired) return@map a
                val status = runCatching { ntes.liveStatus(a.trainNo, a.startDate) }.getOrNull() ?: return@map a
                val stop = status.stops.firstOrNull { it.code == a.station } ?: return@map a
                val start = TimeUtil.parseNtesDate(a.startDate) ?: LocalDate.now()
                val eta = TimeUtil.parseNtesTime(stop.eta, start) ?: TimeUtil.parseNtesTime(stop.sta, start)
                val mins = eta?.let { Duration.between(TimeUtil.nowIst(), it).toMinutes() }
                val due = stop.arrived || (mins != null && mins <= a.minutesBefore)
                if (due) {
                    Notifier.show(
                        applicationContext, ("alarm" + a.trainNo + a.station).hashCode(), Notifier.CHANNEL_ALARM,
                        t("Wake up! Your station is near") + ": ${a.stationName}",
                        "${a.trainNo} ${a.trainName}: " + (if (mins != null && mins > 0) "${t("expected in")} $mins ${t("min")}" else t("arriving now")),
                        mapOf("open" to "live", "trainNo" to a.trainNo, "date" to a.startDate),
                    )
                    a.copy(fired = true)
                } else a
            }
            store.saveAlarms(updated)
        }

        // 3) Journey reminders: ~1 hour before departure from the boarding station.
        if (store.journeyReminders) {
            val updated = store.journeys().map { j ->
                val dep = runCatching {
                    java.time.LocalDateTime.of(LocalDate.parse(j.date), java.time.LocalTime.parse(TimeUtil.hhmm(j.departure)))
                        .atZone(TimeUtil.IST).toInstant()
                }.getOrNull() ?: return@map j
                val left = Duration.between(Instant.now(), dep).toMinutes()
                val flag = "reminded:${j.key}"
                val prefs = applicationContext.getSharedPreferences("livechart_store", Context.MODE_PRIVATE)
                if (left in 0..75 && !prefs.getBoolean(flag, false)) {
                    prefs.edit().putBoolean(flag, true).apply()
                    Notifier.show(
                        applicationContext, flag.hashCode(), Notifier.CHANNEL_ALERTS,
                        t("Journey reminder") + ": ${j.trainNo}",
                        "${j.trainName} ${t("leaves")} ${j.from} ${t("at")} ${j.departure} ($left ${t("min")})",
                        mapOf("open" to "live", "trainNo" to j.trainNo),
                    )
                }
                j
            }
            store.saveJourneys(updated)
        }
        return Result.success()
    }
}
