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
        if (LiveWidget.ids(applicationContext).isNotEmpty()) LiveWidget.refreshAll(applicationContext)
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

        // 2) Station alarms run in AlarmService (works with the screen off); make sure it is running.
        AlarmService.sync(applicationContext)

        // 4) Daily: new special trains, and cancellation/diversion changes for trains you follow.
        runCatching { checkAlerts(store, hi) }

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

    private suspend fun checkAlerts(store: LocalStore, hi: Boolean) {
        fun t(x: String) = Lang.t(hi, x)
        val prefs = applicationContext.getSharedPreferences("train_alerts", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("lastDaily", 0L) < 6 * 3600_000L) return
        prefs.edit().putLong("lastDaily", now).apply()

        val irctc = IrctcClient(applicationContext)
        runCatching { irctc.trainList(force = true) }
        val fresh = irctc.lastNewSpecials
        if (fresh.isNotEmpty()) {
            Notifier.show(
                applicationContext, "specials".hashCode(), Notifier.CHANNEL_ALERTS,
                "${fresh.size} " + t("new special trains"),
                fresh.take(6).joinToString("\n") { "${it.number} ${it.name}" },
                mapOf("open" to "specials", "trainNo" to "-"),
            )
        }

        val follow = (store.favourites + store.journeys().map { it.trainNo } + store.alarms().filter { it.active }.map { it.trainNo } +
            store.searches().filter { it.kind == "train" }.map { it.a }).distinct().take(25)
        val ntes = NtesClient()
        for (no in follow) {
            val old = com.livechart.app.data.TrainAlerts.cached(applicationContext, no)
            val e = com.livechart.app.data.TrainAlerts.get(applicationContext, ntes, no, force = true) ?: continue
            if (e.isProblem && (old == null || old.kind != e.kind || old.lines != e.lines)) {
                Notifier.show(
                    applicationContext, ("excp$no").hashCode(), Notifier.CHANNEL_ALERTS,
                    "$no: " + t(kindLabel(e.kind)), e.lines.take(3).joinToString("\n"),
                    mapOf("open" to "live", "trainNo" to no),
                )
            }
        }
    }

    private fun kindLabel(k: com.livechart.app.data.ExcpKind) = when (k) {
        com.livechart.app.data.ExcpKind.Cancelled -> "Train cancelled"
        com.livechart.app.data.ExcpKind.PartlyCancelled -> "Partly cancelled"
        com.livechart.app.data.ExcpKind.Diverted -> "Train diverted"
        com.livechart.app.data.ExcpKind.Rescheduled -> "Train rescheduled"
        com.livechart.app.data.ExcpKind.Changed -> "Schedule changed"
        com.livechart.app.data.ExcpKind.Normal -> "Running normally"
    }
}
