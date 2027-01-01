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
import androidx.compose.foundation.clickable
import com.newoether.agora.ui.settings.SettingsGroup
import com.newoether.agora.ui.settings.SettingsGroupColumn
import com.newoether.agora.ui.settings.SettingsItem
import com.newoether.agora.ui.settings.SettingsIconContent
import com.newoether.agora.ui.components.AgoraDropdownMenu
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.owu.OwuEndpoint
import com.newoether.agora.owu.OwuExecutionSettings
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
    val providers by viewModel.settings.customProviders.collectAsState()
    val urls by viewModel.settings.providerBaseUrls.collectAsState()
    val name = providers.firstOrNull { it.id == OPEN_WEB_UI_ID }?.name
    val url = name?.let { urls[it] }.orEmpty().ifBlank { OwuEndpoint.LOCAL }
    var options by remember(owner) { mutableStateOf(viewModel.openWebUi.executionSettings(owner)) }
    var lastMachine by remember(owner) { mutableStateOf(options.machineId) }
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
            lastMachine = options.machineId
            viewModel.openWebUi.refreshMachines()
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
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.tools)) },
        text = {
            SettingsGroupColumn(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                SettingsGroup(title = stringResource(R.string.owu_terminal), items = listOf {
                    Box {
                        SettingsItem(headlineContent = { Text(machines.firstOrNull { it.id == options.machineId }?.name ?: options.machineId.ifBlank { stringResource(R.string.owu_terminal_disabled) }) },
                            trailingContent = { Switch(checked = options.machineId.isNotBlank(), enabled = !busy && (options.machineId.isNotBlank() || machines.isNotEmpty()),
                                onCheckedChange = { enabled ->
                                    if (enabled) options = options.copy(machineId = lastMachine.takeIf { id -> machines.any { it.id == id } } ?: machines.first().id, directory = "")
                                    else { lastMachine = options.machineId; options = options.copy(machineId = "", directory = "") }
                                }) },
                            modifier = Modifier.clickable(enabled = !busy) { machineMenu = true })
                        AgoraDropdownMenu(expanded = machineMenu, onDismissRequest = { machineMenu = false }) {
                            AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_terminal_disabled)) }, onClick = {
                                if (options.machineId.isNotEmpty()) { lastMachine = options.machineId; options = options.copy(machineId = "", directory = "") }
                                machineMenu = false
                            })
                            machines.forEach { machine ->
                                AgoraDropdownMenuItem(text = { Text(machine.name) }, trailingIcon = { if (options.machineId == machine.id) Icon(Icons.Rounded.Check, null) }, onClick = {
                                    if (options.machineId != machine.id) options = options.copy(machineId = machine.id, directory = "")
                                    lastMachine = machine.id
                                    machineMenu = false
                                })
                            }
                        }
                    }
                })
                SettingsGroup(title = stringResource(R.string.owu_working_directory), items = listOf {
                    SettingsIconContent(Icons.Rounded.Folder) {
                        Column {
                            OutlinedTextField(options.directory, { options = options.copy(directory = it) }, enabled = !busy && options.machineId.isNotBlank(),
                                singleLine = true, label = { Text(stringResource(R.string.owu_working_directory)) })
                            TextButton(enabled = !busy && options.machineId.isNotBlank(), onClick = { directoryPicker = true }) {
                                Text(stringResource(R.string.owu_browse))
                            }
                        }
                    }
                })
                SettingsGroup(title = stringResource(R.string.tools), items = tools.map { tool -> {
                    SettingsItem(headlineContent = { Text(tool.name) }, trailingContent = {
                        Switch(options.toolIds?.contains(tool.id) == true, enabled = !busy, onCheckedChange = { enabled ->
                            val selected = options.toolIds.orEmpty().toMutableSet()
                            if (enabled) selected += tool.id else selected -= tool.id
                            options = options.copy(toolIds = selected.toList())
                        })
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
