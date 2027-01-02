package com.newoether.agora.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newoether.agora.R
import com.newoether.agora.owu.*
import com.newoether.agora.ui.components.SmoothBottomSheet
import com.newoether.agora.ui.components.smoothSheetBottomPadding
import com.newoether.agora.ui.settings.*
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun OwuChatShareSheet(local: String, viewModel: ChatViewModel, onDismiss: () -> Unit) {
    val account by viewModel.openWebUi.account.collectAsState()
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val clipboard = LocalClipboardManager.current
    var link by remember(local, account?.id, account?.server) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var revoking by remember { mutableStateOf(false) }
    fun run(action: suspend (OwuApi, String) -> OwuChat) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                val client = checkNotNull(viewModel.openWebUi.api) { "请先连接 OpenWebUI" }
                val id = checkNotNull(viewModel.openWebUi.remoteChat(local)) { "请先将会话保存到 OpenWebUI" }
                val chat = action(client, id)
                check(client === viewModel.openWebUi.api) { "OpenWebUI 连接已切换" }
                val share = chat.raw.string("share_id")
                link = if (share.isBlank()) "" else client.endpoint.url("s/${owuResourceId(share)}")
                viewModel.openWebUi.rememberChat(local, chat)
                loaded = true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message }
            finally { busy = false }
        }
    }
    LaunchedEffect(local, account?.id, account?.server) { run { client, id -> client.chat(id) } }
    SmoothBottomSheet(onDismissRequest = { if (!busy) onDismiss() }, contentAtTop = { scroll.value == 0 }, header = {
        Text(stringResource(R.string.owu_share_link), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp))
    }, content = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = smoothSheetBottomPadding())) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { message -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(enabled = !busy, onClick = { run { client, id -> client.chat(id) } }) { Text(stringResource(R.string.retry)) }
            } }
            SettingsGroup(title = "", items = buildList {
                if (link.isNotBlank()) add {
                    SettingsItem(headlineContent = { Text(stringResource(R.string.copy)) },
                        supportingContent = { Text(link, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        leadingContent = { Icon(Icons.Rounded.ContentCopy, null) },
                        modifier = Modifier.clickable { clipboard.setText(AnnotatedString(link)) })
                }
                add {
                    SettingsItem(headlineContent = { Text(stringResource(if (link.isBlank()) R.string.owu_create_share else R.string.owu_update_share)) },
                        leadingContent = { Icon(if (link.isBlank()) Icons.Rounded.Share else Icons.Rounded.Sync, null) },
                        modifier = Modifier.clickable(enabled = loaded && !busy) { run { client, id -> client.shareChat(id) } })
                }
                if (link.isNotBlank()) add {
                    SettingsItem(headlineContent = { Text(stringResource(R.string.owu_revoke_share), color = MaterialTheme.colorScheme.error) },
                        leadingContent = { Icon(Icons.Rounded.LinkOff, null) },
                        modifier = Modifier.clickable(enabled = !busy) { revoking = true })
                }
            })
        }
    })
    if (revoking) AlertDialog(onDismissRequest = { revoking = false },
        title = { Text(stringResource(R.string.owu_revoke_share)) }, text = { Text(stringResource(R.string.owu_revoke_share_desc)) },
        confirmButton = { TextButton(onClick = { revoking = false; run { client, id ->
            client.unshareChat(id)
            client.chat(id).also { check(it.raw.string("share_id").isBlank()) { "OpenWebUI 尚未撤销分享" } }
        } }) { Text(stringResource(R.string.owu_revoke_share)) } },
        dismissButton = { TextButton(onClick = { revoking = false }) { Text(stringResource(R.string.cancel)) } })
}
