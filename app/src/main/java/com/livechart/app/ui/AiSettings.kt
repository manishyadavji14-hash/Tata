package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.livechart.app.data.CloudLlm
import com.livechart.app.data.LocalLlm

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AiSettingsSheet(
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
                    OutlinedButton(onClick = { safely { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }) { Text(t("Get a key")) }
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
