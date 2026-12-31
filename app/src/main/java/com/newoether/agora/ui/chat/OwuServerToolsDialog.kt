package com.newoether.agora.ui.chat

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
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
    var machineMenu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(owner) {
        if (owner != null) runCatching { viewModel.openWebUi.load(owner) }
        options = viewModel.openWebUi.executionSettings(owner)
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.tools)) },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.owu_terminal))
                Box {
                    TextButton(enabled = !busy, onClick = { machineMenu = true }) {
                        Text(machines.firstOrNull { it.id == options.machineId }?.name ?: options.machineId.ifBlank { stringResource(R.string.owu_server_default) })
                    }
                    DropdownMenu(machineMenu, { machineMenu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.owu_server_default)) }, onClick = {
                            options = options.copy(machineId = ""); machineMenu = false
                        })
                        machines.forEach { machine ->
                            DropdownMenuItem(text = { Text(machine.name) }, onClick = { options = options.copy(machineId = machine.id); machineMenu = false })
                        }
                    }
                }
                OutlinedTextField(options.directory, { options = options.copy(directory = it) }, enabled = !busy,
                    singleLine = true, label = { Text(stringResource(R.string.owu_working_directory)) })
                Text(stringResource(R.string.tools))
                tools.forEach { tool ->
                    Row {
                        Checkbox(options.toolIds?.contains(tool.id) == true, enabled = !busy, onCheckedChange = { enabled ->
                            val selected = options.toolIds.orEmpty().toMutableSet()
                            if (enabled) selected += tool.id else selected -= tool.id
                            options = options.copy(toolIds = selected.toList())
                        })
                        Text(tool.name, Modifier.padding(top = 12.dp))
                    }
                }
                TextButton(onClick = {
                    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OwuEndpoint.parse(url).root))) }
                    catch (failure: Exception) { error = failure.message }
                }) { Text(stringResource(R.string.owu_open_server)) }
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
