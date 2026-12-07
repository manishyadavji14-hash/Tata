package com.livechart.app.ui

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
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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

/** Blue code badge like "MZP" or "12801". */
@Composable
fun CodeBadge(text: String, minWidth: Int = 56) {
    Box(
        Modifier
            .widthIn(min = minWidth.dp)
            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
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
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
fun TrainSearchDialog(recent: List<RecentSearch>, onPick: (NtesTrain) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<NtesTrain>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 3) {
            results = emptyList(); error = null; return@LaunchedEffect
        }
        delay(400)
        loading = true
        try {
            results = Ntes.client.findTrains(q)
            error = if (results.isEmpty()) "No trains found" else null
        } catch (e: Exception) {
            error = e.message
        } finally {
            loading = false
        }
    }
    SearchDialogFrame(t("Train No. / Train Name"), query, { query = it }, onDismiss, numeric = false) {
        if (loading) Row(Modifier.padding(16.dp)) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
        error?.let { Text(t(it), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        LazyColumn {
            if (query.trim().length < 3) {
                items(recent.filter { it.kind == "train" }) { r ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(NtesTrain(r.a, r.title, "", "", "", "", "", "")) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.outline)
                        Spacer(Modifier.size(10.dp))
                        CodeBadge(r.a)
                        Spacer(Modifier.size(10.dp))
                        Text(r.title)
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
        }
    }
}

@Composable
fun StationSearchDialog(recent: List<NtesStation>, onPick: (NtesStation) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<NtesStation>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            results = emptyList(); error = null; return@LaunchedEffect
        }
        delay(400)
        loading = true
        try {
            results = Ntes.client.findStations(q)
            error = null
        } catch (e: Exception) {
            error = e.message
        } finally {
            loading = false
        }
    }
    SearchDialogFrame(t("Station name"), query, { query = it }, onDismiss, numeric = false) {
        if (loading) Row(Modifier.padding(16.dp)) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
        error?.let { Text(t(it), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        val q = query.trim().uppercase()
        val list = if (q.length < 2) recent else results
        LazyColumn {
            // Always allow using the typed text as a station code.
            if (q.length in 2..5 && list.none { it.code == q }) {
                item {
                    Row(Modifier.fillMaxWidth().clickable { onPick(NtesStation(q, q)) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CodeBadge(q, 64)
                        Spacer(Modifier.size(14.dp))
                        Text(t("Use this station code"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider()
                }
            }
            items(list, key = { it.code }) { s ->
                Row(Modifier.fillMaxWidth().clickable { onPick(s) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CodeBadge(s.code, 64)
                    Spacer(Modifier.size(14.dp))
                    Text(s.name.split(" ").joinToString(" ") { w -> w.lowercase().replaceFirstChar { it.uppercase() } })
                }
                HorizontalDivider()
            }
        }
    }
}
