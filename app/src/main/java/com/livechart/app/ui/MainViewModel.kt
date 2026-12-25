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
    /** One train's chart (the AppViewModel's journey) opened from another screen; Back returns there. */
    data object Chart : Route
    data class Map(val focusTrain: String? = null, val station: String? = null) : Route
    /** Charts saved on the phone, to open without typing anything (and without internet). */
    data object SavedCharts : Route
    data object About : Route
    /** One trip saved for offline use (seats, coach, timetable, live status, station maps, PNR). */
    data class OfflineTrip(val trainNo: String, val trainName: String, val from: String, val to: String, val date: String, val srcDate: String?, val cls: String?) : Route
    /** Platforms, foot overbridges, gates and facilities of a station; `platform` highlights one (a train's platform). */
    data class StationLayout(
        val code: String, val name: String, val platform: String? = null,
        /** The user's coach and where it stops along the train (0 = engine end, 1 = last coach), and the next station the train runs towards. */
        val coach: String? = null, val coachFrac: Float? = null, val towards: String? = null,
    ) : Route
    /** Journeys with one change at a junction, when direct trains have no seat. */
    data class OneChange(val from: String, val fromName: String, val to: String, val toName: String, val date: String) : Route
}

/** Navigation plus the small amount of state shared between screens. */
class MainViewModel(app: Application) : AndroidViewModel(app) {
    val store = LocalStore(app)

    var tab by mutableStateOf(Tab.Home)
    val stack = mutableStateListOf<Route>()

    var hindi by mutableStateOf(store.language == "hi")
        private set

    init { Lang.hindiNow = hindi }
    var themeMode by mutableStateOf(store.theme)
        private set

    fun changeTheme(mode: String) {
        themeMode = mode
        store.theme = mode
    }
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
    var watches by mutableStateOf(store.watches())
        private set

    fun removeWatch(id: Long) {
        store.removeWatch(id)
        watches = store.watches()
    }

    fun toggleWatch(id: Long) {
        store.updateWatch(id) { it.copy(active = !it.active, note = "") }
        watches = store.watches()
        com.livechart.app.work.BackgroundWorker.runNow(getApplication())
    }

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
        Lang.hindiNow = hi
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

    var journeyDay by mutableStateOf(store.journeyDay)
        private set
    var textScale by mutableStateOf(store.textScale)
        private set

    fun changeTextScale(v: Float) {
        textScale = v
        store.textScale = v
    }
    var bgMode by mutableStateOf(store.bgMode)
        private set

    fun changeJourneyDay(on: Boolean) {
        journeyDay = on
        store.journeyDay = on
        com.livechart.app.work.AlarmService.sync(getApplication())
    }

    fun changeBgMode(mode: String) {
        bgMode = mode
        store.bgMode = mode
        com.livechart.app.work.BackgroundWorker.schedule(getApplication(), changed = true)
    }

    /** After a backup was restored: read everything from the phone again. */
    fun afterRestore() {
        hindi = store.language == "hi"
        Lang.hindiNow = hindi
        themeMode = store.theme
        notifications = store.notifications
        reminders = store.journeyReminders
        journeyDay = store.journeyDay
        bgMode = store.bgMode
        textScale = store.textScale
        favourites = store.favourites
        boardAt = store.boardAt; boardTo = store.boardTo; boardHours = store.boardHours
        reload()
        ComfortPrefs.reload(getApplication())
        com.livechart.app.work.AlarmService.sync(getApplication())
        com.livechart.app.work.BackgroundWorker.schedule(getApplication(), changed = true)
        com.livechart.app.work.Tatkal.rearm(getApplication())
    }

    /** A station alarm for the end of a journey: "wake me 30 minutes before NDLS". Returns false without a start date. */
    fun wakeMe(trainNo: String, trainName: String, srcDate: java.time.LocalDate, station: String, minutes: Int = 30) {
        val name = com.livechart.app.data.StationDb.name(station) ?: station
        setAlarm(StationAlarm(trainNo, trainName, com.livechart.app.data.NtesClient.date(srcDate), station, name, minutes))
    }

    fun reload() {
        journeys = store.journeys()
        trips = store.trips()
        alarms = store.alarms()
        searches = store.searches()
        routes = store.routes()
        watches = store.watches()
        // The seat screen may have saved a newer journey.
        journeyFrom = store.lastFrom
        journeyTo = store.lastTo
    }

    fun addSearch(s: RecentSearch) {
        store.addSearch(s)
        searches = store.searches()
    }

    fun removeSearch(s: RecentSearch) {
        store.removeSearch(s)
        searches = store.searches()
    }

    /** Clears one kind of history ("train", "station", "between") or all of it. */
    fun clearSearches(kind: String? = null) {
        store.clearSearches(kind)
        searches = store.searches()
    }

    /** A train whose live status was opened, for "Recently viewed trains". Keeps the old route text if none is given. */
    fun recordTrain(no: String, name: String, subtitle: String = "") {
        if (no.isBlank() || name.isBlank()) return
        val first = searches.firstOrNull { it.kind == "train" }
        if (first != null && first.a == no && first.title == name && (subtitle.isEmpty() || first.subtitle == subtitle)) return
        val old = searches.firstOrNull { it.kind == "train" && it.a == no }
        addSearch(RecentSearch("train", name, subtitle.ifEmpty { old?.subtitle.orEmpty() }, no, ""))
    }

    // ---- the user's journey: the two stations picked last, shared by Home, Find trains and the seat screens

    var journeyFrom by mutableStateOf(store.lastFrom)
        private set
    var journeyTo by mutableStateOf(store.lastTo)
        private set

    fun setJourney(from: Pair<String, String>?, to: Pair<String, String>?) {
        journeyFrom = from
        journeyTo = to
        store.lastFrom = from
        store.lastTo = to
    }

    /** Makes a searched route the current journey and adds it to the recent routes. */
    fun rememberRoute(from: Pair<String, String>, to: Pair<String, String>) {
        setJourney(from, to)
        addSearch(RecentSearch("between", "${from.first} → ${to.first}", "${from.second} → ${to.second}", "${from.first}|${from.second}", "${to.first}|${to.second}"))
    }

    // ---- live station board choices
    var boardAt by mutableStateOf(store.boardAt)
        private set
    var boardTo by mutableStateOf(store.boardTo)
        private set
    var boardHours by mutableStateOf(store.boardHours)
        private set

    fun setBoard(at: Pair<String, String>?, to: Pair<String, String>?, hours: Int) {
        boardAt = at; boardTo = to; boardHours = hours
        store.boardAt = at; store.boardTo = to; store.boardHours = hours
    }

    /** Live tab: 0 = train, 1 = station. Kept while the app is open. */
    var liveMode by mutableStateOf(0)

    /** Day picked in the Home planner (boarding date). Kept while the app is open. */
    var planDate by mutableStateOf(todayIst())

    /** Replaces the screen on top (e.g. Find trains in the other direction) without growing the back stack. */
    fun replaceTop(r: Route) {
        if (stack.isEmpty()) stack.add(r) else stack[stack.lastIndex] = r
    }

    fun toggleAlert(j: RecentJourney) {
        store.saveJourneys(store.journeys().map { if (it.key == j.key) it.copy(alert = !it.alert, alerted = false) else it })
        journeys = store.journeys()
    }

    fun removeJourney(j: RecentJourney) {
        store.saveJourneys(store.journeys().filter { it.key != j.key })
        journeys = store.journeys()
    }

    /** "Clear all" in Trips → Seat searches (their chart alerts go with them). */
    fun clearJourneys() {
        store.saveJourneys(emptyList())
        journeys = emptyList()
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
