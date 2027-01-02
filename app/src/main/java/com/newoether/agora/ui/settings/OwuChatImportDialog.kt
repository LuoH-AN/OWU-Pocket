package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.OwuImportPreview
import com.newoether.agora.ui.components.*

@Composable
internal fun OwuChatImportDialog(rows: List<OwuImportPreview>, imported: Map<Int, String>, busy: Boolean,
    error: String?, onImport: (Set<Int>) -> Unit, onDismiss: () -> Unit) {
    var selected by remember(rows) { mutableStateOf(rows.indices.filter { rows[it].form != null }.toSet()) }
    val eligible = rows.indices.filter { rows[it].form != null && it !in imported }.toSet()
    val remaining = selected intersect eligible
    val list = rememberLazyListState()
    val close = { if (!busy) onDismiss() }
    SmoothBottomSheet(state = rememberSmoothBottomSheetState(SmoothBottomSheetValue.Expanded), onDismissRequest = close,
        contentAtTop = { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 }, header = {
            OwuSheetHeader(stringResource(R.string.owu_import_preview), close, closeEnabled = !busy)
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.owu_import_progress, imported.size, rows.size), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(enabled = !busy && eligible.isNotEmpty(), onClick = { selected = if (remaining == eligible) emptySet() else eligible }) { Text(stringResource(if (remaining == eligible) R.string.deselect_all else R.string.select_all)) }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        }, content = {
            Column(Modifier.fillMaxSize()) {
                LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp)) {
                    error?.let { message -> item { OwuStatusCard(message, true); Spacer(Modifier.height(16.dp)) } }
                    itemsIndexed(rows) { index, row ->
                        SettingsGroupRow(index, rows.size) { SettingsItem(
                            headlineContent = { Text(row.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(if (index in imported) stringResource(R.string.owu_ui_import_done) else row.error ?: stringResource(R.string.owu_import_chat_summary, row.messages, row.branches, row.references),
                                color = if (row.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) },
                            leadingContent = { if (index in imported) Icon(Icons.Rounded.CheckCircleOutline, null, tint = MaterialTheme.colorScheme.primary) else Checkbox(index in remaining, null, enabled = !busy && index in eligible) },
                            modifier = Modifier.heightIn(min = 72.dp).clickable(enabled = !busy && index in eligible) { selected = if (index in selected) selected - index else selected + index }) }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.owu_import_references_notice), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(enabled = !busy && remaining.isNotEmpty(), onClick = { onImport(remaining) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.owu_ui_import_selected, remaining.size)) }
                }
            }
        })
}
