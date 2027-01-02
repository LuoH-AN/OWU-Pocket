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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.AgoraDropdownMenu
import com.newoether.agora.ui.components.AgoraDropdownMenuItem
import com.newoether.agora.ui.components.SmoothBottomSheet
import com.newoether.agora.ui.components.smoothSheetBottomPadding
import com.newoether.agora.ui.settings.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun OwuChatTagsSheet(local: String, viewModel: ChatViewModel, onDismiss: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var tags by remember(local, account?.id, account?.server) { mutableStateOf<List<OwuChatTag>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    fun run(action: suspend (OwuApi, String) -> List<OwuChatTag>) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                val client = checkNotNull(viewModel.openWebUi.api) { "请先连接 OpenWebUI" }
                val id = checkNotNull(viewModel.openWebUi.remoteChat(local)) { "请先将会话保存到 OpenWebUI" }
                val loaded = action(client, id)
                check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                tags = loaded
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message }
            finally { busy = false }
        }
    }
    LaunchedEffect(local, account?.id, account?.server) { run { client, id -> client.chatTags(id) } }
    SmoothBottomSheet(onDismissRequest = { if (!busy) onDismiss() }, contentAtTop = { scroll.value == 0 }, header = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.owu_chat_tags), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(enabled = !busy, onClick = { adding = true }) { Icon(Icons.Rounded.Add, stringResource(R.string.owu_add_tag)) }
        }
    }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding())) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { message -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(enabled = !busy, onClick = { run { client, id -> client.chatTags(id) } }) { Text(stringResource(R.string.retry)) }
            } }
            if (!busy && error == null && tags.isEmpty()) Text(stringResource(R.string.owu_no_tags), modifier = Modifier.padding(vertical = 12.dp))
            if (tags.isNotEmpty()) SettingsGroup(title = "", items = tags.map { tag -> {
                Box {
                    var colors by remember(tag.name) { mutableStateOf(false) }
                    SettingsItem(headlineContent = { Text(tag.name) },
                        leadingContent = { Icon(Icons.Rounded.Label, null, tint = chatTagColor(tag.color)) },
                        trailingContent = { IconButton(enabled = !busy, onClick = { run { client, id -> client.changeChatTag(id, tag.name, remove = true) } }) {
                            Icon(Icons.Rounded.Close, stringResource(R.string.delete))
                        } }, modifier = Modifier.clickable(enabled = !busy) { colors = true })
                    AgoraDropdownMenu(colors, { colors = false }) {
                        listOf("gray", "red", "orange", "yellow", "green", "blue", "purple", "pink").forEach { color ->
                            AgoraDropdownMenuItem(text = { Text(stringResource(tagColorLabel(color))) },
                                leadingIcon = { Icon(Icons.Rounded.Circle, null, tint = chatTagColor(color)) },
                                onClick = { colors = false; run { client, id -> client.setChatTagColor(id, tag.name, color) } })
                        }
                    }
                }
            } })
        }
    })
    if (adding) PromptEditDialog(title = stringResource(R.string.owu_add_tag), initialPrompt = "", singleLine = true,
        onDismiss = { adding = false }, validate = String::isNotBlank,
        onSave = { name -> run { client, id -> client.changeChatTag(id, name) } })
}

private fun tagColorLabel(color: String): Int = when (color) {
    "red" -> R.string.owu_tag_red; "orange" -> R.string.owu_tag_orange; "yellow" -> R.string.owu_tag_yellow
    "green" -> R.string.owu_tag_green; "blue" -> R.string.owu_tag_blue; "purple" -> R.string.owu_tag_purple
    "pink" -> R.string.owu_tag_pink; else -> R.string.owu_tag_gray
}
@Composable
private fun chatTagColor(color: String): Color = when (color) {
    "red" -> Color(0xFFC62828); "orange" -> Color(0xFFEF6C00); "yellow" -> Color(0xFF9E7D00)
    "green" -> Color(0xFF2E7D32); "blue" -> Color(0xFF1565C0); "purple" -> Color(0xFF7B1FA2)
    "pink" -> Color(0xFFAD1457); else -> MaterialTheme.colorScheme.onSurfaceVariant
}
