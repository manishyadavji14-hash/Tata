package com.livechart.app.data

data class TrainListItem(val number: String, val name: String)

data class Station(
    val code: String,
    val name: String,
    val arrival: String,
    val departure: String,
    val day: Int,
    val distanceKm: String,
)

data class Schedule(
    val trainNo: String,
    val trainName: String,
    val stations: List<Station>,
    /** Days the train leaves its FIRST station, Monday..Sunday. Null if unknown. */
    val runsOn: List<Boolean>? = null,
) {
    /** Whether the train calls at station `idx` on `date` (date at that station). Null if unknown. */
    fun runsOnDate(idx: Int, date: java.time.LocalDate): Boolean? {
        val r = runsOn ?: return null
        if (r.none { it }) return null
        val day = stations.getOrNull(idx)?.day ?: 1
        val srcDate = date.minusDays((day - 1).toLong().coerceAtLeast(0))
        return r[srcDate.dayOfWeek.value - 1]
    }

    fun runsText(): String {
        val r = runsOn ?: return ""
        if (r.all { it }) return "Daily"
        val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        return names.filterIndexed { i, _ -> r[i] }.joinToString(" ")
    }
}

/** The stop after the one with `code`, or null when `code` is not on the list (never the first stop by mistake). */
fun <T> List<T>.after(code: String, codeOf: (T) -> String): T? = indexOfFirst { codeOf(it) == code }.takeIf { it >= 0 }?.let { getOrNull(it + 1) }

data class Coach(
    val name: String,
    val cls: String,
    /** 1-based position counted from the engine. 0 if IRCTC did not send it. */
    val positionFromEngine: Int,
)

data class Composition(
    val trainNo: String,
    val trainName: String,
    val from: String,
    val to: String,
    /** yyyy-MM-dd. Date the train left its source station; used by follow-up calls. */
    val trainStartDate: String,
    /** Station where the chart for the chosen boarding station is prepared. */
    val remote: String,
    val nextRemote: String?,
    val chartOneDate: String?,
    val chartTwoDate: String?,
    val coaches: List<Coach>,
)

/** One row of the IRCTC vacantBerth response: a berth that is free from `from` to `to`. */
data class VacantRow(
    val coach: String,
    val cls: String,
    val berthNo: Int,
    val berthCode: String,
    val cabin: String?,
    val from: String,
    val to: String,
    /** Quota of this free segment from the full coach chart (TTE, GN, PQ, ...); empty if unknown. */
    val quota: String = "",
)

/** One booking segment of a berth from the full coach chart. */
data class BerthSegment(val from: String, val to: String, val quota: String, val occupied: Boolean)

/** A berth from IRCTC's coachComposition (every berth, booked or not). */
data class CoachBerth(
    val berthNo: Int,
    val code: String,
    val cabin: String?,
    val enabled: Boolean,
    val segments: List<BerthSegment>,
)

/** A train from IRCTC's own train search for one date (classes, running days, duration). */
data class IrcTrain(
    val number: String,
    val name: String,
    val from: String,
    val to: String,
    val dep: String,
    val arr: String,
    /** "03:55" hours:minutes. */
    val duration: String,
    val distanceKm: Int,
    /** Monday..Sunday as IRCTC's search lists them (the train's route is preferred once loaded). */
    val runs: List<Boolean>,
    val classes: List<String>,
    val types: List<String>,
)

/** Fare and the first available day's status for one class, from IRCTC. */
data class FareInfo(val totalFare: String, val status: String, val date: String)

open class IrctcException(message: String) : Exception(message)

/** No answer at all (no internet, timeouts): a saved copy may be shown instead. */
class NetworkException(message: String) : IrctcException(message)
