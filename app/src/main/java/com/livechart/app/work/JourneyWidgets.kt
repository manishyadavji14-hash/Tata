package com.livechart.app.work

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.livechart.app.MainActivity
import com.livechart.app.R
import com.livechart.app.data.ChartWindow
import com.livechart.app.data.IrctcClient
import com.livechart.app.data.LiveStatus
import com.livechart.app.data.LocalStore
import com.livechart.app.data.NtesClient
import com.livechart.app.data.StationDb
import com.livechart.app.data.TimeUtil
import com.livechart.app.data.safely
import com.livechart.app.ui.ChartCache
import com.livechart.app.ui.ComfortPrefs
import com.livechart.app.ui.Lang
import com.livechart.app.ui.coachOf
import com.livechart.app.ui.coachSpot
import com.livechart.app.ui.hitsOf
import com.livechart.app.ui.liveSummary
import com.livechart.app.ui.ordinal
import com.livechart.app.ui.parsePnrDate
import com.livechart.app.ui.withArgs
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the two journey widgets show, worked out once per refresh. */
data class WidgetTrip(
    val trainNo: String, val trainName: String, val from: String, val to: String, val date: String,
    val leaves: LocalDateTime?, val chartAt: LocalDateTime?, val chartNo: Int?, val whole: Int, val part: Int,
    val platform: String?, val coach: String?, val coachPos: Int?, val delay: Int?, val headline: String?, val left: Boolean,
)

