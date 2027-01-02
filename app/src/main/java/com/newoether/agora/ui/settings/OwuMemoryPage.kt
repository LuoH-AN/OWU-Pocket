package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Add
import com.newoether.agora.ui.components.SmoothBottomSheet
import com.newoether.agora.ui.components.smoothSheetBottomPadding
import androidx.compose.ui.Alignment
import com.newoether.agora.ui.components.AgoraDropdownMenu
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun OwuMemoryPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val allRecords by viewModel.openWebUi.memories.collectAsState()
    val error by viewModel.openWebUi.memoryError.collectAsState()
    val folders by viewModel.openWebUi.folders.collectAsState()
    var folderId by remember(account?.server, account?.id) { mutableStateOf<String?>(null) }
    val records = allRecords.filter { it.folderId == folderId }
    var scopeMenu by remember { mutableStateOf(false) }
    var editor by remember(account?.server, account?.id) { mutableStateOf<OwuMemory?>(null) }
    var creating by remember(account?.server, account?.id) { mutableStateOf(false) }
    var deleting by remember(account?.server, account?.id) { mutableStateOf<OwuMemory?>(null) }
    var query by remember(account, folderId) { mutableStateOf("") }
    var path by remember(account, folderId) { mutableStateOf<String?>(null) }
    var semantic by remember(account, folderId) { mutableStateOf(false) }
    var matches by remember(account, folderId) { mutableStateOf<List<OwuMemory>?>(null) }
    var paths by remember(account, folderId) { mutableStateOf<List<String>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var failure by remember(account, folderId) { mutableStateOf<String?>(null) }
    var pathMenu by remember { mutableStateOf(false) }
    val coroutine = rememberCoroutineScope()
    LaunchedEffect(account, folderId, records, query, path, semantic) {
        matches = null; failure = null
        paths = records.map { it.path }.filter(String::isNotBlank).distinct().sorted()
        searching = true
        try {
            kotlinx.coroutines.delay(300)
            val client = checkNotNull(viewModel.openWebUi.api)
            if (folderId == null) {
                val loaded = client.memoryPaths(); check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; paths = (loaded + paths).distinct().sorted()
            }
            if (query.isNotBlank() || path != null) {
                val found = client.searchMemories(query, path, folderId, semantic && query.isNotBlank(), records)
                check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; matches = found
            }
        } catch (cancelled: CancellationException) { throw cancelled } catch (e: Exception) { failure = e.message }
        finally { searching = false }
    }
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
    CollapsingSettingsLazyScaffold(title = stringResource(R.string.settings_memory), onBack = onBack, actions = {
        IconButton(onClick = { creating = true }) { Icon(Icons.Rounded.Add, stringResource(R.string.owu_new_memory)) }
    }) {
        item {
            Box {
                SettingsGroup(title = "", items = listOf {
                    SettingsItem(headlineContent = { Text(folderId?.let { folders.path(it) } ?: stringResource(R.string.owu_account_memories)) },
                        leadingContent = { Icon(Icons.Rounded.Folder, null) }, modifier = Modifier.clickable { scopeMenu = true })
                })
                AgoraDropdownMenu(expanded = scopeMenu, onDismissRequest = { scopeMenu = false }) {
                    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_account_memories)) }, onClick = { folderId = null; scopeMenu = false })
                    folders.tree().forEach { (folder, _) ->
                        AgoraDropdownMenuItem(text = { Text(folders.path(folder.id)) }, onClick = { folderId = folder.id; scopeMenu = false })
                    }
                }
            }
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text(stringResource(R.string.owu_memory_search)) }, modifier = Modifier.fillMaxWidth())
            Row {
                FilterChip(semantic, { semantic = !semantic }, label = { Text(stringResource(R.string.owu_semantic_search)) })
                Box {
                    TextButton(onClick = { pathMenu = true }) { Text(path ?: stringResource(R.string.owu_memory_all_paths)) }
                    AgoraDropdownMenu(pathMenu, { pathMenu = false }) {
                        AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_memory_all_paths)) }, onClick = { path = null; pathMenu = false })
                        paths.flatMap { value -> value.split('/').indices.map { value.split('/').take(it + 1).joinToString("/") } }.distinct().sorted().forEach { value ->
                            AgoraDropdownMenuItem(text = { Text(value) }, onClick = { path = value; pathMenu = false })
                        }
                    }
                }
            }
            if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
            (failure ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        (matches ?: records.takeUnless { query.isNotBlank() || path != null }.orEmpty()).groupBy { it.type }.forEach { (type, entries) ->
            item(key = "type:$type") {
                Text(stringResource(if (type == "user") R.string.owu_memory_type_user else R.string.owu_memory_type_context),
                    Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.titleSmall)
            }
            entries.sortedBy { it.path }.forEachIndexed { index, memory ->
                item(key = "memory:${memory.id}") {
                    SettingsGroupRow(index, entries.size) {
                        SettingsItem(headlineContent = { Text(memory.content, maxLines = 3, overflow = TextOverflow.Ellipsis) },
                            supportingContent = memory.path.takeIf(String::isNotBlank)?.let { path -> { Text(path, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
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

@Composable
private fun OwuMemoryEditor(original: OwuMemory?, folderId: String?, viewModel: ChatViewModel, dismiss: () -> Unit) {
    var content by remember(original) { mutableStateOf(original?.content.orEmpty()) }
    var path by remember(original) { mutableStateOf(original?.path.orEmpty()) }
    var type by remember(original) { mutableStateOf(original?.type ?: "context") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val commit = rememberOwuDirectSave(viewModel, "memory:${original?.id}", Triple(content, type, path), original != null && content.isNotBlank()) { (content, type, path) ->
        viewModel.openWebUi.saveMemory(original, content, type, path, folderId)
    }
    SmoothBottomSheet(onDismissRequest = { if (!busy) { commit(); dismiss() } }, contentAtTop = { scroll.value == 0 }, header = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.settings_memory), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (original == null) TextButton(enabled = !busy && content.isNotBlank(), onClick = {
                busy = true
                scope.launch {
                    try { viewModel.openWebUi.saveMemory(original, content, type, path, folderId); dismiss() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message }
                    finally { busy = false }
                }
            }) { Text(stringResource(R.string.owu_create)) }
        }
    }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsGroup(title = "", items = listOf {
                SettingsChoiceItem(titleRes = R.string.owu_memory_type, descRes = R.string.owu_memory_type,
                    icon = Icons.Rounded.Description, selected = type,
                    choices = listOf("user" to R.string.owu_memory_type_user, "context" to R.string.owu_memory_type_context),
                    enabled = { !busy }, onSelect = { type = it })
            })
            OutlinedTextField(path, { path = it }, singleLine = true, enabled = !busy,
                label = { Text(stringResource(R.string.owu_memory_path)) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(content, { content = it }, enabled = !busy, minLines = 3, maxLines = 8,
                label = { Text(stringResource(R.string.owu_memory_content)) }, modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    })
}
