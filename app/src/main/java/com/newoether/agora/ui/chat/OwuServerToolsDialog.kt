package com.newoether.agora.ui.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.foundation.clickable
import com.newoether.agora.ui.settings.SettingsGroup
import com.newoether.agora.ui.settings.SettingsGroupColumn
import com.newoether.agora.ui.settings.SettingsItem
import com.newoether.agora.ui.components.AgoraDropdownMenu
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import com.newoether.agora.R
import com.newoether.agora.owu.OwuResource
import com.newoether.agora.owu.OwuResourceKind
import com.newoether.agora.owu.resources
import com.newoether.agora.ui.components.SmoothBottomSheet
import com.newoether.agora.ui.components.smoothSheetBottomPadding
import androidx.compose.ui.Alignment
import com.newoether.agora.owu.OwuExecutionSettings
import com.newoether.agora.owu.obj
import com.newoether.agora.owu.string
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun OwuServerToolsDialog(viewModel: ChatViewModel, onDismiss: () -> Unit) {
    val current by viewModel.currentConversationId.collectAsState()
    val newChat by viewModel.isNewChatMode.collectAsState()
    val owner = current.takeUnless { newChat }
    val machines by viewModel.openWebUi.machines.collectAsState()
    val tools by viewModel.openWebUi.tools.collectAsState()
    val knowledge by viewModel.openWebUi.knowledge.collectAsState()
    var options by remember(owner) { mutableStateOf(viewModel.openWebUi.executionSettings(owner)) }
    var toolMenu by remember { mutableStateOf(false) }
    var knowledgeMenu by remember { mutableStateOf(false) }
    var functionMenu by remember { mutableStateOf(false) }
    var functions by remember { mutableStateOf<List<OwuResource>>(emptyList()) }
    var machineMenu by remember { mutableStateOf(false) }
    var directoryPicker by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(owner) {
        busy = true
        try {
            if (owner != null) viewModel.openWebUi.load(owner)
            options = viewModel.openWebUi.executionSettings(owner)
            viewModel.openWebUi.refreshMachines()
            viewModel.openWebUi.refreshTools()
            viewModel.openWebUi.refreshKnowledge()
            functions = viewModel.openWebUi.api?.resources(OwuResourceKind.FUNCTIONS, false).orEmpty().filter { it.raw.string("type") == "filter" }
            if (options.machineId.isNotBlank() && owner != null) {
                val location = viewModel.openWebUi.machineDirectory(options.machineId, owner)
                if (location.cwd.isNotBlank()) options = options.copy(directory = location.cwd)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
        finally { busy = false }
    }
    if (directoryPicker) OwuDirectoryPicker(options.machineId, owner, options.directory, viewModel,
        onSelect = { options = options.copy(directory = it); directoryPicker = false },
        onDismiss = { directoryPicker = false })
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = { if (!busy) onDismiss() }, contentAtTop = { scroll.value == 0 },
        header = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.tools), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try { viewModel.openWebUi.saveExecutionSettings(owner, options); onDismiss() }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { error = failure.message }
                        finally { busy = false }
                    }
                }) { Text(stringResource(R.string.save)) }
            }
        }, content = {
            SettingsGroupColumn(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding())) {
                SettingsGroup(title = "", items = buildList {
                    add {
                        Box {
                            SettingsItem(headlineContent = { Text(stringResource(R.string.owu_terminal)) },
                                supportingContent = { Text(machines.firstOrNull { it.id == options.machineId }?.name ?: options.machineId.ifBlank { stringResource(R.string.owu_terminal_disabled) }) },
                                leadingContent = { Icon(Icons.Rounded.Terminal, null) },
                                modifier = Modifier.clickable(enabled = !busy) { machineMenu = true })
                            AgoraDropdownMenu(expanded = machineMenu, onDismissRequest = { machineMenu = false }) {
                                AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_terminal_disabled)) },
                                    leadingIcon = { if (options.machineId.isBlank()) Icon(Icons.Rounded.Check, null) }, onClick = {
                                        options = options.copy(machineId = "", directory = ""); machineMenu = false
                                    })
                                machines.forEach { machine ->
                                    AgoraDropdownMenuItem(text = { Text(machine.name) }, leadingIcon = { if (options.machineId == machine.id) Icon(Icons.Rounded.Check, null) }, onClick = {
                                        if (options.machineId != machine.id) options = options.copy(machineId = machine.id, directory = "")
                                        machineMenu = false
                                    })
                                }
                            }
                        }
                    }
                    if (options.machineId.isNotBlank()) add {
                        SettingsItem(headlineContent = { Text(stringResource(R.string.owu_working_directory)) },
                            supportingContent = { Text(options.directory.ifBlank { stringResource(R.string.owu_server_default) }, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                            leadingContent = { Icon(Icons.Rounded.Folder, null) },
                            modifier = Modifier.clickable(enabled = !busy) { directoryPicker = true })
                    }
                    add {
                        Box {
                            SettingsItem(headlineContent = { Text(stringResource(R.string.tools)) },
                                leadingContent = { Icon(Icons.Rounded.Extension, null) },
                                trailingContent = { Text(options.toolIds.orEmpty().size.toString()) },
                                modifier = Modifier.clickable(enabled = !busy) { toolMenu = true })
                            AgoraDropdownMenu(expanded = toolMenu, onDismissRequest = { toolMenu = false }, modifier = Modifier.heightIn(max = 320.dp)) {
                                tools.forEach { tool ->
                                    val selected = tool.id in options.toolIds.orEmpty()
                                    AgoraDropdownMenuItem(text = { Text(tool.name) }, leadingIcon = { Checkbox(selected, null) }, onClick = {
                                        val ids = options.toolIds.orEmpty().toMutableSet()
                                        if (selected) ids -= tool.id else ids += tool.id
                                        options = options.copy(toolIds = ids.toList())
                                    })
                                }
                            }
                        }
                    }
                    if (functions.isNotEmpty()) add {
                        Box {
                            SettingsItem(headlineContent = { Text(stringResource(R.string.owu_functions)) },
                                leadingContent = { Icon(Icons.Rounded.Extension, null) }, trailingContent = { Text(options.filterIds.orEmpty().size.toString()) },
                                modifier = Modifier.clickable(enabled = !busy) { functionMenu = true })
                            AgoraDropdownMenu(expanded = functionMenu, onDismissRequest = { functionMenu = false }, modifier = Modifier.heightIn(max = 320.dp)) {
                                functions.forEach { function ->
                                    val selected = function.id in options.filterIds.orEmpty()
                                    AgoraDropdownMenuItem(text = { Text(function.name) }, leadingIcon = { Checkbox(selected, null) }, onClick = {
                                        val ids = options.filterIds.orEmpty().toMutableSet()
                                        if (selected) ids -= function.id else ids += function.id
                                        options = options.copy(filterIds = ids.toList())
                                    })
                                }
                            }
                        }
                    }
                    add {
                        Box {
                            SettingsItem(headlineContent = { Text(stringResource(R.string.owu_knowledge)) },
                                leadingContent = { Icon(Icons.Rounded.Folder, null) }, trailingContent = { Text(options.knowledgeIds.orEmpty().size.toString()) },
                                modifier = Modifier.clickable(enabled = !busy) { knowledgeMenu = true })
                            AgoraDropdownMenu(expanded = knowledgeMenu, onDismissRequest = { knowledgeMenu = false }, modifier = Modifier.heightIn(max = 320.dp)) {
                                knowledge.forEach { item ->
                                    val selected = item.id in options.knowledgeIds.orEmpty()
                                    AgoraDropdownMenuItem(text = { Text(item.name) }, leadingIcon = { Checkbox(selected, null) }, onClick = {
                                        val ids = options.knowledgeIds.orEmpty().toMutableSet()
                                        if (selected) ids -= item.id else ids += item.id
                                        options = options.copy(knowledgeIds = ids.toList())
                                    })
                                }
                            }
                        }
                    }
                })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        })
}
