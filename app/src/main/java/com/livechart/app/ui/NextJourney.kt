package com.livechart.app.ui

import com.livechart.app.data.after
import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.app.Application
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AirlineSeatReclineNormal
import androidx.compose.material.icons.filled.ShareLocation
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livechart.app.data.ChartWindow
import com.livechart.app.data.IrctcClient
import com.livechart.app.data.LiveStop
import com.livechart.app.data.NtesClient
import com.livechart.app.data.RecentJourney
import com.livechart.app.data.SavedTrip
import com.livechart.app.data.Schedule
import com.livechart.app.data.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The trip the card is about: from a seat search, a saved PNR, or both (same train and date). */
data class NextTrip(
    val trainNo: String,
    val trainName: String,
    val from: String,
    val to: String,
    /** yyyy-MM-dd at the boarding station. */
    val date: String,
    /** Scheduled departure from the boarding station, IST. */
    val leaves: LocalDateTime?,
    val pnr: String? = null,
    val cls: String? = null,
    val pnrStatus: String? = null,
    /** The day the train leaves its first station (for alarms, Tatkal and live status). */
    val srcDate: LocalDate? = null,
)

/** Everything the card shows. Fields stay null until loaded. */
data class NextInfo(
    val trip: NextTrip,
    val window: ChartWindow.Window? = null,
    /** From the chart saved on the phone: chart number, free whole way, free part way (after "Your comfort"). */
    val chartNo: Int? = null,
    val whole: Int = 0,
    val part: Int = 0,
    val live: RecentLive? = null,
    /** The boarding station's stop in the live status: platform, expected time, coach order. */
    val stop: LiveStop? = null,
    /** The passenger's coach from the PNR, when confirmed. */
    val coach: CoachSpot? = null,
    val savedAt: Long = 0L,
    /** How late the train usually is at the boarding station (last 7 runs). */
    val usual: com.livechart.app.data.DelayStat? = null,
    /** The station after the boarding station on this run (which way the train faces). */
    val towards: String? = null,
)

/** Coach of a confirmed PNR status such as "CNF/B2/17/LB" or "B2/17". */
internal fun coachOf(status: String): String? =
    Regex("""(?:CNF/)?([A-Z]{1,3}\d{1,2})/\d+""").find(status.uppercase())?.groupValues?.get(1)

class NextJourneyViewModel(app: Application) : AndroidViewModel(app) {
    private val irctc = IrctcClient(app)
    var info by mutableStateOf<NextInfo?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    private var lastKey = ""
    private var lastAt = 0L

    /** Earliest trip that has not left the boarding station yet (with 3 hours' grace for late trains). */
    private suspend fun pick(journeys: List<RecentJourney>, trips: List<SavedTrip>): NextTrip? {
        val now = TimeUtil.nowIst()
        fun leaves(date: String, hhmm: String): LocalDateTime? = safely {
            LocalDateTime.of(LocalDate.parse(date), LocalTime.parse(TimeUtil.hhmm(hhmm)))
        }.getOrNull()
        val list = ArrayList<NextTrip>()
        journeys.forEach { j ->
            val t = trips.firstOrNull { it.trainNo == j.trainNo && parsePnrDate(it.date)?.toString() == j.date }
            val src = if (j.srcDepartureMs > 0) java.time.Instant.ofEpochMilli(j.srcDepartureMs).atZone(TimeUtil.IST).toLocalDate() else null
            list += NextTrip(j.trainNo, j.trainName, j.from, j.to, j.date, leaves(j.date, j.departure) ?: safely { LocalDate.parse(j.date).atTime(23, 59) }.getOrNull(),
                t?.pnr, t?.cls, t?.lastStatus, src)
        }
        trips.forEach { tr ->
            val d = parsePnrDate(tr.date)?.toString() ?: return@forEach
            if (list.any { it.trainNo == tr.trainNo && it.date == d }) return@forEach
            // A PNR alone has no departure time: take it from the train's route (saved on the phone).
            val s = safely { irctc.schedule(tr.trainNo) }.getOrNull()
            val st = s?.stations?.firstOrNull { it.code == tr.from }
            val dep = st?.let { it.departure.ifBlank { it.arrival } }
            val src = st?.let { safely { LocalDate.parse(d).minusDays((it.day - 1).toLong().coerceAtLeast(0)) }.getOrNull() }
            list += NextTrip(tr.trainNo, tr.trainName, tr.from, tr.to, d, dep?.let { leaves(d, it) } ?: safely { LocalDate.parse(d).atTime(23, 59) }.getOrNull(),
                tr.pnr, tr.cls, tr.lastStatus, src)
        }
        return list.filter { it.leaves != null && it.leaves.isAfter(now.minusHours(3)) && it.leaves.isBefore(now.plusDays(5)) }.minByOrNull { it.leaves!! }
    }