object JourneyWidgets {
    private fun ids(ctx: Context, c: Class<*>) = AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, c))
    fun any(ctx: Context) = ids(ctx, TripWidget::class.java).isNotEmpty() || ids(ctx, ChartWidget::class.java).isNotEmpty()

    /** The next journey (seat search or saved PNR) that has not left yet, with chart, platform, coach and delay. */
    suspend fun compute(ctx: Context, ntes: NtesClient): WidgetTrip? {
        val store = LocalStore(ctx)
        val irctc = IrctcClient(ctx)
        try {
            val now = TimeUtil.nowIst()
            data class Cand(val no: String, val name: String, val from: String, val to: String, val date: LocalDate, val pnrStatus: String?, val cls: String?)
            val cands = store.journeys().mapNotNull { j -> safely { LocalDate.parse(j.date) }.getOrNull()?.let { Cand(j.trainNo, j.trainName, j.from, j.to, it, null, null) } } +
                store.trips().mapNotNull { tr -> parsePnrDate(tr.date)?.let { Cand(tr.trainNo, tr.trainName, tr.from, tr.to, it, tr.lastStatus, tr.cls) } }
            var best: Triple<Cand, LocalDateTime, com.livechart.app.data.Schedule>? = null
            for (c in cands.filter { !it.date.isBefore(now.toLocalDate().minusDays(1)) && it.date.isBefore(now.toLocalDate().plusDays(5)) }.distinctBy { "${it.no}|${it.date}|${it.from}" }) {
                val s = safely { irctc.schedule(c.no) }.getOrNull() ?: continue
                val st = s.stations.firstOrNull { it.code == c.from } ?: continue
                val t = safely { LocalTime.parse(TimeUtil.hhmm(st.departure.ifBlank { st.arrival })) }.getOrNull() ?: continue
                val dep = c.date.atTime(t)
                if (dep.isBefore(now.minusHours(3))) continue
                if (best == null || dep.isBefore(best.second)) best = Triple(c, dep, s)
            }
            val (c, dep, s) = best ?: return null
            // A PNR for the same train and day gives the coach.
            val pnr = c.pnrStatus ?: store.trips().firstOrNull { it.trainNo == c.no && parsePnrDate(it.date) == c.date }?.lastStatus
            val b = s.stations.indexOfFirst { it.code == c.from }
            val d = s.stations.indexOfFirst { it.code == c.to }
            val win = ChartWindow.of(s, b, c.date)
            val saved = ChartCache.get(ctx, c.no, c.date, c.from)
            val comfort = ComfortPrefs.load(ctx)
            val hits = if (saved != null && d > b) hitsOf(saved.read, s, b, d).filter { comfort.allowsClass(it.cls) && comfort.allowsBerth(it.code) && (!comfort.wholeOnly || it.whole) } else emptyList()
            val srcDate = c.date.minusDays((s.stations[b].day - 1).toLong().coerceAtLeast(0))
            val live: LiveStatus? = safely { ntes.liveStatus(c.no, NtesClient.date(srcDate), keep = true) }.getOrNull()
            val stop = live?.stops?.firstOrNull { it.code == c.from }
            val coach = pnr?.let { coachOf(it) }
            val spot = coach?.let { coachSpot(saved?.comp ?: com.livechart.app.data.Composition(c.no, c.name, "", "", "", "", null, null, null, emptyList()), it, c.cls.orEmpty(), c.from, stop) }
            return WidgetTrip(
                c.no, c.name.ifBlank { s.trainName }, c.from, c.to, c.date.toString(), dep, win.chartExpected, saved?.read?.chartType,
                hits.count { it.whole }, hits.count { !it.whole },
                stop?.platform?.takeIf { it.isNotBlank() && it != "0" && it != "-" }, coach, spot?.pos, live?.delayMin?.toIntOrNull(),
                live?.let { liveSummary(it)?.headline }, stop?.departed == true,
            )
        } finally {
            irctc.close()
        }
    }

    private fun open(ctx: Context, id: Int, extras: Map<String, String>): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP; extras.forEach { (k, v) -> putExtra(k, v) } }
        return PendingIntent.getActivity(ctx, 5000 + id, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** A countdown that ticks on the home screen by itself (no refresh needed), to `at`. */
    private fun countdown(v: RemoteViews, chrono: Int, text: Int, at: LocalDateTime?, format: String, fallback: String) {
        val ms = at?.let { Duration.between(TimeUtil.nowIst(), it).toMillis() }
        if (ms != null && ms > 0) {
            v.setViewVisibility(chrono, View.VISIBLE); v.setViewVisibility(text, View.GONE)
            v.setChronometer(chrono, SystemClock.elapsedRealtime() + ms, format, true)
            v.setChronometerCountDown(chrono, true)
        } else {
            v.setViewVisibility(chrono, View.GONE); v.setViewVisibility(text, View.VISIBLE)
            v.setTextViewText(text, fallback)
        }
    }

    fun renderTrip(ctx: Context, id: Int, w: WidgetTrip?): RemoteViews {
        val hi = LocalStore(ctx).language == "hi"
        fun t(x: String) = Lang.t(hi, x)
        val v = RemoteViews(ctx.packageName, R.layout.widget_trip)
        if (w == null) {
            v.setTextViewText(R.id.t_no, "—"); v.setTextViewText(R.id.t_name, t("My next journey"))
            countdown(v, R.id.t_count, R.id.t_when, null, "", t("No journey coming up"))
            v.setTextViewText(R.id.t_line1, ""); v.setTextViewText(R.id.t_line2, t("Search a train's seats or save a PNR, and it shows here."))
            v.setOnClickPendingIntent(R.id.t_root, open(ctx, id, emptyMap()))
            return v
        }
        StationDb.init(ctx)
        v.setTextViewText(R.id.t_no, w.trainNo)
        v.setTextViewText(R.id.t_name, StationDb.titleCase(w.trainName) + " · ${w.from} → ${w.to}")
        val leaveText = w.leaves?.format(DateTimeFormatter.ofPattern("EEE h:mm a", Locale.ENGLISH)).orEmpty()
        countdown(v, R.id.t_count, R.id.t_when, w.leaves?.plusMinutes((w.delay ?: 0).toLong()), t("Leaves {0} in").withArgs(w.from) + " %s",
            if (w.left) t("Left {0}").withArgs(w.from) else t("Leaves {0} {1}").withArgs(w.from, leaveText))
        v.setTextViewText(R.id.t_line1, listOfNotNull(
            w.platform?.let { t("Platform {0}").withArgs(it) },
            w.coach?.let { c -> t("Coach") + " $c" + (w.coachPos?.let { p -> " · " + t("{0} from the engine").withArgs(if (hi) "$p" else ordinal(p)) } ?: "") },
        ).joinToString(" · ").ifEmpty { t("Platform not announced yet") })
        v.setTextViewText(R.id.t_line2, listOfNotNull(
            w.delay?.let { if (it <= 5) t("On time") else t("{0} min late").withArgs("$it") }, w.headline,
        ).joinToString(" · ").ifEmpty { leaveText })
        v.setOnClickPendingIntent(R.id.t_root, open(ctx, id, mapOf("open" to "live", "trainNo" to w.trainNo)))
        return v
    }

    fun renderChart(ctx: Context, id: Int, w: WidgetTrip?): RemoteViews {
        val hi = LocalStore(ctx).language == "hi"
        fun t(x: String) = Lang.t(hi, x)
        val v = RemoteViews(ctx.packageName, R.layout.widget_chart)
        if (w == null) {
            v.setTextViewText(R.id.c_title, t("Chart"))
            countdown(v, R.id.c_count, R.id.c_big, null, "", t("No journey coming up"))
            v.setTextViewText(R.id.c_sub, "")
            v.setOnClickPendingIntent(R.id.c_root, open(ctx, id, emptyMap()))
            return v
        }
        v.setTextViewText(R.id.c_title, "${w.trainNo} · ${w.from} → ${w.to}")
        val outText = when {
            w.chartNo != null -> t("Chart {0} out · {1} free").withArgs("${w.chartNo}", "${w.whole + w.part}")
            else -> t("Chart may be out now")
        }
        countdown(v, R.id.c_count, R.id.c_big, w.chartAt?.takeIf { w.chartNo == null }, t("Chart in") + " %s", outText)
        v.setTextViewText(R.id.c_sub, when {
            w.chartNo != null -> t("{0} the whole way").withArgs("${w.whole}") + " · " + t("tap to see the seats")
            w.chartAt != null -> t("Expected {0}").withArgs(w.chartAt.format(DateTimeFormatter.ofPattern("EEE h:mm a", Locale.ENGLISH)))
            else -> ""
        })
        v.setOnClickPendingIntent(R.id.c_root, open(ctx, id, mapOf("open" to "chart", "trainNo" to w.trainNo, "from" to w.from, "to" to w.to, "date" to w.date)))
        return v
    }

    /** Refreshes both journey widgets (once per background check, when the app opens, and when a widget is added). */
    suspend fun refresh(ctx: Context, ntes: NtesClient = NtesClient()) {
        if (!any(ctx)) return
        val w = safely { compute(ctx, ntes) }.getOrNull()
        val mgr = AppWidgetManager.getInstance(ctx)
        ids(ctx, TripWidget::class.java).forEach { mgr.updateAppWidget(it, renderTrip(ctx, it, w)) }
        ids(ctx, ChartWidget::class.java).forEach { mgr.updateAppWidget(it, renderChart(ctx, it, w)) }
    }
}

class TripWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { mgr.updateAppWidget(it, JourneyWidgets.renderTrip(ctx, it, null)) }
        LiveWidget.refreshAll(ctx)
    }
}

class ChartWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { mgr.updateAppWidget(it, JourneyWidgets.renderChart(ctx, it, null)) }
        LiveWidget.refreshAll(ctx)
    }
}
