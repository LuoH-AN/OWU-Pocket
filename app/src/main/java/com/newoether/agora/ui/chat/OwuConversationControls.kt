package com.newoether.agora.ui.chat

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

@Composable
internal fun OwuConversationMenu(viewModel: ChatViewModel, dismiss: () -> Unit, compare: () -> Unit, export: () -> Unit, media: () -> Unit) {
    val owner by viewModel.currentConversationId.collectAsState()
    val loading by viewModel.isLoading.collectAsState()
    val newChat by viewModel.isNewChatMode.collectAsState()
    val temporary by viewModel.openWebUi.messageSync.temporary.collectAsState()
    val account by viewModel.openWebUi.account.collectAsState()
    if (newChat) AgoraDropdownMenuItem(
        text = { Text(stringResource(R.string.owu_temporary_chat)) },
        leadingIcon = { Icon(Icons.Rounded.HistoryToggleOff, null) },
        trailingIcon = { Switch(checked = temporary || viewModel.openWebUi.messageSync.temporaryEnforced(), onCheckedChange = null) },
        enabled = account != null && viewModel.openWebUi.messageSync.temporaryAllowed() && !viewModel.openWebUi.messageSync.temporaryEnforced(),
        onClick = { viewModel.openWebUi.messageSync.temporary.value = !temporary; dismiss() },
    )
    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_generated_media)) },
        leadingIcon = { Icon(Icons.Rounded.AddPhotoAlternate, null) }, enabled = account != null && owner != null && !newChat && !loading,
        onClick = { dismiss(); media() })
    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_export_chat)) },
        leadingIcon = { Icon(Icons.Rounded.Download, null) }, enabled = owner != null && !newChat && !loading,
        onClick = { dismiss(); export() })
    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_compare_answers)) },
        leadingIcon = { Icon(Icons.Rounded.Compare, null) }, enabled = owner != null,
        onClick = { dismiss(); compare() })
}

@Composable
internal fun OwuFeedbackActions(sync: OwuConversationSync, owner: String, message: String, enabled: Boolean) {
    val revision by sync.revision.collectAsState()
    val scope = rememberCoroutineScope()
    val raw = remember(owner, message, revision) { sync.message(owner, message) }
    if (raw == null || sync.isTemporary(owner) || !sync.ratingAllowed()) return
    var rating by remember(owner, message) { mutableStateOf<Int?>(null) }
    var comment by remember(owner, message) { mutableStateOf("") }
    val pending by sync.autosave.pending.collectAsState()
    val errors by sync.autosave.errors.collectAsState()
    val saveKey = sync.autosave.key(owner, "feedback:$message")
    val busy = saveKey in pending
    var error by remember(owner, message) { mutableStateOf<String?>(null) }
    val saved = (raw.obj("annotation")["rating"] as? JsonPrimitive)?.intOrNull
    listOf(1, -1).forEach { value ->
        IconButton(enabled = enabled && !busy, onClick = {
            comment = raw.obj("annotation").string("comment"); error = null
            if (saved == value) rating = value
            else sync.saveFeedback(owner, message, value, comment) { failure -> error = failure; rating = value }
        }, modifier = Modifier.size(32.dp)) {
            Icon(if (value == 1) Icons.Outlined.ThumbUp else Icons.Outlined.ThumbDown,
                stringResource(if (value == 1) R.string.owu_good_answer else R.string.owu_bad_answer),
                tint = if (saved == value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp))
        }
    }
    fun commit() { rating?.takeIf { it != saved || comment != raw.obj("annotation").string("comment") }?.let { sync.saveFeedback(owner, message, it, comment) { failure -> error = failure } } }
    LaunchedEffect(comment) { if (rating != null && comment != raw.obj("annotation").string("comment")) { kotlinx.coroutines.delay(350); commit() } }
    if (rating != null) AlertDialog(onDismissRequest = { commit(); rating = null }, title = { Text(stringResource(R.string.owu_answer_feedback)) },
        text = { Column {
            OutlinedTextField(value = comment, onValueChange = { comment = it }, label = { Text(stringResource(R.string.owu_feedback_comment)) }, minLines = 2, maxLines = 5)
            (errors[saveKey] ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        } }, confirmButton = { TextButton(onClick = { commit(); rating = null }) { Text(stringResource(R.string.owu_close)) } })
}
