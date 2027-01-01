package com.newoether.agora.ui.chat

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import com.newoether.agora.R
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.owu.OwuEndpoint
import com.newoether.agora.owu.OwuExecutionSettings
import com.newoether.agora.owu.obj
import com.newoether.agora.owu.string
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun OwuServerToolsDialog(viewModel: ChatViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val current by viewModel.currentConversationId.collectAsState()
    val newChat by viewModel.isNewChatMode.collectAsState()
    val owner = current.takeUnless { newChat }
    val machines by viewModel.openWebUi.machines.collectAsState()
    val tools by viewModel.openWebUi.tools.collectAsState()
    val knowledge by viewModel.openWebUi.knowledge.collectAsState()
    val providers by viewModel.settings.customProviders.collectAsState()
    val urls by viewModel.settings.providerBaseUrls.collectAsState()
    val name = providers.firstOrNull { it.id == OPEN_WEB_UI_ID }?.name
    val url = name?.let { urls[it] }.orEmpty().ifBlank { OwuEndpoint.LOCAL }
    var options by remember(owner) { mutableStateOf(viewModel.openWebUi.executionSettings(owner)) }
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
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.tools), fontWeight = FontWeight.Bold) },
        text = {
            SettingsGroupColumn(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                SettingsGroup(title = stringResource(R.string.owu_terminal), items = listOf {
                    Box {
                        SettingsItem(headlineContent = { Text(stringResource(R.string.owu_terminal)) },
                            supportingContent = { Text(machines.firstOrNull { it.id == options.machineId }?.name ?: options.machineId.ifBlank { stringResource(R.string.owu_terminal_disabled) }) },
                            leadingContent = { Icon(Icons.Rounded.Terminal, null, tint = MaterialTheme.colorScheme.primary) },
                            modifier = Modifier.clickable(enabled = !busy) { machineMenu = true })
                        AgoraDropdownMenu(expanded = machineMenu, onDismissRequest = { machineMenu = false }) {
                            AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_terminal_disabled)) },
                                leadingIcon = { if (options.machineId.isBlank()) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary) }, onClick = {
                                if (options.machineId.isNotEmpty()) options = options.copy(machineId = "", directory = "")
                                machineMenu = false
                            })
                            machines.forEach { machine ->
                                AgoraDropdownMenuItem(text = { Text(machine.name) }, leadingIcon = { if (options.machineId == machine.id) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary) }, onClick = {
                                    if (options.machineId != machine.id) options = options.copy(machineId = machine.id, directory = "")
                                    machineMenu = false
                                })
                            }
                        }
                    }
                })
                SettingsGroup(title = stringResource(R.string.owu_working_directory), items = listOf {
                    SettingsItem(headlineContent = { Text(stringResource(R.string.owu_working_directory)) },
                        supportingContent = { Text(options.directory.ifBlank { stringResource(R.string.owu_server_default) }) },
                        leadingContent = { Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable(enabled = !busy && options.machineId.isNotBlank()) { directoryPicker = true })
                })
                SettingsGroup(title = stringResource(R.string.tools), items = tools.map { tool -> {
                    SettingsItem(headlineContent = { Text(tool.name) }, supportingContent = { Text(tool.raw.obj("meta").string("description")) }, leadingContent = { Icon(Icons.Rounded.Extension, null, tint = MaterialTheme.colorScheme.primary) }, trailingContent = {
                        Switch(options.toolIds?.contains(tool.id) == true, enabled = !busy, onCheckedChange = { enabled ->
                            val selected = options.toolIds.orEmpty().toMutableSet()
                            if (enabled) selected += tool.id else selected -= tool.id
                            options = options.copy(toolIds = selected.toList())
                        })
                    })
                } })
                SettingsGroup(title = stringResource(R.string.owu_knowledge), items = knowledge.map { item -> {
                    SettingsItem(headlineContent = { Text(item.name) }, supportingContent = { Text(item.raw.string("description")) },
                        leadingContent = { Icon(Icons.Rounded.Folder, null) }, trailingContent = {
                            Switch(options.knowledgeIds?.contains(item.id) == true, { selected ->
                                val ids = options.knowledgeIds.orEmpty().toMutableSet()
                                if (selected) ids += item.id else ids -= item.id
                                options = options.copy(knowledgeIds = ids.toList())
                            }, enabled = !busy)
                        })
                } })
                SettingsGroup(title = "", items = listOf {
                    SettingsItem(headlineContent = { Text(stringResource(R.string.owu_open_server)) }, modifier = Modifier.clickable {
                        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OwuEndpoint.parse(url).root))) }
                        catch (failure: Exception) { error = failure.message }
                    })
                })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }

        },
        confirmButton = { TextButton(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try { viewModel.openWebUi.saveExecutionSettings(owner, options); onDismiss() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { error = failure.message }
                finally { busy = false }
            }
        }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
    )
}