    fun load(journeys: List<RecentJourney>, trips: List<SavedTrip>, force: Boolean = false) {
        if (loading) return
        val key = journeys.joinToString { it.key } + "|" + trips.joinToString { it.pnr + it.lastStatus }
        if (!force && key == lastKey && System.currentTimeMillis() - lastAt < 120_000) return
        lastKey = key
        lastAt = System.currentTimeMillis()
        viewModelScope.launch {
            loading = true
            try {
                val trip = pick(journeys, trips)
                if (trip == null) { info = null; return@launch }
                var x = if (info?.trip?.let { it.trainNo == trip.trainNo && it.date == trip.date && it.from == trip.from } == true) info!!.copy(trip = trip) else NextInfo(trip)
                info = x
                val date = LocalDate.parse(trip.date)
                val s: Schedule? = safely { irctc.schedule(trip.trainNo) }.getOrNull()
                val b = s?.stations?.indexOfFirst { it.code == trip.from } ?: -1
                val d = s?.stations?.indexOfFirst { it.code == trip.to } ?: -1
                if (s != null && b >= 0) x = x.copy(
                    window = ChartWindow.of(s, b, date),
                    trip = x.trip.copy(srcDate = x.trip.srcDate ?: date.minusDays((s.stations[b].day - 1).toLong().coerceAtLeast(0))),
                )
                // Seats from the chart saved on the phone (a background read for "Alert me" puts it there).
                val saved = ChartCache.get(getApplication(), trip.trainNo, date, trip.from)
                if (saved != null && s != null && b >= 0 && d > b) {
                    val comfort = ComfortPrefs.current
                    val hits = withContext(Dispatchers.Default) { hitsOf(saved.read, s, b, d) }
                        .filter { comfort.allowsClass(it.cls) && comfort.allowsBerth(it.code) && (!comfort.wholeOnly || it.whole) }
                    x = x.copy(chartNo = saved.read.chartType, whole = hits.count { it.whole }, part = hits.count { !it.whole })
                }
                info = x
                // Live: the run that leaves the first station on this journey's start date.
                if (s != null && b >= 0) {
                    val srcDate = date.minusDays((s.stations[b].day - 1).toLong().coerceAtLeast(0))
                    val st = safely { Ntes.client.liveStatus(trip.trainNo, NtesClient.date(srcDate), keep = true) }.getOrNull()
                    if (st != null) {
                        val stop = st.stops.firstOrNull { it.code == trip.from }
                        val coach = trip.pnrStatus?.let { coachOf(it) }
                        val spot = if (coach != null && saved != null) coachSpot(saved.comp, coach, trip.cls.orEmpty(), trip.from, stop)
                        else if (coach != null && stop != null && stop.coachPosition.isNotBlank()) {
                            val comp = com.livechart.app.data.Composition(trip.trainNo, trip.trainName, "", "", "", "", null, null, null, emptyList())
                            coachSpot(comp, coach, trip.cls.orEmpty(), trip.from, stop)
                        } else null
                        val towards = st.stops.after(trip.from) { it.code }?.code
                        x = x.copy(live = liveSummary(st), stop = stop, coach = spot, savedAt = st.savedAt, towards = towards)
                    }
                }
                info = x
                // How late it usually is at the boarding station (7 small requests, once a day).
                safely { com.livechart.app.data.DelayStats.get(getApplication(), Ntes.client, trip.trainNo, trip.from) }.getOrNull()?.let {
                    x = x.copy(usual = it); info = x
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { e.rethrowIfCancelled();
                // Keep whatever was shown.
            } finally {
                loading = false
            }
        }
    }
}

/** Home: one card for the next trip, with live position, platform, delay, chart status, seats and the PNR. */
@Composable
fun NextJourneyCard(nav: MainViewModel, chart: AppViewModel) {
    val vm: NextJourneyViewModel = viewModel()
    LaunchedEffect(nav.journeys, nav.trips) {
        vm.load(nav.journeys, nav.trips)
        // Refresh while Home is open.
        while (true) { delay(120_000); vm.load(nav.journeys, nav.trips, force = true) }
    }
    val x = vm.info ?: return
    val trip = x.trip
    var coachDialog by remember { mutableStateOf(false) }
    val dark = isDarkUi()
    val now = TimeUtil.nowIst()
    val tf = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = if (dark) 0.dp else 3.dp,
        border = BorderStroke(1.dp, Brand.blue.copy(alpha = if (dark) 0.5f else 0.25f))) {
        Column {
            // Header: when the train leaves the boarding station.
            Row(
                Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(soft(Brand.blue, 0.16f), soft(Brand.teal, 0.10f)))).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🧭", fontSize = 24.sp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(t("My next journey"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    val leaves = trip.leaves
                    val left = leaves?.let { Duration.between(now, it).toMinutes() }
                    Text(
                        "${dayLabelOf(trip.date)}" + (leaves?.let { " · " + it.format(tf) } ?: "") +
                            (left?.takeIf { it > 0 }?.let { " · " + t("in {0}").withArgs(if (it >= 60) "${it / 60}h ${it % 60}m" else "${it}m") } ?: ""),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (vm.loading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Brand.blue)
            }
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${trip.trainNo} · ${trip.trainName.ifBlank { t("Train") }.uppercase()}", fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${trip.from} → ${trip.to}" + (trip.cls?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodyMedium)

                // Live position and delay.
                val live = x.live
                if (live != null) {
                    val d = live.delayMin
                    val col = when { !live.running -> UnknownTint; d == null || d <= 5 -> Brand.green; d <= 30 -> Color(0xFFE08A00); else -> Brand.red }
                    InfoLine("🚆", live.headline + if (live.running) " · " + (if (d == null || d <= 5) t("On time") else t("{0} min late").withArgs("$d")) else "", col)
                }
                // Platform and expected time at the boarding station.
                val stop = x.stop
                if (stop != null) {
                    val pf = stop.platform.takeIf { it.isNotBlank() && it != "0" && it != "-" }
                    val exp = stop.etd.ifBlank { stop.eta }.let { e -> Regex("""(\d{1,2}):(\d{2})""").find(e)?.value }
                    val bits = listOfNotNull(pf?.let { t("Platform {0} at {1}").withArgs(it, trip.from) }, exp?.let { t("expected {0}").withArgs(TimeUtil.hhmmTo12h(it)) })
                    if (bits.isNotEmpty()) InfoLine("🚉", bits.joinToString(" · "), MaterialTheme.colorScheme.onSurface)
                }
                // Chart and seats.
                val w = x.window
                val chartLine = when {
                    x.chartNo != null -> t("Chart {0}").withArgs("${x.chartNo}") + " · " +
                        (if (x.whole + x.part == 0) t("no berth free on your stretch") else t("{0} free ({1} the whole way)").withArgs("${x.whole + x.part}", "${x.whole}"))
                    w?.state == ChartWindow.State.Ready -> t("Chart may be out now")
                    w?.state == ChartWindow.State.NotYet && w.chartExpected != null -> t("Chart expected") + " " + w.chartExpected.format(DateTimeFormatter.ofPattern("EEE h:mm a", Locale.ENGLISH))
                    else -> null
                }
                if (chartLine != null) InfoLine("📋", chartLine, if (x.chartNo != null) Brand.green else Brand.amber)
                // PNR and coach.
                if (trip.pnr != null) InfoLine("🎫", "PNR ${trip.pnr}" + (trip.pnrStatus?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    if (trip.pnrStatus?.let { com.livechart.app.work.BackgroundWorker.waiting(it) } == true) Brand.amber else Brand.blue)
                x.coach?.let { CoachGuideLine(it) }
                x.usual?.let { u ->
                    InfoLine("📊", if (u.avgMin <= 5) t("Usually on time at {0} (last {1} runs)").withArgs(trip.from, "${u.runs}")
                    else t("Usually {0} min late at {1} (last {2} runs, up to {3} min)").withArgs("${u.avgMin}", trip.from, "${u.runs}", "${u.maxMin}"),
                        if (u.avgMin <= 15) Brand.green else Brand.amber)
                }
                if (x.savedAt > 0) Text(t("Offline · saved {0}").withArgs(clock(x.savedAt)), style = MaterialTheme.typography.labelSmall, color = Brand.amber, fontWeight = FontWeight.SemiBold)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    CardButton(t("Live status"), Icons.Default.ShareLocation, Brand.blue, Modifier.weight(1f)) {
                        nav.open(Route.Live(trip.trainNo, null, trip.from, trip.to, trip.date))
                    }
                    CardButton(t("Seats"), Icons.Default.AirlineSeatReclineNormal, Brand.green, Modifier.weight(1f)) {
                        chart.prefill(trip.trainNo, trip.from, trip.to, safely { LocalDate.parse(trip.date) }.getOrNull(), trip.cls?.takeIf { it.isNotBlank() }, autoSearch = true)
                        nav.open(Route.Chart)
                    }
                    CardButton(t("Coach"), Icons.Default.ViewWeek, Brand.lavender, Modifier.weight(1f)) { coachDialog = true }
                }
                val hi = LocalHindi.current
                JourneyActions(nav, JourneyRef(trip.trainNo, trip.trainName, trip.from, trip.to, trip.date, trip.srcDate, trip.cls, hasTicket = trip.pnr != null),
                    platform = x.stop?.platform?.takeIf { it.isNotBlank() && it != "0" && it != "-" }, card = { journeyCard(x, hi) }, coach = x.coach, towards = x.towards) {
                    shareJourneyText(x, hi)
                }
            }
        }
    }
    if (coachDialog) {
        val stop = x.stop
        val rake = x.coach?.rake ?: stop?.takeIf { it.coachPosition.isNotBlank() }?.let { rakeFrom(it.coachPosition, it.coachClasses) }.orEmpty()
        val initial = x.coach?.let { c -> rake.indexOfFirst { it.label.equals(c.coach, true) } }?.coerceAtLeast(0) ?: 0
        CoachLayoutDialog("${trip.trainNo} · ${trip.from}", rake, initial, emptyMap()) { coachDialog = false }
    }
}

