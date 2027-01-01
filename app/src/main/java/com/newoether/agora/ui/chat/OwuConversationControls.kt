package com.newoether.agora.ui.chat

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.data.OPEN_WEB_UI_ID
import com.newoether.agora.owu.*
import com.newoether.agora.ui.chat.message.MessageItem
import com.newoether.agora.ui.chat.message.SegmentAppearanceRegistry
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import com.newoether.agora.ui.components.SmoothBottomSheet
import com.newoether.agora.ui.components.smoothSheetBottomPadding
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

@Composable
internal fun OwuConversationMenu(viewModel: ChatViewModel, dismiss: () -> Unit, models: () -> Unit, compare: () -> Unit) {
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
    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_answer_models)) },
        leadingIcon = { Icon(Icons.Rounded.Layers, null) }, enabled = account != null && !loading,
        onClick = { dismiss(); models() })
    AgoraDropdownMenuItem(text = { Text(stringResource(R.string.owu_compare_answers)) },
        leadingIcon = { Icon(Icons.Rounded.Compare, null) }, enabled = owner != null,
        onClick = { dismiss(); compare() })
}

@Composable
internal fun OwuAnswerModelsSheet(viewModel: ChatViewModel, owner: String?, onDismiss: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val available by viewModel.openWebUiChatModels.collectAsState()
    val active by viewModel.currentActiveModel.collectAsState()
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var selected by remember(owner, account?.id, account?.server) { mutableStateOf(viewModel.openWebUi.messageSync.selectedModels(owner).map { "$OPEN_WEB_UI_ID:$it" }.ifEmpty { listOf(active) }.toSet()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    SmoothBottomSheet(onDismissRequest = { if (!busy) onDismiss() }, contentAtTop = { scroll.value == 0 }, header = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.owu_answer_models), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(enabled = !busy && selected.isNotEmpty() && selected.all { it in available }, onClick = {
                busy = true
                scope.launch {
                    try {
                        check(account == viewModel.openWebUi.account.value) { "OpenWebUI 连接已切换" }
                        viewModel.openWebUi.messageSync.saveModels(owner, selected.toList())
                        if (viewModel.currentConversationId.value == owner) viewModel.setActiveModel(selected.first())
                        onDismiss()
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message }
                    finally { busy = false }
                }
            }) { Text(stringResource(R.string.save)) }
        }
    }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding())) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            available.sorted().forEach { model ->
                Row(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                    selected = if (!viewModel.openWebUi.messageSync.multipleAllowed()) setOf(model)
                        else if (model in selected) selected - model else selected + model
                }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = model in selected, onCheckedChange = null)
                    Text(viewModel.openWebUi.modelDetails.value[model.removePrefix("$OPEN_WEB_UI_ID:")]?.displayName() ?: model.removePrefix("$OPEN_WEB_UI_ID:"), modifier = Modifier.weight(1f))
                }
            }
        }
    })
}

@Composable
internal fun OwuCompareAnswersSheet(viewModel: ChatViewModel, owner: String, onDismiss: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val revision by viewModel.openWebUi.messageSync.revision.collectAsState()
    val snapshots by viewModel.openWebUi.messageSync.snapshots.collectAsState()
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val registry = remember { SegmentAppearanceRegistry() }
    var error by remember(owner) { mutableStateOf<String?>(null) }
    var busy by remember(owner) { mutableStateOf(false) }
    fun load() {
        busy = true; error = null
        scope.launch {
            try { viewModel.openWebUi.load(owner) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message }
            finally { busy = false }
        }
    }
    LaunchedEffect(owner, account?.id, account?.server) { load() }
    val chat = remember(owner, revision, snapshots) { snapshots[owner] ?: viewModel.openWebUi.remoteChats[owner] }
    val user = chat?.branch()?.lastOrNull { it.string("role") == "user" }
    val answers = chat?.messages?.values?.filter { it.string("role") == "assistant" && it.string("parentId") == user?.string("id") }.orEmpty()
    SmoothBottomSheet(onDismissRequest = onDismiss, contentAtTop = { scroll.value == 0 }, header = {
        Text(stringResource(R.string.owu_compare_answers), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
    }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = smoothSheetBottomPadding())) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error); TextButton(onClick = ::load) { Text(stringResource(R.string.retry)) } }
            if (!busy && error == null && answers.isEmpty()) Text(stringResource(R.string.owu_no_answers))
            user?.let { Text(it.string("content"), modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodyLarge) }
            answers.forEach { answer ->
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                val model = answer.string("model")
                Text(viewModel.openWebUi.modelDetails.value[model]?.displayName() ?: model, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(8.dp))
                MessageItem(message = agoraMessage(answer), onEdit = { _, _ -> }, segmentAppearanceRegistry = registry,
                    showActions = false, readOnlyActions = true, showBranchSelector = false)
            }
        }
    })
}

@Composable
internal fun OwuFeedbackActions(sync: OwuConversationSync, owner: String, message: String, enabled: Boolean) {
    val revision by sync.revision.collectAsState()
    val scope = rememberCoroutineScope()
    val raw = remember(owner, message, revision) { sync.message(owner, message) }
    if (raw == null || sync.isTemporary(owner) || !sync.ratingAllowed()) return
    var rating by remember(owner, message) { mutableStateOf<Int?>(null) }
    var comment by remember(owner, message) { mutableStateOf("") }
    var busy by remember(owner, message) { mutableStateOf(false) }
    var error by remember(owner, message) { mutableStateOf<String?>(null) }
    val saved = (raw.obj("annotation")["rating"] as? JsonPrimitive)?.intOrNull
    listOf(1, -1).forEach { value ->
        IconButton(enabled = enabled && !busy, onClick = {
            rating = value; comment = raw.obj("annotation").string("comment"); error = null
        }, modifier = Modifier.size(32.dp)) {
            Icon(if (value == 1) Icons.Rounded.ThumbUp else Icons.Rounded.ThumbDown,
                stringResource(if (value == 1) R.string.owu_good_answer else R.string.owu_bad_answer),
                tint = if (saved == value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp))
        }
    }
    if (rating != null) AlertDialog(onDismissRequest = { if (!busy) rating = null }, title = { Text(stringResource(R.string.owu_answer_feedback)) },
        text = { Column {
            OutlinedTextField(value = comment, onValueChange = { comment = it }, label = { Text(stringResource(R.string.owu_feedback_comment)) }, enabled = !busy, minLines = 2, maxLines = 5)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        } }, confirmButton = {
            TextButton(enabled = !busy, onClick = {
                val selected = rating ?: return@TextButton
                busy = true
                scope.launch {
                    try { sync.feedback(owner, message, selected, comment); rating = null }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message }
                    finally { busy = false }
                }
            }) { Text(stringResource(R.string.save)) }
        }, dismissButton = { TextButton(enabled = !busy, onClick = { rating = null }) { Text(stringResource(R.string.cancel)) } })
}
