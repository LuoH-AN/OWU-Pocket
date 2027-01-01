package com.newoether.agora.ui.settings

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.AgoraDropdownMenu
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import com.newoether.agora.ui.components.SmoothBottomSheet
import com.newoether.agora.ui.components.smoothSheetBottomPadding
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream

@Composable
internal fun OwuKnowledgePage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val rows by viewModel.openWebUi.knowledge.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var editing by remember(account?.server, account?.id) { mutableStateOf<OwuChoice?>(null) }
    var deleting by remember { mutableStateOf<OwuChoice?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun run(action: suspend (OwuApi) -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                val client = checkNotNull(viewModel.openWebUi.api) { "请先连接 OpenWebUI" }
                action(client)
                check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message }
            finally { busy = false }
        }
    }
    LaunchedEffect(account?.server, account?.id) {
        try { viewModel.openWebUi.refreshKnowledge() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
    }
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val owner = editing?.id?.takeIf(String::isNotBlank)
        if (uri != null && owner != null) run { client ->
            val payload = withContext(Dispatchers.IO) {
                val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                } ?: "document"
                val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        require(output.size().toLong() + read <= 32L * 1024 * 1024) { "文件不能超过 32 MiB" }
                        output.write(buffer, 0, read)
                    }
                    output.toByteArray()
                }
                Triple(name, context.contentResolver.getType(uri) ?: "application/octet-stream", bytes)
            }
            val file = client.upload(payload.first, payload.second, payload.third)
            val updated = client.changeKnowledgeFile(owner, file.string("id"), true)
            if (editing?.id == owner) editing = updated
            viewModel.openWebUi.refreshKnowledge()
        }
    }
    CollapsingSettingsLazyScaffold(title = stringResource(R.string.owu_knowledge), onBack = onBack, actions = {
        if (account != null && account?.role != "pending") IconButton(enabled = !busy, onClick = {
            editing = OwuChoice("", "", JsonObject(emptyMap())); error = null
        }) { Icon(Icons.Rounded.Add, stringResource(R.string.owu_knowledge_create)) }
    }) {
        if (editing == null) error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
        rows.forEachIndexed { index, record ->
            item(key = record.id) {
                SettingsGroupRow(index, rows.size) {
                    SettingsItem(headlineContent = { Text(record.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = record.raw.string("description").takeIf(String::isNotBlank)?.let { description -> {
                            Text(description, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } }, leadingContent = { Icon(Icons.Rounded.Folder, null) }, trailingContent = {
                            var menu by remember { mutableStateOf(false) }
                            Box {
                                IconButton(enabled = !busy, onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.menu)) }
                                AgoraDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.provider_edit)) }, onClick = {
                                        menu = false; run { editing = it.knowledgeDetail(record.id) }
                                    })
                                    if (record.knowledgeWritable(account)) AgoraDropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = {
                                        menu = false; deleting = record
                                    })
                                }
                            }
                        }, modifier = Modifier.clickable(enabled = !busy) { run { editing = it.knowledgeDetail(record.id) } })
                }
            }
        }
    }
    editing?.let { item ->
        var name by remember(item.id) { mutableStateOf(item.name) }
        var description by remember(item.id) { mutableStateOf(item.raw.string("description")) }
        val writable = item.id.isBlank() || item.knowledgeWritable(account)
        val scroll = rememberScrollState()
        SmoothBottomSheet(onDismissRequest = { if (!busy) { editing = null; error = null } }, contentAtTop = { scroll.value == 0 }, header = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.owu_knowledge), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (writable) TextButton(enabled = !busy && name.isNotBlank(), onClick = { run { client ->
                    client.saveKnowledge(item.takeIf { it.id.isNotBlank() }, name, description)
                    viewModel.openWebUi.refreshKnowledge(); editing = null
                } }) { Text(stringResource(R.string.save)) }
            }
        }, content = {
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, readOnly = !writable, enabled = !busy,
                    label = { Text(stringResource(R.string.skills_name)) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it }, minLines = 2, maxLines = 3, readOnly = !writable, enabled = !busy,
                    label = { Text(stringResource(R.string.skills_description)) }, modifier = Modifier.fillMaxWidth())
                if (item.id.isNotBlank()) {
                    SettingsGroup(title = stringResource(R.string.owu_knowledge_files), items = buildList {
                        if (writable) add { SettingsAddItem(label = stringResource(R.string.owu_knowledge_add_file), onClick = { if (!busy) upload.launch("*/*") }) }
                        item.raw.array("files").mapNotNull { it as? JsonObject }.forEach { file -> add {
                            val fileId = file.string("id")
                            SettingsItem(headlineContent = { Text(file.string("filename").ifBlank { file.obj("meta").string("name") }.ifBlank { file.string("name") }.ifBlank { fileId },
                                maxLines = 2, overflow = TextOverflow.Ellipsis) }, leadingContent = { Icon(Icons.Rounded.Description, null) },
                                trailingContent = { if (writable) IconButton(enabled = !busy, onClick = { run { client ->
                                    val updated = client.changeKnowledgeFile(item.id, fileId, false)
                                    if (editing?.id == item.id) editing = updated
                                    viewModel.openWebUi.refreshKnowledge()
                                } }) { Icon(Icons.Rounded.Close, stringResource(R.string.delete)) } })
                        } }
                    })
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        })
    }
    deleting?.let { item ->
        AlertDialog(onDismissRequest = { if (!busy) deleting = null }, title = { Text(stringResource(R.string.delete)) },
            text = { Text(error ?: item.name) }, confirmButton = { TextButton(enabled = !busy, onClick = { run {
                it.deleteKnowledge(item.id); viewModel.openWebUi.refreshKnowledge(); deleting = null
            } }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }, enabled = !busy) { Text(stringResource(R.string.cancel)) } })
    }
}
