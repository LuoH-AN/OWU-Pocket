package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.OwuImportPreview

@Composable
internal fun OwuChatImportDialog(rows: List<OwuImportPreview>, imported: Map<Int, String>, busy: Boolean,
    error: String?, onImport: (Set<Int>) -> Unit, onDismiss: () -> Unit) {
    var selected by remember(rows) { mutableStateOf(rows.indices.filter { rows[it].form != null }.toSet()) }
    val remaining = selected - imported.keys
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.owu_import_preview)) },
        text = { Column {
            Text(stringResource(R.string.owu_import_references_notice), style = MaterialTheme.typography.bodySmall)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text(stringResource(R.string.owu_import_progress, imported.size, rows.size), Modifier.padding(vertical = 8.dp))
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                itemsIndexed(rows) { index, row ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = !busy && row.form != null && index !in imported) {
                        selected = if (index in selected) selected - index else selected + index
                    }.padding(vertical = 6.dp)) {
                        Checkbox(checked = index in selected, enabled = !busy && row.form != null && index !in imported, onCheckedChange = null)
                        Column(Modifier.weight(1f)) {
                            Text(row.title)
                            Text(row.error ?: stringResource(R.string.owu_import_chat_summary, row.messages, row.branches, row.references),
                                style = MaterialTheme.typography.bodySmall, color = if (row.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                            imported[index]?.let { Text(stringResource(R.string.owu_import_chat_done, it), style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        } },
        confirmButton = { TextButton(enabled = !busy && remaining.isNotEmpty(), onClick = { onImport(remaining) }) { Text(stringResource(R.string.owu_import_selected, remaining.size)) } },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.owu_close)) } })
}
