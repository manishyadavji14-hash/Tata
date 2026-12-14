package com.livechart.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.livechart.app.data.TimeUtil
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Today in India, whatever the phone's time zone. */
fun todayIst(): LocalDate = TimeUtil.nowIst().toLocalDate()

/** "Yesterday", "Today", "Tomorrow" or "Tue, 16 Dec". */
@Composable
fun dayLabel(d: LocalDate): String {
    val today = todayIst()
    return when (d) {
        today.minusDays(1) -> t("Yesterday")
        today -> t("Today")
        today.plusDays(1) -> t("Tomorrow")
        else -> d.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH))
    }
}

/**
 * Calendar for any day from `pastDays` ago to `futureDays` ahead. Past days are allowed because
 * long-distance trains are still running days after they start.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickDateDialog(initial: LocalDate?, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit, pastDays: Long = 10, futureDays: Long = 120) {
    val today = todayIst()
    fun ms(d: LocalDate) = d.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    val first = ms(today.minusDays(pastDays))
    val last = ms(today.plusDays(futureDays))
    val state = rememberDatePickerState(
        initialSelectedDateMillis = ms(initial ?: today),
        initialDisplayedMonthMillis = ms(initial ?: today),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis in first..last
            override fun isSelectableYear(year: Int) = year in today.minusDays(pastDays).year..today.plusDays(futureDays).year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } ?: onDismiss() },
                enabled = state.selectedDateMillis != null,
            ) { Text(t("OK")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
    ) { DatePicker(state) }
}

/** Yesterday / Today / Tomorrow chips and a calendar chip for any other day, in one scrollable row. */
@Composable
fun DayChips(date: LocalDate?, onDate: (LocalDate) -> Unit, modifier: Modifier = Modifier, yesterday: Boolean = true) {
    val today = todayIst()
    var pick by remember { mutableStateOf(false) }
    val quick = listOfNotNull(
        if (yesterday) t("Yesterday") to today.minusDays(1) else null,
        t("Today") to today,
        t("Tomorrow") to today.plusDays(1),
    )
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        quick.forEach { (label, d) -> FilterChip(selected = date == d, onClick = { onDate(d) }, label = { Text(label) }) }
        val custom = date != null && quick.none { it.second == date }
        FilterChip(
            selected = custom,
            onClick = { pick = true },
            leadingIcon = { Icon(Icons.Default.CalendarMonth, null, Modifier.size(16.dp)) },
            label = { Text(if (custom && date != null) date.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)) else t("Pick a date")) },
        )
    }
    if (pick) PickDateDialog(date, onPick = { pick = false; onDate(it) }, onDismiss = { pick = false })
}

/** Solid button colours with white text. The theme's own text colour is dark in dark mode and was unreadable on these. */
@Composable
fun solidButton(container: Color): ButtonColors =
    ButtonDefaults.buttonColors(containerColor = container, contentColor = Color.White, disabledContainerColor = container.copy(alpha = 0.35f), disabledContentColor = Color.White.copy(alpha = 0.7f))
