package com.livechart.app.ui

import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.livechart.app.data.AiMemory
import com.livechart.app.data.CloudLlm
import com.livechart.app.data.LocalLlm
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class ChatMsg(val fromUser: Boolean, val text: String, val source: String = "", val actions: List<AiAction> = emptyList())

/** "quick" = app answers only, "offline" = on-phone model, "cloud" = user's API key. */
private fun engineOf(ctx: android.content.Context) = ctx.getSharedPreferences("ai", 0).getString("engine", "auto") ?: "auto"
private fun setEngine(ctx: android.content.Context, e: String) = ctx.getSharedPreferences("ai", 0).edit().putString("engine", e).apply()

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AssistantScreen(nav: MainViewModel, chart: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val r = chart.result
    val msgs = remember { mutableStateListOf<ChatMsg>() }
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

    LaunchedEffect(Unit) { while (true) { dl = LocalLlm.progress(ctx); installed = LocalLlm.installed(ctx); delay(1000) } }
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) list.animateScrollToItem(msgs.lastIndex) }

    // Which model answers free questions.
    val active = when (engine) {
        "cloud" -> if (cloud.ready) "cloud" else "quick"
        "offline" -> if (installed) "offline" else "quick"
        "quick" -> "quick"
        else -> if (cloud.ready) "cloud" else if (installed) "offline" else "quick"
    }
    val engineLabel = when (active) { "cloud" -> "${cloud.provider} · ${cloud.model}"; "offline" -> "Offline Qwen2.5 0.5B"; else -> "App answers only" }

    fun runAction(a: AiAction) {
        when (a) {
            is AiAction.SeatsAll -> nav.open(Route.SeatsAll(a.from, a.fromName, a.to, a.toName, autoCheck = true))
            is AiAction.Live -> nav.open(Route.Live(a.trainNo))
            is AiAction.Seats -> { chart.prefill(a.trainNo, null, null, null, null, autoSearch = false); nav.goTab(Tab.Seats) }
        }
    }

    val tr: (String) -> String = { x -> Lang.t(hi, x) }

    fun send(text: String) {
        if (text.isBlank() || busy) return
        msgs += ChatMsg(true, text)
        input = ""
        busy = true
        msgs += ChatMsg(false, "…", tr("Thinking"))
        val at = msgs.lastIndex
        scope.launch {
            try {
                // 1) Requests the app can answer with real data.
                val direct = AssistantBrain.handle(ctx, text, r)
                // Exact app answers are shown as-is; only a cloud model is allowed to reword them.
                if (direct != null && (active != "cloud" || direct.actions.isNotEmpty())) {
                    msgs[at] = ChatMsg(false, direct.text, tr(direct.source), direct.actions); return@launch
                }
                // 2) Free questions go to the chosen model with the app's facts.
                if (active == "quick") {
                    msgs[at] = ChatMsg(false, tr("AI_HELP"), tr("Livechart")); return@launch
                }
                val system = "You are the assistant inside Livechart, an Indian Railways vacant-berth app. " +
                    "Answer in 2-6 short sentences" + (if (hi) " in simple Hindi" else " in simple English") + ". " +
                    "Use ONLY the facts below about the app and the user's searches. Quote train numbers, coaches and berth numbers exactly. " +
                    "If the facts do not contain the answer, say what the user should search in the app. Never invent seats or trains. Never promise a seat; the TTE allots berths.\n\n" +
                    AssistantBrain.context(ctx, r)
                val hint = direct?.let { "\n(App's own answer to use: ${it.text})" } ?: ""
                val ans = if (active == "cloud") CloudLlm.ask(cloud, system, text + hint)
                else LocalLlm.ask(ctx, system, text + hint) { part -> msgs[at] = ChatMsg(false, part.ifEmpty { "…" }, tr("On-device AI")) }
                msgs[at] = ChatMsg(false, ans.ifBlank { direct?.text ?: tr("No answer. Try asking differently.") }, if (active == "cloud") cloud.provider else tr("On-device AI"), direct?.actions.orEmpty())
            } catch (e: Exception) {
                msgs[at] = ChatMsg(false, (e.message ?: "AI failed.") + "\n\n" + tr("Quick answers still work."), tr("Error"))
            } finally {
                busy = false
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
            title = {
                Column {
                    Text(t("Ask Livechart"), fontWeight = FontWeight.Bold)
                    Text(engineLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                }
            },
            actions = {
                IconButton(onClick = { showContext = true }) { Icon(Icons.Default.Info, t("What the AI knows")) }
                IconButton(onClick = { settings = true }) { Icon(Icons.Default.Tune, t("AI settings")) }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            // What the assistant is using
            Box(
                Modifier.fillMaxWidth().padding(12.dp)
                    .background(Brush.horizontalGradient(listOf(Color(0xFF3949AB), Color(0xFF8E24AA))), RoundedCornerShape(16.dp)).padding(14.dp),
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AutoAwesome, null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text(t("Grounded in your searches"), color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    }
                    val known = listOfNotNull(
                        r?.let { "${it.composition.trainNo} ${it.code(it.boardIdx)}→${it.code(it.destIdx)}" } ?: AiMemory.chart(ctx)?.let { t("last chart") },
                        AiMemory.multi(ctx)?.let { t("all-trains search") },
                    )
                    Text(
                        if (known.isEmpty()) t("No searches yet. Ask \"Orai to Bhopal\" or a train number, or search seats first.")
                        else t("Uses") + ": " + known.joinToString(" + ") + ". " + t("Station pairs and train numbers are looked up live."),
                        color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (ChartFacts.QUICK + listOf("Orai to Bhopal", "Where is 12801?")).forEach { q ->
                    AssistChip(onClick = { send(q) }, label = { Text(t(q)) }, leadingIcon = { Icon(Icons.Default.Bolt, null, Modifier.size(16.dp), tint = PartTint) })
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (msgs.isEmpty()) item { Text(t("AI_INTRO"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(msgs.size) { i ->
                    val m = msgs[i]
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start) {
                        Surface(shape = RoundedCornerShape(16.dp), color = if (m.fromUser) Indigo else MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.widthIn(max = 330.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text(m.text, color = if (m.fromUser) Color.White else MaterialTheme.colorScheme.onSurface)
                                if (m.actions.isNotEmpty()) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    m.actions.forEach { a -> Button(onClick = { runAction(a) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text(t(a.label), style = MaterialTheme.typography.labelMedium) } }
                                }
                                if (m.source.isNotEmpty()) Text(m.source, style = MaterialTheme.typography.labelSmall, color = if (m.fromUser) Color.White.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text(t("Ask about seats, coaches, charts…")) }, maxLines = 3, shape = RoundedCornerShape(24.dp))
                Spacer(Modifier.width(8.dp))
                FilledIconButton(onClick = { send(input.trim()) }, enabled = !busy && input.isNotBlank()) {
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.AutoMirrored.Filled.Send, t("Send"))
                }
            }
        }
    }

    if (showContext) AlertDialog(
        onDismissRequest = { showContext = false },
        title = { Text(t("What the AI knows")) },
        text = { Column(Modifier.heightIn(max = 460.dp).verticalScrollCompat()) { Text(AssistantBrain.context(ctx, r), style = MaterialTheme.typography.bodySmall) } },
        dismissButton = { TextButton(onClick = { AiMemory.clear(ctx); showContext = false }) { Text(t("Forget searches")) } },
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

@Composable
private fun Modifier.verticalScrollCompat(): Modifier = this.then(Modifier.verticalScroll(rememberScrollState()))

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AiSettingsSheet(
    engine: String, installed: Boolean, dl: LocalLlm.Dl?, cloud: CloudLlm.Config,
    onEngine: (String) -> Unit, onCloud: (CloudLlm.Config) -> Unit, onDownload: () -> Unit, onDelete: () -> Unit, onCancelDl: () -> Unit, onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    var c by remember { mutableStateOf(cloud) }
    var showKey by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = { onCloud(c); onDismiss() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t("AI settings"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(t("Which AI answers free questions"), style = MaterialTheme.typography.labelLarge)
            listOf(
                "auto" to t("Automatic (API key, else offline model, else app answers)"),
                "cloud" to t("My API key (best answers, needs internet)"),
                "offline" to t("Offline model on this phone"),
                "quick" to t("App answers only (no AI)"),
            ).forEach { (k, l) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = engine == k, onClick = { onEngine(k) }); Text(l)
                }
            }
            HorizontalDivider()
            Text(t("API key"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(t("Your question and your search results are sent to the provider you choose. The key is stored encrypted on this phone."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CloudLlm.PROVIDERS.forEach { p ->
                    FilterChip(selected = c.provider == p.name, onClick = {
                        c = if (p.name == "Custom") c.copy(provider = p.name) else c.copy(provider = p.name, baseUrl = p.baseUrl, model = p.model)
                    }, label = { Text(p.name) })
                }
            }
            OutlinedTextField(c.key, { c = c.copy(key = it.trim()) }, Modifier.fillMaxWidth(), label = { Text(t("API key")) }, singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = { IconButton(onClick = { showKey = !showKey }) { Icon(if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility, null) } })
            OutlinedTextField(c.model, { c = c.copy(model = it) }, Modifier.fillMaxWidth(), label = { Text(t("Model")) }, singleLine = true)
            OutlinedTextField(c.baseUrl, { c = c.copy(baseUrl = it) }, Modifier.fillMaxWidth(), label = { Text(t("API address (OpenAI-compatible)")) }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CloudLlm.PROVIDERS.firstOrNull { it.name == c.provider }?.keyUrl?.takeIf { it.isNotEmpty() }?.let { url ->
                    OutlinedButton(onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }) { Text(t("Get a key")) }
                }
                Button(onClick = { onCloud(c); onEngine("cloud") }, enabled = c.ready) { Text(t("Save and use")) }
                if (c.key.isNotEmpty()) TextButton(onClick = { c = c.copy(key = ""); CloudLlm.clearKey(ctx) }) { Text(t("Remove key"), color = BookedTint) }
            }
            HorizontalDivider()
            Text(t("Offline model"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            when {
                installed -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Qwen2.5 0.5B installed (about 550 MB)"), Modifier.weight(1f)); TextButton(onClick = onDelete) { Text(t("Delete"), color = BookedTint) }
                }
                dl != null && dl.status in listOf(DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PENDING, DownloadManager.STATUS_PAUSED) -> Column {
                    Text("${t("Downloading")} ${dl.done / 1_000_000} / ${dl.total / 1_000_000} MB")
                    LinearProgressIndicator(progress = { (dl.done.toFloat() / dl.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                    TextButton(onClick = onCancelDl) { Text(t("Cancel")) }
                }
                else -> Button(onClick = onDownload) { Icon(Icons.Default.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Download AI model")) }
            }
            Text(t("The offline model is small, so it is used only to explain your results in words; seat numbers and trains always come from the app."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
