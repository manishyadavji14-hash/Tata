package com.livechart.app.work

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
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
import com.livechart.app.data.ChartWindow
import com.livechart.app.ui.BerthKind
import com.livechart.app.ui.ComfortPref
import com.livechart.app.ui.ComfortPrefs
import com.livechart.app.ui.Lang
import com.livechart.app.ui.withArgs
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Runs about every 15 minutes (Android's minimum) and:
 *  1. checks whether the chart is out for journeys with "Alert me" on, and reads it so the notification can say what is free,
 *  1b. checks seat watches (a new chart with matching berths),
 *  1c. asks the user to check a waitlisted or RAC PNR again once its chart is out,
 *  2. fires station alarms when the train is close to the chosen station,
 *  3. reminds the user an hour before a searched journey departs.
 */
class BackgroundWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    companion object {
        private const val NAME = "livechart-background"
        /**
         * Every 15 minutes, or every hour in battery saver. `changed` = the user changed the setting, so the
         * running schedule is replaced.
         */
        fun schedule(ctx: Context, changed: Boolean = false) {
            val minutes = if (LocalStore(ctx).bgMode == "saver") 60L else 15L
            // Every check needs the internet; without it Android waits for a connection instead of running for nothing.
            val req = PeriodicWorkRequestBuilder<BackgroundWorker>(minutes, TimeUnit.MINUTES)
                .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(NAME, if (changed) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req)
        }

        /**
         * "Only near a journey": is there anything to do in the next day and a half? A journey or PNR on the way,
         * an active seat watch or a station alarm.
         */
        fun somethingSoon(store: LocalStore): Boolean {
            val now = System.currentTimeMillis()
            val today = java.time.LocalDate.now(com.livechart.app.data.TimeUtil.IST)
            fun near(d: java.time.LocalDate?) = d != null && !d.isBefore(today.minusDays(1)) && !d.isAfter(today.plusDays(2))
            return store.alarms().any { it.active } || store.watches().any { it.active } ||
                store.journeys().any { (it.srcDepartureMs > 0 && it.srcDepartureMs in (now - 36 * 3600_000L)..(now + 36 * 3600_000L)) || near(safely { java.time.LocalDate.parse(it.date) }.getOrNull()) } ||
                store.trips().any { near(com.livechart.app.ui.parsePnrDate(it.date)) }
        }

        /** One run soon (for example right after a seat watch is set), without waiting for the next 15-minute slot. */
        fun runNow(ctx: Context) {
            val req = androidx.work.OneTimeWorkRequestBuilder<BackgroundWorker>()
                .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("$NAME-now", androidx.work.ExistingWorkPolicy.REPLACE, req)
        }

        /** Android stops a worker after 10 minutes; chart reads stop well before that. */
        private const val BUDGET_MS = 8 * 60_000L
        private const val ONE_READ_MS = 5 * 60_000L

        /** RAC or a waiting list (GNWL, RLWL, PQWL, TQWL...) in a PNR status. */
        fun waiting(status: String) = status.uppercase().let { "RAC" in it || "WL" in it }
    }

    private val started = System.currentTimeMillis()
    private fun timeLeft() = BUDGET_MS - (System.currentTimeMillis() - started)

    /** A chart read that fits in the time left; null when it failed or there was no time. */
    private suspend fun <T> timed(block: suspend () -> T): T? {
        val left = minOf(ONE_READ_MS, timeLeft())
        if (left < 30_000) return null
        return kotlinx.coroutines.withTimeoutOrNull(left) {
            try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { e.rethrowIfCancelled(); null }
        }
    }

    override suspend fun doWork(): Result {
        val store = LocalStore(applicationContext)
        if (LiveWidget.ids(applicationContext).isNotEmpty() || JourneyWidgets.any(applicationContext)) LiveWidget.refreshAll(applicationContext)
        // Without notification permission nothing can be told, so nothing is marked as told either.
        if (!store.notifications || !Notifier.canNotify(applicationContext)) {
            if (LiveWidget.ids(applicationContext).isNotEmpty() || JourneyWidgets.any(applicationContext)) LiveWidget.refreshAll(applicationContext)
            return Result.success()
        }
        if (store.bgMode == "journeys" && !somethingSoon(store)) return Result.success()
        val hi = store.language == "hi"
        com.livechart.app.ui.Lang.hindiNow = hi
        fun t(s: String) = Lang.t(hi, s)
        val now = System.currentTimeMillis()

        // One IRCTC client for the whole run, closed at the end so its WebView (if any) is freed.
        val irctc = IrctcClient(applicationContext)
        try {
        // Charts of journeys that are over are of no use: delete them (routes are saved, so this needs no network).
        safely { com.livechart.app.ui.TripBundles.all(applicationContext) }
        safely { com.livechart.app.ui.ChartCache.pruneFinished(applicationContext) { com.livechart.app.ui.destFor(store, it) } }
        // The worker may run in a fresh process: read the comfort choice from the phone, not from memory.
        val comfort = ComfortPrefs.load(applicationContext)

        // 1) Chart alerts. When the chart is out it is read at once (only the comfort classes, if chosen) and saved,
        //    so the notification says what is free and opening it shows the seats without waiting.
        val journeys = store.journeys()
        if (journeys.any { it.alert && !it.alerted }) {
            val updated = journeys.map { j ->
                val windowOpen = j.srcDepartureMs == 0L || now >= j.srcDepartureMs - 10 * 3600_000L
                val notGone = j.srcDepartureMs == 0L || now <= j.srcDepartureMs + 36 * 3600_000L
                if (!j.alert || j.alerted || !windowOpen || !notGone) return@map j
                val comp = safely { irctc.composition(j.trainNo, j.date, j.from) }.getOrNull() ?: return@map j
                val date = safely { LocalDate.parse(j.date) }.getOrNull()
                val out = if (date == null) null else timed {
                    ChartReader.ensure(applicationContext, irctc, j.trainNo, date, j.from, j.to, comfort.classes.takeIf { it.isNotEmpty() }, comp)
                }
                val text = if (out?.saved == null) t("Tap to find vacant berths for your journey.") else {
                    val shown = ChartReader.matching(out.hits, comfort)
                    val head = if (comfort.isDefault) "" else t("Your comfort") + ": "
                    head + ChartReader.summary(shown, hi) + (if (shown.isNotEmpty()) "\n" + ChartReader.berthLines(shown, 3, hi) else "") +
                        "\n" + t("Tap to see the seats.")
                }
                val shown = Notifier.show(
                    applicationContext, j.key.hashCode(), Notifier.CHANNEL_ALERTS,
                    t("Chart prepared") + ": ${j.trainNo} ${j.from} → ${j.to}", text,
                    mapOf("open" to "chart", "trainNo" to j.trainNo, "from" to j.from, "to" to j.to, "date" to j.date),
                )
                if (shown) j.copy(alerted = true) else j
            }
            // Reading charts takes a while: mark only these journeys, so changes made in the app meanwhile are kept.
            val done = updated.filter { it.alerted }.map { it.key }.toSet()
            store.saveJourneys(store.journeys().map { if (it.key in done && it.alert) it.copy(alerted = true) else it })
        }

        // 1a) Chart 2 for journeys already told about chart 1: what changed (berths freed and taken).
        safely { checkChart2(store, irctc, comfort, hi) }

        // 1b) Seat watches.
        safely { checkWatches(store, irctc, hi) }

        // 1c) PNR follow-up after the chart.
        safely { checkPnrs(store, irctc, hi) }

        // 2) Station alarms and the journey-day notification run in AlarmService (works with the screen off).
        AlarmService.sync(applicationContext)
        // If Android did not let the service start from the background, the worker keeps the journey-day
        // notification (every 15 minutes) and the platform-change alert going itself.
        if (!AlarmService.running) safely {
            val info = JourneyDay.update(applicationContext, NtesClient())
            if (info != null) Notifier.showOngoing(applicationContext, JourneyDay.NOTIFICATION_ID, info.title, info.text, mapOf("open" to "live", "trainNo" to info.journey.trainNo))
            else Notifier.cancel(applicationContext, JourneyDay.NOTIFICATION_ID)
        }

        // 4) Daily: new special trains, and cancellation/diversion changes for trains you follow.
        safely { checkAlerts(store, hi, irctc) }

        // 3) Journey reminders: ~1 hour before departure from the boarding station.
        if (store.journeyReminders) {
            val updated = store.journeys().map { j ->
                val dep = safely {
                    java.time.LocalDateTime.of(LocalDate.parse(j.date), java.time.LocalTime.parse(TimeUtil.hhmm(j.departure)))
                        .atZone(TimeUtil.IST).toInstant()
                }.getOrNull() ?: return@map j
                val left = Duration.between(Instant.now(), dep).toMinutes()
                val flag = "reminded:${j.key}"
                val prefs = applicationContext.getSharedPreferences("livechart_store", Context.MODE_PRIVATE)
                if (left in 0..75 && !prefs.getBoolean(flag, false)) {
                    val shown = Notifier.show(
                        applicationContext, flag.hashCode(), Notifier.CHANNEL_ALERTS,
                        t("Journey reminder") + ": ${j.trainNo}",
                        "${j.trainName} ${t("leaves")} ${j.from} ${t("at")} ${j.departure} ($left ${t("min")})",
                        mapOf("open" to "live", "trainNo" to j.trainNo),
                    )
                    if (shown) prefs.edit().putBoolean(flag, true).apply()
                }
                j
            }
            store.saveJourneys(updated)
        }
        return Result.success()
        } finally {
            irctc.close()
        }
    }

    /**
     * After the first chart alert, keeps asking (one small request per run) until chart 2 is out, then reads it and
     * says what changed on the user's stretch: "Chart 2: 4 berths freed, 2 taken · now 9 free".
     */
    private suspend fun checkChart2(store: LocalStore, irctc: IrctcClient, comfort: ComfortPref, hi: Boolean) {
        fun t(x: String) = Lang.t(hi, x)
        val now = System.currentTimeMillis()
        val due = store.journeys().filter { it.alert && it.alerted && !it.chart2 }
        val told = HashSet<String>()
        for (j in due) {
            if (timeLeft() < 30_000) break
            val date = safely { LocalDate.parse(j.date) }.getOrNull() ?: continue
            val dep = JourneyDay.leaves(j)?.atZone(com.livechart.app.data.TimeUtil.IST)?.toInstant()?.toEpochMilli()
            // Past the boarding time (plus a late margin): nothing more to say.
            if (dep != null && now > dep + 3 * 3600_000L) { told += j.key; continue }
            val comp = safely { irctc.composition(j.trainNo, j.date, j.from) }.getOrNull() ?: continue
            if (comp.chartTwoDate == null) continue
            val before = com.livechart.app.ui.ChartCache.get(applicationContext, j.trainNo, date, j.from)
            val want = comfort.classes.takeIf { it.isNotEmpty() }
            val s = safely { irctc.schedule(j.trainNo) }.getOrNull() ?: continue
            val b = s.stations.indexOfFirst { it.code == j.from }
            val d = s.stations.indexOfFirst { it.code == j.to }
            if (b < 0 || d <= b) { told += j.key; continue }
            val oldHits = before?.takeIf { it.read.chartType == 1 }?.let { sv -> ChartReader.matching(com.livechart.app.ui.hitsOf(sv.read, s, b, d), comfort) }
            val out = timed { ChartReader.ensure(applicationContext, irctc, j.trainNo, date, j.from, j.to, want, comp) } ?: continue
            val newHits = ChartReader.matching(out.hits, comfort)
            val text = if (oldHits != null) {
                val diff = ChartReader.diff(oldHits, newHits)
                t("{0} berths freed, {1} taken since chart 1").withArgs("${diff.first.size}", "${diff.second.size}") + " · " + ChartReader.summary(newHits, hi) +
                    (if (diff.first.isNotEmpty()) "\n" + t("Newly free") + ":\n" + ChartReader.berthLines(diff.first, 4, hi) else "")
            } else ChartReader.summary(newHits, hi) + (if (newHits.isNotEmpty()) "\n" + ChartReader.berthLines(newHits, 3, hi) else "")
            if (Notifier.show(
                applicationContext, ("c2" + j.key).hashCode(), Notifier.CHANNEL_ALERTS,
                t("Chart 2 prepared") + ": ${j.trainNo} ${j.from} → ${j.to}", text + "\n" + t("Tap to see the seats."),
                mapOf("open" to "chart", "trainNo" to j.trainNo, "from" to j.from, "to" to j.to, "date" to j.date),
            )) told += j.key
        }
        if (told.isNotEmpty()) store.saveJourneys(store.journeys().map { if (it.key in told) it.copy(chart2 = true) else it })
    }

    /**
     * Each active watch costs one small request (is a chart out, and is it new?). Only a chart not looked at before
     * is read, and only berths not reported before are notified. A watch ends when the train leaves the boarding station.
     */
    private suspend fun checkWatches(store: LocalStore, irctc: IrctcClient, hi: Boolean) {
        fun t(x: String) = Lang.t(hi, x)
        for (w in store.watches().filter { it.active }) {
            if (timeLeft() < 30_000) break
            val date = safely { LocalDate.parse(w.date) }.getOrNull() ?: continue
            val s = safely { irctc.schedule(w.trainNo) }.getOrNull() ?: continue
            val b = s.stations.indexOfFirst { it.code == w.from }
            if (b < 0) continue
            val win = ChartWindow.of(s, b, date)
            if (win.state == ChartWindow.State.Departed) {
                store.updateWatch(w.id) { it.copy(active = false, note = "left") }
                continue
            }
            if (win.state == ChartWindow.State.NotYet) continue
            val comp = safely { irctc.composition(w.trainNo, w.date, w.from) }.getOrNull() ?: continue
            val key = ChartReader.chartKey(comp)
            if (key == w.chartKey) {
                store.updateWatch(w.id) { it.copy(checkedAt = System.currentTimeMillis()) }
                continue
            }
            val pref = ComfortPref(w.classes, w.berths.mapNotNull { n -> BerthKind.entries.firstOrNull { it.name == n } }.toSet(), w.wholeOnly)
            val out = timed { ChartReader.ensure(applicationContext, irctc, w.trainNo, date, w.from, w.to, w.classes.takeIf { it.isNotEmpty() }, comp) } ?: continue
            val match = ChartReader.matching(out.hits, pref)
            val keys = match.map { "${it.cls}|${it.coach}|${it.no}" }
            val fresh = match.filter { "${it.cls}|${it.coach}|${it.no}" !in w.reported }
            if (fresh.isNotEmpty()) {
                val shown = Notifier.show(
                    applicationContext, ("watch" + w.id).hashCode(), Notifier.CHANNEL_ALERTS,
                    t("Seat watch") + ": " + t("{0} new berths free").withArgs("${fresh.size}") + " · ${w.trainNo} ${w.from} → ${w.to}",
                    ChartReader.berthLines(fresh, 5, hi) + "\n" + t("Tap to see the seats."),
                    mapOf("open" to "chart", "trainNo" to w.trainNo, "from" to w.from, "to" to w.to, "date" to w.date),
                )
                // Not shown: try again next run (same chart, so the berths are still new then).
                if (!shown) continue
            }
            store.updateWatch(w.id) {
                it.copy(reported = it.reported + keys, chartKey = key, found = match.size, checkedAt = System.currentTimeMillis(), note = "")
            }
        }
    }

    /**
     * Saved PNRs whose last status was RAC or waitlisted: once the chart is out, a notification asks the user to check
     * the PNR again (the PNR site needs the captcha answer, so the app cannot check it by itself). The chart of the
     * ticket's class is read too, so the notification can say how many berths are free.
     */
    private suspend fun checkPnrs(store: LocalStore, irctc: IrctcClient, hi: Boolean) {
        fun t(x: String) = Lang.t(hi, x)
        for (tr in store.trips()) {
            if (timeLeft() < 30_000) break
            if (!waiting(tr.lastStatus) || tr.trainNo.isBlank() || tr.from.isBlank()) continue
            val date = com.livechart.app.ui.parsePnrDate(tr.date) ?: continue
            val flag = "pnrchart:${tr.pnr}|$date"
            if (store.flag(flag)) continue
            val s = safely { irctc.schedule(tr.trainNo) }.getOrNull() ?: continue
            val b = s.stations.indexOfFirst { it.code == tr.from }
            if (b < 0) continue
            val win = ChartWindow.of(s, b, date)
            if (win.state != ChartWindow.State.Ready) continue
            val comp = safely { irctc.composition(tr.trainNo, date.toString(), tr.from) }.getOrNull() ?: continue
            val cls = tr.cls.trim().uppercase()
            val out = if (cls.isEmpty() || tr.to.isBlank()) null else timed {
                ChartReader.ensure(applicationContext, irctc, tr.trainNo, date, tr.from, tr.to, setOf(cls), comp)
            }
            val free = out?.saved?.let { out.hits.filter { h -> h.cls == cls } }
            val text = t("Last status: {0}. Tap to check your PNR again.").withArgs(tr.lastStatus) +
                (free?.let { "\n" + t("{0} berths free in {1} on your stretch ({2} the whole way).").withArgs("${it.size}", cls, "${it.count { h -> h.whole }}") } ?: "")
            if (Notifier.show(
                applicationContext, ("pnr" + tr.pnr).hashCode(), Notifier.CHANNEL_ALERTS,
                t("Chart is out, check your PNR") + " · ${tr.pnr}", text,
                mapOf("open" to "pnr", "pnr" to tr.pnr, "trainNo" to tr.trainNo),
            )) store.setFlag(flag)
        }
    }

    private suspend fun checkAlerts(store: LocalStore, hi: Boolean, irctc: IrctcClient) {
        fun t(x: String) = Lang.t(hi, x)
        val prefs = applicationContext.getSharedPreferences("train_alerts", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("lastDaily", 0L) < 6 * 3600_000L) return
        // Counted as done only when the train list came; a failed download is tried again next run.
        if (safely { irctc.trainList(force = true) }.isSuccess) prefs.edit().putLong("lastDaily", now).apply()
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
