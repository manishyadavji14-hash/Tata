package com.livechart.app.data

/**
 * Where to draw the train on the halt-only timeline.
 *
 * NTES reports the last station by its working-timetable serial (LSTNSR), which also
 * counts stations the train passes without stopping, while the halt list numbers only
 * halts. Comparing LSTNSR with the halt number put the icon several stops too far.
 * Here the anchor is the last halt whose timetable serial is <= LSTNSR (or the halt
 * whose code matches the reported station).
 */
data class TrainPosition(
    /** Index into [LiveStatus.stops] of the last halt reached or passed. */
    val anchorIdx: Int,
    /** True when the train is standing at the anchor halt. */
    val atStation: Boolean,
    /** 0..1 progress from the anchor halt towards the next halt (0 when at station). */
    val fraction: Float,
    val nextIdx: Int?,
    /** Distance left to the next halt, if NTES sent the distance covered. */
    val kmToNext: Int?,
    val notStarted: Boolean,
)

object LivePosition {

    fun locate(s: LiveStatus): TrainPosition? {
        val stops = s.stops
        if (stops.isEmpty()) return null
        val last = stops.lastIndex
        if (s.reachedDestination) return TrainPosition(last, true, 0f, null, 0, false)

        val notStarted = s.lastStationSr <= 0 && s.lastStation.isEmpty()
        if (notStarted) return TrainPosition(0, true, 0f, if (last > 0) 1 else null, null, true)

        // Prefer a halt with the same code as the reported station, closest by serial.
        val byCode = stops.withIndex()
            .filter { it.value.code.equals(s.lastStation, true) }
            .minByOrNull { kotlin.math.abs(it.value.wttSr - s.lastStationSr) }?.index
        val bySerial = stops.indexOfLast { it.wttSr <= s.lastStationSr }
        val anchor = (byCode ?: bySerial).coerceIn(0, last)
        val exact = stops[anchor].code.equals(s.lastStation, true)
        val arrived = s.lastEvent.equals("AR", true)
        val next = if (anchor < last) anchor + 1 else null

        if (next == null) return TrainPosition(anchor, true, 0f, null, 0, false)
        if (exact && arrived) {
            val km = (stops[next].distanceKm - stops[anchor].distanceKm).takeIf { it >= 0 }
            return TrainPosition(anchor, true, 0f, next, km, false)
        }

        val a = stops[anchor]
        val b = stops[next]
        val covered = s.coveredKm
        val fraction = when {
            covered > 0 && b.distanceKm > a.distanceKm && covered in a.distanceKm..b.distanceKm ->
                (covered - a.distanceKm).toFloat() / (b.distanceKm - a.distanceKm)
            !exact && b.wttSr > a.wttSr ->
                (s.lastStationSr - a.wttSr).toFloat() / (b.wttSr - a.wttSr)
            else -> 0.15f
        }.coerceIn(0.05f, 0.95f)
        val kmToNext = if (covered > 0 && b.distanceKm >= covered) b.distanceKm - covered else null
        return TrainPosition(anchor, false, fraction, next, kmToNext, false)
    }

    /** Halts already reached or passed. */
    fun isPassed(idx: Int, p: TrainPosition?): Boolean = p != null && !p.notStarted && idx <= p.anchorIdx
}
