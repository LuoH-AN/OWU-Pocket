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
import com.newoether.agora.R
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.data.modelAliasDisplayName
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.AgoraDropdownMenu
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException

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
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    val owner = current.takeUnless { newChat }
    val execution = remember(owner, revision) { viewModel.openWebUi.executionSettings(owner) }
    val busy = loading || viewModel.openWebUi.autosave.key(owner, "models") in pending
    LaunchedEffect(account?.server, account?.id, owner, revision) {
        models = emptyList(); loading = true
        try { models = viewModel.openWebUi.chatModels(owner); error = null }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
        finally { loading = false }
    }
    fun name(model: OwuChoice): String = if (aliases["$OPEN_WEB_UI_ID:${model.id}"].isNullOrBlank()) model.displayName()
        else modelAliasDisplayName("$OPEN_WEB_UI_ID:${model.id}", aliases, providers)
    val filtered = models.filter { it.availableForMachine(execution.machineId) && (it.id.contains(query, true) || name(it).contains(query, true)) }
    fun choose(id: String) {
        if (id !in enabled) viewModel.settings.setEnabledModels(viewModel.settings.enabledModels.value + id)
        viewModel.setActiveModel(id)
    }
    CollapsingSettingsLazyScaffold(title = stringResource(R.string.settings_models), onBack = onBack, actions = {
        IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
            Icon(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, stringResource(R.string.models_search_hint))
        }
    }) {
        if (searching) item {
            OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.models_search_hint)) },
                singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp))
        }
        if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
        filtered.forEachIndexed { index, model ->
            val id = "$OPEN_WEB_UI_ID:${model.id}"
            item(key = id) {
                var menu by remember { mutableStateOf(false) }
                SettingsGroupRow(index, filtered.size) {
                    SettingsItem(headlineContent = { Text(name(model)) },
                        supportingContent = { Text(stringResource(when { selected == id -> R.string.owu_model_current; id in enabled -> R.string.owu_model_enabled; else -> R.string.owu_model_disabled })) },
                        trailingContent = { Box {
                            IconButton(onClick = { menu = true }, enabled = !busy, modifier = Modifier.size(32.dp)) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.options)) }
                            AgoraDropdownMenu(menu, { menu = false }) {
                                AgoraDropdownMenuItem(text = { Text(stringResource(R.string.select_model)) }, leadingIcon = { Icon(Icons.Rounded.Check, null) },
                                    onClick = { menu = false; choose(id) })
                                AgoraDropdownMenuItem(text = { Text(stringResource(if (id in enabled) R.string.owu_disable_model else R.string.owu_enable_model)) },
                                    onClick = { menu = false; val currentEnabled = viewModel.settings.enabledModels.value
                                        viewModel.settings.setEnabledModels(if (id in currentEnabled) currentEnabled - id else currentEnabled + id) })
                                AgoraDropdownMenuItem(text = { Text(stringResource(R.string.provider_edit)) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                    onClick = { menu = false; editing = id })
                            }
                        } }, modifier = Modifier.clickable(enabled = !busy) { choose(id) })
                }
            }
        }
    }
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
