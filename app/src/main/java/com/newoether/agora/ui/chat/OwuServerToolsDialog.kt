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
import androidx.compose.material.icons.rounded.Close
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
    val account by viewModel.openWebUi.account.collectAsState()
    val revision by viewModel.openWebUi.executionRevision.collectAsState()
    val pending by viewModel.openWebUi.autosave.pending.collectAsState()
    val saveErrors by viewModel.openWebUi.autosave.errors.collectAsState()
    val saveKey = viewModel.openWebUi.autosave.key(owner, "execution")
    var options by remember(owner, account?.id, account?.server) { mutableStateOf(viewModel.openWebUi.executionSettings(owner)) }
    var toolMenu by remember { mutableStateOf(false) }
    var knowledgeMenu by remember { mutableStateOf(false) }
    var functionMenu by remember { mutableStateOf(false) }
    var functions by remember { mutableStateOf<List<OwuResource>>(emptyList()) }
    var skillMenu by remember { mutableStateOf(false) }
    var skills by remember(account) { mutableStateOf<List<OwuResource>>(emptyList()) }
    var machineMenu by remember { mutableStateOf(false) }
    var directoryPicker by remember { mutableStateOf(false) }
    var machinePanel by remember(owner, account) { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val busy = loading || saveKey in pending
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(owner, account?.id, account?.server) {
        loading = true
        try {
            if (owner != null) viewModel.openWebUi.load(owner)
            options = viewModel.openWebUi.executionSettings(owner)
            viewModel.openWebUi.refreshMachines()
            viewModel.openWebUi.refreshTools()
            viewModel.openWebUi.refreshKnowledge()
            functions = viewModel.openWebUi.api?.resources(OwuResourceKind.FUNCTIONS, false).orEmpty().filter { it.raw.string("type") == "filter" }
            val client = checkNotNull(viewModel.openWebUi.api)
            val loadedSkills = client.resources(OwuResourceKind.SKILLS, false).filter { it.active }
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; skills = loadedSkills
            if (options.machineId.isNotBlank() && owner != null) {
                val location = viewModel.openWebUi.machineDirectory(options.machineId, owner)
                if (location.cwd.isNotBlank()) options = options.copy(directory = location.cwd)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
        finally { loading = false }
    }
    LaunchedEffect(owner, revision) { options = viewModel.openWebUi.executionSettings(owner) }
    fun update(change: (OwuExecutionSettings) -> OwuExecutionSettings) {
        viewModel.openWebUi.autosave.execution(owner, { viewModel.emitSnackbar(it) }, change)
    }
    if (machinePanel) {
        val client = viewModel.openWebUi.api
        val machine = machines.firstOrNull { it.id == options.machineId }
        if (client != null && machine != null) {
            key(account?.server, account?.id, machine.id, owner) {
                com.newoether.agora.ui.settings.OwuMachineDetail(viewModel,
                    com.newoether.agora.owu.OwuMachineAdmin(viewModel.openWebUi, client), machine.raw, false, owner) { machinePanel = false }
            }
            return
        }
    }
    if (directoryPicker) OwuDirectoryPicker(options.machineId, owner, options.directory, viewModel,
        onSelect = { path -> update { it.copy(directory = path) } },
        onDismiss = { directoryPicker = false })
    val scroll = rememberScrollState()
    SmoothBottomSheet(onDismissRequest = onDismiss, contentAtTop = { scroll.value == 0 },
        header = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.tools), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, stringResource(R.string.owu_close)) }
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
                                        update { it.copy(machineId = "", directory = "") }; machineMenu = false
                                    })
                                machines.forEach { machine ->
                                    AgoraDropdownMenuItem(text = { Text(machine.name) }, leadingIcon = { if (options.machineId == machine.id) Icon(Icons.Rounded.Check, null) }, onClick = {
                                        if (options.machineId != machine.id) update { it.copy(machineId = machine.id, directory = "") }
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
                    if (options.machineId.isNotBlank()) add {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            FilledTonalButton(onClick = { machinePanel = true }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("文件与终端") }
                        }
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
                                        update { current ->
                                            val ids = current.toolIds.orEmpty().toMutableSet()
                                            if (tool.id in ids) ids -= tool.id else ids += tool.id
                                            current.copy(toolIds = ids.toList())
                                        }
                                    })
                                }
                            }
                        }
                    }
                    if (skills.isNotEmpty()) add {
                        Box {
                            SettingsItem(headlineContent = { Text(stringResource(R.string.settings_skills)) }, leadingContent = { Icon(Icons.Rounded.Extension, null) },
                                trailingContent = { Text(options.skillIds.orEmpty().size.toString()) }, modifier = Modifier.clickable(enabled = !busy) { skillMenu = true })
                            AgoraDropdownMenu(skillMenu, { skillMenu = false }, modifier = Modifier.heightIn(max = 320.dp)) {
                                skills.forEach { skill -> AgoraDropdownMenuItem(text = { Text(skill.name) }, leadingIcon = { Checkbox(skill.id in options.skillIds.orEmpty(), null) }, onClick = {
                                    update { current -> current.copy(skillIds = current.skillIds.orEmpty().let { if (skill.id in it) it - skill.id else it + skill.id }) }
                                }) }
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
                                        update { current ->
                                            val ids = current.filterIds.orEmpty().toMutableSet()
                                            if (function.id in ids) ids -= function.id else ids += function.id
                                            current.copy(filterIds = ids.toList())
                                        }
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
                                        update { current ->
                                            val ids = current.knowledgeIds.orEmpty().toMutableSet()
                                            if (item.id in ids) ids -= item.id else ids += item.id
                                            current.copy(knowledgeIds = ids.toList())
                                        }
                                    })
                                }
                            }
                        }
                    }
                })
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                (saveErrors[saveKey] ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        })
}
