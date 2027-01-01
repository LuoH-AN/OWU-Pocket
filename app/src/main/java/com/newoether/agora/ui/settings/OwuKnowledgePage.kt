package com.newoether.agora.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun OwuKnowledgePage(viewModel: ChatViewModel, onBack: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val rows by viewModel.openWebUi.knowledge.collectAsState()
    val current by viewModel.currentConversationId.collectAsState()
    val newChat by viewModel.isNewChatMode.collectAsState()
    val revision by viewModel.openWebUi.executionRevision.collectAsState()
    val owner = current.takeUnless { newChat }
    val scope = rememberCoroutineScope()
    var options by remember(account?.server, account?.id, owner, revision) { mutableStateOf(viewModel.openWebUi.executionSettings(owner)) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { action(); error = null }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message }
            finally { busy = false }
        }
    }
    LaunchedEffect(account?.server, account?.id, owner) {
        try {
            if (owner != null) viewModel.openWebUi.load(owner)
            options = viewModel.openWebUi.executionSettings(owner)
            viewModel.openWebUi.refreshKnowledge()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
    }
    CollapsingSettingsLazyScaffold(title = stringResource(R.string.owu_knowledge), onBack = onBack) {
        item {
            SettingsGroup(title = stringResource(R.string.owu_knowledge), items = listOf({
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_refresh)) }, modifier = Modifier.clickable(enabled = !busy) { run { viewModel.openWebUi.refreshKnowledge() } })
            }, {
                SettingsItem(headlineContent = { Text(stringResource(R.string.owu_knowledge_scope)) }, supportingContent = { Text(stringResource(R.string.owu_knowledge_scope_desc)) })
            }))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        rows.forEachIndexed { index, knowledge ->
            item(key = knowledge.id) {
                SettingsGroupRow(index, rows.size) {
                    SettingsItem(headlineContent = { Text(knowledge.name) }, supportingContent = { Text(knowledge.raw.string("description")) },
                        leadingContent = { Icon(Icons.Rounded.Folder, null) }, trailingContent = {
                            Switch(knowledge.id in options.knowledgeIds.orEmpty(), enabled = !busy, onCheckedChange = { selected -> run {
                                val ids = options.knowledgeIds.orEmpty().toMutableSet()
                                if (selected) ids += knowledge.id else ids -= knowledge.id
                                val next = options.copy(knowledgeIds = ids.toList())
                                viewModel.openWebUi.saveExecutionSettings(owner, next)
                                options = viewModel.openWebUi.executionSettings(owner)
                            } })
                        })
                }
            }
        }
    }
}
