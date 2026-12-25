package com.livechart.app.work

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.livechart.app.MainActivity
import com.livechart.app.R
import com.livechart.app.data.LivePosition
import com.livechart.app.data.LiveStatus
import com.livechart.app.data.LocalStore
import com.livechart.app.data.NtesClient
import com.livechart.app.data.StationDb
import com.livechart.app.data.TimeUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Home-screen widget showing one train's live position. */
class LiveWidget : AppWidgetProvider() {
    companion object {
        const val ACTION_REFRESH = "com.livechart.app.WIDGET_REFRESH"
        private const val P = "widgets"

        private fun prefs(ctx: Context) = ctx.getSharedPreferences(P, Context.MODE_PRIVATE)
        fun trainFor(ctx: Context, id: Int): String? = prefs(ctx).getString("w$id", null)
        fun ids(ctx: Context): IntArray = AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, LiveWidget::class.java))
        fun pinnedTrains(ctx: Context): Set<String> = ids(ctx).toList().mapNotNull { trainFor(ctx, it) }.toSet()

        /** Asks the launcher to add a widget for this train. Returns false if the launcher cannot. */
        fun requestPin(ctx: Context, trainNo: String): Boolean {
            val mgr = AppWidgetManager.getInstance(ctx)
            if (Build.VERSION.SDK_INT < 26 || !mgr.isRequestPinAppWidgetSupported) return false
            prefs(ctx).edit().putString("pending", trainNo).apply()
            return mgr.requestPinAppWidget(ComponentName(ctx, LiveWidget::class.java), null, null)
        }

        fun refreshAll(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<WidgetWorker>()
                .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("widget-refresh", ExistingWorkPolicy.REPLACE, req)
        }

        /** Renders a status the app already has (no network). */
        fun pushStatus(ctx: Context, s: LiveStatus) {
            val mgr = AppWidgetManager.getInstance(ctx)
            ids(ctx).filter { trainFor(ctx, it) == s.trainNo }.forEach { mgr.updateAppWidget(it, render(ctx, it, s, null)) }
        }

        fun render(ctx: Context, id: Int, s: LiveStatus?, error: String?): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_live)
            val no = s?.trainNo ?: trainFor(ctx, id)
            val open = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (no != null) { putExtra("open", "live"); putExtra("trainNo", no); s?.startDate?.let { putExtra("date", it) } }
            }
            v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            v.setOnClickPendingIntent(R.id.w_refresh, PendingIntent.getBroadcast(ctx, id, Intent(ctx, WidgetRefreshReceiver::class.java).setAction(ACTION_REFRESH), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            v.setTextViewText(R.id.w_no, no ?: "—")
            if (s == null) {
                v.setTextViewText(R.id.w_name, "Livechart")
                v.setTextViewText(R.id.w_status, error ?: if (no == null) "Open a train's live status and tap \"Add to home screen\"" else "Loading…")
                v.setTextViewText(R.id.w_next, ""); v.setTextViewText(R.id.w_delay, ""); v.setTextViewText(R.id.w_updated, "")
                v.setProgressBar(R.id.w_progress, 100, 0, false)
                return v
            }
            StationDb.init(ctx)
            val est = LivePosition.estimate(s)
            val p = est.position
            val next = p?.nextIdx?.let { s.stops[it] }
            val name = StationDb.titleCase(s.trainName)
            v.setTextViewText(R.id.w_name, name)
            val head = when {
                s.reachedDestination -> "Reached ${StationDb.titleCase(s.stops.last().name)}"
                p == null -> s.position
                p.notStarted -> "Yet to start from ${StationDb.titleCase(s.stops.first().name)}"
                p.atStation -> (if (p.estimated) "Probably at " else "At ") + StationDb.titleCase(s.stops[p.anchorIdx].name)
                else -> (est.kmToNextNow?.let { "${if (p.estimated) "~" else ""}$it km to " } ?: "Next: ") + StationDb.titleCase(next?.name ?: "")
            }
            v.setTextViewText(R.id.w_status, head)
            v.setTextViewText(R.id.w_next, next?.let { "Next ${StationDb.titleCase(it.name)}" + (est.nextEta?.let { e -> " · " + TimeUtil.hhmmTo12h(e.toLocalTime().toString().take(5)) } ?: "") } ?: "")
            val d = s.delayMin.toIntOrNull()
            v.setTextViewText(R.id.w_delay, when { d == null -> ""; d <= 0 -> "On time"; else -> "+$d min" })
            v.setTextColor(R.id.w_delay, if ((d ?: 0) > 15) 0xFFFF8A80.toInt() else 0xFFB9F6CA.toInt())
            val pct = if (s.totalKm > 0) (100 * s.coveredKm / s.totalKm).coerceIn(0, 100) else 0
            v.setProgressBar(R.id.w_progress, 100, pct, false)
            v.setTextViewText(R.id.w_updated, "Updated " + SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date()) + (est.reportAgeMin?.let { " · NTES report $it min old" } ?: ""))
            return v
        }
    }

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val pref = prefs(ctx)
        val pending = pref.getString("pending", null)
        val fallback = LocalStore(ctx).searches().firstOrNull { it.kind == "train" }?.a
        ids.forEach { id ->
            if (trainFor(ctx, id) == null) {
                val train = pending ?: fallback
                if (train != null) pref.edit().putString("w$id", train).apply()
            }
            mgr.updateAppWidget(id, render(ctx, id, null, null))
        }
        if (pending != null) pref.edit().remove("pending").apply()
        refreshAll(ctx)
    }


    override fun onDeleted(ctx: Context, ids: IntArray) {
        val e = prefs(ctx).edit()
        ids.forEach { e.remove("w$it") }
        e.apply()
    }
}

class WidgetWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val mgr = AppWidgetManager.getInstance(ctx)
        val ntes = NtesClient()
        val cache = HashMap<String, LiveStatus?>()
        for (id in LiveWidget.ids(ctx)) {
            val no = LiveWidget.trainFor(ctx, id)
            if (no == null) { mgr.updateAppWidget(id, LiveWidget.render(ctx, id, null, null)); continue }
            val s = cache.getOrPut(no) {
                safely {
                    val (_, inst) = ntes.instances(no)
                    val sd = inst.firstOrNull { it.status == 1 }?.startDate ?: inst.firstOrNull { it.status == 0 }?.startDate ?: inst.firstOrNull()?.startDate
                        ?: NtesClient.date(java.time.LocalDate.now())
                    ntes.liveStatus(no, sd)
                }.getOrNull()
            }
            mgr.updateAppWidget(id, LiveWidget.render(ctx, id, s, if (s == null) "Could not reach NTES. Tap ↻ to retry." else null))
        }
        // The next-journey and chart widgets.
        JourneyWidgets.refresh(ctx, ntes)
        return Result.success()
    }
}


/** The widget's refresh button (not exported, so other apps cannot trigger refreshes). */
class WidgetRefreshReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == LiveWidget.ACTION_REFRESH) LiveWidget.refreshAll(ctx)
    }
}
