package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import com.newoether.agora.ui.components.AgoraDropdownMenu
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.OwuMemory
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun OwuMemoryPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val records by viewModel.openWebUi.memories.collectAsState()
    val error by viewModel.openWebUi.memoryError.collectAsState()
    val folders by viewModel.openWebUi.folders.collectAsState()
    var folderId by remember { mutableStateOf<String?>(null) }
    var scopeMenu by remember { mutableStateOf(false) }
    var editor by remember(account?.server, account?.id) { mutableStateOf<OwuMemory?>(null) }
    var creating by remember(account?.server, account?.id) { mutableStateOf(false) }
    var deleting by remember(account?.server, account?.id) { mutableStateOf<OwuMemory?>(null) }
    val expanded = remember(account?.server, account?.id, folderId) { mutableStateMapOf<String, Boolean>() }
    val coroutine = rememberCoroutineScope()
    LaunchedEffect(account?.server, account?.id, folderId) { runCatching { viewModel.openWebUi.refreshMemories(folderId) } }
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
            SettingsGroup(title = stringResource(R.string.settings_memory), items = listOf({
                Box {
                    SettingsItem(headlineContent = { Text(folderId?.let { folders.path(it) } ?: stringResource(R.string.owu_account_memories)) },
                        leadingContent = { Icon(Icons.Rounded.Folder, null) }, modifier = Modifier.clickable { scopeMenu = true })
                    AgoraDropdownMenu(expanded = scopeMenu, onDismissRequest = { scopeMenu = false }) {
                        AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_account_memories)) }, onClick = { folderId = null; scopeMenu = false })
                        folders.tree().forEach { (folder, _) ->
                            AgoraDropdownMenuItem(text = { Text(folders.path(folder.id)) }, onClick = { folderId = folder.id; scopeMenu = false })
                        }
                    }
                }
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_new_memory)) }, modifier = Modifier.clickable { creating = true })
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_refresh)) }, modifier = Modifier.clickable {
                    coroutine.launch { runCatching { viewModel.openWebUi.refreshMemories(folderId) } }
                })
            }))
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
                val preferenceKey = "memory:${folderId ?: "account"}:$key"
                val open = expanded[key] ?: viewModel.openWebUi.preference(preferenceKey)
                item(key = "path:$key") {
                    SettingsGroup(title = path.ifBlank { stringResource(R.string.owu_ungrouped) }, items = listOf {
                        SettingsItem(headlineContent = { Text(path.ifBlank { stringResource(R.string.owu_ungrouped) }) },
                            leadingContent = { Icon(Icons.Rounded.Folder, null) }, supportingContent = { Text(entries.size.toString()) },
                            modifier = Modifier.clickable {
                                expanded[key] = !open
                                viewModel.openWebUi.setPreference(preferenceKey, !open)
                            })
                    })
                }
                if (open) entries.forEachIndexed { index, memory ->
                    item(key = "memory:${memory.id}") {
                        SettingsGroupRow(index, entries.size) {
                            SettingsItem(headlineContent = { Text(memory.content, maxLines = 3, overflow = TextOverflow.Ellipsis) },
                                leadingContent = { Icon(Icons.Rounded.Description, null) },
                                trailingContent = {
                                    var menu by remember { mutableStateOf(false) }
                                    Box {
                                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.menu)) }
                                        AgoraDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                            AgoraDropdownMenuItem(text = { Text(stringResource(R.string.provider_edit)) }, onClick = { menu = false; editor = memory })
                                            AgoraDropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { menu = false; deleting = memory })
                                        }
                                    }
                                }, modifier = Modifier.clickable { editor = memory })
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
            SettingsChoiceItem(titleRes = R.string.owu_memory_type, descRes = R.string.owu_memory_type,
                icon = Icons.Rounded.Description, selected = type,
                choices = listOf("user" to R.string.owu_memory_type_user, "context" to R.string.owu_memory_type_context),
                enabled = { !busy }, onSelect = { type = it })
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
