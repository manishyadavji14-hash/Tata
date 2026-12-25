package com.livechart.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AirlineSeatReclineNormal
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Luggage
import androidx.compose.material.icons.filled.ShareLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

/** What sits at the top of the current screen, so the status bar area can match it. */
enum class TopStyle { Gradient, Dark, Surface, Background }

fun topStyle(nav: MainViewModel, chart: AppViewModel): TopStyle = when (nav.stack.lastOrNull()) {
    is Route.Map -> TopStyle.Dark
    is Route.Chart -> if (chart.loading && (chart.result == null || !chart.showPartial)) TopStyle.Background else TopStyle.Gradient
    is Route.Between, is Route.Board, is Route.SeatsAll, is Route.SavedCharts, is Route.About, is Route.OneChange, is Route.StationLayout, is Route.OfflineTrip, is Route.Speedometer -> TopStyle.Gradient
    null -> when (nav.tab) {
        Tab.Home -> TopStyle.Gradient
        // Journey options has a gradient header; the search form and the loading screen do not.
        Tab.Seats -> if (chart.result != null && !(chart.loading && !chart.showPartial)) TopStyle.Gradient else TopStyle.Background
        else -> TopStyle.Background
    }
    else -> TopStyle.Surface
}

@Composable
fun AppRoot(nav: MainViewModel, chart: AppViewModel) {
    SideEffect { chart.onJourneysChanged = { nav.reload() } }
    LaunchedEffect(Unit) { chart.ensureTrainList() }
    val allTrains: AllSeatsViewModel = viewModel()
    CompositionLocalProvider(LocalHindi provides nav.hindi) {
        BackHandler(enabled = nav.stack.isNotEmpty() || nav.tab != Tab.Home) { nav.back() }
        Box(Modifier.fillMaxSize()) {
            // Opening a screen slides it in a little from the right; Back slides the other way. Short, so it never feels slow.
            val depth = nav.stack.size
            androidx.compose.animation.AnimatedContent(
                targetState = nav.stack.lastOrNull() to depth,
                contentKey = { (r, d) -> "$d|$r" },
                transitionSpec = {
                    val forward = targetState.second >= initialState.second
                    (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)) +
                        androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(220)) { w -> if (forward) w / 10 else -w / 10 }) togetherWith
                        androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120))
                },
                label = "screens",
            ) { (top, _) ->
            when (top) {
                is Route.Live -> LiveStatusScreen(nav, chart, top)
                is Route.Board -> StationBoardScreen(nav, top)
                is Route.Between -> FindTrainsScreen(nav, top)
                is Route.Settings -> SettingsScreen(nav)
                is Route.Speedometer -> SpeedometerScreen(nav)
                is Route.Legal -> LegalScreen(nav, top.kind)
                is Route.Alarms -> AlarmsScreen(nav, chart)
                is Route.Specials -> SpecialTrainsScreen(nav, chart)
                is Route.SeatsAll -> AllTrainsSeatsScreen(nav, chart, top)
                is Route.Assistant -> AssistantScreen(nav, chart)
                is Route.Map -> MapScreen(nav, chart, top)
                is Route.Chart -> ChartRoute(nav, chart)
                is Route.SavedCharts -> SavedChartsScreen(nav, chart)
                is Route.About -> AboutScreen(nav)
                is Route.OfflineTrip -> OfflineTripScreen(nav, chart, top)
                is Route.StationLayout -> StationLayoutScreen(nav, top)
                is Route.OneChange -> OneChangeScreen(nav, chart, top)
                null -> Tabs(nav, chart)
            }
            }
            // Above the bottom bar on the tabs; near the bottom edge on pushed screens, which have no bottom bar.
            ScanBanner(nav, chart, allTrains, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = if (nav.stack.isEmpty()) 88.dp else 16.dp))
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Tabs(nav: MainViewModel, chart: AppViewModel) {
    // While the keyboard is open the tab bar steps aside, so typing has the whole screen above the keyboard.
    val imeOpen = WindowInsets.isImeVisible
    Scaffold(bottomBar = {
        if (!imeOpen) NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp, modifier = Modifier.shadow(10.dp)) {
            listOf(
                Triple(Tab.Home, Icons.Default.Home, "Home"),
                Triple(Tab.Live, Icons.Default.ShareLocation, "Live"),
                Triple(Tab.Seats, Icons.Default.AirlineSeatReclineNormal, "Seats"),
                Triple(Tab.Pnr, Icons.Default.ConfirmationNumber, "PNR"),
                Triple(Tab.Trips, Icons.Default.Luggage, "Trips"),
            ).forEach { (tab, icon, label) ->
                val on = nav.tab == tab
                NavigationBarItem(
                    selected = on,
                    onClick = { nav.goTab(tab) },
                    icon = { Icon(icon, null) },
                    label = { Text(t(label), fontWeight = if (on) FontWeight.Bold else FontWeight.Medium) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color.White, selectedTextColor = Brand.green, indicatorColor = Brand.green,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant, unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            androidx.compose.animation.Crossfade(nav.tab, animationSpec = androidx.compose.animation.core.tween(160), label = "tabs") { tab ->
            when (tab) {
                Tab.Home -> HomeScreen(nav, chart)
                Tab.Live -> LiveTab(nav, chart)
                Tab.Seats -> {
                    val r = chart.result
                    // Looking at the Seats tab counts as having seen a finished background scan.
                    LaunchedEffect(chart.scanReady) { if (chart.scanReady) chart.seenScan() }
                    if (chart.loading && (r == null || !chart.showPartial)) {
                        ChartLoadingScreen(
                            "${chart.trainNo} · ${chart.boarding ?: ""} → ${chart.destination ?: ""}",
                            chart.date.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM", java.util.Locale.ENGLISH)),
                            chart.loadProgress,
                            partialReady = r != null,
                            onPartial = { chart.showPartial = true },
                            onBackground = { chart.runInBackground(); nav.goTab(Tab.Home) },
                            // Stop here means stop: back to the search form.
                            onClose = { chart.cancelLoad(); chart.clearResult() },
                        )
                    } else if (r == null && chart.opening) OpeningChart()
                    else if (r == null) SearchScreen(chart, onSavedCharts = { nav.open(Route.SavedCharts) }) { nav.open(Route.SeatsAll(chart.boarding, null, chart.destination, null)) }
                    else ResultScreen(chart, r, onAsk = { nav.open(Route.Assistant) }, onLive = {
                        nav.open(Route.Live(chart.trainNo, null, r.code(r.boardIdx), r.code(r.destIdx), chart.date.toString()))
                    }, watches = nav.watches, onLayout = { nav.open(it) })
                }
                Tab.Pnr -> PnrTab(nav, chart)
                Tab.Trips -> TripsTab(nav, chart)
            }
            }
        }
    }
}

/**
 * Floating card for scans that keep running while the user is elsewhere: the one-train chart scan
 * ("Check in background") and the all-trains check. Tapping it goes back to the results.
 */
@Composable
private fun ScanBanner(nav: MainViewModel, chart: AppViewModel, all: AllSeatsViewModel, modifier: Modifier) {
    val onSeats = (nav.stack.isEmpty() && nav.tab == Tab.Seats) || nav.stack.lastOrNull() is Route.Chart
    val onAll = nav.stack.lastOrNull() is Route.SeatsAll
    val p = chart.loadProgress
    val left = all.left
    data class Info(val emoji: String, val title: String, val sub: String, val progress: Float?, val onView: () -> Unit, val onClose: (() -> Unit)?)
    val info: Info? = when {
        chart.loading && chart.scanInBackground && !onSeats -> Info(
            "🔎", "${t("Checking vacant seats")} · ${chart.trainNo} ${chart.boarding.orEmpty()} → ${chart.destination.orEmpty()}",
            (if (p.coaches.isNotEmpty()) "${p.coachesDone}/${p.coaches.size} ${t("coaches")} · " else "") + "${p.vacantSoFar} ${t("free so far")}",
            p.percent / 100f, { chart.showPartial = true; nav.goTab(Tab.Seats) }, null,
        )
        chart.scanReady && !onSeats -> chart.result?.let { r ->
            Info("✅", "${t("Vacant seats ready")} · ${chart.trainNo}", "${r.fullSeats.size} ${t("berths free the whole way")} · ${r.code(r.boardIdx)} → ${r.code(r.destIdx)}",
                null, { chart.showPartial = true; chart.seenScan(); nav.goTab(Tab.Seats) }, { chart.seenScan() })
        }
        all.checking && !onAll -> Info(
            "🔎", t("Checking vacant seats on all trains"), "$left ${t("trains left")}", null, { nav.open(Route.SeatsAll()) }, null,
        )
        else -> null
    }
    AnimatedVisibility(info != null, modifier = modifier, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
        val x = info ?: return@AnimatedVisibility
        Surface(onClick = x.onView, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.inverseSurface, shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth()) {
            Column {
                Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(x.emoji, fontSize = 22.sp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(x.title, color = MaterialTheme.colorScheme.inverseOnSurface, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(x.sub, color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    TextButton(onClick = x.onView) { Text(t("View"), color = Brand.ctaStart, fontWeight = FontWeight.Bold) }
                    x.onClose?.let { close -> IconButton(onClick = close) { Icon(Icons.Default.Close, t("Close"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.inverseOnSurface) } }
                }
                x.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth(), color = Brand.ctaStart, trackColor = Color.Transparent) }
            }
        }
    }
}

/** One train's chart opened from the all-trains list or a live status: Back goes back there, not to Home. */
@Composable
private fun ChartRoute(nav: MainViewModel, chart: AppViewModel) {
    val r = chart.result
    when {
        chart.loading && (r == null || !chart.showPartial) -> ChartLoadingScreen(
            "${chart.trainNo} · ${chart.boarding ?: ""} → ${chart.destination ?: ""}",
            chart.date.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM", java.util.Locale.ENGLISH)),
            chart.loadProgress,
            partialReady = r != null,
            onPartial = { chart.showPartial = true },
            onBackground = { chart.runInBackground(); nav.back() },
            onClose = { chart.cancelLoad(); chart.clearResult(); nav.back() },
        )
        r != null -> ResultScreen(
            chart, r,
            onAsk = { nav.open(Route.Assistant) },
            onLive = { nav.open(Route.Live(chart.trainNo, null, r.code(r.boardIdx), r.code(r.destIdx), chart.date.toString())) },
            onBack = { if (chart.loading && r.scanning) chart.showPartial = false else nav.back() },
            watches = nav.watches,
            onLayout = { nav.open(it) },
        )
        else -> Column(Modifier.fillMaxSize()) {
            GradientTopBar(t("Vacant seats"), chart.trainNo.ifEmpty { null }, onBack = { nav.back() })
            if (chart.scheduleLoading || chart.opening) OpeningChart()
            else SearchScreen(chart, onSavedCharts = { nav.open(Route.SavedCharts) }) { nav.open(Route.SeatsAll(chart.boarding, null, chart.destination, null)) }
        }
    }
}

/** Short wait while the route loads or a saved chart opens. */
@Composable
private fun OpeningChart() {
    Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.material3.CircularProgressIndicator(color = Brand.blue)
        Spacer(Modifier.size(12.dp))
        Text(t("Opening the chart…"), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

