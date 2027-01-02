package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.ui.components.*

@Composable
internal fun OwuSheetHeader(title: String, close: () -> Unit, closeEnabled: Boolean = true, action: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        action()
        IconButton(enabled = closeEnabled, onClick = close) { Icon(Icons.Rounded.Close, stringResource(R.string.owu_close)) }
    }
}

@Composable
internal fun OwuSaveStatus(viewModel: com.newoether.agora.viewmodel.ChatViewModel, channel: String) {
    val pending by viewModel.openWebUi.autosave.pending.collectAsState()
    val errors by viewModel.openWebUi.autosave.errors.collectAsState()
    val key = viewModel.openWebUi.autosave.key(null, channel)
    if (key in pending) LinearProgressIndicator(Modifier.fillMaxWidth())
    errors[key]?.let { OwuStatusCard(it, true) }
}

@Composable
internal fun OwuFormSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title.isNotBlank()) SettingsGroupLabel(title)
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
        }
    }
}

@Composable
internal fun OwuValueRow(title: String, value: String, enabled: Boolean = true, onClick: () -> Unit) {
    SettingsItem(headlineContent = { Text(title) }, supportingContent = { Text(value, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        trailingContent = { Icon(Icons.Rounded.ChevronRight, null) },
        modifier = Modifier.heightIn(min = 64.dp).clickable(enabled = enabled, onClick = onClick))
}

@Composable
internal fun OwuToggleRow(title: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    SettingsItem(headlineContent = { Text(title) }, trailingContent = { Switch(checked, onChange, enabled = enabled) },
        modifier = Modifier.heightIn(min = 64.dp).clickable(enabled = enabled) { onChange(!checked) })
}

@Composable
internal fun OwuStatusCard(message: String, error: Boolean = false, retry: (() -> Unit)? = null) {
    Surface(shape = RoundedCornerShape(16.dp), color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(message, color = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            retry?.let { TextButton(onClick = it) { Text(stringResource(R.string.retry)) } }
        }
    }
}

@Composable
internal fun OwuChoiceSheet(title: String, choices: List<Pair<String, String>>, selected: Set<String>, multiple: Boolean = false,
    onSelect: (String) -> Unit, dismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    val shown = choices.distinctBy { it.first }.filter { it.second.contains(query, true) || it.first.contains(query, true) }
    SmoothBottomSheet(onDismissRequest = dismiss, contentAtTop = { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 },
        header = { OwuSheetHeader(title, dismiss)
            OutlinedTextField(query, { query = it }, singleLine = true, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                placeholder = { Text(stringResource(R.string.owu_ui_search)) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp))
        }, content = {
            LazyColumn(state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = smoothSheetBottomPadding()), modifier = Modifier.fillMaxWidth()) {
                if (shown.isEmpty()) item { OwuStatusCard(stringResource(R.string.owu_ui_no_results)) }
                items(shown, key = { it.first }) { (id, label) ->
                    SettingsItem(headlineContent = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        trailingContent = { if (multiple) Checkbox(id in selected, null) else RadioButton(id in selected, null) },
                        modifier = Modifier.heightIn(min = 64.dp).clickable { onSelect(id); if (!multiple) dismiss() })
                }
            }
        })
}
