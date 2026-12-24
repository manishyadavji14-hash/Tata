package com.livechart.app.work

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.content.Context
import com.livechart.app.data.Composition
import com.livechart.app.data.LivePosition
import com.livechart.app.data.LocalStore
import com.livechart.app.data.NtesClient
import com.livechart.app.data.RecentJourney
import com.livechart.app.data.TimeUtil
import com.livechart.app.ui.ChartCache
import com.livechart.app.ui.Lang
import com.livechart.app.ui.coachOf
import com.livechart.app.ui.coachSpot
import com.livechart.app.ui.liveSummary
import com.livechart.app.ui.parsePnrDate
import com.livechart.app.ui.withArgs
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The day of a journey: from 4 hours before the train is due at the boarding station until it has left, one pinned
 * notification says where the train is, when it arrives, the platform and where to stand. A platform change at the
 * boarding station gets its own alert. Runs inside [AlarmService] (every 2 minutes) and, as a fallback, in the worker.
 */
object JourneyDay {
    const val NOTIFICATION_ID = 4120
    private const val BEFORE_MS = 4 * 3600_000L

    data class Info(val journey: RecentJourney, val title: String, val text: String)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("journey_day", Context.MODE_PRIVATE)

    /** Scheduled departure from the boarding station. */
    fun leaves(j: RecentJourney): LocalDateTime? = safely {
        LocalDateTime.of(LocalDate.parse(j.date), LocalTime.parse(TimeUtil.hhmm(j.departure)))
    }.getOrNull()

    /** The journey whose day it is now, if any (a late train keeps it going). */
    fun current(ctx: Context, store: LocalStore = LocalStore(ctx)): RecentJourney? {
        if (!store.journeyDay || !store.notifications) return null
        val now = TimeUtil.nowIst()
        val p = prefs(ctx)
        return store.journeys().mapNotNull { j -> leaves(j)?.let { j to it } }.filter { (j, dep) ->
            val late = p.getInt("delay:${j.key}", 0).coerceIn(0, 12 * 60).toLong()
            !p.getBoolean("done:${j.key}", false) && !now.isBefore(dep.minusHours(4)) && now.isBefore(dep.plusMinutes(30 + late))
        }.minByOrNull { it.second }?.first
    }

    /** True when a journey day starts within the next 15 minutes or is on now (so the worker can start the service). */
    fun soon(ctx: Context): Boolean = current(ctx) != null

    /**
     * Reads the live status once and returns the text for the pinned notification. Sends the platform-change alert
     * itself (once per change). Null when there is no journey today.
     */
    suspend fun update(ctx: Context, ntes: NtesClient): Info? {
        val store = LocalStore(ctx)
        val j = current(ctx, store) ?: return null
        val hi = store.language == "hi"
        fun t(x: String) = Lang.t(hi, x)
        val p = prefs(ctx)
        val dep = leaves(j)
        val srcDate = if (j.srcDepartureMs > 0) Instant.ofEpochMilli(j.srcDepartureMs).atZone(TimeUtil.IST).toLocalDate() else LocalDate.parse(j.date)
        val tf = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
        val baseTitle = "${j.trainNo} · ${j.from} → ${j.to}"
        val s = safely { ntes.liveStatus(j.trainNo, NtesClient.date(srcDate)) }.getOrNull()
            ?: return Info(j, baseTitle, t("Leaves {0} at {1}. Live status will show here.").withArgs(j.from, dep?.format(tf) ?: j.departure))
        val idx = s.stops.indexOfFirst { it.code == j.from }
        val stop = s.stops.getOrNull(idx) ?: return Info(j, baseTitle, liveSummary(s)?.headline.orEmpty())
        val delay = s.delayMin.toIntOrNull()
        if (delay != null) p.edit().putInt("delay:${j.key}", delay).apply()

        // Platform change at the boarding station.
        val pf = stop.platform.trim().takeIf { it.isNotEmpty() && it != "0" && it != "-" }
        val oldPf = p.getString("pf:${j.key}", null)
        if (pf != null && pf != oldPf) {
            if (oldPf != null) Notifier.show(
                ctx, ("pf" + j.key).hashCode(), Notifier.CHANNEL_ALARM,
                t("Platform changed") + ": $oldPf → $pf · ${j.from}",
                "${j.trainNo} ${j.trainName}. " + t("The train now comes on platform {0} at {1}.").withArgs(pf, j.from),
                mapOf("open" to "live", "trainNo" to j.trainNo),
            )
            p.edit().putString("pf:${j.key}", pf).apply()
        }

        val est = LivePosition.estimate(s)
        val pos = est.position
        val left = stop.departed || (pos != null && !pos.notStarted && pos.anchorIdx > idx)
        if (left) {
            p.edit().putBoolean("done:${j.key}", true).apply()
            return null
        }
        val (eta, _) = LivePosition.expectedArrival(s, stop)
        val mins = eta?.let { Duration.between(TimeUtil.nowIst(), it).toMinutes() }
        val at = when {
            stop.arrived || pos?.let { it.atStation && it.anchorIdx == idx } == true -> t("Train is at {0} now").withArgs(j.from)
            mins != null && mins in 0..120 -> t("Arrives {0} in {1} min ({2})").withArgs(j.from, "$mins", eta?.format(tf).orEmpty())
            eta != null -> t("Expected at {0} {1}").withArgs(j.from, eta.format(tf))
            else -> t("Leaves {0} at {1}").withArgs(j.from, dep?.format(tf) ?: j.departure)
        }
        val late = when { delay == null -> ""; delay <= 5 -> " · " + t("On time"); else -> " · " + t("{0} min late").withArgs("$delay") }

        // Where to stand: the passenger's coach from a confirmed PNR for this train and day.
        val trip = store.trips().firstOrNull { it.trainNo == j.trainNo && parsePnrDate(it.date)?.toString() == j.date }
        val coach = trip?.lastStatus?.let { coachOf(it) }
        val standLine = coach?.let {
            val comp = ChartCache.get(ctx, j.trainNo, LocalDate.parse(j.date), j.from)?.comp
                ?: Composition(j.trainNo, j.trainName, "", "", "", "", null, null, null, emptyList())
            val spot = coachSpot(comp, it, trip?.cls.orEmpty(), j.from, stop)
            if (spot.pos != null) t("Stand near {0} · {1} from the engine").withArgs(it, if (hi) "${spot.pos}" else ordinal(spot.pos)) else t("Your coach: {0}").withArgs(it)
        }
        val lines = listOfNotNull(
            pf?.let { t("Platform {0} at {1}").withArgs(it, j.from) } ?: t("Platform not announced yet"),
            liveSummary(s)?.headline,
            standLine,
        )
        return Info(j, "$at$late", "$baseTitle\n" + lines.joinToString("\n"))
    }

    private fun ordinal(n: Int): String {
        val suffix = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
        return "$n$suffix"
    }
}
