package com.livechart.app.data

import java.time.Duration
import java.time.LocalDateTime

/**
 * NTES gives times only for halts. For stations the train passes without stopping,
 * times are interpolated by distance between the two halts (coordinates from the
 * offline station list; timetable serial when coordinates are missing).
 */
object PassingTimes {
    data class Times(val scheduled: LocalDateTime?, val expected: LocalDateTime?)

    /** `between` = (wttSerial, code, name) of passing stations after halt `i`. */
    fun times(s: LiveStatus, i: Int, between: List<Triple<Int, String, String>>): List<Times> {
        val a = s.stops.getOrNull(i) ?: return between.map { Times(null, null) }
        val b = s.stops.getOrNull(i + 1) ?: return between.map { Times(null, null) }
        val start = TimeUtil.parseNtesDate(s.startDate) ?: return between.map { Times(null, null) }
        val schDep = TimeUtil.parseNtesTime(a.std, start) ?: TimeUtil.parseNtesTime(a.sta, start)
        val schArr = TimeUtil.parseNtesTime(b.sta, start)
        val expDep = LivePosition.expectedDeparture(s, a) ?: schDep
        val expArr = LivePosition.expectedArrival(s, b).first ?: schArr

        val codes = listOf(a.code) + between.map { it.second } + listOf(b.code)
        val coords = codes.map { StationDb.latLon(it) }
        val fractions: List<Double> = if (coords.all { it != null }) {
            val cum = DoubleArray(coords.size)
            for (k in 1 until coords.size) cum[k] = cum[k - 1] + StationDb.km(coords[k - 1]!!, coords[k]!!)
            val total = cum.last().takeIf { it > 0 } ?: 1.0
            (1..between.size).map { cum[it] / total }
        } else {
            val span = (b.wttSr - a.wttSr).coerceAtLeast(1).toDouble()
            between.map { ((it.first - a.wttSr) / span).coerceIn(0.0, 1.0) }
        }

        fun lerp(x: LocalDateTime?, y: LocalDateTime?, f: Double): LocalDateTime? {
            if (x == null || y == null || y.isBefore(x)) return null
            return x.plusSeconds((Duration.between(x, y).seconds * f).toLong())
        }
        return fractions.map { f -> Times(lerp(schDep, schArr, f), lerp(expDep, expArr, f)) }
    }

    /**
     * When the NTES report is old, the train has probably already passed some of the
     * stations after the reported one. Returns the last passing station (code, name)
     * whose expected time is before now, on the segment the train is in.
     */
    fun probablyPassed(s: LiveStatus, est: LiveEstimate, route: Map<Int, Pair<String, String>>, now: LocalDateTime = TimeUtil.nowIst()): Triple<Int, String, String>? {
        val p = est.position ?: return null
        val age = est.reportAgeMin ?: 0
        if (est.gps || p.notStarted || p.atStation || age < 3 || age > LivePosition.MAX_GUESS_MIN) return null
        val a = s.stops.getOrNull(p.anchorIdx) ?: return null
        val b = s.stops.getOrNull(p.anchorIdx + 1) ?: return null
        val between = route.filterKeys { it > a.wttSr && it < b.wttSr }.toSortedMap()
            .map { (sr, v) -> Triple(sr, v.first, StationDb.name(v.first) ?: v.second) }
        if (between.isEmpty()) return null
        val t = times(s, p.anchorIdx, between)
        return between.indices.lastOrNull { k -> between[k].first > s.lastStationSr && t[k].expected?.let { !it.isAfter(now) } == true }
            ?.let { between[it] }
    }
}
