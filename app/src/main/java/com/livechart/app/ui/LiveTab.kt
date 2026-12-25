package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.annotation.SuppressLint
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Train
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livechart.app.data.LivePosition
import com.livechart.app.data.NtesStation
import com.livechart.app.data.RecentSearch
import com.livechart.app.data.StationDb
import com.livechart.app.data.TimeUtil
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** What a recently viewed train is doing now, for its card in the Live tab. */
data class RecentLive(
    val routeText: String,
    val delayMin: Int?,
    val headline: String,
    val platform: String,
    val next: String?,
    val updatedMin: Long?,
    val running: Boolean,
    /** When this was saved on the phone (shown without internet); 0 = live. */
    val savedAt: Long = 0L,
)

/** Live status of the recently viewed trains, refreshed at most every 2 minutes per train. */
class RecentLiveViewModel : ViewModel() {
    var info by mutableStateOf<Map<String, RecentLive>>(emptyMap())
        private set
    var loading by mutableStateOf<Set<String>>(emptySet())
        private set
    private val fetchedAt = HashMap<String, Long>()
    private val gate = Semaphore(3)

    fun load(trains: List<String>) {
        trains.take(6).forEach { no ->
            val at = fetchedAt[no]
            if (at != null && System.currentTimeMillis() - at < 120_000) return@forEach
            fetchedAt[no] = System.currentTimeMillis()
            loading = loading + no
            viewModelScope.launch {
                val r = gate.withPermit { safely { summary(no) }.getOrNull() }
                if (r != null) info = info + (no to r) else fetchedAt.remove(no)
                loading = loading - no
            }
        }
    }

    private suspend fun summary(no: String): RecentLive? {
        val (_, list) = Ntes.client.instances(no, keep = true)
        val run = list.firstOrNull { it.status == 1 } ?: list.firstOrNull { it.status != 0 } ?: list.firstOrNull() ?: return null
        return liveSummary(Ntes.client.liveStatus(no, run.startDate, keep = true))
    }
}

/** Headline, delay, platform and next station of a live status, for cards. */
internal fun liveSummary(s: com.livechart.app.data.LiveStatus, hi: Boolean = Lang.hindiNow): RecentLive? {
    fun tr(x: String, arg: String) = Lang.t(hi, x).withArgs(arg)
    run {
        if (s.stops.isEmpty()) return null
        val e = LivePosition.estimate(s)
        val p = e.position
        fun nm(code: String, raw: String) = "${StationDb.name(code) ?: StationDb.titleCase(raw)} ($code)"
        val via = s.stops.drop(1).dropLast(1).map { it.code }.filter { it in StationDb.MAJOR }.distinct().take(2)
        val routeText = "${s.stops.first().code} → ${s.stops.last().code}" + if (via.isNotEmpty()) " via ${via.joinToString(", ")}" else ""
        val next = p?.nextIdx?.let { s.stops.getOrNull(it) }
        val here = p?.let { s.stops.getOrNull(it.anchorIdx) }
        val headline = when {
            s.reachedDestination -> tr("Reached {0}", nm(s.stops.last().code, s.stops.last().name))
            p == null || p.notStarted -> tr("Yet to start from {0}", nm(s.stops.first().code, s.stops.first().name))
            p.atStation && here != null -> tr(if (p.estimated) "Probably at {0}" else "Arrived at {0}", nm(here.code, here.name))
            next != null && (e.kmToNextNow ?: 99) <= 5 -> tr("Approaching {0}", nm(next.code, next.name))
            else -> tr("Departed {0}", nm(s.lastStation.ifEmpty { here?.code.orEmpty() }, s.lastStationName.ifEmpty { here?.name.orEmpty() }))
        }
        val pf = (if (p?.atStation == true) here else next)?.platform?.takeIf { it.isNotBlank() && it != "0" && it != "-" }.orEmpty()
        return RecentLive(
            routeText = routeText, delayMin = s.delayMin.toIntOrNull(), headline = headline, platform = pf,
            next = next?.let { nm(it.code, it.name) }, updatedMin = e.reportAgeMin,
            running = !s.reachedDestination && p != null && !p.notStarted,
            savedAt = s.savedAt,
        )
    }
}

