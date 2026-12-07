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
)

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

class IrctcException(message: String) : Exception(message)
