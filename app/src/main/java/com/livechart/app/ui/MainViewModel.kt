package com.livechart.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.livechart.app.data.LocalStore
import com.livechart.app.data.RecentJourney
import com.livechart.app.data.RecentSearch
import com.livechart.app.data.SavedTrip
import com.livechart.app.data.StationAlarm

enum class Tab { Home, Live, Seats, Pnr, Trips }

sealed interface Route {
    /** `from`/`to`/`date` (boarding date, yyyy-MM-dd) carry the user's journey so "Vacant seats" can search it directly. */
    data class Live(val trainNo: String, val startDate: String? = null, val from: String? = null, val to: String? = null, val date: String? = null) : Route
    data class Board(val code: String, val name: String, val hours: Int? = null, val toCode: String? = null, val toName: String? = null) : Route
    /** `date` (yyyy-MM-dd) pre-selects the date filter; null = all dates. */
    data class Between(val from: String, val fromName: String, val to: String, val toName: String, val date: String? = null) : Route
    data object Settings : Route
    data object Speedometer : Route
    data class Legal(val kind: String) : Route
    data object Alarms : Route
    data object Specials : Route
    data class SeatsAll(val from: String? = null, val fromName: String? = null, val to: String? = null, val toName: String? = null, val autoCheck: Boolean = false, val date: String? = null) : Route
    data object Assistant : Route
    data class Map(val focusTrain: String? = null, val station: String? = null) : Route
}

/** Navigation plus the small amount of state shared between screens. */
class MainViewModel(app: Application) : AndroidViewModel(app) {
    val store = LocalStore(app)

    var tab by mutableStateOf(Tab.Home)
    val stack = mutableStateListOf<Route>()

    var hindi by mutableStateOf(store.language == "hi")
        private set
    var notifications by mutableStateOf(store.notifications)
        private set
    var reminders by mutableStateOf(store.journeyReminders)
        private set

    var journeys by mutableStateOf(store.journeys())
        private set
    var trips by mutableStateOf(store.trips())
        private set
    var alarms by mutableStateOf(store.alarms())
        private set
    var searches by mutableStateOf(store.searches())
        private set
    var routes by mutableStateOf(store.routes())
        private set
    var favourites by mutableStateOf(store.favourites)
        private set

    fun toggleFavourite(trainNo: String) {
        favourites = if (trainNo in favourites) favourites - trainNo else favourites + trainNo
        store.favourites = favourites
    }

    fun removeRoute(savedAt: Long) {
        store.removeRoute(savedAt)
        routes = store.routes()
    }

    /** PNR to open in the PNR tab (from Trips). */
    var pendingPnr by mutableStateOf<String?>(null)

    /** Train/station to pre-fill when opening the Alarms screen from a live timeline. */
    var alarmDraft by mutableStateOf<StationAlarm?>(null)

    fun open(r: Route) {
        stack.add(r)
    }

    fun back(): Boolean {
        if (stack.isNotEmpty()) {
            stack.removeAt(stack.lastIndex)
            return true
        }
        if (tab != Tab.Home) {
            tab = Tab.Home
            return true
        }
        return false
    }

    fun goTab(t: Tab) {
        stack.clear()
        tab = t
    }

    fun setLanguage(hi: Boolean) {
        hindi = hi
        store.language = if (hi) "hi" else "en"
    }

    fun changeNotifications(on: Boolean) {
        notifications = on
        store.notifications = on
    }

    fun changeReminders(on: Boolean) {
        reminders = on
        store.journeyReminders = on
    }

    fun reload() {
        journeys = store.journeys()
        trips = store.trips()
        alarms = store.alarms()
        searches = store.searches()
        routes = store.routes()
    }

    fun addSearch(s: RecentSearch) {
        store.addSearch(s)
        searches = store.searches()
    }

    fun clearSearches() {
        store.clearSearches()
        searches = emptyList()
    }

    fun toggleAlert(j: RecentJourney) {
        store.saveJourneys(store.journeys().map { if (it.key == j.key) it.copy(alert = !it.alert, alerted = false) else it })
        journeys = store.journeys()
    }

    fun removeJourney(j: RecentJourney) {
        store.saveJourneys(store.journeys().filter { it.key != j.key })
        journeys = store.journeys()
    }

    fun saveTrip(t: SavedTrip) {
        store.saveTrip(t)
        trips = store.trips()
    }

    fun removeTrip(pnr: String) {
        store.removeTrip(pnr)
        trips = store.trips()
    }

    fun setAlarm(a: StationAlarm) {
        // One alarm per train run and station; replacing keeps the list tidy.
        val old = store.alarms().firstOrNull { it.trainNo == a.trainNo && it.startDate == a.startDate && it.station == a.station }
        store.upsertAlarm(if (old != null) a.copy(id = old.id) else a)
        alarms = store.alarms()
        com.livechart.app.work.AlarmService.sync(getApplication())
    }

    fun removeAlarm(a: StationAlarm) {
        store.deleteAlarm(a.id)
        alarms = store.alarms()
        com.livechart.app.work.AlarmService.sync(getApplication())
    }

    fun toggleAlarm(a: StationAlarm) {
        store.updateAlarm(a.id) { it.copy(enabled = !it.enabled || it.fired, fired = false) }
        alarms = store.alarms()
        com.livechart.app.work.AlarmService.sync(getApplication())
    }
}
