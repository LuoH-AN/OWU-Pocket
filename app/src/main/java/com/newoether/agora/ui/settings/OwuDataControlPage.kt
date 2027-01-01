package com.newoether.agora.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

@Composable
internal fun OwuDataControlPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val account by viewModel.openWebUi.account.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var archived by remember(account?.id, account?.server) { mutableStateOf<List<OwuChoice>>(emptyList()) }
    var confirmation by remember { mutableStateOf<Boolean?>(null) }
    fun run(action: suspend (OwuApi) -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                val client = checkNotNull(viewModel.openWebUi.api) { "请先连接 OpenWebUI" }
                action(client)
                check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                archived = client.archivedChatTitles()
                check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                viewModel.openWebUi.replaceArchived(archived)
            }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message }
            finally { busy = false }
        }
    }
    val exportedMessage = stringResource(R.string.owu_export_saved)
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-ndjson")) { uri ->
        if (uri != null) run { client ->
            withContext(Dispatchers.IO) {
                checkNotNull(context.contentResolver.openOutputStream(uri)).use { client.exportChats(it) }
            }
            viewModel.emitSnackbar(exportedMessage)
        }
    }
    LaunchedEffect(account?.id, account?.server) { run {} }
    CollapsingSettingsLazyScaffold(title = stringResource(R.string.settings_data_control), onBack = onBack) {
        item {
            SettingsGroup(title = "", items = listOf({
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_export_chats)) },
                    leadingContent = { Icon(Icons.Rounded.Download, null) },
                    modifier = Modifier.clickable(enabled = !busy && account != null) { export.launch("OpenWebUI-chats.ndjson") })
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_archive_all)) },
                    leadingContent = { Icon(Icons.Rounded.Archive, null) },
                    modifier = Modifier.clickable(enabled = !busy && account != null) { confirmation = true })
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_restore_all)) },
                    leadingContent = { Icon(Icons.Rounded.Unarchive, null) },
                    modifier = Modifier.clickable(enabled = !busy && archived.isNotEmpty()) { confirmation = false })
            }))
        }
        if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        error?.let { message -> item {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(enabled = !busy, onClick = { run {} }) { Text(stringResource(R.string.retry)) }
            }
        } }
        item { Text(stringResource(R.string.owu_archived_chats), modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.titleSmall) }
        archived.forEachIndexed { index, chat ->
            item(key = chat.id) {
                SettingsGroupRow(index, archived.size) {
                    SettingsItem(headlineContent = { Text(chat.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingContent = { IconButton(enabled = !busy, onClick = { run { client -> viewModel.openWebUi.restoreArchivedChat(client, chat.id) } }) {
                            Icon(Icons.Rounded.Unarchive, stringResource(R.string.owu_restore_chat))
                        } })
                }
            }
        }
    }
    confirmation?.let { archive ->
        AlertDialog(onDismissRequest = { confirmation = null },
            title = { Text(stringResource(if (archive) R.string.owu_archive_all else R.string.owu_restore_all)) },
            text = { Text(stringResource(R.string.owu_all_chats_confirm)) },
            confirmButton = { TextButton(onClick = { confirmation = null; run { client ->
                check(client.json(if (archive) "api/v1/chats/archive/all" else "api/v1/chats/unarchive/all", JsonObject(emptyMap())) == JsonPrimitive(true))
                viewModel.openWebUi.refreshChats()
            } }) { Text(stringResource(R.string.provider_save)) } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
