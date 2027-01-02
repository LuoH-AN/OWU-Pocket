package com.newoether.agora.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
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
    var exportClient by remember { mutableStateOf<OwuApi?>(null) }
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
                    check(exportClient != null && exportClient === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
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
            OwuSheetHeader(key.ifBlank { stringResource(if (tool) R.string.owu_usage_tools else R.string.usage_by_model) }, onDismiss) {
                IconButton(enabled = !busy && !exporting && (key.isEmpty() || details != null), onClick = { exportClient = viewModel.openWebUi.api; export.launch("OpenWebUI-usage-details.json") }) { Icon(Icons.Rounded.Download, stringResource(R.string.owu_usage_export)) }
            }
        }, content = {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item {
                    SettingsGroupColumn {
                        val rows = raw.array(if (tool) "top_tools" else "top_models").mapNotNull { it as? JsonObject }
                        val aggregates = rows.filter { key.isEmpty() || it.string(if (tool) "name" else "model_id") == key }
                        if (aggregates.isNotEmpty()) OwuFormSection(stringResource(R.string.owu_ui_summary)) {
                            aggregates.forEach { row ->
                                if (key.isEmpty()) Text(row.string(if (tool) "name" else "model_id"), style = MaterialTheme.typography.titleSmall)
                                fun number(field: String) = (row[field] as? JsonPrimitive)?.content ?: "0"
                                Text(if (tool) stringResource(R.string.owu_usage_calls_detail, number("count")) else stringResource(R.string.owu_usage_model_detail, number("messages"), number("input_tokens"), number("output_tokens")), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (busy || exporting) LinearProgressIndicator(Modifier.fillMaxWidth())
                        error?.let { message -> OwuStatusCard(message, true) { attempt++ } }
                        details?.let { loaded ->
                            Text(stringResource(R.string.owu_usage_detail_count, loaded.rows.size, loaded.total), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (loaded.rows.isEmpty()) OwuStatusCard(stringResource(R.string.owu_ui_no_messages))
                        }
                    }
                }
                items(details?.rows.orEmpty(), key = { it.chatId + ":" + it.messageId }) { row ->
                    var expanded by remember(row.chatId, row.messageId) { mutableStateOf(false) }
                    val zone = runCatching { java.time.ZoneId.of(account?.timezone ?: "UTC") }.getOrDefault(java.time.ZoneOffset.UTC)
                    val date = java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.MEDIUM, java.time.format.FormatStyle.SHORT).format(java.time.Instant.ofEpochSecond(row.timestamp).atZone(zone))
                    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(row.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(row.model, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { clipboard.setText(AnnotatedString("${row.title}\nChat: ${row.chatId}\nMessage: ${row.messageId}\n${row.text}\n${row.calls.joinToString()}")) }) { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.copy)) }
                            }
                            if (tool && row.calls.isNotEmpty()) Text(row.calls.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(row.text, maxLines = if (expanded) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            if (row.text.length > 160) TextButton(onClick = { expanded = !expanded }) { Text(stringResource(if (expanded) R.string.owu_ui_collapse else R.string.owu_ui_expand)) }
                        }
                    }
                }
                if (details?.rows?.isNotEmpty() == true) item { Text(stringResource(R.string.owu_usage_history_notice), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        })
}
