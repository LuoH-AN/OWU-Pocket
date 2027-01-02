package com.newoether.agora.ui.settings

import android.app.DatePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.*
import com.newoether.agora.viewmodel.ChatViewModel
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

@Composable
internal fun OwuUsageControls(viewModel: ChatViewModel, start: LocalDate, end: LocalDate,
    custom: Boolean, busy: Boolean, raw: JsonObject?, onStart: (LocalDate) -> Unit, onEnd: (LocalDate) -> Unit,
    onReset: () -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val savedMessage = stringResource(R.string.owu_export_saved)
    fun export(uri: android.net.Uri?, stats: Boolean, snapshot: JsonObject?, client: OwuApi?) {
        if (uri == null) return
        exporting = true
        scope.launch {
            try {
                checkNotNull(client) { "请先连接 OpenWebUI" }
                check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri)).use { output ->
                        if (stats) client.exportStats(output) else output.write(checkNotNull(snapshot).toString().toByteArray(Charsets.UTF_8))
                    }
                }
                check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                viewModel.emitSnackbar(savedMessage)
            }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                withContext(Dispatchers.IO) { runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri) } }
                onError(failure.message ?: "导出失败")
            }
            finally { exporting = false }
        }
    }
    var snapshot by remember { mutableStateOf<JsonObject?>(null) }
    var exportClient by remember { mutableStateOf<OwuApi?>(null) }
    val summary = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { export(it, false, snapshot, exportClient) }
    val stats = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-ndjson")) { export(it, true, null, exportClient) }
    fun pick(initial: LocalDate, change: (LocalDate) -> Unit) {
        DatePickerDialog(context, { _, year, month, day -> change(LocalDate.of(year, month + 1, day)) }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        TextButton(onClick = { pick(start, onStart) }, modifier = Modifier.weight(1f)) { Text(start.toString()) }
        TextButton(onClick = { pick(end, onEnd) }, modifier = Modifier.weight(1f)) { Text(end.toString()) }
        Box {
            IconButton(enabled = !busy && !exporting, onClick = { menu = true }) { Icon(Icons.Rounded.Download, stringResource(R.string.owu_usage_export)) }
            AgoraDropdownMenu(menu, { menu = false }) {
                AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_usage_export_range)) }, enabled = raw != null, onClick = {
                    menu = false; snapshot = raw; exportClient = viewModel.openWebUi.api
                    summary.launch("OpenWebUI-usage-$start-$end.json")
                })
                AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_usage_export_stats_all)) }, onClick = {
                    menu = false; exportClient = viewModel.openWebUi.api; stats.launch("OpenWebUI-chat-stats.ndjson")
                })
                if (custom) AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_usage_reset_range)) }, onClick = { menu = false; onReset() })
            }
        }
    }
    if (exporting) LinearProgressIndicator(Modifier.fillMaxWidth())
}
