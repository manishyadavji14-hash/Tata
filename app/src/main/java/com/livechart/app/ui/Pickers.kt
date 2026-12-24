package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.livechart.app.data.NtesStation
import com.livechart.app.data.NtesTrain
import com.livechart.app.data.RecentSearch
import kotlinx.coroutines.delay

/** Tinted code badge like "MZP" or "12801" (lavender, or the given colour). */
@Composable
fun CodeBadge(text: String, minWidth: Int = 56, color: Color? = null) {
    val dark = isDarkUi()
    val fg = color ?: if (dark) MaterialTheme.colorScheme.onPrimaryContainer else Color(0xFF34409A)
    val bg = color?.let { soft(it, 0.14f) } ?: if (dark) MaterialTheme.colorScheme.primaryContainer else Color(0xFFE8EAFF)
    Box(
        Modifier
            .widthIn(min = minWidth.dp)
            .background(bg, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SearchDialogFrame(
    placeholder: String,
    query: String,
    onQuery: (String) -> Unit,
    onDismiss: () -> Unit,
    numeric: Boolean,
    content: @Composable () -> Unit,
) {
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column {
                Surface(color = MaterialTheme.colorScheme.primary) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back"), tint = MaterialTheme.colorScheme.onPrimary) }
                        OutlinedTextField(
                            value = query,
                            onValueChange = onQuery,
                            placeholder = { Text(placeholder) },
                            singleLine = true,
                            shape = RoundedCornerShape(28.dp),
                            trailingIcon = {
                                if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Default.Close, t("Clear"), tint = Color.DarkGray) }
                            },
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = Color.White,
                                unfocusedContainerColor = Color.White,
                                focusedTextColor = Color.Black,
                                unfocusedTextColor = Color.Black,
                            ),
                            modifier = Modifier.weight(1f).focusRequester(focus),
                        )
                    }
                }
                content()
            }
        }
    }
    LaunchedEffect(Unit) { safely { focus.requestFocus() } }
}

