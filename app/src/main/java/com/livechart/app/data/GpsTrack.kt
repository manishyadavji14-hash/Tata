package com.livechart.app.data

import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Snaps the phone's GPS position onto a train's route.
 * The route is every station (halts and passing stations) with known coordinates,
 * ordered by timetable serial. The phone is projected onto the nearest segment,
 * giving the distance travelled along the route, the last and next halt, and
 * the km left to the next halt.
 */
object GpsTrack {
    data class Point(val wtt: Int, val code: String, val lat: Double, val lon: Double)

    data class Fix(
        val position: TrainPosition,
        /** Distance from the phone to the route line, km. Large = not on this train. */
        val offRouteKm: Double,
        val kmToNext: Double?,
        /** Nearest station on the route (halt or passing). */
        val nearestCode: String,
        val nearestKm: Double,
    )

    fun points(s: LiveStatus, route: Map<Int, Pair<String, String>>): List<Point> {
        val all = LinkedHashMap<Int, String>()
        route.forEach { (sr, v) -> all[sr] = v.first }
        s.stops.forEach { all[it.wttSr] = it.code }
        return all.toSortedMap().mapNotNull { (sr, code) -> StationDb.latLon(code)?.let { Point(sr, code, it.first, it.second) } }
    }

    fun locate(s: LiveStatus, route: Map<Int, Pair<String, String>>, lat: Double, lon: Double): Fix? {
        val pts = points(s, route)
        if (pts.size < 2 || s.stops.isEmpty()) return null
        val k = cos(Math.toRadians(lat))
        fun xy(la: Double, lo: Double) = (lo * 111.32 * k) to (la * 110.57)
        val p = xy(lat, lon)

        // Cumulative km along the route at each point.
        val cum = DoubleArray(pts.size)
        for (i in 1 until pts.size) cum[i] = cum[i - 1] + StationDb.km(pts[i - 1].lat to pts[i - 1].lon, pts[i].lat to pts[i].lon)

        var best = Double.MAX_VALUE
        var along = 0.0
        for (i in 0 until pts.size - 1) {
            val a = xy(pts[i].lat, pts[i].lon)
            val b = xy(pts[i + 1].lat, pts[i + 1].lon)
            val dx = b.first - a.first; val dy = b.second - a.second
            val len2 = dx * dx + dy * dy
            val t = if (len2 <= 0) 0.0 else (((p.first - a.first) * dx + (p.second - a.second) * dy) / len2).coerceIn(0.0, 1.0)
            val px = a.first + t * dx; val py = a.second + t * dy
            val d = sqrt((p.first - px) * (p.first - px) + (p.second - py) * (p.second - py))
            if (d < best) { best = d; along = cum[i] + t * (cum[i + 1] - cum[i]) }
        }

        // Where each halt sits along the route.
        val haltAt = s.stops.map { stop -> pts.indexOfFirst { it.wtt == stop.wttSr }.let { if (it >= 0) cum[it] else null } }
        val known = haltAt.withIndex().filter { it.value != null }
        if (known.isEmpty()) return null
        val anchor = known.lastOrNull { it.value!! <= along + 0.05 } ?: known.first()
        val next = known.firstOrNull { it.value!! > along + 0.05 }
        val nearestIdx = pts.indices.minByOrNull { kotlin.math.abs(cum[it] - along) }!!

        val atHalt = known.firstOrNull { kotlin.math.abs(it.value!! - along) < 0.4 }
        val pos = if (atHalt != null) {
            TrainPosition(atHalt.index, true, 0f, (atHalt.index + 1).takeIf { it < s.stops.size }, null, false)
        } else {
            val a = anchor.value!!; val n = next?.value
            val frac = if (n != null && n > a) ((along - a) / (n - a)).toFloat().coerceIn(0.02f, 0.98f) else 0.5f
            TrainPosition(anchor.index, false, frac, next?.index, n?.let { (it - along).toInt() }, false)
        }
        return Fix(pos, best, next?.value?.let { it - along }, pts[nearestIdx].code, kotlin.math.abs(cum[nearestIdx] - along))
    }
}
