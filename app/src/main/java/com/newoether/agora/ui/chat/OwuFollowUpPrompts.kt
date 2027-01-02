package com.newoether.agora.ui.chat

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.newoether.agora.viewmodel.ChatViewModel

@Composable
internal fun OwuFollowUpPrompts(viewModel: ChatViewModel, local: String, message: String, select: (String, Boolean) -> Unit) {
    val snapshots by viewModel.openWebUi.messageSync.snapshots.collectAsState()
    val active by viewModel.openWebUi.active.collectAsState()
    val prefs = LocalOwuUiPreferences.current
    val prompts = remember(snapshots, local, message) { viewModel.openWebUi.messageSync.followUpPrompts(local, message) }
    var used by remember(local, message) { mutableStateOf(false) }
    if (prefs.owuFlag("autoFollowUps") && (!used || prefs.owuFlag("keepFollowUpPrompts", false)) && prompts.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            prompts.forEach { prompt -> OutlinedButton(enabled = local !in active, modifier = Modifier.fillMaxWidth(), onClick = {
                select(prompt, prefs.owuFlag("insertFollowUpPrompt", true)); used = true
            }) { Text(prompt) } }
        }
    }
}
