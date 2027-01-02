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
    val revision by viewModel.openWebUi.messageSync.revision.collectAsState()
    val pending by viewModel.openWebUi.autosave.pending.collectAsState()
    val errors by viewModel.openWebUi.autosave.errors.collectAsState()
    val saveKey = viewModel.openWebUi.autosave.key(owner, "models")
    val selected = remember(owner, account, revision, active) {
        viewModel.openWebUi.messageSync.selectedModels(owner).map { "$OPEN_WEB_UI_ID:$it" }
            .ifEmpty { listOf(active).filter(String::isNotBlank) }.toSet()
    }
    val busy = saveKey in pending
    val error = errors[saveKey]
    val agentRestriction = stringResource(R.string.owu_agent_single_only)
    fun label(id: String) = modelDisplayName(id, aliases, providers, modelProviderNameShown(id, providerNames))
    val models = remember(available, aliases, providers, providerNames) { available.sortedBy { label(it).lowercase() } }
    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_answer_models)) },
        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null) }, enabled = !busy, onClick = onBack)
    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    if (available.isEmpty()) AgoraDropdownMenuItem(text = { Text(stringResource(R.string.models_no_models)) }, enabled = false, onClick = {})
    models.forEach { model ->
        ComposerModelMenuItem(displayText = label(model), selected = model in selected, enabled = !busy && !loading, onClick = {
            haptics.selection()
            viewModel.toggleAnswerModel(owner, model)
        })
    }
    val notice = error ?: agentRestriction.takeIf { !owuModelSelectionCompatible(selected) }
    notice?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.widthIn(max = 320.dp).padding(horizontal = 20.dp, vertical = 8.dp)) }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
}