@Composable
private fun InfoLine(emoji: String, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(emoji, fontSize = 14.sp)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = color, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CardButton(label: String, icon: ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(50), color = soft(color, 0.12f), border = BorderStroke(1.dp, color.copy(alpha = 0.35f)), modifier = modifier) {
        Row(Modifier.padding(vertical = 9.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp), tint = color)
            Spacer(Modifier.width(5.dp))
            Text(label, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}


/** "On 12345 Suhaldev Exp, CNB → NDLS today. Running 25 min late, departed Etawah. Platform 3 at CNB. Coach B2." */
internal fun shareJourneyText(x: NextInfo, hi: Boolean): String {
    fun t(s: String) = Lang.t(hi, s)
    val trip = x.trip
    val lines = buildList {
        add("🚆 ${trip.trainNo} ${trip.trainName.ifBlank { "" }}".trim() + " · ${trip.from} → ${trip.to} · ${trip.date}")
        trip.leaves?.let { add(t("Leaves {0} at {1}").withArgs(trip.from, it.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)))) }
        x.live?.let { l -> add(l.headline + (l.delayMin?.takeIf { it > 5 }?.let { " · " + t("{0} min late").withArgs("$it") } ?: "")) }
        x.stop?.platform?.takeIf { it.isNotBlank() && it != "0" && it != "-" }?.let { add(t("Platform {0} at {1}").withArgs(it, trip.from)) }
        x.coach?.let { add(t("Coach") + ": " + it.coach) }
        if (trip.pnrStatus != null && trip.pnr != null) add("PNR ${trip.pnr}: ${trip.pnrStatus}")
        add(t("Live status") + ": " + "https://enquiry.indianrail.gov.in/mntes/")
        add("— Livechart")
    }
    return lines.joinToString("\n")
}


