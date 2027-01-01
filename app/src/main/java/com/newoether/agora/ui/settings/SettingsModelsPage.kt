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
import com.newoether.agora.owu.OwuChoice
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
    var models by remember(account?.server, account?.id) { mutableStateOf<List<OwuChoice>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val owner = current.takeUnless { newChat }
    suspend fun refresh() {
        busy = true
        try { models = viewModel.openWebUi.chatModels(owner); error = null }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
        finally { busy = false }
    }
    LaunchedEffect(account?.server, account?.id, owner, revision) { refresh() }
    val filtered = models.filter { model ->
        model.id.contains(query, true) || modelAliasDisplayName("$OPEN_WEB_UI_ID:${model.id}", aliases, providers).contains(query, true)
    }
    CollapsingSettingsLazyScaffold(title = stringResource(R.string.settings_models), onBack = onBack) {
        item {
            SettingsGroup(title = stringResource(R.string.settings_models), items = listOf({
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_refresh)) },
                    leadingContent = { Icon(Icons.Rounded.Refresh, null) },
                    modifier = Modifier.clickable(enabled = !busy) { scope.launch { refresh() } })
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_model_source)) },
                    supportingContent = { Text(stringResource(R.string.owu_model_source_desc)) })
            }))
            OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.models_search_hint)) },
                singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        filtered.forEachIndexed { index, model ->
            val id = "$OPEN_WEB_UI_ID:${model.id}"
            item(key = id) {
                SettingsGroupRow(index, filtered.size) {
                    SettingsItem(headlineContent = { Text(modelAliasDisplayName(id, aliases, providers)) },
                        leadingContent = { RadioButton(selected == id, { viewModel.setActiveModel(id) }, enabled = !busy && id in enabled) },
                        trailingContent = {
                            IconButton(onClick = { editing = id }, enabled = !busy) { Icon(Icons.Rounded.Edit, stringResource(R.string.provider_edit)) }
                            Switch(id in enabled, { checked -> viewModel.settings.setEnabledModels(if (checked) enabled + id else enabled - id) }, enabled = !busy)
                        }, modifier = Modifier.clickable(enabled = !busy && id in enabled) { viewModel.setActiveModel(id) })
                }
            }
        }
    }
    editing?.let { id ->
        PromptEditDialog(title = stringResource(R.string.provider_edit), initialPrompt = aliases[id].orEmpty(),
            singleLine = true, onDismiss = { editing = null }, onSave = { alias ->
                scope.launch {
                    try { viewModel.settings.updateStoredModelAlias(id, alias) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message }
                }
            })
    }
}
