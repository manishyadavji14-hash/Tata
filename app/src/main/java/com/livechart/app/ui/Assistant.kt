package com.livechart.app.ui

import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.livechart.app.data.AiMemory
import com.livechart.app.data.CloudLlm
import com.livechart.app.data.LocalLlm
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ChatMsg(val fromUser: Boolean, val text: String, val source: String = "", val actions: List<AiAction> = emptyList(), val card: AiCard? = null)

private fun engineOf(ctx: android.content.Context) = ctx.getSharedPreferences("ai", 0).getString("engine", "auto") ?: "auto"
private fun setEngine(ctx: android.content.Context, e: String) = ctx.getSharedPreferences("ai", 0).edit().putString("engine", e).apply()

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AssistantScreen(nav: MainViewModel, chart: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val r = chart.result
    val msgs = remember { mutableStateListOf<ChatMsg>().apply { addAll(AiMemory.loadChat(ctx).map { ChatMsg(it.first, it.second, it.third) }) } }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var installed by remember { mutableStateOf(LocalLlm.installed(ctx)) }
    var dl by remember { mutableStateOf(LocalLlm.progress(ctx)) }
    var cloud by remember { mutableStateOf(CloudLlm.load(ctx)) }
    var engine by remember { mutableStateOf(engineOf(ctx)) }
    var settings by remember { mutableStateOf(false) }
    var confirmDl by remember { mutableStateOf(false) }
    var showContext by remember { mutableStateOf(false) }
    val hi = LocalHindi.current
    val list = rememberLazyListState()
    val tr: (String) -> String = { x -> Lang.t(hi, x) }
    val clip = LocalClipboardManager.current

    // Read answers aloud.
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        var engineTts: TextToSpeech? = null
        engineTts = TextToSpeech(ctx) { ok -> if (ok == TextToSpeech.SUCCESS) { engineTts?.language = if (hi) Locale("hi", "IN") else Locale("en", "IN"); tts = engineTts } }
        onDispose { engineTts?.shutdown() }
    }

    LaunchedEffect(Unit) { while (true) { dl = LocalLlm.progress(ctx); installed = LocalLlm.installed(ctx); delay(1500) } }
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) list.animateScrollToItem(msgs.lastIndex) }

    val active = when (engine) {
        "cloud" -> if (cloud.ready) "cloud" else "quick"
        "offline" -> if (installed) "offline" else "quick"
        "quick" -> "quick"
        else -> if (cloud.ready) "cloud" else if (installed) "offline" else "quick"
    }
    val engineLabel = when (active) { "cloud" -> "${cloud.provider} · ${cloud.model}"; "offline" -> "Offline Qwen2.5 0.5B"; else -> tr("App answers") }

    fun persist() = AiMemory.saveChat(ctx, msgs.filter { it.text != "…" }.map { Triple(it.fromUser, it.text, it.source) })

    fun runAction(a: AiAction) {
        when (a) {
            is AiAction.SeatsAll -> nav.open(Route.SeatsAll(a.from, a.fromName, a.to, a.toName, autoCheck = true, date = a.date?.toString()))
            is AiAction.Live -> nav.open(Route.Live(a.trainNo, null, a.from, a.to, a.date?.toString()))
            is AiAction.Seats -> { chart.prefill(a.trainNo, a.from, a.to, a.date, null, autoSearch = a.from != null && a.to != null); nav.goTab(Tab.Seats) }
        }
    }

    fun send(text: String) {
        if (text.isBlank() || busy) return
        msgs += ChatMsg(true, text)
        input = ""
        busy = true
        msgs += ChatMsg(false, "…", tr("Thinking"))
        val at = msgs.lastIndex
        scope.launch {
            try {
                val direct = AssistantBrain.handle(ctx, text, r)
                // Real data first. A cloud model may add a friendly explanation below the card.
                if (direct != null && (active != "cloud" || direct.card == null && direct.actions.isNotEmpty())) {
                    msgs[at] = ChatMsg(false, direct.text, tr(direct.source), direct.actions, direct.card); return@launch
                }
                if (direct == null && active == "quick") { msgs[at] = ChatMsg(false, tr("AI_HELP"), "Livechart"); return@launch }
                val system = "You are the assistant inside Livechart, an Indian Railways vacant-berth app. " +
                    "Answer in 2-6 short sentences" + (if (hi) " in simple Hindi" else " in simple English (Hinglish is fine if the user writes Hinglish)") + ". " +
                    "Use ONLY the facts below about the app and the user's searches. Quote train numbers, coaches and berth numbers exactly. " +
                    "If the facts do not contain the answer, tell the user what to search in the app. Never invent seats or trains. Never promise a seat; the TTE allots berths.\n\n" +
                    AssistantBrain.context(ctx, r)
                val hint = direct?.let { "\n(Real app data to explain: ${it.text})" } ?: ""
                if (direct != null) msgs[at] = ChatMsg(false, direct.text, tr(direct.source), direct.actions, direct.card)
                val ans = if (active == "cloud") CloudLlm.ask(cloud, system, text + hint)
                else LocalLlm.ask(ctx, system, text + hint) { part -> if (direct == null) msgs[at] = ChatMsg(false, part.ifEmpty { "…" }, tr("On-device AI")) }
                if (direct != null) msgs.add(at + 1, ChatMsg(false, ans, if (active == "cloud") cloud.provider else tr("On-device AI")))
                else msgs[at] = ChatMsg(false, ans.ifBlank { tr("No answer. Try asking differently.") }, if (active == "cloud") cloud.provider else tr("On-device AI"))
            } catch (e: Exception) {
                msgs[at] = ChatMsg(false, (e.message ?: "AI failed.") + "\n\n" + tr("Quick answers still work."), tr("Error"))
            } finally {
                busy = false
                persist()
            }
        }
    }

    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { send(it) }
    }
    fun listen() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (hi) "hi-IN" else "en-IN")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, tr("Say a route or a train number"))
        runCatching { speech.launch(i) }.onFailure { android.widget.Toast.makeText(ctx, tr("Voice input is not available on this phone."), android.widget.Toast.LENGTH_SHORT).show() }
    }

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).background(Brush.linearGradient(listOf(Color(0xFF3949AB), Color(0xFF8E24AA))), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(t("Ask Livechart"), fontWeight = FontWeight.Bold)
                        Text("Hindi · Hinglish · English · $engineLabel", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            },
            actions = {
                IconButton(onClick = { showContext = true }) { Icon(Icons.Default.Info, t("What the AI knows")) }
                IconButton(onClick = { settings = true }) { Icon(Icons.Default.Tune, t("AI settings")) }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (msgs.isEmpty()) item { WelcomeCard(r) { send(it) } }
                else item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        TextButton(onClick = { msgs.clear(); persist() }) { Icon(Icons.Default.DeleteSweep, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(t("Clear chat")) }
                    }
                }
                items(msgs.size) { i ->
                    val m = msgs[i]
                    if (m.fromUser) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Surface(shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp), color = MaterialTheme.colorScheme.inverseSurface, modifier = Modifier.widthIn(max = 300.dp)) {
                                Text(m.text, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.inverseOnSurface)
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                            Box(Modifier.size(30.dp).background(Brush.linearGradient(listOf(Color(0xFF3949AB), Color(0xFF8E24AA))), CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                m.card?.let { c ->
                                    when (c) {
                                        is AiCard.Timetable -> TimetableCard(c) { no -> runAction(AiAction.Live(no, c.from, c.to, c.date)) }
                                        is AiCard.Live -> LiveMiniCard(c) { runAction(AiAction.Live(c.no)) }
                                    }
                                }
                                Surface(shape = RoundedCornerShape(4.dp, 18.dp, 18.dp, 18.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                                    Column(Modifier.padding(12.dp)) {
                                        if (m.text == "…") Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text(m.source) }
                                        else Text(m.text)
                                    }
                                }
                                if (m.actions.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    m.actions.forEach { a ->
                                        Button(onClick = { runAction(a) }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface)) {
                                            Icon(when (a) { is AiAction.SeatsAll -> Icons.Default.AirlineSeatReclineNormal; is AiAction.Live -> Icons.Default.Train; is AiAction.Seats -> Icons.Default.EventSeat }, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp)); Text(t(a.label), style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                if (m.text != "…") Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { tts?.speak(m.text, TextToSpeech.QUEUE_FLUSH, null, "ans$i") }, Modifier.size(32.dp)) { Icon(Icons.AutoMirrored.Filled.VolumeUp, t("Read aloud"), Modifier.size(18.dp)) }
                                    IconButton(onClick = { clip.setText(AnnotatedString(m.text)) }, Modifier.size(32.dp)) { Icon(Icons.Default.ContentCopy, t("Copy"), Modifier.size(16.dp)) }
                                    Spacer(Modifier.width(4.dp))
                                    Text(m.source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val chips = buildList {
                    AssistantBrain.lastPair?.let { add(tr("Tomorrow?")); add(tr("Check vacant seats")) }
                    if (r != null) addAll(ChartFacts.QUICK.take(4))
                    if (isEmpty()) { add("Kanpur to Gwalior"); add("Where is 12801?"); add(ChartFacts.QUICK[4]) }
                }
                chips.forEach { q -> SuggestionChip(onClick = { send(q) }, label = { Text(t(q)) }) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text(if (active == "cloud") tr("Chats stay on this phone; questions go to") + " ${cloud.provider}" else tr("Chats and memory stay on this phone"),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text(t("Type or speak your question")) }, maxLines = 3, shape = RoundedCornerShape(24.dp))
                Spacer(Modifier.width(8.dp))
                if (input.isBlank() && !busy) FilledIconButton(onClick = { listen() }, Modifier.size(52.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.inverseSurface)) {
                    Icon(Icons.Default.Mic, t("Speak"), tint = MaterialTheme.colorScheme.inverseOnSurface)
                } else FilledIconButton(onClick = { send(input.trim()) }, enabled = !busy && input.isNotBlank(), modifier = Modifier.size(52.dp)) {
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.AutoMirrored.Filled.Send, t("Send"))
                }
            }
        }
    }

    if (showContext) AlertDialog(
        onDismissRequest = { showContext = false },
        title = { Text(t("What the AI knows")) },
        text = { Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) { Text(AssistantBrain.context(ctx, r), style = MaterialTheme.typography.bodySmall) } },
        dismissButton = { TextButton(onClick = { AiMemory.clear(ctx); msgs.clear(); showContext = false }) { Text(t("Forget searches")) } },
        confirmButton = { TextButton(onClick = { showContext = false }) { Text(t("Close")) } },
    )
    if (settings) AiSettingsSheet(
        engine, installed, dl, cloud,
        onEngine = { engine = it; setEngine(ctx, it) },
        onCloud = { cloud = it; CloudLlm.save(ctx, it) },
        onDownload = { confirmDl = true },
        onDelete = { LocalLlm.delete(ctx); installed = false },
        onCancelDl = { LocalLlm.cancelDownload(ctx) },
        onDismiss = { settings = false },
    )
    if (confirmDl) AlertDialog(
        onDismissRequest = { confirmDl = false },
        icon = { Icon(Icons.Default.Download, null) },
        title = { Text(t("Download AI model?")) },
        text = { Text(t("About 550 MB from Hugging Face (Qwen2.5-0.5B-Instruct, Apache 2.0). Use Wi-Fi if you can. It is stored only on this phone and you can delete it any time.")) },
        dismissButton = { TextButton(onClick = { confirmDl = false }) { Text(t("Cancel")) } },
        confirmButton = { TextButton(onClick = { confirmDl = false; LocalLlm.startDownload(ctx) }) { Text(t("Download")) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WelcomeCard(r: ChartResult?, onAsk: (String) -> Unit) {
    SectionCard {
        Text(t("Hi! I can look up real railway data for you."), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(t("AI_INTRO"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOfNotNull("Kanpur to Gwalior tomorrow", "Where is 12801?", r?.let { ChartFacts.QUICK[0] }, ChartFacts.QUICK[4]).forEach { q ->
                AssistChip(onClick = { onAsk(q) }, label = { Text(t(q)) }, leadingIcon = { Icon(Icons.Default.Bolt, null, Modifier.size(16.dp), tint = PartTint) })
            }
        }
    }
}

@Composable
private fun TimetableCard(c: AiCard.Timetable, onTrain: (String) -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AltRoute, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(t("TIMETABLE"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(c.date.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)), style = MaterialTheme.typography.labelMedium)
            }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${c.from} → ${c.to} · ${c.rows.size} ${t("trains")}", fontWeight = FontWeight.Bold)
                c.rows.sortedBy { if (it.runs == false) 1 else 0 }.forEach { row ->
                    val off = row.runs == false
                    Row(Modifier.fillMaxWidth().clickable(enabled = !off) { onTrain(row.no) }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${row.no} ${row.name}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (off) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface)
                            Text(
                                if (off) "${t("Not on this day")} · ${t("Runs")} ${row.runsText}" else (row.chart ?: row.runsText),
                                style = MaterialTheme.typography.labelSmall,
                                color = when { off -> BookedTint; row.chart?.startsWith("Chart ready") == true -> FreeTint; row.chart?.startsWith("Chart expected") == true -> PartTint; else -> MaterialTheme.colorScheme.onSurfaceVariant },
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text("${row.dep} → ${row.arr}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = if (off) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveMiniCard(c: AiCard.Live, onOpen: () -> Unit) {
    Surface(onClick = onOpen, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CodeBadge(c.no); Spacer(Modifier.width(8.dp))
                Text(c.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                val d = c.delay
                if (d != null) Pill(if (d <= 0) t("On time") else "+$d ${t("min")}", if (d <= 5) FreeTint else if (d <= 30) PartTint else BookedTint)
            }
            Text(c.headline, style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(progress = { c.progress }, modifier = Modifier.fillMaxWidth())
            if (c.next != null) Text("${t("Next")}: ${c.next}" + (c.eta?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelMedium)
            c.reportAge?.let { Text("${t("NTES report")} $it ${t("min old")}", style = MaterialTheme.typography.labelSmall, color = if (it >= 10) PartTint else MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
