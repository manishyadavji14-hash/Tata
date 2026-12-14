package com.livechart.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AirlineSeatReclineNormal
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Luggage
import androidx.compose.material.icons.filled.ShareLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier

@Composable
fun AppRoot(nav: MainViewModel, chart: AppViewModel) {
    SideEffect { chart.onJourneysChanged = { nav.reload() } }
    androidx.compose.runtime.LaunchedEffect(Unit) { chart.ensureTrainList() }
    CompositionLocalProvider(LocalHindi provides nav.hindi) {
        BackHandler(enabled = nav.stack.isNotEmpty() || nav.tab != Tab.Home) { nav.back() }
        when (val top = nav.stack.lastOrNull()) {
            is Route.Live -> LiveStatusScreen(nav, chart, top)
            is Route.Board -> StationBoardScreen(nav, top)
            is Route.Between -> TrainsBetweenScreen(nav, chart, top)
            is Route.Settings -> SettingsScreen(nav)
            is Route.Speedometer -> SpeedometerScreen(nav)
            is Route.Legal -> LegalScreen(nav, top.kind)
            is Route.Alarms -> AlarmsScreen(nav, chart)
            is Route.Specials -> SpecialTrainsScreen(nav, chart)
            is Route.SeatsAll -> AllTrainsSeatsScreen(nav, chart, top)
            is Route.Assistant -> AssistantScreen(nav, chart)
            is Route.Map -> MapScreen(nav, chart, top)
            null -> Tabs(nav, chart)
        }
    }
}

@Composable
private fun Tabs(nav: MainViewModel, chart: AppViewModel) {
    Scaffold(bottomBar = {
        NavigationBar {
            listOf(
                Triple(Tab.Home, Icons.Default.Home, "Home"),
                Triple(Tab.Live, Icons.Default.ShareLocation, "Live"),
                Triple(Tab.Seats, Icons.Default.AirlineSeatReclineNormal, "Seats"),
                Triple(Tab.Pnr, Icons.Default.ConfirmationNumber, "PNR"),
                Triple(Tab.Trips, Icons.Default.Luggage, "Trips"),
            ).forEach { (tab, icon, label) ->
                NavigationBarItem(
                    selected = nav.tab == tab,
                    onClick = { nav.goTab(tab) },
                    icon = { Icon(icon, null) },
                    label = { Text(t(label)) },
                )
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (nav.tab) {
                Tab.Home -> HomeScreen(nav, chart)
                Tab.Live -> LiveTab(nav, chart)
                Tab.Seats -> {
                    val r = chart.result
                    if (chart.loading && r == null) {
                        val st = chart.schedule?.stations.orEmpty()
                        ChartLoadingScreen(
                            "${chart.trainNo} · ${chart.boarding ?: ""} → ${chart.destination ?: ""}",
                            chart.date.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM", java.util.Locale.ENGLISH)),
                            chart.loadProgress,
                        ) { chart.cancelLoad() }
                    } else if (r == null) SearchScreen(chart) { nav.open(Route.SeatsAll(chart.boarding, null, chart.destination, null)) } else ResultScreen(chart, r) { nav.open(Route.Assistant) }
                }
                Tab.Pnr -> PnrTab(nav, chart)
                Tab.Trips -> TripsTab(nav, chart)
            }
        }
    }
}
