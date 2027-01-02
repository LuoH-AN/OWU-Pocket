package com.newoether.agora.ui.chat

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.newoether.agora.owu.*
import com.newoether.agora.ui.settings.OwuStatusCard
import com.newoether.agora.viewmodel.ChatViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

@Composable
internal fun OwuMediaResultPreview(viewModel: ChatViewModel, files: List<JsonObject>, close: () -> Unit) {
    val context = LocalContext.current
    val account by viewModel.openWebUi.account.collectAsState()
    val original = remember { account?.let { it.server + "|" + it.id } }
    var urls by remember { mutableStateOf<List<String>?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(account, retry) {
        if (account?.let { it.server + "|" + it.id } != original) { close(); return@LaunchedEffect }
        error = null
        try {
            val client = checkNotNull(viewModel.openWebUi.api)
            val attachments = remoteAttachments(client, jsonObject("files" to JsonArray(files)), context)
            check(viewModel.openWebUi.api === client) { "账户连接已切换" }
            val warnings = attachments.second.items.filter { it.unavailable }.mapNotNull { it.warning }
            check(warnings.isEmpty()) { warnings.joinToString("\n") }
            urls = attachments.second.items.mapNotNull { it.originalUri }.also { require(it.isNotEmpty()) { "没有可查看的媒体" } }
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.message }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            if (urls != null) FullScreenMediaViewer(urls!!, index, emptyList(), onClose = close, onNavigate = { index = it }, onMessage = viewModel::emitSnackbar)
            else Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(close) { Text("关闭预览") }
                if (error == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else OwuStatusCard(error!!, true) { retry++ }
            }
        }
    }
}
