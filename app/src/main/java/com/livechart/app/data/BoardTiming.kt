package com.livechart.app.data

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class BoardState { Upcoming, AtPlatform, Departed, Cancelled }

/** One train on a station board with real date-times, so late/early trains sort correctly. */
data class BoardItem(
    val train: BoardTrain,
    /** Scheduled arrival (or departure for trains starting here). */
    val scheduledAt: LocalDateTime?,
    /** Expected arrival (or departure for trains starting here). */
    val expectedAt: LocalDateTime?,
    val expectedDepartureAt: LocalDateTime?,
    /** Minutes late (negative = early); null when unknown. */
    val delayMin: Int?,
    val state: BoardState,
    val startsHere: Boolean,
    val endsHere: Boolean,
) {
    /** Time used for the window and sorting. */
    val sortAt: LocalDateTime? get() = expectedAt ?: scheduledAt
}

object BoardTiming {
    private val hm = DateTimeFormatter.ofPattern("H:mm", Locale.ENGLISH)

    private fun isSrc(s: String) = s.equals("SRC", true) || s.equals("Source", true)
    private fun isDst(s: String) = s.equals("DSTN", true) || s.equals("Destination", true)

    /**
     * NTES scheduled times look like "20:50 07-Dec"; expected times are often only "20:39".
     * An expected time without a date is placed on the day closest to (scheduled + reported delay).
     */
    private fun expectedFrom(raw: String, scheduled: LocalDateTime?, delay: Int?, ref: LocalDate): LocalDateTime? {
        val t = raw.trim()
        if (t.isEmpty() || isSrc(t) || isDst(t) || t.contains("UA")) return scheduled?.plusMinutes((delay ?: 0).toLong())?.takeIf { delay != null }
        if (Regex("""\d{1,2}:\d{2}\s+\d{1,2}-[A-Za-z]{3}""").containsMatchIn(t)) return TimeUtil.parseNtesTime(t, ref)
        val tod = runCatching { LocalTime.parse(TimeUtil.hhmm(t), hm) }.getOrNull() ?: return null
        val target = scheduled?.plusMinutes((delay ?: 0).toLong()) ?: TimeUtil.nowIst()
        return listOf(-1L, 0L, 1L).map { LocalDateTime.of(target.toLocalDate().plusDays(it), tod) }
            .minByOrNull { kotlin.math.abs(Duration.between(target, it).toMinutes()) }
    }

    fun item(t: BoardTrain, now: LocalDateTime = TimeUtil.nowIst()): BoardItem {
        val ref = now.toLocalDate()
        val startsHere = isSrc(t.sta) || isSrc(t.eta)
        val endsHere = isDst(t.std) || isDst(t.etd)
        val schArr = if (startsHere) null else TimeUtil.parseNtesTime(t.sta, ref)
        val schDep = if (endsHere) null else TimeUtil.parseNtesTime(t.std, ref)
        val delayArr = TimeUtil.delayMinutes(t.delayArr)
        val delayDep = TimeUtil.delayMinutes(t.delayDep)
        val expArr = if (startsHere) null else expectedFrom(t.eta, schArr, delayArr, ref)
        val expDep = if (endsHere) null else expectedFrom(t.etd, schDep, delayDep ?: delayArr, ref)

        val scheduled = schArr ?: schDep
        val expected = (if (startsHere) expDep else expArr) ?: scheduled?.let { s -> (if (startsHere) delayDep else delayArr)?.let { s.plusMinutes(it.toLong()) } }
        val delay = if (scheduled != null && expected != null) Duration.between(scheduled, expected).toMinutes().toInt()
        else if (startsHere) delayDep else delayArr

        val state = when {
            t.cancelled -> BoardState.Cancelled
            t.departed -> BoardState.Departed
            t.arrived -> BoardState.AtPlatform
            else -> BoardState.Upcoming
        }
        return BoardItem(t, scheduled, expected, expDep ?: schDep, delay, state, startsHere, endsHere)
    }

    /**
     * Trains to show for the next `hours`: everything standing at the platform, trains
     * that left in the last 30 minutes, and trains expected (or scheduled, if no
     * expectation) before now + hours. Late trains scheduled earlier are kept because
     * the expected time is what counts.
     */
    fun window(items: List<BoardItem>, hours: Int, now: LocalDateTime = TimeUtil.nowIst()): List<BoardItem> {
        val end = now.plusHours(hours.toLong())
        return items.filter { i ->
            when (i.state) {
                BoardState.AtPlatform -> true
                BoardState.Departed -> (i.expectedDepartureAt ?: i.sortAt)?.isAfter(now.minusMinutes(30)) ?: true
                BoardState.Cancelled -> i.scheduledAt?.let { it.isAfter(now.minusMinutes(30)) && it.isBefore(end) } ?: true
                BoardState.Upcoming -> i.sortAt?.let { it.isBefore(end) && it.isAfter(now.minusHours(2)) } ?: true
            }
        }
    }
}