/** Share card for the next journey: when it leaves, where the train is, platform, coach, seats and PNR. */
internal fun journeyCard(x: NextInfo, hi: Boolean): ShareCard {
    fun t(s: String) = Lang.t(hi, s)
    val trip = x.trip
    val tf = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.ENGLISH)
    val d = x.live?.delayMin
    return ShareCard(
        title = "${trip.trainNo} · ${StationDb_title(trip.trainName)}",
        subtitle = "${trip.from} → ${trip.to}" + (trip.leaves?.let { " · " + t("leaves") + " " + it.format(tf) } ?: ""),
        badge = x.live?.let { (if (!it.running) t("Not started") else if (d == null || d <= 5) t("On time") else t("{0} min late").withArgs("$d")) to delayArgb(d) },
        headline = x.live?.headline ?: t("My next journey"),
        rows = listOfNotNull(
            x.stop?.platform?.takeIf { it.isNotBlank() && it != "0" && it != "-" }?.let { CardRow(t("Platform"), t("{0} at {1}").withArgs(it, trip.from)) },
            x.coach?.let { c -> CardRow(t("Coach"), c.coach + (c.pos?.let { " · " + t("{0} from the engine").withArgs(if (hi) "$it" else ordinal(it)) } ?: "")) },
            trip.cls?.takeIf { it.isNotBlank() }?.let { CardRow(t("Class"), it) },
            trip.pnr?.let { CardRow("PNR", it + (trip.pnrStatus?.takeIf { s -> s.isNotBlank() }?.let { s -> " · $s" } ?: "")) },
            x.chartNo?.let { CardRow(t("Chart {0}").withArgs("$it"), t("{0} free ({1} the whole way)").withArgs("${x.whole + x.part}", "${x.whole}"), 0xFF1E9E66.toInt()) },
            x.usual?.let { u -> CardRow(t("Usually"), if (u.avgMin <= 5) t("Usually on time at {0}").withArgs(trip.from) else t("Usually {0} min late at {1}").withArgs("${u.avgMin}", trip.from)) },
        ),
    )
}

private fun StationDb_title(s: String) = com.livechart.app.data.StationDb.titleCase(s)
