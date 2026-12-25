package com.livechart.app.data

import android.content.Context
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDate

/** How late a train usually is at one station, from its last runs. */
data class DelayStat(val station: String, val runs: Int, val avgMin: Int, val maxMin: Int, val onTime: Int, val checkedAt: Long)

/**
 * "Usually 25 min late at CNB": the delay at a station over the last 7 runs (NTES live status of past days).
 * Kept on the phone for 20 hours, since it only changes once a day.
 */
object DelayStats {
    private const val KEEP_MS = 20 * 3600_000L
    /** At most 4 NTES requests for delay history at once, whichever screen asks (lists can ask for many trains). */
    private val gate = Semaphore(4)
    /** Trains whose history had no usable runs: not asked again for 20 hours. */
    private val none = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("delay_stats", Context.MODE_PRIVATE)

    fun cached(ctx: Context, trainNo: String, station: String): DelayStat? {
        val v = prefs(ctx).getString("$trainNo|$station", null)?.split("|") ?: return null
        if (v.size < 5) return null
        val at = v[4].toLongOrNull() ?: return null
        if (System.currentTimeMillis() - at > KEEP_MS) return null
        return DelayStat(station, v[0].toIntOrNull() ?: return null, v[1].toIntOrNull() ?: return null, v[2].toIntOrNull() ?: return null, v[3].toIntOrNull() ?: return null, at)
    }

    /** Delay in minutes at a stop of a finished or passing run: departure delay, else arrival delay. */
    internal fun delayAt(stop: LiveStop): Int? {
        if (!stop.arrived && !stop.departed) return null
        return TimeUtil.delayMinutes(stop.delayDep) ?: TimeUtil.delayMinutes(stop.delayArr)
    }

    /** Summary of delays from several runs; null when fewer than 2 runs passed the station. */
    internal fun summarise(station: String, delays: List<Int>): DelayStat? {
        if (delays.size < 2) return null
        val d = delays.map { it.coerceAtLeast(0) }
        return DelayStat(station, d.size, d.average().toInt(), d.max(), d.count { it <= 5 }, System.currentTimeMillis())
    }

    suspend fun get(ctx: Context, ntes: NtesClient, trainNo: String, station: String, days: Int = 7): DelayStat? {
        cached(ctx, trainNo, station)?.let { return it }
        none["$trainNo|$station"]?.let { if (System.currentTimeMillis() - it < KEEP_MS) return null }
        if (!Net.online(ctx)) return null
        val today = LocalDate.now(TimeUtil.IST)
        val delays = coroutineScope {
            (1..days).map { k ->
                async {
                    gate.withPermit {
                        safely { ntes.liveStatus(trainNo, NtesClient.date(today.minusDays(k.toLong()))) }.getOrNull()
                            ?.stops?.firstOrNull { it.code == station }?.let { delayAt(it) }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        val s = summarise(station, delays) ?: run { none["$trainNo|$station"] = System.currentTimeMillis(); return null }
        prefs(ctx).edit().putString("$trainNo|$station", "${s.runs}|${s.avgMin}|${s.maxMin}|${s.onTime}|${s.checkedAt}").apply()
        return s
    }
}
