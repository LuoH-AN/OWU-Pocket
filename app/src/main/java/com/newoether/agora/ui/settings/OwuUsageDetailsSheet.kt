package com.newoether.agora.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

@Suppress("DEPRECATION")
@Composable
internal fun OwuUsageDetailsSheet(viewModel: ChatViewModel, key: String, tool: Boolean, raw: JsonObject,
    onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val account by viewModel.openWebUi.account.collectAsState()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var details by remember(key, tool, raw, account) { mutableStateOf<OwuUsageDetailResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val savedMessage = stringResource(R.string.owu_export_saved)
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val result = details
            exporting = true
            scope.launch {
                try {
                    val document = jsonObject("period" to raw.obj("period"), "selection" to key.j(), "tool" to JsonPrimitive(tool),
                        "aggregate" to raw.array(if (tool) "top_tools" else "top_models"),
                        "history" to (result?.let { wireJson.encodeToJsonElement(OwuUsageDetailResult.serializer(), it) } ?: JsonNull),
                        "history_is_billing_ledger" to JsonPrimitive(false))
                    withContext(Dispatchers.IO) { checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(document.toString().toByteArray(Charsets.UTF_8)) } }
                    viewModel.emitSnackbar(savedMessage)
                }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { error = failure.message }
                finally { exporting = false }
            }
        }
    }
    LaunchedEffect(key, tool, raw, account, attempt) {
        if (key.isEmpty()) return@LaunchedEffect
        busy = true; error = null
        try {
            val client = checkNotNull(viewModel.openWebUi.api) { "请先连接 OpenWebUI" }
            val period = raw.obj("period")
            val loaded = client.usageDetails(context.cacheDir, key, tool,
                period["start_date"]!!.jsonPrimitive.long, period["end_date"]!!.jsonPrimitive.long, checkNotNull(account).id)
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
            details = loaded
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
        finally { busy = false }
    }
    SmoothBottomSheet(state = rememberSmoothBottomSheetState(SmoothBottomSheetValue.Expanded), onDismissRequest = onDismiss,
        contentAtTop = { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 }, header = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
                Text(key.ifBlank { stringResource(if (tool) R.string.owu_usage_tools else R.string.usage_by_model) },
                    Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(enabled = !busy && !exporting && (key.isEmpty() || details != null), onClick = { export.launch("OpenWebUI-usage-details.json") }) {
                    Icon(Icons.Rounded.Download, stringResource(R.string.owu_usage_export))
                }
            }
        }, content = {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = smoothSheetBottomPadding())) {
                item {
                    val rows = raw.array(if (tool) "top_tools" else "top_models").mapNotNull { it as? JsonObject }
                    rows.filter { key.isEmpty() || it.string(if (tool) "name" else "model_id") == key }.forEach { row ->
                        Text(row.string(if (tool) "name" else "model_id"), style = MaterialTheme.typography.titleMedium)
                        Text(if (tool) stringResource(R.string.owu_usage_calls_detail, row["count"].toString()) else
                            stringResource(R.string.owu_usage_model_detail, row["messages"].toString(), row["input_tokens"].toString(), row["output_tokens"].toString()), Modifier.padding(vertical = 8.dp))
                    }
                    Text(stringResource(R.string.owu_usage_history_notice), style = MaterialTheme.typography.bodySmall)
                    if (busy || exporting) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    error?.let { message ->
                        Text(message, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
                    }
                    details?.let { Text(stringResource(R.string.owu_usage_detail_count, it.rows.size, it.total), Modifier.padding(vertical = 12.dp)) }
                }
                items(details?.rows.orEmpty()) { row ->
                    Row {
                        Column(Modifier.weight(1f)) {
                            Text(row.title, style = MaterialTheme.typography.titleSmall)
                            Text("${row.model} · ${java.time.Instant.ofEpochSecond(row.timestamp)}", style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { clipboard.setText(AnnotatedString("${row.title}\nChat: ${row.chatId}\nMessage: ${row.messageId}\n${row.text}\n${row.calls.joinToString()}")) }) {
                            Icon(Icons.Rounded.ContentCopy, stringResource(R.string.copy))
                        }
                    }
                    Text("${row.chatId} / ${row.messageId}", style = MaterialTheme.typography.labelSmall)
                    if (tool) Text(row.calls.joinToString(), style = MaterialTheme.typography.bodySmall)
                    Text(row.text, Modifier.padding(vertical = 8.dp))
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                }
            }
        })
}
