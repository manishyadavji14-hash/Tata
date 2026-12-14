package com.livechart.app.data

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * When a train's reservation chart can be read for a boarding station.
 *
 * Indian Railways rule (Railway Board, updated 12 Dec 2025):
 *  - trains leaving their first station 05:01–14:00: first chart by about 20:00 the previous day;
 *  - trains leaving 14:01–05:00: first chart at least 10 hours before departure.
 * The chart stays useful until the train leaves the passenger's boarding station.
 * Big stations down the route make their own (remote) charts, so the time is an estimate;
 * the IRCTC chart call is the final check.
 */
object ChartWindow {
    enum class State { Ready, NotYet, Departed, Unknown }

    data class Window(
        val state: State,
        val srcDeparture: LocalDateTime?,
        val boardingDeparture: LocalDateTime?,
        val chartExpected: LocalDateTime?,
    ) {
        fun label(now: LocalDateTime = TimeUtil.nowIst()): String {
            val f = DateTimeFormatter.ofPattern("d MMM, h:mm a", java.util.Locale.ENGLISH)
            return when (state) {
                State.Ready -> "Chart ready · leaves boarding station " + (boardingDeparture?.format(f) ?: "")
                State.NotYet -> "Chart expected about " + (chartExpected?.format(f) ?: "later") +
                    (chartExpected?.let { " (in " + human(Duration.between(now, it)) + ")" } ?: "")
                State.Departed -> "Already left boarding station " + (boardingDeparture?.format(f) ?: "")
                State.Unknown -> "Chart time unknown"
            }
        }
    }

    fun human(d: Duration): String {
        val m = d.toMinutes().coerceAtLeast(0)
        return if (m < 60) "$m min" else "${m / 60} h ${m % 60} min"
    }

    fun chartTime(srcDep: LocalDateTime): LocalDateTime {
        val t = srcDep.toLocalTime()
        return if (t.isAfter(LocalTime.of(5, 0)) && !t.isAfter(LocalTime.of(14, 0)))
            LocalDateTime.of(srcDep.toLocalDate().minusDays(1), LocalTime.of(20, 0))
        else srcDep.minusHours(10)
    }

    private fun time(s: String): LocalTime? = runCatching { LocalTime.parse(TimeUtil.hhmm(s), DateTimeFormatter.ofPattern("H:mm")) }.getOrNull()

    /**
     * `date` = journey date at the boarding station (what the user picks).
     * `graceMin` keeps a train "ready" a little after its scheduled departure because trains run late.
     */
    fun of(s: Schedule, boardIdx: Int, date: LocalDate, now: LocalDateTime = TimeUtil.nowIst(), graceMin: Long = 30): Window {
        val board = s.stations.getOrNull(boardIdx) ?: return Window(State.Unknown, null, null, null)
        val src = s.stations.first()
        val bt = time(board.departure) ?: time(board.arrival)
        val st = time(src.departure)
        if (bt == null || st == null) return Window(State.Unknown, null, null, null)
        val boardDep = LocalDateTime.of(date, bt)
        val srcDate = date.minusDays((board.day - 1).toLong().coerceAtLeast(0))
        val srcDep = LocalDateTime.of(srcDate, st)
        val chart = chartTime(srcDep)
        val state = when {
            now.isAfter(boardDep.plusMinutes(graceMin)) -> State.Departed
            now.isBefore(chart) -> State.NotYet
            else -> State.Ready
        }
        return Window(state, srcDep, boardDep, chart)
    }
}