@Composable
fun TrainSearchDialog(
    recent: List<RecentSearch>,
    catalog: List<com.livechart.app.data.TrainListItem>,
    onPick: (NtesTrain) -> Unit,
    onDismiss: () -> Unit,
    initial: String = "",
) {
    var query by remember { mutableStateOf(initial) }
    var remote by remember { mutableStateOf<List<NtesTrain>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        val q = query.trim()
        remote = emptyList()
        if (q.length < 3) return@LaunchedEffect
        delay(400)
        loading = true
        // NTES adds source/destination names; failures are fine because the local list already shows results.
        remote = safely { Ntes.client.findTrains(q) }.getOrDefault(emptyList())
        loading = false
    }
    val q = query.trim()
    val local = remember(q, catalog) {
        if (q.isEmpty()) emptyList() else {
            val digits = q.all { it.isDigit() }
            catalog.asSequence()
                .filter { if (digits) it.number.startsWith(q) else it.name.contains(q, ignoreCase = true) }
                .take(30)
                .map { NtesTrain(it.number, it.name, "", "", "", "", "", "") }
                .toList()
        }
    }
    // NTES rows first (they have route names), then local rows not already listed.
    val results = (remote + local.filter { l -> remote.none { it.number == l.number } }).take(40)
    SearchDialogFrame(t("Train No. / Train Name"), query, { query = it }, onDismiss, numeric = false) {
        if (loading) Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) }
        LazyColumn {
            if (q.length == 5 && q.all { it.isDigit() } && results.none { it.number == q }) {
                item {
                    Row(Modifier.fillMaxWidth().clickable { onPick(NtesTrain(q, q, "", "", "", "", "", "")) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CodeBadge(q)
                        Spacer(Modifier.size(10.dp))
                        Text(t("Open this train number"), fontWeight = FontWeight.SemiBold)
                    }
                    HorizontalDivider()
                }
            }
            if (q.isEmpty()) {
                items(recent.filter { it.kind == "train" }) { r ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(NtesTrain(r.a, r.title, "", "", "", "", "", "")) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.outline)
                        Spacer(Modifier.size(10.dp))
                        CodeBadge(r.a)
                        Spacer(Modifier.size(10.dp))
                        Column {
                            Text(r.title)
                            if (r.subtitle.isNotEmpty()) Text(r.subtitle, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    HorizontalDivider()
                }
            }
            items(results, key = { it.number }) { tr ->
                Column(Modifier.fillMaxWidth().clickable { onPick(tr) }.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CodeBadge(tr.number)
                        Spacer(Modifier.size(10.dp))
                        Text(if (LocalHindi.current && tr.nameHi.length > 2) tr.nameHi else tr.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    if (tr.srcName.isNotEmpty()) Text("${tr.srcName} - ${tr.dstName}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                }
                HorizontalDivider()
            }
            if (q.length >= 3 && !loading && results.isEmpty()) {
                item { Text(t("No trains found"), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
fun StationSearchDialog(recent: List<NtesStation>, onPick: (NtesStation) -> Unit, onDismiss: () -> Unit, initial: String = "") {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var query by remember { mutableStateOf(initial) }
    var local by remember { mutableStateOf<List<com.livechart.app.data.StationDb.Info>>(emptyList()) }
    var remote by remember { mutableStateOf<List<NtesStation>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        val q = query.trim()
        remote = emptyList()
        loading = false
        if (q.isEmpty()) { local = emptyList(); return@LaunchedEffect }
        // The offline list answers at once, for codes ("CNB") and names ("kanpur") alike, even without internet.
        local = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.livechart.app.data.StationDb.init(ctx)
            if (q.length == 1) listOfNotNull(com.livechart.app.data.StationDb.get(q)) else com.livechart.app.data.StationDb.search(q, 40)
        }
        if (q.length < 3) return@LaunchedEffect
        // NTES can add stations that are newer than the offline list.
        delay(600)
        loading = true
        try {
            remote = safely { Ntes.client.findStations(q) }.getOrDefault(emptyList())
        } finally {
            loading = false
        }
    }
    SearchDialogFrame(t("Station name or code"), query, { query = it }, onDismiss, numeric = false) {
        val q = query.trim().uppercase()
        val found = (local.map { NtesStation(it.code, it.name) } + remote.filter { r -> local.none { it.code.equals(r.code, true) } }).distinctBy { it.code.uppercase() }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn {
            if (q.isEmpty()) {
                item {
                    Text(
                        t("Type a station code like CNB or a name like Kanpur"),
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (recent.isNotEmpty()) item {
                    Text(t("Recent stations"), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                items(recent.distinctBy { it.code }, key = { "r-" + it.code }) { s -> StationResultRow(s, recentIcon = true) { onPick(s) } }
            } else {
                // Typed text that is not a known code can still be used as one.
                if (q.length in 2..5 && q.all { it.isLetter() } && found.none { it.code.equals(q, true) }) item {
                    Row(Modifier.fillMaxWidth().clickable { onPick(NtesStation(q, q)) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CodeBadge(q, 64)
                        Spacer(Modifier.size(14.dp))
                        Text(t("Use this station code"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider()
                }
                items(found, key = { it.code.uppercase() }) { s -> StationResultRow(s, recentIcon = false) { onPick(s) } }
                if (found.isEmpty() && !loading && q.length >= 2) item {
                    Text(t("No stations found"), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun StationResultRow(s: NtesStation, recentIcon: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (recentIcon) {
            Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(10.dp))
        }
        CodeBadge(s.code, 64)
        Spacer(Modifier.size(14.dp))
        Text(
            (com.livechart.app.data.StationDb.name(s.code) ?: s.name).toTitleCase(),
            style = MaterialTheme.typography.bodyLarge, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
    }
    HorizontalDivider()
}
