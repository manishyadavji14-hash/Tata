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
    /** True when this position is the app's estimate, not yet reported by NTES. */
    val estimated: Boolean = false,
)

/** NTES report age plus an estimate of where the train is now. */
data class LiveEstimate(
    val position: TrainPosition?,
    val reportAt: java.time.LocalDateTime?,
    val reportAgeMin: Long?,
    val nextEta: java.time.LocalDateTime?,
    val nextEtaEstimated: Boolean,
    /** Estimated km left to the next halt now. */
    val kmToNextNow: Int?,
    /** True when the position comes from the phone's GPS (user is on the train). */
    val gps: Boolean = false,
    val gpsAccuracyM: Int? = null,
    val gpsSpeedKmh: Int? = null,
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

    private val reportFmt = java.time.format.DateTimeFormatter.ofPattern("d-MMM-yyyy H:mm", java.util.Locale.ENGLISH)

    fun reportTime(s: LiveStatus): java.time.LocalDateTime? {
        val t = s.reportTime.trim()
        safely { return java.time.LocalDateTime.parse(t, reportFmt) }
        val start = TimeUtil.parseNtesDate(s.startDate) ?: return null
        return TimeUtil.parseNtesTime(t, start)
    }

    /**
     * Expected arrival at a halt: NTES ETA when present, otherwise scheduled time plus
     * the delay NTES gives for that halt (or the train's current delay).
     * Returns the time and whether it was estimated by the app.
     */
    fun expectedArrival(s: LiveStatus, stop: LiveStop): Pair<java.time.LocalDateTime?, Boolean> {
        val start = TimeUtil.parseNtesDate(s.startDate) ?: return null to false
        TimeUtil.parseNtesTime(stop.eta, start)?.let { return it to false }
        val sch = TimeUtil.parseNtesTime(stop.sta, start) ?: TimeUtil.parseNtesTime(stop.std, start) ?: return null to false
        val d = TimeUtil.delayMinutes(stop.delayArr) ?: s.delayMin.toIntOrNull() ?: 0
        return sch.plusMinutes(d.toLong()) to true
    }

    fun expectedDeparture(s: LiveStatus, stop: LiveStop): java.time.LocalDateTime? {
        val start = TimeUtil.parseNtesDate(s.startDate) ?: return null
        TimeUtil.parseNtesTime(stop.etd, start)?.let { return it }
        val sch = TimeUtil.parseNtesTime(stop.std, start) ?: return null
        val d = TimeUtil.delayMinutes(stop.delayDep) ?: s.delayMin.toIntOrNull() ?: 0
        return sch.plusMinutes(d.toLong())
    }

    /**
     * NTES reports can be 10+ minutes old. When the report is older than 3 minutes,
     * move the train along by time: if the expected arrival at the next halt has
     * passed, the train is probably there (marked as estimated).
     */
    /** Longest gap (minutes) since the last NTES report that the app still moves the train forward by time. */
    const val MAX_GUESS_MIN = 20L

    fun estimate(s: LiveStatus, now: java.time.LocalDateTime = TimeUtil.nowIst()): LiveEstimate {
        val p = locate(s)
        val reportAt = reportTime(s)
        val age = reportAt?.let { java.time.Duration.between(it, now).toMinutes() }
        val next = p?.nextIdx?.let { s.stops[it] }
        val (nextEta, etaEst) = next?.let { expectedArrival(s, it) } ?: (null to false)
        if (p == null || p.notStarted || s.reachedDestination || next == null) return LiveEstimate(p, reportAt, age, nextEta, etaEst, p?.kmToNext)

        val stale = age != null && age >= 3
        // After 20 minutes without a report the train is often held at a signal or a station: moving it on by the
        // timetable would claim stations it has not reached. Stay at the last report and let the screen say so.
        if (age != null && age > MAX_GUESS_MIN) return LiveEstimate(p, reportAt, age, nextEta, etaEst, p.kmToNext)
        if (p.atStation) {
            // Standing at a halt: if the expected departure has passed, it has probably left.
            val dep = expectedDeparture(s, s.stops[p.anchorIdx])
            if (stale && dep != null && now.isAfter(dep.plusMinutes(2))) {
                val est = p.copy(atStation = false, fraction = 0.1f, estimated = true)
                return LiveEstimate(est, reportAt, age, nextEta, etaEst, p.kmToNext)
            }
            return LiveEstimate(p, reportAt, age, nextEta, etaEst, p.kmToNext)
        }
        if (!stale || reportAt == null || nextEta == null || !nextEta.isAfter(reportAt)) {
            return LiveEstimate(p, reportAt, age, nextEta, etaEst, p.kmToNext)
        }
        if (!now.isBefore(nextEta)) {
            val at = TrainPosition(p.nextIdx!!, true, 0f, p.nextIdx + 1, null, false, estimated = true)
                .let { if (it.nextIdx!! > s.stops.lastIndex) it.copy(nextIdx = null) else it }
            return LiveEstimate(at, reportAt, age, nextEta, etaEst, 0)
        }
        val total = java.time.Duration.between(reportAt, nextEta).seconds.toFloat()
        val done = java.time.Duration.between(reportAt, now).seconds.toFloat()
        val tp = (done / total).coerceIn(0f, 1f)
        val frac = (p.fraction + (1 - p.fraction) * tp).coerceAtMost(0.97f)
        val km = p.kmToNext?.let { (it * (1 - tp)).toInt() }
        return LiveEstimate(p.copy(fraction = frac, kmToNext = km, estimated = true), reportAt, age, nextEta, etaEst, km)
    }

    /** Halts already reached or passed. */
    fun isPassed(idx: Int, p: TrainPosition?): Boolean = p != null && !p.notStarted && idx <= p.anchorIdx
}
