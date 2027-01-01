package com.newoether.agora.ui.chat

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.data.modelDisplayName
import com.newoether.agora.data.modelProviderNameShown
import com.newoether.agora.owu.owuModelSelectionCompatible
import com.newoether.agora.ui.chat.bottombar.ComposerModelMenuItem
import com.newoether.agora.ui.common.LocalAgoraHaptics
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Lives in the original options popup and reuses the composer's checked model rows. */
@Composable
internal fun OwuAnswerModelsMenu(viewModel: ChatViewModel, owner: String?, onBack: () -> Unit, onDismiss: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val available by viewModel.openWebUiChatModels.collectAsState()
    val active by viewModel.currentActiveModel.collectAsState()
    val aliases by viewModel.settings.modelAliases.collectAsState()
    val providers by viewModel.settings.customProviders.collectAsState()
    val providerNames by viewModel.settings.modelProviderNames.collectAsState()
    val loading by viewModel.isLoading.collectAsState()
    val scope = rememberCoroutineScope()
    val haptics = LocalAgoraHaptics.current
    var selected by remember(owner, account?.id, account?.server) {
        mutableStateOf(viewModel.openWebUi.messageSync.selectedModels(owner).map { "$OPEN_WEB_UI_ID:$it" }
            .ifEmpty { listOf(active).filter(String::isNotBlank) }.toSet())
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val agentRestriction = stringResource(R.string.owu_agent_single_only)
    fun label(id: String) = modelDisplayName(id, aliases, providers, modelProviderNameShown(id, providerNames))
    val models = remember(available, aliases, providers, providerNames) { available.sortedBy { label(it).lowercase() } }
    val valid = selected.isNotEmpty() && selected.all { it in available } && owuModelSelectionCompatible(selected)
    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_answer_models)) },
        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null) }, enabled = !busy, onClick = onBack)
    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    if (available.isEmpty()) AgoraDropdownMenuItem(text = { Text(stringResource(R.string.models_no_models)) }, enabled = false, onClick = {})
    models.forEach { model ->
        ComposerModelMenuItem(displayText = label(model), selected = model in selected, enabled = !busy && !loading, onClick = {
            val next = if (model in selected) selected - model
                else if (!viewModel.openWebUi.messageSync.multipleAllowed()) setOf(model) else selected + model
            if (!owuModelSelectionCompatible(next)) error = agentRestriction
            else { selected = next; error = null; haptics.selection() }
        })
    }
    // A disabled legacy selection remains removable; it cannot be sent again unnoticed.
    (selected - available).forEach { model ->
        ComposerModelMenuItem(displayText = label(model), selected = true, enabled = !busy,
            onClick = { selected = selected - model; error = null })
    }
    val notice = error ?: agentRestriction.takeIf { !owuModelSelectionCompatible(selected) }
    notice?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.widthIn(max = 320.dp).padding(horizontal = 20.dp, vertical = 8.dp)) }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.save)) }, leadingIcon = { Icon(Icons.Rounded.Check, null) },
        enabled = valid && !busy && !loading, onClick = {
            busy = true
            scope.launch {
                try {
                    check(account == viewModel.openWebUi.account.value && viewModel.currentConversationId.value == owner) { "OpenWebUI 会话已切换" }
                    viewModel.openWebUi.messageSync.saveModels(owner, selected.toList())
                    viewModel.setActiveModel(selected.first())
                    haptics.confirm()
                    onDismiss()
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { error = failure.message }
                finally { busy = false }
            }
        })
}
