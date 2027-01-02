package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.newoether.agora.R
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.data.modelAliasDisplayName
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.AgoraDropdownMenu
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun SettingsModelsPage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val aliases by viewModel.settings.modelAliases.collectAsState()
    val providers by viewModel.settings.customProviders.collectAsState()
    val enabled by viewModel.settings.enabledModels.collectAsState()
    val selected by viewModel.currentActiveModel.collectAsState()
    val current by viewModel.currentConversationId.collectAsState()
    val newChat by viewModel.isNewChatMode.collectAsState()
    val revision by viewModel.openWebUi.executionRevision.collectAsState()
    val account by viewModel.openWebUi.account.collectAsState()
    val pending by viewModel.openWebUi.autosave.pending.collectAsState()
    var models by remember(account?.server, account?.id) { mutableStateOf<List<OwuChoice>>(emptyList()) }
    var records by remember(account) { mutableStateOf<List<OwuChoice>>(emptyList()) }
    var serverEditor by remember(account) { mutableStateOf<OwuChoice?>(null) }
    var creating by remember(account) { mutableStateOf(false) }
    var deleting by remember(account) { mutableStateOf<OwuChoice?>(null) }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    fun loadEditor(model: OwuChoice) { scope.launch {
        try { val client = checkNotNull(viewModel.openWebUi.api); val record = client.workspaceModel(model.id)
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; serverEditor = record
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message }
    } }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    val owner = current.takeUnless { newChat }
    val execution = remember(owner, revision) { viewModel.openWebUi.executionSettings(owner) }
    val busy = loading || viewModel.openWebUi.autosave.key(owner, "models") in pending
    LaunchedEffect(account?.server, account?.id, owner, revision, attempt) {
        loading = true
        try { models = viewModel.openWebUi.chatModels(owner); val client = checkNotNull(viewModel.openWebUi.api); val loaded = client.workspaceModels(); check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; records = loaded; error = null }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
        finally { loading = false }
    }
    fun name(model: OwuChoice): String = if (aliases["$OPEN_WEB_UI_ID:${model.id}"].isNullOrBlank()) model.displayName()
        else modelAliasDisplayName("$OPEN_WEB_UI_ID:${model.id}", aliases, providers)
    val filtered = (models.filter { it.availableForMachine(execution.machineId) } + records.filter { record -> models.none { it.id == record.id && it.availableForMachine(execution.machineId) } }).filter { it.id.contains(query, true) || name(it).contains(query, true) }
    fun choose(id: String) {
        if (id !in enabled) viewModel.settings.setEnabledModels(viewModel.settings.enabledModels.value + id)
        viewModel.setActiveModel(id)
    }
    CollapsingSettingsLazyScaffold(title = stringResource(R.string.settings_models), onBack = onBack, actions = {
        if (account?.role == "admin" || account?.permissions?.obj("workspace")?.flag("models") == true) IconButton(onClick = { creating = true }) { Icon(Icons.Rounded.Add, stringResource(R.string.owu_create)) }
        IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
            Icon(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, stringResource(R.string.models_search_hint))
        }
    }) {
        if (searching) item {
            OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.models_search_hint)) },
                singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp))
        }
        if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        error?.let { message -> item { OwuStatusCard(message, true) { attempt++ }; Spacer(Modifier.height(16.dp)) } }
        if (!busy && filtered.isEmpty() && error == null) item { OwuStatusCard(stringResource(R.string.owu_ui_no_results)) }
        filtered.forEachIndexed { index, model ->
            val id = "$OPEN_WEB_UI_ID:${model.id}"
            item(key = id) {
                var menu by remember { mutableStateOf(false) }
                SettingsGroupRow(index, filtered.size) {
                    SettingsItem(headlineContent = { Text(name(model), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(stringResource(when { selected == id -> R.string.owu_model_current; id in enabled -> R.string.owu_model_enabled; else -> R.string.owu_model_disabled })) },
                        trailingContent = { Box {
                            IconButton(onClick = { menu = true }, enabled = !busy, modifier = Modifier.size(48.dp)) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.options)) }
                            AgoraDropdownMenu(menu, { menu = false }) {
                                AgoraDropdownMenuItem(text = { Text(stringResource(R.string.select_model)) }, enabled = models.any { it.id == model.id && it.availableForMachine(execution.machineId) }, leadingIcon = { Icon(Icons.Rounded.Check, null) },
                                    onClick = { menu = false; choose(id) })
                                AgoraDropdownMenuItem(text = { Text(stringResource(if (id in enabled) R.string.owu_disable_model else R.string.owu_enable_model)) },
                                    onClick = { menu = false; val currentEnabled = viewModel.settings.enabledModels.value
                                        viewModel.settings.setEnabledModels(if (id in currentEnabled) currentEnabled - id else currentEnabled + id) })
                                AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_local_alias)) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                    onClick = { menu = false; editing = id })
                                records.firstOrNull { it.id == model.id }?.let { record ->
                                    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_server_model)) }, onClick = { menu = false; loadEditor(record) })
                                    if (record.modelWritable(account)) AgoraDropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { menu = false; deleting = record })
                                }
                            }
                        } }, modifier = Modifier.clickable(enabled = !busy) { if (models.any { it.id == model.id && it.availableForMachine(execution.machineId) }) choose(id) else records.firstOrNull { it.id == model.id }?.let(::loadEditor) })
                }
            }
        }
    }
    if (creating || serverEditor != null) OwuModelEditor(serverEditor, models, viewModel, onChanged = {
        viewModel.openWebUi.refreshWorkspaceModels()
        val client = checkNotNull(viewModel.openWebUi.api); val loaded = client.workspaceModels()
        check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; records = loaded
    }) { creating = false; serverEditor = null }
    deleting?.let { record -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.delete)) }, text = { Text(error ?: record.name) },
        confirmButton = { TextButton(enabled = !busy, onClick = { scope.launch { loading = true; try {
            val client = checkNotNull(viewModel.openWebUi.api); client.deleteWorkspaceModel(record.id)
            check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }; viewModel.openWebUi.forgetWorkspaceModel(record.id); deleting = null; records = records.filterNot { it.id == record.id }
            viewModel.openWebUi.refreshWorkspaceModels()
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message } finally { loading = false } } }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } }) }
    editing?.let { id -> OwuModelAliasDialog(id, aliases[id].orEmpty(), viewModel) { editing = null } }
}

@Composable
private fun OwuModelAliasDialog(id: String, initial: String, viewModel: ChatViewModel, onDismiss: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    var text by remember(id) { mutableStateOf(initial) }
    var submitted by remember(id) { mutableStateOf(initial) }
    fun commit() {
        if (text == submitted || account?.id != viewModel.openWebUi.account.value?.id || account?.server != viewModel.openWebUi.account.value?.server) return
        val value = text; submitted = value
        viewModel.openWebUi.autosave.submit(null, "alias:$id", { viewModel.emitSnackbar(it) }) { viewModel.settings.updateStoredModelAlias(id, value) }
    }
    val latestCommit by rememberUpdatedState(::commit)
    LaunchedEffect(text) { kotlinx.coroutines.delay(350); commit() }
    DisposableEffect(id) { onDispose { latestCommit() } }
    AlertDialog(onDismissRequest = { commit(); onDismiss() }, title = { Text(stringResource(R.string.provider_edit)) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { commit(); onDismiss() }) { Text(stringResource(R.string.owu_close)) } })
}
