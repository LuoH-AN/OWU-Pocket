package com.newoether.agora.ui.settings

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.newoether.agora.ui.components.*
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
    var initialTab by remember { mutableIntStateOf(0) }
    var deleting by remember { mutableStateOf<OwuChoice?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun run(action: suspend (OwuApi) -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                val client = checkNotNull(viewModel.openWebUi.api) { "请先连接 OpenWebUI" }
                check(account == viewModel.openWebUi.account.value) { "OpenWebUI 连接已切换" }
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
    CollapsingSettingsLazyScaffold(title = stringResource(R.string.owu_knowledge), onBack = onBack, actions = {
        if (account != null && account?.role != "pending") IconButton(enabled = !busy, onClick = {
            initialTab = 1; editing = OwuChoice("", "", JsonObject(emptyMap())); error = null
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
                                        menu = false; initialTab = 1; run { editing = it.knowledgeDetail(record.id) }
                                    })
                                    if (record.knowledgeWritable(account)) AgoraDropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = {
                                        menu = false; deleting = record
                                    })
                                }
                            }
                        }, modifier = Modifier.clickable(enabled = !busy) { initialTab = 0; run { editing = it.knowledgeDetail(record.id) } })
                }
            }
        }
    }
    editing?.let { item ->
        var name by remember(item.id) { mutableStateOf(item.name) }
        var description by remember(item.id) { mutableStateOf(item.raw.string("description")) }
        var tab by remember(item.id) { mutableIntStateOf(if (item.id.isBlank()) 1 else initialTab) }
        var fileBusy by remember(item.id) { mutableStateOf(false) }
        var filesAtTop by remember(item.id) { mutableStateOf(true) }
        val writable = item.id.isBlank() || item.knowledgeWritable(account)
        val scroll = rememberScrollState()
        val commit = rememberOwuDirectSave(viewModel, "knowledge:${item.id}", name to description, writable && item.id.isNotBlank() && name.isNotBlank()) { (name, description) ->
            val client = checkNotNull(viewModel.openWebUi.api); val saved = client.saveKnowledge(item, name, description)
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; if (editing?.id == item.id) editing = saved; viewModel.openWebUi.refreshKnowledge()
        }
        val close = { if (!busy && !fileBusy) { commit(); editing = null; error = null } }
        SmoothBottomSheet(state = rememberSmoothBottomSheetState(SmoothBottomSheetValue.Expanded), onDismissRequest = close,
            contentAtTop = { if (tab == 0) filesAtTop else scroll.value == 0 }, header = {
                OwuSheetHeader(item.name.ifBlank { stringResource(R.string.owu_knowledge_create) }, close, closeEnabled = !busy && !fileBusy) {
                    if (writable && item.id.isBlank()) TextButton(enabled = !busy && name.isNotBlank(), onClick = { run { client ->
                        val saved = client.saveKnowledge(null, name, description)
                        check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; viewModel.openWebUi.refreshKnowledge(); initialTab = 0; editing = saved
                    } }) { Text(stringResource(R.string.owu_create)) }
                }
                if (item.id.isNotBlank()) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.owu_ui_files, R.string.owu_ui_settings).forEachIndexed { index, label ->
                        FilterChip(tab == index, { if (tab == 1) commit(); tab = index }, enabled = !busy && !fileBusy, label = { Text(stringResource(label)) }, modifier = Modifier.weight(1f))
                    }
                }
            }, content = {
                if (tab == 0 && item.id.isNotBlank()) OwuKnowledgeBrowser(item, writable, viewModel, onAtTop = { filesAtTop = it }, onBusy = { fileBusy = it })
                else SettingsGroupColumn(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = smoothSheetBottomPadding())) {
                    OwuFormSection(stringResource(R.string.owu_ui_basic)) {
                        OutlinedTextField(name, { name = it }, singleLine = true, readOnly = !writable, enabled = !busy, label = { Text(stringResource(R.string.skills_name)) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(description, { description = it }, minLines = 3, maxLines = 6, readOnly = !writable, enabled = !busy, label = { Text(stringResource(R.string.skills_description)) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                    }
                    OwuSaveStatus(viewModel, "knowledge:${item.id}")
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    error?.let { OwuStatusCard(it, true) }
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
