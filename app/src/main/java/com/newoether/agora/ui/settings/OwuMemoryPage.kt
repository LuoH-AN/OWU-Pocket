package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.OwuMemory
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun OwuMemoryPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val records by viewModel.openWebUi.memories.collectAsState()
    val error by viewModel.openWebUi.memoryError.collectAsState()
    val folders by viewModel.openWebUi.folders.collectAsState()
    var folderId by remember { mutableStateOf<String?>(null) }
    var scopeMenu by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<OwuMemory?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<OwuMemory?>(null) }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val coroutine = rememberCoroutineScope()
    LaunchedEffect(folderId) { runCatching { viewModel.openWebUi.refreshMemories(folderId) } }
    if (creating || editor != null) OwuMemoryEditor(editor, folderId, viewModel) { creating = false; editor = null }
    deleting?.let { memory ->
        var busy by remember { mutableStateOf(false) }
        var failure by remember { mutableStateOf<String?>(null) }
        AlertDialog(onDismissRequest = { if (!busy) deleting = null }, title = { Text(stringResource(R.string.delete)) },
            text = { Text(failure ?: memory.content.take(200)) },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                busy = true
                coroutine.launch {
                    try { viewModel.openWebUi.deleteMemory(memory); deleting = null }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (e: Exception) { failure = e.message }
                    finally { busy = false }
                }
            }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }, enabled = !busy) { Text(stringResource(R.string.cancel)) } })
    }
    CollapsingSettingsLazyScaffold(title = stringResource(R.string.settings_memory), onBack = onBack) {
        item {
            Box {
                TextButton(onClick = { scopeMenu = true }) {
                    Text(folderId?.let { folders.path(it) } ?: stringResource(R.string.owu_account_memories))
                }
                DropdownMenu(scopeMenu, onDismissRequest = { scopeMenu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.owu_account_memories)) }, onClick = { folderId = null; scopeMenu = false })
                    folders.tree().forEach { (folder, _) ->
                        DropdownMenuItem(text = { Text(folders.path(folder.id)) }, onClick = { folderId = folder.id; scopeMenu = false })
                    }
                }
            }
            Row {
                TextButton(onClick = { creating = true }) { Text(stringResource(R.string.owu_new_memory)) }
                TextButton(onClick = { coroutine.launch { runCatching { viewModel.openWebUi.refreshMemories(folderId) } } }) { Text(stringResource(R.string.owu_refresh)) }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
        }
        for (type in listOf("user", "context")) {
            val typed = records.filter { it.type == type }
            if (typed.isEmpty()) continue
            item(key = "type:$type") {
                Text(stringResource(if (type == "user") R.string.owu_memory_type_user else R.string.owu_memory_type_context),
                    Modifier.padding(16.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            for ((path, entries) in typed.groupBy { it.path }.toSortedMap()) {
                val key = "$type:$path"
                item(key = "path:$key") {
                    val open = expanded[key] ?: true
                    Text("${if (open) "▾" else "▸"} ${path.ifBlank { stringResource(R.string.owu_ungrouped) }} (${entries.size})",
                        Modifier.fillMaxWidth().clickable { expanded[key] = !open }.padding(horizontal = 16.dp, vertical = 12.dp), fontWeight = FontWeight.Medium)
                }
                if (expanded[key] != false) entries.forEach { memory ->
                    item(key = "memory:${memory.id}") {
                        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable { editor = memory }) {
                            Text(memory.content, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                            Row {
                                TextButton(onClick = { editor = memory }) { Text(stringResource(R.string.provider_edit)) }
                                TextButton(onClick = { deleting = memory }) { Text(stringResource(R.string.delete)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OwuMemoryEditor(original: OwuMemory?, folderId: String?, viewModel: ChatViewModel, dismiss: () -> Unit) {
    var content by remember(original) { mutableStateOf(original?.content.orEmpty()) }
    var path by remember(original) { mutableStateOf(original?.path.orEmpty()) }
    var type by remember(original) { mutableStateOf(original?.type ?: "context") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) dismiss() }, title = { Text(stringResource(R.string.settings_memory)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row {
                RadioButton(type == "user", { type = "user" }, enabled = !busy)
                Text(stringResource(R.string.owu_memory_type_user), Modifier.padding(top = 12.dp))
                RadioButton(type == "context", { type = "context" }, enabled = !busy)
                Text(stringResource(R.string.owu_memory_type_context), Modifier.padding(top = 12.dp))
            }
            OutlinedTextField(path, { path = it }, singleLine = true, enabled = !busy, label = { Text(stringResource(R.string.owu_memory_path)) })
            OutlinedTextField(content, { content = it }, enabled = !busy, minLines = 3, maxLines = 8, label = { Text(stringResource(R.string.owu_memory_content)) })
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { TextButton(enabled = !busy && content.isNotBlank(), onClick = {
            busy = true
            scope.launch {
                try { viewModel.openWebUi.saveMemory(original, content, type, path, folderId); dismiss() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { error = failure.message }
                finally { busy = false }
            }
        }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(dismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } })
}
