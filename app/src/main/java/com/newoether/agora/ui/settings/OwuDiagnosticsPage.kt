package com.newoether.agora.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.OwuDiagnostics
import com.newoether.agora.owu.OwuLogEntry
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun OwuDiagnosticsPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val entries by OwuDiagnostics.entries.collectAsState()
    var errorsOnly by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<OwuLogEntry?>(null) }
    val scope = rememberCoroutineScope()
    val visible = entries.filter { (!errorsOnly || it.kind.contains("ERROR") || it.kind.contains("CONFLICT")) &&
        (query.isBlank() || it.display().contains(query, ignoreCase = true)) }.asReversed()
    fun share(entry: OwuLogEntry?) {
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { OwuDiagnostics.export(context, entry) }
                val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, null))
            } catch (failure: Exception) { viewModel.emitSnackbar(failure.message.orEmpty()) }
        }
    }
    selected?.let { entry ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(entry.kind) },
            text = { SelectionContainer { Text(entry.display(), Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) } },
            confirmButton = { TextButton(onClick = { share(entry) }) { Text(stringResource(R.string.owu_share_report)) } },
            dismissButton = { TextButton(onClick = { selected = null }) { Text(stringResource(R.string.cancel)) } })
    }
    CollapsingSettingsLazyScaffold(title = stringResource(R.string.owu_diagnostics), onBack = onBack) {
        item {
            SettingsGroup(title = stringResource(R.string.owu_diagnostics), items = listOf({
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_errors_only)) },
                    trailingContent = { Switch(errorsOnly, { errorsOnly = it }) })
            }, {
                OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(16.dp),
                    label = { Text(stringResource(R.string.search_title)) })
            }))
            SettingsGroup(title = stringResource(R.string.owu_copy_report), items = listOf({
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_copy_report)) }, leadingContent = { Icon(Icons.Rounded.ContentCopy, null) },
                    modifier = Modifier.clickable {
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                            .setPrimaryClip(ClipData.newPlainText("OpenWebUI diagnostics", OwuDiagnostics.report().takeLast(128 * 1024)))
                    })
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_share_report)) }, leadingContent = { Icon(Icons.Rounded.Share, null) },
                    supportingContent = { Text(stringResource(R.string.owu_full_report)) }, modifier = Modifier.clickable { share(null) })
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_clear_logs)) }, leadingContent = { Icon(Icons.Rounded.Delete, null) },
                    modifier = Modifier.clickable { OwuDiagnostics.clear() })
            }))
        }
        items(visible.size, key = { visible[it].id }) { index ->
            val entry = visible[index]
            SettingsGroupRow(index, visible.size) {
                SettingsItem(headlineContent = { Text(entry.kind) }, leadingContent = { Icon(Icons.Rounded.BugReport, null) },
                    supportingContent = { Text(entry.time + "\n" + entry.summary + if (entry.truncated) "\n[摘要已截断]" else "", maxLines = 4, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.clickable { selected = entry })
            }
        }
    }
}