@Composable
fun LiveTab(nav: MainViewModel, chart: AppViewModel) {
    val mode = nav.liveMode
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
            SegmentedControl(listOf(t("Train") to Icons.Default.Train, t("Station") to Icons.Default.LocationOn), mode, { nav.liveMode = it })
        }
        if (mode == 0) LiveTrainPane(nav, chart) else LiveStationPane(nav)
    }
}

/** Mic button result: the words the user said, or null. */
@Composable
private fun rememberVoice(prompt: String, onText: (String) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val hi = LocalHindi.current
    val missing = t("Voice input is not available on this phone.")
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onText)
    }
    return {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (hi) "hi-IN" else "en-IN")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        safely { launcher.launch(i) }.onFailure { android.widget.Toast.makeText(ctx, missing, android.widget.Toast.LENGTH_SHORT).show() }
    }
}

@Composable
private fun LiveTrainPane(nav: MainViewModel, chart: AppViewModel) {
    val live: RecentLiveViewModel = viewModel()
    var query by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf<String?>(null) }
    val recent = nav.searches.filter { it.kind == "train" }
    LaunchedEffect(recent.map { it.a }) { live.load(recent.map { it.a }) }
    LaunchedEffect(Unit) { chart.ensureTrainList() }
    fun track(text: String) {
        val q = text.trim()
        val digits = q.filter { it.isDigit() }
        // A train number opens straight away; anything else goes to the search list.
        if (digits.length == 5 && q.length <= 7) { nav.open(Route.Live(digits)); query = "" } else dialog = q
    }
    val voice = rememberVoice(t("Say a train number or name")) { said -> query = said; track(said) }
    val suggestions = remember(query, chart.trainList) {
        val q = query.trim()
        if (q.length < 2) emptyList() else chart.trainList.asSequence()
            .filter { if (q.all { it.isDigit() }) it.number.startsWith(q) else it.name.contains(q, true) }.take(5).toList()
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("Live train status"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                StatusTag(t("Live"), Brand.green)
            }
            Text(t("Track real-time location and delays"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // Search field with mic and a green Track button.
        Column {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = if (isDarkUi()) 0.dp else 2.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Search, null, tint = Brand.blue)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text(t("Search Train No. or Train Name (e.g., 22434)"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                        BasicTextField(
                            query, { query = it }, singleLine = true,
                            textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp),
                            cursorBrush = SolidColor(Brand.blue),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { track(query) }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    IconButton(onClick = voice) { Icon(Icons.Default.Mic, t("Speak"), tint = Brand.lavender) }
                    Surface(onClick = { track(query) }, shape = RoundedCornerShape(12.dp), color = Brand.green) {
                        Text(t("Track"), Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (suggestions.isNotEmpty()) SectionCard(modifier = Modifier.padding(top = 6.dp)) {
                suggestions.forEachIndexed { i, tr ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(Modifier.fillMaxWidth().clickable {
                        nav.addSearch(RecentSearch("train", tr.name, "", tr.number, "")); nav.open(Route.Live(tr.number)); query = ""
                    }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CodeBadge(tr.number)
                        Spacer(Modifier.width(10.dp))
                        Text(tr.name.toTitleCase(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FeatureTile("⏰", t("Train Alarms"), t("Get wake-up alerts"), Brand.peach, Modifier.weight(1f)) { nav.open(Route.Alarms) }
            FeatureTile("🗺️", t("Live Train Map"), t("View full route on map"), Brand.blue, Modifier.weight(1f)) { nav.open(Route.Map()) }
        }
        val alarms = nav.alarms.filter { it.active }
        if (alarms.isNotEmpty()) {
            SectionTitle(t("Station alarms"))
            alarms.forEach { a ->
                SectionCard(onClick = { nav.open(Route.Alarms) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Alarm, null, tint = LateRed)
                        Spacer(Modifier.size(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${a.trainNo} → ${a.stationName.toTitleCase()}", fontWeight = FontWeight.SemiBold)
                            Text("${a.minutesBefore} ${t("min before arrival")} · ${a.startDate}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { nav.removeAlarm(a) }) { Icon(Icons.Default.Close, t("Remove")) }
                    }
                }
            }
        }
        if (recent.isNotEmpty()) {
            SectionTitle(t("Recently tracked trains"), t("Clear")) { nav.clearSearches("train") }
            recent.forEach { r -> TrackedTrainCard(r, live.info[r.a], r.a in live.loading, onOpen = { nav.open(Route.Live(r.a)) }, onRemove = { nav.removeSearch(r) }) }
        }
        NoteBox(t("Tip: turn on Train speed in a live status to place the train by your phone's GPS when NTES reports are late."), Brand.teal, "💡")
    }
    dialog?.let { q ->
        TrainSearchDialog(nav.searches, chart.trainList, onPick = { tr ->
            dialog = null; query = ""
            nav.addSearch(RecentSearch("train", tr.name, if (tr.src.isNotEmpty()) "${tr.src} - ${tr.dst}" else "", tr.number, ""))
            nav.open(Route.Live(tr.number))
        }, onDismiss = { dialog = null }, initial = q)
    }
}

@Composable
private fun FeatureTile(emoji: String, title: String, sub: String, accent: Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = soft(accent, 0.10f), border = BorderStroke(1.dp, accent.copy(alpha = 0.3f)), modifier = modifier) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, fontSize = 28.sp)
            Spacer(Modifier.width(8.dp))
            Column {
                Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}

/** "22434 · SUHALDEV EXP · ON TIME · Approaching Kanpur Central (CNB) · Platform 3 · Updated 1m ago". */
@Composable
private fun TrackedTrainCard(r: RecentSearch, x: RecentLive?, loading: Boolean, onOpen: () -> Unit, onRemove: () -> Unit) {
    SectionCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("${r.a} · ${r.title.uppercase()}", fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(x?.routeText ?: r.subtitle.ifEmpty { " " }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Icon(Icons.Default.Close, t("Remove"), Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onRemove).padding(6.dp), tint = MaterialTheme.colorScheme.outline)
        }
        Spacer(Modifier.height(8.dp))
        when {
            x != null -> {
                val d = x.delayMin
                val col = when { !x.running -> UnknownTint; d == null || d <= 5 -> Brand.green; d <= 30 -> Color(0xFFE08A00); else -> Brand.red }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusTag(
                        when { !x.running -> t("NOT RUNNING"); d == null || d <= 5 -> t("ON TIME"); else -> t("{0}M DELAY").withArgs("$d") },
                        col,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(x.headline, color = col, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val bits = listOfNotNull(
                        x.platform.takeIf { it.isNotEmpty() }?.let { "${t("Platform")} $it" },
                        if (x.running) "${t("Delay")}: ${d ?: 0} ${t("min")}" else null,
                        x.next?.takeIf { x.running && (x.platform.isEmpty()) }?.let { "${t("Next")}: $it" },
                        if (x.savedAt > 0) t("Offline · saved {0}").withArgs(clock(x.savedAt)) else x.updatedMin?.let { t("Updated {0}m ago").withArgs("$it") },
                    )
                    Text(bits.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ViewLive()
                }
            }
            loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(t("Checking live status…"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                ViewLive()
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                ViewLive()
            }
        }
    }
}

@Composable
private fun ViewLive() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(t("View live"), color = Brand.blue, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(16.dp), tint = Brand.blue)
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun LiveStationPane(nav: MainViewModel) {
    val ctx = LocalContext.current
    var pick by remember { mutableStateOf<Pair<String, String>?>(null) } // ("at" | "to", initial text)
    var locating by remember { mutableStateOf(false) }
    val station = nav.boardAt
    val toStation = nav.boardTo
    val hours = nav.boardHours
    val recentStations = nav.searches.filter { it.kind == "station" }.map { NtesStation(it.a, it.title) }
    val locate = rememberLocationEnabler()
    val noStation = t("No station found near you.")
    val voice = rememberVoice(t("Say a station name")) { said -> pick = "at" to said }
    fun useMyLocation() {
        locate.request { ok ->
            if (!ok) return@request
            locating = true
            val client = com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(ctx)
            client.getCurrentLocation(com.google.android.gms.location.Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
                .addOnSuccessListener { loc ->
                    locating = false
                    StationDb.init(ctx)
                    val s = loc?.let { StationDb.nearest(it.latitude, it.longitude) }
                    if (s == null) android.widget.Toast.makeText(ctx, noStation, android.widget.Toast.LENGTH_SHORT).show()
                    else nav.setBoard(s.code to s.name, toStation, hours)
                }
                .addOnFailureListener { locating = false; android.widget.Toast.makeText(ctx, noStation, android.widget.Toast.LENGTH_SHORT).show() }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column {
            Text(t("Upcoming trains at a station"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(t("Live board"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FieldCard(Icons.Default.LocationOn, Brand.blue, station, t("Station name or code"), { pick = "at" to "" }) {
            IconButton(onClick = voice) { Icon(Icons.Default.Mic, t("Speak"), tint = Brand.lavender) }
            IconButton(onClick = { useMyLocation() }) {
                if (locating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.MyLocation, t("Use my location"), tint = Brand.blue)
            }
        }
        FieldCard(Icons.Default.Flag, Brand.red, toStation, t("To Station (Optional)"), { pick = "to" to "" }) {
            if (toStation != null) IconButton(onClick = { nav.setBoard(station, null, hours) }) { Icon(Icons.Default.Close, t("Clear")) }
        }
        Text(t("Trains in the next"), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(2, 4, 8).forEach { h ->
                val on = hours == h
                Surface(onClick = { nav.setBoard(station, toStation, h) }, shape = RoundedCornerShape(12.dp), color = if (on) Brand.green else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, if (on) Brand.green else MaterialTheme.colorScheme.outlineVariant)) {
                    Text("$h ${t("hours")}", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = if (on) Color.White else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        PrimaryCta(t("Show trains"), null, enabled = station != null, trailing = Icons.AutoMirrored.Filled.ArrowForward, onClick = {
            val s = station ?: return@PrimaryCta
            nav.open(Route.Board(s.first, s.second, hours, toStation?.first, toStation?.second))
        })
        if (recentStations.isNotEmpty()) {
            SectionTitle(t("Recent stations"), t("Clear")) { nav.clearSearches("station") }
            recentStations.forEach { s ->
                SectionCard(onClick = { nav.open(Route.Board(s.code, s.name, hours)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CodeBadge(s.code, 64)
                        Spacer(Modifier.size(12.dp))
                        Text((StationDb.name(s.code) ?: s.name).toTitleCase(), Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(8.dp)) {
                            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Schedule, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(4.dp))
                                Text("$hours ${t("hours")}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
    pick?.let { (which, initial) ->
        StationSearchDialog(recentStations, onPick = { s ->
            pick = null
            val picked = s.code to (StationDb.name(s.code) ?: s.name).toTitleCase()
            nav.addSearch(RecentSearch("station", picked.second, "", s.code, ""))
            if (which == "at") nav.setBoard(picked, toStation, hours) else nav.setBoard(station, picked, hours)
        }, onDismiss = { pick = null }, initial = initial)
    }
}

/** White rounded field that opens a picker, with extra buttons on the right (mic, my location, clear). */
@Composable
private fun FieldCard(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, value: Pair<String, String>?, hint: String, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = if (isDarkUi()) 0.dp else 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tint)
            Spacer(Modifier.width(10.dp))
            if (value != null) {
                CodeBadge(value.first, 48)
                Spacer(Modifier.width(8.dp))
                Text(value.second.toTitleCase(), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else Text(hint, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            trailing()
        }
    }
}
