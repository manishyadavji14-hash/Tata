package com.livechart.app.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object TimeUtil {
    val IST: ZoneId = ZoneId.of("Asia/Kolkata")
    private val hm = DateTimeFormatter.ofPattern("H:mm", Locale.ENGLISH)
    private val dMon = DateTimeFormatter.ofPattern("d-MMM-yyyy", Locale.ENGLISH)

    fun parseNtesDate(s: String): LocalDate? = runCatching { LocalDate.parse(s.trim(), dMon) }.getOrNull()

    /**
     * Parses NTES times like "08:39 19-Oct" or "08:39". Returns null for "Source", "**UA**", etc.
     * The year comes from the train's start date (handles Dec -> Jan).
     */
    fun parseNtesTime(s: String, startDate: LocalDate): LocalDateTime? {
        val t = s.trim()
        val m = Regex("""^(\d{1,2}:\d{2})(?:\s+(\d{1,2})-([A-Za-z]{3}))?""").find(t) ?: return null
        val time = runCatching { LocalTime.parse(m.groupValues[1], hm) }.getOrNull() ?: return null
        if (m.groupValues[2].isEmpty()) return LocalDateTime.of(startDate, time)
        val d = parseNtesDate("${m.groupValues[2]}-${m.groupValues[3]}-${startDate.year}") ?: return null
        val date = if (d.isBefore(startDate.minusDays(2))) d.plusYears(1) else d
        return LocalDateTime.of(date, time)
    }

    /** "08:39 19-Oct" -> "08:39". Leaves other text as is. */
    fun hhmm(s: String): String = Regex("""^\d{1,2}:\d{2}""").find(s.trim())?.value ?: s.trim()

    fun hhmmTo12h(s: String): String {
        val t = runCatching { LocalTime.parse(hhmm(s), hm) }.getOrNull() ?: return s
        return t.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
    }

    /** "00:56" -> 56, "01:24" -> 84, "RT"/"On Time" -> 0, unknown -> null. */
    fun delayMinutes(s: String): Int? {
        val t = s.trim()
        if (t.equals("RT", true) || t.contains("on time", true) || t.contains("no delay", true)) return 0
        val m = Regex("""^(\d{1,2}):(\d{2})""").find(t) ?: return t.toIntOrNull()
        return m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
    }

    fun delayText(min: Int?): String = when {
        min == null -> ""
        min <= 0 -> "On time"
        min < 60 -> "$min mins late"
        else -> "${min / 60} hr ${min % 60} mins late"
    }

    fun nowIst(): LocalDateTime = LocalDateTime.now(IST)
}
