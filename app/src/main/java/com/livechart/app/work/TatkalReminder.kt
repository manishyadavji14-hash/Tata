package com.livechart.app.work

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.livechart.app.R
import com.livechart.app.data.LocalStore
import com.livechart.app.data.TatkalReminder
import com.livechart.app.data.TimeUtil
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Tatkal booking opens the day before the journey, counted from the date the train leaves its FIRST station:
 * 10:00 AM for AC classes, 11:00 AM for SL and 2S. The reminder rings 5 minutes earlier so there is time to log in.
 */
object Tatkal {
    private val AC = setOf("1A", "2A", "3A", "3E", "CC", "EC", "EA", "EV")

    fun isAc(cls: String?) = cls?.trim()?.uppercase() in AC

    /** When Tatkal opens for a train leaving its first station on `srcDate`. */
    fun opensAt(srcDate: LocalDate, ac: Boolean): LocalDateTime = srcDate.minusDays(1).atTime(if (ac) LocalTime.of(10, 0) else LocalTime.of(11, 0))

    fun remindAt(srcDate: LocalDate, ac: Boolean): LocalDateTime = opensAt(srcDate, ac).minusMinutes(5)

    private fun pending(ctx: Context, r: TatkalReminder): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, r.key.hashCode(),
            Intent(ctx, TatkalReceiver::class.java).putExtra("key", r.key).putExtra("title", r.title).putExtra("text", r.text),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun arm(ctx: Context, r: TatkalReminder) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = pending(ctx, r)
        safely {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi)
        }.onFailure { safely { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi) } }
    }

    fun set(ctx: Context, r: TatkalReminder) {
        val store = LocalStore(ctx)
        store.saveTatkal(listOf(r) + store.tatkal().filter { it.key != r.key })
        arm(ctx, r)
    }

    fun cancel(ctx: Context, key: String) {
        val store = LocalStore(ctx)
        store.tatkal().firstOrNull { it.key == key }?.let { r -> ctx.getSystemService(AlarmManager::class.java)?.cancel(pending(ctx, r)) }
        store.saveTatkal(store.tatkal().filter { it.key != key })
    }

    /** Alarms are lost on a phone restart: set the future ones again (called when the app opens), drop past ones. */
    fun rearm(ctx: Context) {
        val store = LocalStore(ctx)
        val now = System.currentTimeMillis()
        val keep = store.tatkal().filter { it.at > now - 3600_000L }
        store.saveTatkal(keep)
        keep.filter { it.at > now }.forEach { arm(ctx, it) }
    }

    fun epoch(t: LocalDateTime) = t.atZone(TimeUtil.IST).toInstant().toEpochMilli()
}

/** Rings the Tatkal reminder; tapping it opens the IRCTC booking page. */
class TatkalReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val title = intent.getStringExtra("title") ?: return
        val text = intent.getStringExtra("text").orEmpty()
        if (!Notifier.canNotify(ctx)) return
        Notifier.createChannels(ctx)
        val open = PendingIntent.getActivity(
            ctx, 9100, Intent(Intent.ACTION_VIEW, Uri.parse("https://www.irctc.co.in/nget/train-search")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, Notifier.CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_stat_train)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        safely { NotificationManagerCompat.from(ctx).notify(intent.getStringExtra("key").hashCode(), n) }
    }
}
